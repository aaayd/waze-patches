package local.wazemaps

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.*
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.ReferenceType
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.BufferedInputStream

private const val CARDS_EXTENSION = "Llocal/wazemaps/cluster/ClusterAlerts;"
private const val CARDS_SETTINGS = "Llocal/wazemaps/cluster/ClusterAlertSettings;"
private const val CARDS_DEX = "extensions/cluster-alerts.dex"
private const val SCREEN = "Landroidx/car/app/Screen;"
private const val TEMPLATE = "Landroidx/car/app/model/Template;"
private const val APP_MANAGER = "Landroidx/car/app/AppManager;"
private const val NAVIGATION = "Landroidx/car/app/navigation/NavigationManager;"
private const val ALERT = "Landroidx/car/app/model/Alert;"
private const val CALLBACK_STUB = "Landroidx/car/app/model/AlertCallbackDelegateImpl\$AlertCallbackStub;"
private const val CLUSTER_SCREEN = "ClusterMapScreen"

/** The cluster screen constructor, with the super call after which `this` may be used and its register. */
internal class ClusterAlertScreen(val constructor: Method, val superCall: Int, val receiver: Int)

/** The library method that asks a screen for its template, with the result's index and register. */
internal class ClusterAlertTemplate(val method: Method, val result: Int, val receiver: Int, val register: Int)

/** The calls that tell the car whether the app is navigating, and the ones that make the manager usable. */
internal class ClusterAlertNavigation(val registered: List<Method>, val started: Method, val ended: Method)

internal class ClusterAlertCards(val screen: ClusterAlertScreen, val template: ClusterAlertTemplate, val show: Method, val dismiss: Method, val closed: List<Method>,
    val navigation: ClusterAlertNavigation)

private fun moved(detail: String): Nothing = throw PatchException("Waze structure changed: cluster alerts $detail")

private fun Collection<ClassDef>.type(name: String) = singleOrNull { it.type == name } ?: moved("$name is missing")

private fun ClassDef.method(name: String, result: String, vararg parameters: String) =
    methods.singleOrNull { it.name == name && it.returnType == result && it.parameters(*parameters) && it.implementation != null }
        ?: moved("$type->$name is missing")

/** Locate every hook. The library keeps its public names; the Waze screen is found by its label. */
internal fun clusterAlertCardsMatch(classes: Collection<ClassDef>): ClusterAlertCards {
    val byType = classes.associateBy { it.type }
    fun isScreen(type: ClassDef) = generateSequence(type) { it.superclass?.let(byType::get) }.any { it.type == SCREEN }
    val screens = classes.filter { type -> type.type != SCREEN && isScreen(type) }.flatMap { type ->
        type.methods.filter { it.name == "<init>" && CLUSTER_SCREEN in it.strings() }
    }
    val constructor = screens.singleOrNull() ?: moved("screen matched ${screens.size} constructors")
    val owner = byType.getValue(constructor.definingClass)
    val code = constructor.code()
    val supers = code.indices.filter { index ->
        val call = (code[index] as? ReferenceInstruction)?.reference as? MethodReference
        code[index].opcode in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE) && call?.name == "<init>" && call.definingClass == owner.superclass
    }
    val superCall = supers.singleOrNull() ?: moved("screen calls ${supers.size} super constructors")
    // The hook passes the super call's receiver, which must still be the new screen or a copy of it.
    val receiver = code[superCall].arguments().first()
    val width = constructor.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2L else 1L }.toInt()
    val aliases = mutableSetOf(constructor.implementation!!.registerCount - width - 1)
    for (instruction in code.take(superCall)) {
        val written = (instruction as? OneRegisterInstruction)?.registerA?.takeIf { instruction.opcode.setsRegister() } ?: continue
        val copied = instruction.opcode in setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16) &&
            (instruction as TwoRegisterInstruction).registerB in aliases
        if (copied) aliases.add(written) else aliases.remove(written)
    }
    if (receiver !in aliases) moved("screen super call does not receive the new screen")

    val screen = classes.type(SCREEN)
    val wrapper = screen.methods.filter { it.parameters() && it.returnType == "Landroidx/car/app/model/TemplateWrapper;" && it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) &&
        it.calls().any { call -> call.definingClass == SCREEN && call.name == "onGetTemplate" } }.singleOrNull()
        ?: moved("template request is not unique")
    val request = wrapper.code()
    val asked = request.indices.filter { index ->
        val call = (request[index] as? ReferenceInstruction)?.reference as? MethodReference
        call?.definingClass == SCREEN && call.name == "onGetTemplate" && call.parameterTypes.isEmpty() && call.returnType == TEMPLATE
    }.singleOrNull() ?: moved("template is requested more than once")
    val result = request.getOrNull(asked + 1)
    val target = request[asked].arguments().single()
    if (result?.opcode != Opcode.MOVE_RESULT_OBJECT || target != wrapper.implementation!!.registerCount - 1 ||
        request.take(asked).any { it.opcode.setsRegister() && (it as? OneRegisterInstruction)?.registerA == target })
        moved("template request no longer starts from the screen")
    val register = (result as OneRegisterInstruction).registerA
    if (register > 15 || target > 15 || register == target) moved("template registers")

    val manager = classes.type(APP_MANAGER)
    val stub = classes.type(CALLBACK_STUB)
    val closed = stub.methods.filter { it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) &&
        it.name in setOf("onAlertCancelled", "onAlertDismissed") && it.returnType == "V" }
    if (closed.map { it.name }.sorted() != listOf("onAlertCancelled", "onAlertDismissed")) moved("car callbacks ${closed.map { it.name }}")
    val navigation = classes.type(NAVIGATION)
    val registered = navigation.methods.filter { it.name == "setNavigationManagerCallback" && it.returnType == "V" && it.implementation != null &&
        !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (registered.isEmpty()) moved("navigation callback registration is missing")
    return ClusterAlertCards(ClusterAlertScreen(constructor, superCall, receiver), ClusterAlertTemplate(wrapper, asked + 1, target, register),
        manager.method("showAlert", "V", ALERT), manager.method("dismissAlert", "V", "I"), closed,
        ClusterAlertNavigation(registered, navigation.method("navigationStarted", "V"), navigation.method("navigationEnded", "V")))
}

/** Every car library member the extension links against must exist in this APK, under the same name. */
internal fun clusterAlertCardsLinks(classes: Collection<ClassDef>, extension: DexBackedDexFile): Int {
    val byType = classes.associateBy { it.type }
    fun declares(type: String?, seen: MutableSet<String>, test: (ClassDef) -> Boolean): Boolean {
        val owner = type?.let(byType::get) ?: return false
        return seen.add(owner.type) && (test(owner) || declares(owner.superclass, seen, test) || owner.interfaces.any { declares(it, seen, test) })
    }
    var checked = 0
    for (reference in extension.getReferences(ReferenceType.METHOD).filterIsInstance<MethodReference>()) {
        if (!reference.definingClass.startsWith("Landroidx/")) continue
        val parameters = reference.parameterTypes.map(CharSequence::toString)
        if (!declares(reference.definingClass, mutableSetOf()) { owner -> owner.methods.any {
                it.name == reference.name && it.returnType == reference.returnType && !AccessFlags.PRIVATE.isSet(it.accessFlags) &&
                    it.parameterTypes.map(CharSequence::toString) == parameters } })
            moved("needs $reference, which this Waze version does not ship")
        checked++
    }
    for (reference in extension.typeReferences) {
        val type = reference.type.trimStart('[')
        if (type.startsWith("Landroidx/") && type !in byType) moved("needs $type, which this Waze version does not ship")
    }
    if (checked < 20) moved("extension links only $checked car library methods")
    return checked
}

@Suppress("unused")
val clusterAlertCardsPatch = bytecodePatch(
    name = "Instrument cluster alerts",
    description = "Show the speed camera, police, hazard and other alerts from the main Android Auto screen on the instrument cluster too, without buttons. The alert sits below the turn card, or in its place when no turn is shown, and closes when it is dismissed on the main screen. Without a route, Waze reports navigation to the car for as long as an alert is open, because Android Auto only then gives it the cluster; this can be switched off. Adds a Cluster alerts choice to the Patches section of Settings.",
    default = true
) {
    compatibleWith(Compatibility(
        packageName = "com.waze", name = "Waze", apkFileType = ApkFileType.XAPK,
        signatures = setOf("03637f6c5d8f604e6fdb79a6ffbfa578de4e318f8da22fc6106665247f8807d7"),
        targets = TESTED_WAZE_VERSIONS.map { AppTarget(it) }
    ))
    dependsOn(refreshWazeSkins)
    extendWith(CARDS_DEX)
    execute {
        val classes = mutableListOf<ClassDef>()
        classDefForEach { if (!it.type.startsWith("Llocal/wazemaps/cluster/")) classes.add(it) }
        val match = clusterAlertCardsMatch(classes)
        val extension = object {}.javaClass.classLoader.getResourceAsStream(CARDS_DEX)?.use {
            DexBackedDexFile.fromInputStream(Opcodes.getDefault(), BufferedInputStream(it))
        } ?: throw PatchException("Cluster alert extension is missing from the bundle")
        println("Waze cluster alerts: ${clusterAlertCardsLinks(classes, extension)} car library links verified")
        bindExtension(CARDS_SETTINGS, context = false, rows = true, queue = false)
        val render = settingsRenderer()
        val exits = render.implementation!!.instructions.mapIndexedNotNull { i, instruction ->
            if (instruction.opcode == Opcode.RETURN_OBJECT) i to (instruction as OneRegisterInstruction).registerA else null
        }
        if (exits.isEmpty()) throw PatchException("Unexpected settings renderer")
        exits.reversed().forEach { (index, register) ->
            render.addInstructions(index, """
                invoke-static/range {v$register .. v$register}, $CARDS_SETTINGS->decorate(Landroid/view/View;)Landroid/view/View;
                move-result-object v$register
            """)
        }
        fun mutable(method: Method) = mutableClassDefBy(method.definingClass).methods.single { it == method }
        val screen = match.screen
        mutable(screen.constructor).addInstructions(screen.superCall + 1,
            "invoke-static/range {v${screen.receiver} .. v${screen.receiver}}, $CARDS_EXTENSION->attach($SCREEN)V")
        val template = match.template
        mutable(template.method).addInstructions(template.result + 1, """
            invoke-static {v${template.receiver}, v${template.register}}, $CARDS_EXTENSION->template($SCREEN$TEMPLATE)$TEMPLATE
            move-result-object v${template.register}
        """)
        mutable(match.show).addInstructions(0, "invoke-static/range {p0 .. p1}, $CARDS_EXTENSION->shown($APP_MANAGER$ALERT)V")
        mutable(match.dismiss).addInstructions(0, "invoke-static/range {p0 .. p1}, $CARDS_EXTENSION->dismissed(${APP_MANAGER}I)V")
        match.closed.forEach { mutable(it).addInstructions(0, "invoke-static/range {p0 .. p0}, $CARDS_EXTENSION->closed(Ljava/lang/Object;)V") }
        val navigation = match.navigation
        navigation.registered.forEach { mutable(it).addInstructions(0, "invoke-static/range {p0 .. p0}, $CARDS_EXTENSION->navigation($NAVIGATION)V") }
        mutable(navigation.started).addInstructions(0, "invoke-static/range {p0 .. p0}, $CARDS_EXTENSION->started($NAVIGATION)V")
        mutable(navigation.ended).addInstructions(0, "invoke-static/range {p0 .. p0}, $CARDS_EXTENSION->ended($NAVIGATION)V")
    }
}
