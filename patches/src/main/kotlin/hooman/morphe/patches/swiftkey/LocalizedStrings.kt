package hooman.morphe.patches.swiftkey

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import org.w3c.dom.Element

/**
 * A UI text in the languages the mod ships. Russian, Ukrainian and Belarusian locales get [ru],
 * Spanish locales [es] and every other locale [en], as `I18n.tr` does in the extension.
 */
internal class Localized(val ru: String, val en: String, val es: String) {
    /** The text for a `res/values*` directory name ("values", "values-es-rUS", "values-b+sr+Latn"). */
    fun forValuesDir(dirName: String): String =
        when (dirName.removePrefix("values").removePrefix("-").substringBefore('-')
            .removePrefix("b+").substringBefore('+')) {
            "ru", "uk", "be" -> ru
            "es" -> es
            else -> en
        }
}

/**
 * Adds [strings] (resource name to text) to `res/values/strings.xml`, failing if one is already
 * there, and to every localized `res/values-*` strings.xml in that locale's language, replacing
 * a string of the same name.
 */
internal fun ResourcePatchContext.addLocalizedStrings(strings: Map<String, Localized>) {
    document("res/values/strings.xml").use { doc ->
        val root = doc.documentElement
        for ((name, text) in strings) {
            if ((0 until root.childNodes.length).any {
                (root.childNodes.item(it) as? Element)?.getAttribute("name") == name
            }) throw PatchException("String already added: $name")
            root.appendChild(doc.createElement("string").apply {
                setAttribute("name", name); textContent = text.forValuesDir("values")
            })
        }
    }
    get("res").listFiles { file -> file.isDirectory && file.name.startsWith("values-") }
        ?.filter { java.io.File(it, "strings.xml").exists() }
        ?.forEach { dir ->
            document("res/${dir.name}/strings.xml").use { doc ->
                val root = doc.documentElement
                for ((name, text) in strings) {
                    val value = text.forValuesDir(dir.name)
                    val existing = (0 until root.childNodes.length).asSequence()
                        .mapNotNull { root.childNodes.item(it) as? Element }
                        .firstOrNull { it.getAttribute("name") == name }
                    if (existing != null) {
                        existing.textContent = value
                    } else {
                        root.appendChild(doc.createElement("string").apply {
                            setAttribute("name", name); textContent = value
                        })
                    }
                }
            }
        }
}
