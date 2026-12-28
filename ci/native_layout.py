"""Locate report tables through resource references and verified call arguments."""
import bisect
import collections
import struct

from capstone import Cs, CS_ARCH_ARM64, CS_MODE_ARM
from capstone.arm64 import ARM64_OP_IMM, ARM64_OP_REG, ARM64_SFT_LSL


def require(value, message):
    if not value:
        raise ValueError('Native report layout: ' + message)


def candidate_ranges(renderer, templates):
    targets = set()
    for section in renderer.elf.iter_sections():
        if section['sh_flags'] & 2 and not section['sh_flags'] & 4 and section['sh_type'] != 'SHT_NOBITS':
            raw = section.data()
            for name in templates:
                needle = name.encode() + b'\0'
                at = raw.find(needle)
                while at >= 0:
                    targets.add(section['sh_addr'] + at)
                    at = raw.find(needle, at + 1)
    require(targets, 'hazard resource strings missing')
    starts = renderer.functions()
    ranges = set()
    pages = {}
    for index, (word,) in enumerate(struct.iter_unpack('<I', renderer.code)):
        address = renderer.address + index * 4
        value = None
        if word & 0x9f000000 == 0x90000000:
            immediate = ((word >> 5) & 0x7ffff) * 4 + ((word >> 29) & 3)
            if immediate & (1 << 20):
                immediate -= 1 << 21
            pages[word & 31] = ((address & ~4095) + immediate * 4096, address)
        elif word & 0xffc00000 == 0x91000000:
            source = (word >> 5) & 31
            if source in pages and address - pages[source][1] <= 64:
                value = pages[source][0] + ((word >> 10) & 4095)
        elif word & 0x9f000000 == 0x10000000:
            immediate = ((word >> 5) & 0x7ffff) * 4 + ((word >> 29) & 3)
            if immediate & (1 << 20):
                immediate -= 1 << 21
            value = address + immediate
        if value in targets:
            at = bisect.bisect_right(starts, address) - 1
            require(0 <= at < len(starts) - 1, 'resource reference outside function bounds')
            ranges.add((starts[at], starts[at + 1]))
    require(0 < len(ranges) <= 32, 'resource initializer candidates missing or excessive')
    return sorted(ranges)


def calls_in(renderer, start, end):
    require(end - start <= 1024 * 1024, 'initializer exceeds analysis bound')
    offset = renderer.offset(start, end - start, executable=True)
    decoder = Cs(CS_ARCH_ARM64, CS_MODE_ARM)
    decoder.detail = True
    registers = {}
    covered = 0
    for ins in decoder.disasm(renderer.data[offset:offset + end - start], start):
        covered += ins.size
        old = registers.copy()
        for reg in ins.regs_access()[1]:
            name = ins.reg_name(reg)
            registers.pop('x' + name[1:] if name.startswith('w') else name, None)
        operands = ins.operands
        reg = lambda op: ('x' + ins.reg_name(op.reg)[1:])
        if ins.mnemonic in ('adr', 'adrp'):
            registers[reg(operands[0])] = operands[1].imm
        elif ins.mnemonic == 'add' and len(operands) == 3 and operands[2].type == ARM64_OP_IMM:
            source = reg(operands[1])
            if source in old:
                registers[reg(operands[0])] = old[source] + (operands[2].imm << operands[2].shift.value)
        elif ins.mnemonic in ('mov', 'movz') and len(operands) == 2:
            if operands[1].type == ARM64_OP_IMM:
                registers[reg(operands[0])] = operands[1].imm << operands[1].shift.value
            elif operands[1].type == ARM64_OP_REG and reg(operands[1]) in old:
                registers[reg(operands[0])] = old[reg(operands[1])]
        elif ins.mnemonic == 'bl':
            name = None
            if 'x1' in old:
                try:
                    name = renderer.string(old['x1'])
                except (ValueError, UnicodeDecodeError):
                    pass
            yield {'call': ins.address, 'target': operands[0].imm, 'name': name, 'count': old.get('x2')}
            for name in list(registers):
                if name.startswith('x') and (int(name[1:]) <= 18 or name == 'x30'):
                    registers.pop(name, None)
        elif ins.mnemonic == 'ret' or ins.mnemonic == 'b' or ins.mnemonic.startswith(('b.', 'cb', 'tb', 'br', 'blr')):
            yield None
            registers.clear()
    require(covered == end - start, 'undecodable initializer')


def verify_builder(renderer, address):
    """Check the vector initializer's ABI and element stride, independent of its address."""
    decoder = Cs(CS_ARCH_ARM64, CS_MODE_ARM)
    decoder.detail = True
    offset = renderer.offset(address, 64, executable=True)
    constants = {}
    zero_vectors = set()
    stride = None
    stores = set()
    for ins in decoder.disasm(renderer.data[offset:offset + 64], address):
        op = ins.operands
        reg = lambda operand: ins.reg_name(operand.reg)
        if ins.mnemonic in ('mov', 'movz') and op[1].type == ARM64_OP_IMM:
            constants[reg(op[0])] = op[1].imm << op[1].shift.value
        elif ins.mnemonic == 'movi' and op[1].imm == 0:
            zero_vectors.add(reg(op[0]).split('.')[0].replace('v', 'q'))
        elif ins.mnemonic == 'add' and [reg(x) for x in op[:3]] == ['x2', 'x1', 'x2']:
            stride = 1 << op[2].shift.value
        elif ins.mnemonic == 'madd' and reg(op[0]) == 'x2' and reg(op[1]) == 'x2' and reg(op[3]) == 'x1':
            stride = constants.get(reg(op[2]), constants.get(reg(op[2]).replace('x', 'w')))
        elif ins.mnemonic == 'str':
            require(ins.reg_name(op[1].mem.base) == 'x0' and op[1].mem.disp == 32 and constants.get(reg(op[0])) == 0x3f800000,
                    'unexpected vector initializer store')
            stores.add('scale')
        elif ins.mnemonic == 'stp':
            require(reg(op[0]) in zero_vectors and reg(op[1]) in zero_vectors and ins.reg_name(op[2].mem.base) == 'x0' and op[2].mem.disp == 0,
                    'unexpected vector initializer zeroing')
            stores.add('zeros')
        elif ins.mnemonic == 'b':
            require(stride in (32, 48, 72) and stores == {'scale', 'zeros'}, 'unrecognised vector element geometry')
            renderer.offset(op[0].imm, 4, executable=True)
            return stride
        else:
            raise ValueError('Native report layout: unsupported vector initializer operation ' + ins.mnemonic)
    raise ValueError('Native report layout: vector initializer has no tail call')


def verify_inlined_builder(renderer, address):
    """Accept the same initializer when the compiler inlined its insertion loop (Waze 5.30.5.0).

    Every instruction must be accounted for: the table is zeroed, its load factor is 1.0, and one
    helper is called with (table, element) for exactly count elements of a known size.
    """
    size = 80
    decoder = Cs(CS_ARCH_ARM64, CS_MODE_ARM)
    decoder.detail = True
    offset = renderer.offset(address, size, executable=True)
    code = list(decoder.disasm(renderer.data[offset:offset + size], address))
    require(len(code) == size // 4, 'undecodable inlined vector initializer')
    reg = lambda ins, i: ins.reg_name(ins.operands[i].reg)
    loops = [i for i, ins in enumerate(code) if ins.mnemonic == 'cbz']
    require(len(loops) == 1, 'inlined vector initializer has no single loop guard')
    guard = loops[0]
    values = {'x0': 'table', 'x1': 'elements', 'x2': ('count', 1)}
    saved, zero_vectors, stores = {}, set(), set()
    for index, ins in enumerate(code[:guard]):
        op = ins.operands
        if ins.mnemonic == 'stp' and ins.reg_name(op[2].mem.base) == 'sp':
            require(len(op) == 3 and not stores and ins.writeback == (index == 0), 'unexpected register save')
            slot = 0 if index == 0 else op[2].mem.disp
            for register, at in ((reg(ins, 0), slot), (reg(ins, 1), slot + 8)):
                require(register not in values and register not in saved.values() and at not in saved, 'register saved twice or after use')
                saved[at] = register
        elif ins.mnemonic == 'stp':
            require(values.get(ins.reg_name(op[2].mem.base)) == 'table' and op[2].mem.disp == 0 and not ins.writeback and
                    {reg(ins, 0), reg(ins, 1)} <= zero_vectors, 'unexpected inlined zeroing')
            stores.add('zeros')
        elif ins.mnemonic == 'str':
            require(values.get(ins.reg_name(op[1].mem.base)) == 'table' and op[1].mem.disp == 32 and not ins.writeback and
                    reg(ins, 0).startswith('w') and values.get('x' + reg(ins, 0)[1:]) == 0x3f800000, 'unexpected inlined store')
            stores.add('scale')
        elif ins.mnemonic == 'movi':
            require(op[1].imm == 0, 'unexpected inlined vector constant')
            zero_vectors.add(reg(ins, 0).split('.')[0].replace('v', 'q'))
        else:
            value = None
            if ins.mnemonic == 'mov' and op[1].type == ARM64_OP_REG:
                value = values.get(reg(ins, 1))
            elif ins.mnemonic == 'mov' and op[1].type == ARM64_OP_IMM:
                value = op[1].imm
            elif ins.mnemonic == 'lsl' and op[2].type == ARM64_OP_IMM:
                source = values.get(reg(ins, 1))
                value = ('count', source[1] << op[2].imm) if isinstance(source, tuple) else None
            elif ins.mnemonic == 'add' and op[2].type == ARM64_OP_REG and op[2].shift.type in (0, ARM64_SFT_LSL):
                left, right = values.get(reg(ins, 1)), values.get(reg(ins, 2))
                if isinstance(left, tuple) and isinstance(right, tuple):
                    value = ('count', left[1] + (right[1] << op[2].shift.value))
            elif ins.mnemonic == 'mul':
                left, right = values.get(reg(ins, 1)), values.get(reg(ins, 2))
                if isinstance(left, tuple) and isinstance(right, int):
                    value = ('count', left[1] * right)
            require(value is not None, 'unsupported inlined vector initializer operation ' + ins.mnemonic)
            values['x' + reg(ins, 0)[1:]] = value
    kept = {register: values[register] for register in saved.values() if register in values}
    remaining = values.get(reg(code[guard], 0))
    require(stores == {'scale', 'zeros'} and isinstance(remaining, tuple) and remaining[1] in (32, 48, 72),
            'unrecognised inlined vector element geometry')
    stride = remaining[1]
    counter = reg(code[guard], 0)
    body = code[guard + 1:guard + 7]
    require([ins.mnemonic for ins in body] == ['mov', 'mov', 'bl', 'add', 'sub', 'cbnz'], 'unrecognised inlined insertion loop')
    arguments = {reg(ins, 0): reg(ins, 1) for ins in body[:2] if ins.operands[1].type == ARM64_OP_REG}
    require(set(arguments) == {'x0', 'x1'} and kept.get(arguments['x0']) == 'table' and kept.get(arguments['x1']) == 'elements' and
            counter in kept and counter not in arguments.values(), 'inlined loop passes unexpected arguments')
    for ins, register in ((body[3], arguments['x1']), (body[4], counter)):
        require(reg(ins, 0) == reg(ins, 1) == register and ins.operands[2].type == ARM64_OP_IMM and
                ins.operands[2].imm << ins.operands[2].shift.value == stride, 'inlined loop step differs from the element size')
    renderer.offset(body[2].operands[0].imm, 4, executable=True)
    after = guard + 7
    require(reg(body[5], 0) == counter and body[5].operands[1].imm == body[0].address and
            code[guard].operands[1].imm == code[after].address, 'inlined loop bounds changed')
    # The same registers must be restored from the same slots before returning.
    restored, frame, base = {}, -code[0].operands[2].mem.disp, 0
    for ins in code[after:]:
        if ins.mnemonic == 'ret':
            require(restored == saved and base == frame, 'inlined vector initializer does not restore its frame')
            return stride
        require(ins.mnemonic == 'ldp' and ins.reg_name(ins.operands[2].mem.base) == 'sp' and base == 0, 'unexpected inlined epilogue')
        slot = 0 if ins.writeback else ins.operands[2].mem.disp
        restored[slot], restored[slot + 8] = reg(ins, 0), reg(ins, 1)
        if ins.writeback:
            base = ins.operands[3].imm if len(ins.operands) > 3 else ins.operands[2].mem.disp
    raise ValueError('Native report layout: inlined vector initializer has no return')


def verify_any_builder(renderer, address):
    try:
        return verify_builder(renderer, address)
    except (ValueError, IndexError):
        return verify_inlined_builder(renderer, address)


def string_initializer(renderer, constructor):
    """The helper behind the shared constructor, or None if that relationship cannot be proven.

    The constructor initialises an optional string: helper(object, name), then object[24] = 1.
    Compilers may inline it, leaving direct helper calls, or move its pieces into tiny fragments.
    """
    decoder = Cs(CS_ARCH_ARM64, CS_MODE_ARM)
    decoder.detail = True

    def decode(address, count):
        offset = renderer.offset(address, count * 4, executable=True)
        return list(decoder.disasm(renderer.data[offset:offset + count * 4], address))

    def fragment(address):
        """A frameless run of at most three moves or flag stores ending in a return or tail call."""
        for index, ins in enumerate(decode(address, 4)):
            if ins.mnemonic in ('ret', 'b'):
                return index > 0
            if ins.mnemonic not in ('mov', 'strb'):
                return False
        return False

    values = {'x0': 'object', 'x1': 'name'}
    helpers = []
    flags = 0

    def run(address, nested):
        nonlocal flags
        for ins in decode(address, 4 if nested else 8):
            op = ins.operands
            if ins.mnemonic in ('b', 'bl'):
                target = op[0].imm
                if ins.mnemonic == 'bl' and not nested and fragment(target):
                    if not run(target, True):
                        return False
                    continue
                if ins.mnemonic == 'b' and not nested:
                    return False
                if helpers or values.get('x0') != 'object' or values.get('x1') != 'name':
                    return False
                helpers.append(target)
                for register in list(values):
                    if int(register[1:]) <= 18:
                        del values[register]
                if ins.mnemonic == 'b':
                    return True
            elif ins.mnemonic == 'ret':
                return True
            elif ins.mnemonic == 'mov':
                value = op[1].imm if op[1].type == ARM64_OP_IMM else values.get('x' + ins.reg_name(op[1].reg)[1:])
                values['x' + ins.reg_name(op[0].reg)[1:]] = value
            elif ins.mnemonic == 'strb':
                if (not helpers or values.get(ins.reg_name(op[1].mem.base)) != 'object' or op[1].mem.disp != 24 or
                        values.get('x' + ins.reg_name(op[0].reg)[1:]) != 1):
                    return False
                flags += 1
            elif ins.mnemonic not in ('stp', 'ldp') or nested or ins.reg_name(op[2].mem.base) != 'sp':
                return False
        return False

    try:
        proven = run(constructor, False)
    except (ValueError, IndexError):
        return None
    return helpers[0] if proven and len(helpers) == 1 and flags == 1 else None


def discover_layout(renderer, templates, catalog, warnings=None):
    streams = [list(calls_in(renderer, start, end)) for start, end in candidate_ranges(renderer, templates)]
    references = collections.defaultdict(list)
    for stream in streams:
        for call in stream:
            if call and call['name'] in templates:
                references[call['target']].append(call['name'])
    constructors = [target for target, names in references.items()
                    if names.count('tinypin_hazard') >= 4 and names.count('smallpin_hazard') >= 4]
    require(constructors, 'cannot identify one shared report string constructor; inlined layouts require review')
    # Resource names also occur in ordinary icon loaders. Prove the complete
    # table geometry for each candidate before deciding whether it is ambiguous.
    matches = []
    failures = []
    for constructor in constructors:
        candidate_warnings = []
        try:
            result = discover_groups(renderer, streams, constructor, templates, catalog, candidate_warnings)
        except ValueError as error:
            failures.append(error)
        else:
            matches.append((result, candidate_warnings))
    if not matches and len(failures) == 1:
        raise failures[0]
    require(len(matches) == 1, 'cannot identify one shared report string constructor with verified report tables')
    result, candidate_warnings = matches[0]
    if warnings is not None:
        warnings.extend(candidate_warnings)
    return result


def discover_groups(renderer, streams, constructor, templates, catalog, warnings):
    groups = []
    builders = set()
    helper_strides = {}
    initializer = string_initializer(renderer, constructor)
    for stream in streams:
        pending = []
        for call in stream:
            relevant = any(c['name'] in templates for c in pending)
            if call is None:
                require(not relevant, 'control flow crosses an unfinished report group')
                pending = []
            elif call['target'] == constructor:
                pending.append(call)
            elif call['target'] == initializer and call['name']:
                # An inlined constructor still names its icon, but is not a call site we can redirect.
                require(call['name'] not in templates, 'sized report icon uses an inlined constructor')
                pending.append(call)
            else:
                if call['target'] not in helper_strides:
                    try:
                        helper_strides[call['target']] = verify_any_builder(renderer, call['target'])
                    except (ValueError, IndexError):
                        helper_strides[call['target']] = None
                if helper_strides[call['target']] is None:
                    continue
                if relevant:
                    icons = [c for c in pending if c['name'] and not c['name'].startswith('map_pins_report_') and 'albedo' not in c['name']]
                    require(call['count'] == len(icons) == 3, 'report count disagrees with constructor calls: ' +
                            str((call['count'], [c['name'] for c in pending], hex(call['target']))))
                    groups.append(pending)
                    builders.add(call['target'])
                pending = []
        require(not any(c['name'] in templates for c in pending), 'unfinished report group')
    require(len(builders) == 1 and len(groups) >= 8, 'ambiguous or incomplete report tables')
    builder = builders.pop()
    stride = helper_strides[builder]
    known = {tuple(group) for group in catalog['groups']}
    known.update(tuple(name for name in group if name != 'map_pins_report_medium_small_hazard') for group in catalog['groups'])
    known.update(tuple(name for name in group if not name.startswith('map_pins_report_') and 'albedo' not in name) for group in catalog['groups'])
    compact = {tuple(name for name in group if not name.startswith('map_pins_report_') and 'albedo' not in name)
               for group in catalog['groups']}
    matched = []
    for group in groups:
        names = tuple(call['name'] for call in group)
        if names in (compact if stride == 32 else known):
            matched.append(group)
        else:
            message = 'unmapped report group left unchanged: ' + str(names)
            if warnings is not None:
                warnings.append(message)
            print('WARNING: Native icons: ' + message)
    require(len(matched) >= 8, 'report artwork schema is not recognised: fewer than 8 mapped groups')
    return constructor, builder, matched
