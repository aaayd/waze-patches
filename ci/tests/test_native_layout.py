import copy
import json
import struct
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import native_layout
from native_icons import CATALOG, TEMPLATES


class ReportDiscoveryTests(unittest.TestCase):
    def setUp(self):
        self.catalog = json.loads(CATALOG.read_text())
        self.stream = []
        for group in self.catalog['groups'][:8]:
            for name in group:
                if not name.startswith('map_pins_report_'):
                    self.stream.append(dict(call=len(self.stream) * 4, target=100, name=name, count=None))
            self.stream.append(dict(call=len(self.stream) * 4, target=200, name=None, count=3))
            self.stream.append(None)

    def discover(self, stream, initializer=None):
        with patch.object(native_layout, 'candidate_ranges', return_value=[(0, 100)]), \
                patch.object(native_layout, 'calls_in', return_value=iter(stream)), \
                patch.object(native_layout, 'string_initializer', return_value=initializer), \
                patch.object(native_layout, 'verify_builder', return_value=32):
            return native_layout.discover_layout(object(), TEMPLATES, self.catalog)

    def test_discovers_verified_compact_groups(self):
        constructor, builder, groups = self.discover(self.stream)
        self.assertEqual((constructor, builder, len(groups)), (100, 200, 8))

    def test_ignores_loader_with_repeated_resource_names_but_no_tables(self):
        loader = [dict(call=10000+i*4, target=101, name=name, count=None)
                  for i, name in enumerate(['tinypin_hazard', 'smallpin_hazard'] * 20)]
        loader.append(None)
        constructor, builder, groups = self.discover(self.stream + loader)
        self.assertEqual((constructor, builder, len(groups)), (100, 200, 8))

    def test_rejects_repeated_names_without_verified_tables(self):
        loader = [dict(call=i*4, target=100, name=name, count=None)
                  for i, name in enumerate(['tinypin_hazard', 'smallpin_hazard'] * 20)]
        with self.assertRaises(ValueError):
            self.discover(loader + [None])

    def test_inlined_constructor_names_an_icon_but_is_never_a_sized_call_site(self):
        for index, accepted in ((2, True), (0, False)):  # the detailed icon, then a sized template
            other = copy.deepcopy(self.stream)
            other[index]['target'] = 150
            with self.subTest(index=index):
                if accepted:
                    self.assertEqual(len(self.discover(other, 150)[2]), 8)
                    with self.assertRaisesRegex(ValueError, 'count disagrees'):
                        self.discover(other)  # without a proven relationship
                else:
                    self.assertIn(other[index]['name'], TEMPLATES)
                    with self.assertRaisesRegex(ValueError, 'inlined constructor'):
                        self.discover(other, 150)

    def test_rejects_two_live_constructors(self):
        other = copy.deepcopy(self.stream)
        for call in other:
            if call and call['target'] == 100:
                call['target'] = 101
        with self.assertRaisesRegex(ValueError, 'one shared report string constructor'):
            self.discover(self.stream + other)

    def test_rejects_two_live_builders(self):
        other = copy.deepcopy(self.stream)
        other[3]['target'] = 201
        with self.assertRaisesRegex(ValueError, 'ambiguous or incomplete report tables'):
            self.discover(other)

    def test_rejects_missing_subtype_even_with_valid_helpers(self):
        other = copy.deepcopy(self.stream)
        del other[2]
        with self.assertRaisesRegex(ValueError, 'count disagrees'):
            self.discover(other)

    def test_keeps_unknown_subtype_unchanged_with_warning(self):
        other = copy.deepcopy(self.stream)
        other[2]['name'] = 'bigpin_unreviewed_new_hazard'
        _, _, groups = self.discover(other + self.stream)
        self.assertEqual(len(groups), 15)
        self.assertFalse(any(c['name'] == 'bigpin_unreviewed_new_hazard' for group in groups for c in group))

    def test_rejects_unrecognisable_artwork_schema(self):
        other = copy.deepcopy(self.stream)
        for call in other:
            if call and call['name'] and call['name'].startswith('bigpin_'):
                call['name'] = 'bigpin_unreviewed_new_hazard'
        with self.assertRaisesRegex(ValueError, 'artwork schema is not recognised'):
            self.discover(other)

    def test_rejects_control_flow_inside_group(self):
        other = copy.deepcopy(self.stream)
        other.insert(2, None)
        with self.assertRaisesRegex(ValueError, 'control flow crosses'):
            self.discover(other)


class StringInitializerTests(unittest.TestCase):
    """Constructors from Waze 5.30.5.0 (outlined fragments) and 5.29.4.900 (straight line)."""
    HELPER = 0x400

    class Memory:
        def __init__(self, words):
            self.data = b''.join(struct.pack('<I', word) for word in words).ljust(0x500, b'\0')

        def offset(self, address, length=1, executable=False):
            if not 0 <= address <= len(self.data) - length:
                raise ValueError('unmapped')
            return address

    @staticmethod
    def branch(source, target, link):
        return (0x94000000 if link else 0x14000000) | ((target - source) // 4 & 0x3ffffff)

    def straight(self):
        return [0xa9bf4ffe, 0xaa0003f3, self.branch(8, self.HELPER, True), 0x52800028, 0x39006268, 0xa8c14ffe, 0xd65f03c0]

    def outlined(self):
        return [0xa9bf4ffe, self.branch(4, 32, True), self.branch(8, 40, True), 0xa8c14ffe, 0xd65f03c0, 0, 0, 0,
                0xaa0003f3, self.branch(36, self.HELPER, False), 0x52800028, 0x39006268, 0xd65f03c0]

    def test_both_compiled_shapes_reveal_the_helper(self):
        for words in (self.straight(), self.outlined()):
            self.assertEqual(native_layout.string_initializer(self.Memory(words), 0), self.HELPER)

    def test_unproven_relationships_are_rejected(self):
        for label, index, word in (('changed object', 1, 0xaa0103e0), ('no flag', 4, 0xd503201f), ('flag is not one', 3, 0x52800048),
                                   ('other field', 4, 0x39006668), ('second call', 5, self.branch(20, self.HELPER, True)),
                                   ('no helper', 2, 0xd503201f)):
            words = self.straight()
            words[index] = word
            with self.subTest(label=label):
                self.assertIsNone(native_layout.string_initializer(self.Memory(words), 0))


class InlinedBuilderTests(unittest.TestCase):
    """The initializer shape introduced by Waze 5.30.5.0, with its insertion loop inlined."""
    ADDRESS = 0x2d58600
    CODE = bytes.fromhex(
        'fe57bea9 f44f01a9 00e4006f 480c028b f30301aa'
        'f40300aa 09f0a752 15f17dd3 092000b9 000000ad'
        'f50000b4 e00314aa e10313aa d51a0094 73220191'
        'b52201d1 75ffffb5 f44f41a9 fe57c2a8 c0035fd6')

    class Memory:
        def __init__(self, data):
            self.data = data

        def offset(self, address, length=1, executable=False):
            # The loop's insertion helper lies elsewhere in the executable segment.
            return address - InlinedBuilderTests.ADDRESS if address - InlinedBuilderTests.ADDRESS < len(self.data) else 0

    def verify(self, code):
        return native_layout.verify_any_builder(self.Memory(bytes(code)), self.ADDRESS)

    def test_accepts_the_inlined_loop(self):
        self.assertEqual(self.verify(self.CODE), 72)

    def test_every_instruction_is_required(self):
        for index in range(len(self.CODE) // 4):
            changed = bytearray(self.CODE)
            changed[index * 4:index * 4 + 4] = bytes.fromhex('1f2003d5')  # nop
            with self.subTest(index=index), self.assertRaises(ValueError):
                self.verify(changed)

    def test_changed_operands_are_rejected(self):
        # Flipping the lowest register bit changes a destination, source or saved register.
        for index in range(len(self.CODE) // 4 - 1):
            changed = bytearray(self.CODE)
            changed[index * 4] ^= 1
            if index == 13:  # The helper's own address is not part of the shape.
                continue
            with self.subTest(index=index), self.assertRaises(ValueError):
                self.verify(changed)

    def test_wrong_element_size_is_rejected(self):
        for index in (14, 15):
            changed = bytearray(self.CODE)
            changed[index * 4 + 1] ^= 0x20  # 72 -> 64 or 80 bytes
            with self.subTest(index=index), self.assertRaisesRegex(ValueError, 'step differs'):
                self.verify(changed)


if __name__ == '__main__':
    unittest.main()
