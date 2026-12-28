package local.wazemaps

import app.morphe.patcher.patch.PatchException
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlElement

private const val REFERENCE_TYPE = 0x01 // Res_value.TYPE_REFERENCE

/** Morphe's resource library renamed its setters in 2026; phones and older tools ship different names. */
private fun ResXmlAttribute.callEither(value: Any, vararg names: Pair<String, Class<*>>) {
    val method = names.firstNotNullOfOrNull { (name, type) -> javaClass.methods.singleOrNull {
        it.name == name && it.parameterTypes.contentEquals(arrayOf(type)) } }
        ?: throw PatchException("This Morphe version cannot edit manifest attributes (${names.joinToString { it.first }})")
    method.invoke(this, if (method.parameterTypes[0] == Byte::class.javaPrimitiveType) (value as Int).toByte() else value)
}

private fun ResXmlAttribute.string(value: String) =
    callEither(value, "setDataAsString" to String::class.java, "setValueAsString" to String::class.java)

private fun ResXmlAttribute.reference(id: Int) {
    callEither(REFERENCE_TYPE, "setDataType" to Int::class.javaPrimitiveType!!, "setType" to Byte::class.javaPrimitiveType!!)
    data = id
}

/** Add only the embedded companion's install permission, query and private components. */
internal fun companionManifest(bytes: ByteArray): ByteArray {
    val manifest = AndroidManifestBlock.load(bytes.inputStream())
    if (manifest.packageName != "com.waze") throw PatchException("Expected Waze manifest")
    val root = manifest.manifestElement
    fun ResXmlElement.named(tag: String, name: String): ResXmlElement {
        val children = getElements(tag)
        while (children.hasNext()) {
            val child = children.next() as ResXmlElement
            if (AndroidManifestBlock.getAndroidNameValue(child) == name) return child
        }
        return newElement(tag).also { it.getOrCreateAndroidAttribute("name", 0x01010003).string(name) }
    }
    root.named("uses-permission", "android.permission.REQUEST_INSTALL_PACKAGES")
    root.getOrCreateElement("queries").named("package", "local.waze.aainstaller")
    val application = manifest.applicationElement ?: throw PatchException("Waze application missing")
    application.named("activity", "local.wazemaps.themes.CompanionSetupActivity").apply {
        getOrCreateAndroidAttribute("exported", 0x01010010).setValueAsBoolean(false)
        // Theme.Material.Light.NoActionBar (verified against android.jar).
        getOrCreateAndroidAttribute("theme", 0x01010000).reference(0x01030241)
    }
    application.named("provider", "local.wazemaps.themes.CompanionApkProvider").apply {
        getOrCreateAndroidAttribute("authorities", 0x01010018).string("com.waze.morphe.aa-companion")
        getOrCreateAndroidAttribute("exported", 0x01010010).setValueAsBoolean(false)
        getOrCreateAndroidAttribute("grantUriPermissions", 0x0101001b).setValueAsBoolean(true)
    }
    manifest.refreshFull()
    return manifest.bytes
}
