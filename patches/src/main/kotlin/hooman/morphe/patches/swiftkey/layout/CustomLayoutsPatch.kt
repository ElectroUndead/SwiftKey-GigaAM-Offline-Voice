package hooman.morphe.patches.swiftkey.layout

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import hooman.morphe.patches.swiftkey.swiftKeyCompatibility
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipInputStream

private const val RUNTIME_CLASS = "Lapp/morphe/extension/swiftkey/CustomLayoutsRuntime;"

private val CUSTOM_LAYOUT_TITLES = linkedMapOf(
    "custom_layout_ru_jazzuri" to "Jazzuri",
    "custom_layout_ru_chyk" to "Kureichyk (9 кл.)",
    "custom_layout_ru_llerik" to "Llerik (8 кл., 4 ряда)",
    "custom_layout_ru_4row" to "4-рядная (RU)",
    "custom_layout_ru_kirhe_ruen" to "Kirhe (RU+EN)",
    "custom_layout_ru_srow" to "С рядом символов (RU)",
    "custom_layout_ru_fullpc" to "Компьютерная (PC RU)",
    "custom_layout_en_chyk" to "Kureichyk (EN)",
    "custom_layout_en_llerik" to "Llerik (EN)",
    "custom_layout_en_kirhe_enru" to "Kirhe (EN+RU)",
    "custom_layout_en_srow" to "Symbols Row (EN)",
    "custom_layout_en_fullpc" to "Full PC (EN)",
)

private val layoutEnumFingerprint = Fingerprint(
    name = "<clinit>",
    strings = listOf("ARABIC_3_WESTERN", "RUSSIAN_WIN", "QWERTY"),
)

private val customLayoutsResourcesPatch = resourcePatch(
    description = "Добавляет 12 кастомных раскладок (36 файлов res/raw) и их названия в strings.xml.",
) {
    compatibleWith(swiftKeyCompatibility)

    execute {
        val cl = object {}.javaClass.classLoader
        val stream = cl.getResourceAsStream("swiftkey/custom-layouts.zip")
            ?: error("Missing bundled custom layouts archive: swiftkey/custom-layouts.zip")
        ZipInputStream(stream).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory) {
                    val outFile: File = get(name)
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out -> zip.copyTo(out) }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        document("res/values/strings.xml").use { doc ->
            val root = doc.documentElement
            for ((name, value) in CUSTOM_LAYOUT_TITLES) {
                val existing = (0 until root.childNodes.length).asSequence()
                    .mapNotNull { root.childNodes.item(it) as? Element }
                    .firstOrNull { it.getAttribute("name") == name }
                if (existing != null) {
                    existing.textContent = value
                } else {
                    root.appendChild(
                        doc.createElement("string").apply {
                            setAttribute("name", name)
                            textContent = value
                        },
                    )
                }
            }
        }
    }
}

@Suppress("unused")
val customLayoutsPatch = bytecodePatch(
    name = "Кастомные раскладки (Jazzuri, Llerik, Kureichyk, Kirhe и др.)",
    description = "Добавляет 12 кастомных раскладок из 4PDA-модов (7 русских: Jazzuri, Kureichyk 9 кл., Llerik 8 кл. 4 ряда, 4-рядная, Kirhe RU+EN, с рядом символов, компьютерная PC; 5 английских: Kureichyk, Llerik, Kirhe EN+RU, Symbols Row, Full PC) отдельными пунктами в списке раскладок SwiftKey, не заменяя штатные.",
    default = false,
) {
    compatibleWith(swiftKeyCompatibility)
    dependsOn(customLayoutsResourcesPatch)
    extendWith("extensions/swiftkey.mpe")

    execute {
        val clinitMethod = layoutEnumFingerprint.method
        val enumType = clinitMethod.definingClass
        val arrayType = "[$enumType"

        // 1. Hook layout enum <clinit> right before storing $VALUES array.
        val clinitInsns = clinitMethod.instructions.toList()
        val valuesSputIndex = clinitInsns.indexOfLast { insn ->
            insn.opcode == Opcode.SPUT_OBJECT &&
                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.type == arrayType
        }
        if (valuesSputIndex < 0) {
            throw PatchException("Could not find $arrayType sput-object in $enumType.<clinit>")
        }
        val valuesReg = (clinitInsns[valuesSputIndex] as OneRegisterInstruction).registerA
        clinitMethod.addInstructions(
            valuesSputIndex,
            """
                invoke-static {v$valuesReg}, $RUNTIME_CLASS->extendLayouts([Ljava/lang/Object;)[Ljava/lang/Object;
                move-result-object v$valuesReg
                check-cast v$valuesReg, $arrayType
            """.trimIndent(),
        )

        // 2. Hook KeyboardService.onCreate() so resource IDs resolve early on IME startup.
        val kbClass = mutableClassDefBy("Lcom/touchtype/KeyboardService;")
        val onCreate = kbClass.methods.firstOrNull {
            it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType == "V"
        }
        if (onCreate != null) {
            onCreate.addInstructions(
                0,
                "invoke-static {}, $RUNTIME_CLASS->ensureResolved()V",
            )
        }

        // 3. Hook the layout chooser method (same structural shape as RestoreArabic123LegacyPatch).
        data class Chooser(val type: String, val signature: String, val unmodifiableIndex: Int)
        val choosers = mutableListOf<Chooser>()
        classDefForEach { cls ->
            cls.methods.filter {
                it.name == "a" &&
                    AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                    AccessFlags.FINAL.isSet(it.accessFlags) &&
                    it.returnType == "Ljava/util/List;" &&
                    it.parameterTypes.isEmpty() &&
                    it.implementation != null
            }.forEach { candidate ->
                val insns = candidate.implementation!!.instructions.toList()
                val unmodifiableIndex = insns.indexOfFirst {
                    (it as? ReferenceInstruction)?.reference?.toString() ==
                        "Ljava/util/Collections;->unmodifiableList(Ljava/util/List;)Ljava/util/List;"
                }
                val hasSort = insns.any {
                    (it as? ReferenceInstruction)?.reference?.toString() ==
                        "Ljava/util/Collections;->sort(Ljava/util/List;Ljava/util/Comparator;)V"
                }
                val hasEnumField = insns.any {
                    ((it as? ReferenceInstruction)?.reference as? FieldReference)?.type == enumType
                }
                if (unmodifiableIndex > 0 && hasSort && hasEnumField) {
                    choosers += Chooser(cls.type, candidate.toString(), unmodifiableIndex)
                }
            }
        }
        val chooser = choosers.singleOrNull()
            ?: throw PatchException("SwiftKey layout chooser was not unique (${choosers.size} found)")
        val chooserMethod = mutableClassDefBy(chooser.type).methods.single { it.toString() == chooser.signature }
        chooserMethod.addInstructions(
            chooser.unmodifiableIndex,
            "invoke-static {v0}, $RUNTIME_CLASS->appendCustomLayouts(Ljava/util/ArrayList;)V",
        )
    }
}
