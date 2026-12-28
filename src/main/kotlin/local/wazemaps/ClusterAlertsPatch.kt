package local.wazemaps

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.*
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.*
import com.android.tools.smali.dexlib2.iface.reference.*
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val CLUSTER_FLAG = "CONFIG_VALUE_CAR_LIB_INSTRUMENT_CLUSTER_ALERTS_ENABLED"
private const val LIVE_REPORTS = "ShowAlerts(showRAlertsOnRouteOnly="
private const val FIXED_ALERTS = "TileAlerts(showOnRouteOnly="

/** One alert option built for the cluster map: the constructor call and the register receiving the object. */
internal class ClusterAlertOption(val helper: String, val constructor: MethodReference, val index: Int, val receiver: Int, val arguments: List<Int>, val range: Boolean)

/** flagResults holds the move-result index and register of every server-flag read in the builder. */
internal class ClusterAlerts(val builder: Method, val flagResults: List<Pair<Int, Int>>, val options: List<ClusterAlertOption>)

private fun changed(detail: String): Nothing = throw PatchException("Waze structure changed: cluster map $detail")

private fun Instruction.method() = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun Instruction.field() = (this as? ReferenceInstruction)?.reference as? FieldReference

/** The option class is named by its toString label. Prove that its first constructor argument is
 * the value printed after that label, so the right boolean is changed after a parameter reorder. */
private fun routeOnlyConstructor(classes: Collection<ClassDef>, label: String, vararg parameters: String): Method {
    val owners = classes.filter { type -> type.methods.any { it.name == "toString" && it.parameters() && label in it.strings() } }
    val owner = owners.singleOrNull() ?: changed("option $label matched ${owners.size} classes")
    val print = owner.methods.single { it.name == "toString" && it.parameters() }.code()
    val start = print.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == label }
    val append = (start + 1 until print.size).firstOrNull {
        print[it].method()?.let { ref -> ref.name == "append" && ref.parameters("Z") } == true
    } ?: changed("option $label no longer prints its route restriction")
    val printed = print[append].arguments()[1]
    val field = (append - 1 downTo 0).firstOrNull { print[it].opcode.setsRegister() && (print[it] as? OneRegisterInstruction)?.registerA == printed }
        ?.let { print[it].takeIf { read -> read.opcode == Opcode.IGET_BOOLEAN }?.field() }
        ?: changed("option $label route restriction is not a field")
    val constructor = owner.methods.singleOrNull { it.name == "<init>" && it.parameters(*parameters) }
        ?: changed("option $label constructor")
    val first = constructor.implementation!!.registerCount - parameters.size
    val writes = constructor.code().filter { it.opcode == Opcode.IPUT_BOOLEAN && it.field() == field }
    if (writes.size != 1 || (writes.single() as OneRegisterInstruction).registerA != first)
        changed("option $label route restriction is not its first argument")
    return constructor
}

private fun MethodReference.parameters(vararg types: String) = parameterTypes.map(CharSequence::toString) == types.toList()

/** Find the single method that builds the cluster map from the server flag and both alert options. */
internal fun clusterAlertsMatch(classes: Collection<ClassDef>): ClusterAlerts {
    val readers = classes.filter { it.type != "Lcom/waze/config/ConfigValues;" }.flatMap { it.methods }.filter { method ->
        method.parameters() && method.returnType == "Z" && method.code().any {
            it.opcode == Opcode.SGET_OBJECT && it.field()?.let { ref ->
                ref.definingClass == "Lcom/waze/config/ConfigValues;" && ref.name == CLUSTER_FLAG } == true
        }
    }
    val reader = readers.singleOrNull() ?: changed("alert flag matched ${readers.size} readers")
    val flagOwners = classes.single { it.type == reader.definingClass }.let { it.interfaces + it.type }.toSet()
    fun isFlag(ref: MethodReference?) = ref != null && ref.name == reader.name && ref.returnType == "Z" &&
        ref.parameters() && ref.definingClass in flagOwners
    val live = routeOnlyConstructor(classes, LIVE_REPORTS, "Z")
    val fixed = routeOnlyConstructor(classes, FIXED_ALERTS, "Z", "Z")
    val builders = classes.flatMap { it.methods }.filter { method ->
        val calls = method.calls()
        calls.any(::isFlag) && calls.any { it == live } && calls.any { it == fixed }
    }
    val builder = builders.singleOrNull() ?: changed("alert options matched ${builders.size} builders")
    val code = builder.code()
    val flags = code.indices.filter { isFlag(code[it].method()) }.map { index ->
        val result = code.getOrNull(index + 1)
        val branch = code.getOrNull(index + 2)
        val register = (result as? OneRegisterInstruction)?.registerA
        if (result?.opcode != Opcode.MOVE_RESULT || branch?.opcode !in setOf(Opcode.IF_EQZ, Opcode.IF_NEZ) ||
            (branch as OneRegisterInstruction).registerA != register) changed("alert flag no longer guards the alert options")
        index + 1 to register!!
    }
    val options = listOf("morpheClusterLiveReports" to live, "morpheClusterFixedAlerts" to fixed).map { (helper, constructor) ->
        val index = code.indices.filter { code[it].method() == constructor }.singleOrNull() ?: changed("builds an alert option more than once")
        val registers = code[index].arguments()
        val allocation = code.getOrNull(index - 1)
        // The uninitialised object must not have been copied to another register before construction.
        if (registers.size != constructor.parameterTypes.size + 1 || allocation?.opcode != Opcode.NEW_INSTANCE ||
            (allocation as OneRegisterInstruction).registerA != registers[0]) changed("alert option allocation")
        ClusterAlertOption(helper, constructor, index, registers[0], registers.drop(1), code[index] is RegisterRangeInstruction)
    }
    return ClusterAlerts(builder, flags, options)
}

@Suppress("unused")
val clusterAlertsPatch = bytecodePatch(
    name = "Instrument cluster map icons",
    description = "Always show speed cameras, police, road closures and other report icons on the Android Auto instrument cluster map, like the main map. Waze normally hides them there unless its server enables them, and then only along the active route.",
    default = true
) {
    compatibleWith(Compatibility(
        packageName = "com.waze", name = "Waze", apkFileType = ApkFileType.XAPK,
        signatures = setOf("03637f6c5d8f604e6fdb79a6ffbfa578de4e318f8da22fc6106665247f8807d7"),
        targets = TESTED_WAZE_VERSIONS.map { AppTarget(it) }
    ))
    dependsOn(refreshWazeSkins)
    execute {
        val classes = mutableListOf<ClassDef>()
        classDefForEach { classes.add(it) }
        val match = clusterAlertsMatch(classes)
        val owner = mutableClassDefBy(match.builder.definingClass)
        val builder = owner.methods.single { it == match.builder }
        for (option in match.options) {
            val type = option.constructor.definingClass
            val parameters = option.constructor.parameterTypes.map(CharSequence::toString)
            // Same arguments as the constructor, but the first (route only) is always false.
            val others = (1 until parameters.size).joinToString("") { ", p$it" }
            val helper = MutableMethod(ImmutableMethod(owner.type, option.helper,
                parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, type,
                AccessFlags.PRIVATE.value or AccessFlags.STATIC.value or AccessFlags.SYNTHETIC.value, emptySet(), emptySet(),
                ImmutableMethodImplementation(parameters.size + 2, emptyList(), emptyList(), emptyList())))
            helper.addInstructions(0, """
                new-instance v0, $type
                const/4 v1, 0x0
                invoke-direct {v0, v1$others}, ${option.constructor}
                return-object v0
            """)
            owner.methods.add(helper)
        }
        // Edit from the end so earlier indexes stay valid.
        val edits = match.flagResults.map { (index, register) -> index to {
            builder.addInstructions(index + 1, "const/16 v$register, 0x1")
        } } + match.options.map { option -> option.index to {
            val target = "${owner.type}->${option.helper}(${option.constructor.parameterTypes.joinToString("")})${option.constructor.definingClass}"
            builder.replaceInstruction(option.index,
                if (option.range) "invoke-static/range {v${option.arguments.first()} .. v${option.arguments.last()}}, $target"
                else "invoke-static {${option.arguments.joinToString { "v$it" }}}, $target")
            builder.addInstructions(option.index + 1, "move-result-object v${option.receiver}")
        } }
        edits.sortedByDescending { it.first }.forEach { it.second() }
    }
}
