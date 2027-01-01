package hooman.morphe.patches.swiftkey.layout

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import hooman.morphe.patches.swiftkey.swiftKeyCompatibility

private const val PUNCT_SPACING_RUNTIME =
    "Lapp/morphe/extension/swiftkey/mods/input/PunctuationSpacingRuntime;"

/**
 * Internal resource patch (hidden from Morphe Manager UI) that ensures em dash (—) and en dash (–)
 * have spaces on both sides in {@code res/raw/punctuation_default.json}, while preserving SwiftKey's
 * stock smart hyphen (-) rule as the baked-in fallback.
 */
internal val punctuationSpacingResourcesPatch = resourcePatch(
    description = "Fixes spacing around dashes (— and –) in res/raw/punctuation_default.json.",
) {
    compatibleWith(swiftKeyCompatibility)

    execute {
        val file = get("res/raw/punctuation_default.json")
        if (!file.isFile) return@execute
        val fixed = PunctuationSpacingRules.fixJson(file.readText(Charsets.UTF_8))
        file.writeText(fixed, Charsets.UTF_8)
    }
}

/**
 * Internal bytecode patch (hidden from Morphe Manager UI, depended on by ModsSettingsPatch and
 * CustomLayoutsPatch) that intercepts {@code Punctuator.addRules(InputStream)} inside
 * {@code AddDefaultPunctuationRulesFluencyTask} so hyphen (-) spacing can be switched live
 * in Mod Settings between Smart (stock), Always spaces (" - "), and Sticky ("a-b").
 */
internal val punctuationSpacingPatch = bytecodePatch(
    description = "Hooks Fluency default punctuation rule loading for live hyphen (-) and dash (—/–) spacing control.",
) {
    compatibleWith(swiftKeyCompatibility)
    dependsOn(punctuationSpacingResourcesPatch)
    extendWith("extensions/swiftkey.mpe")

    execute {
        mutableClassDefBy(PUNCT_SPACING_RUNTIME)
            .methods.single { it.name == "isPatchEnabled" && it.parameterTypes.isEmpty() }
            .replaceInstructions(0, "const/4 v0, 0x1\nreturn v0")

        var hooked = false
        classDefForEach { cls ->
            if (hooked) return@classDefForEach
            for (method in cls.methods) {
                val impl = method.implementation ?: continue
                val insns = impl.instructions.toList()
                val hasTaskTag = insns.any { insn ->
                    insn.opcode == Opcode.CONST_STRING &&
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string ==
                        "AddDefaultPunctuationRulesFluencyTask"
                }
                if (!hasTaskTag) continue

                val addRulesIdx = insns.indexOfFirst { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref?.definingClass == "Lcom/microsoft/fluency/Punctuator;" &&
                        ref.name == "addRules" &&
                        ref.parameterTypes.map(CharSequence::toString) == listOf("Ljava/io/InputStream;")
                }
                if (addRulesIdx < 0) continue

                val addRulesInsn = insns[addRulesIdx]
                val (punctReg, streamReg) = when (addRulesInsn) {
                    is FiveRegisterInstruction -> addRulesInsn.registerC to addRulesInsn.registerD
                    is RegisterRangeInstruction -> addRulesInsn.startRegister to (addRulesInsn.startRegister + 1)
                    else -> throw PatchException("Unexpected Punctuator.addRules instruction: ${addRulesInsn.opcode}")
                }
                if (punctReg >= 16 || streamReg >= 16) {
                    throw PatchException("Registers out of 4-bit range in ${cls.type}.${method.name}: v$punctReg, v$streamReg")
                }

                val mutable = mutableClassDefBy(cls.type)
                    .methods.single { it.toString() == method.toString() }
                mutable.addInstructions(
                    addRulesIdx,
                    """
                        invoke-static { v$punctReg, v$streamReg }, $PUNCT_SPACING_RUNTIME->interceptRulesStream(Ljava/lang/Object;Ljava/io/InputStream;)Ljava/io/InputStream;
                        move-result-object v$streamReg
                    """.trimIndent(),
                )
                hooked = true
                return@classDefForEach
            }
        }
        if (!hooked) {
            throw PatchException("Failed to locate AddDefaultPunctuationRulesFluencyTask Punctuator.addRules(InputStream) call")
        }
    }
}

internal object PunctuationSpacingRules {
    private val EMDASH_ONLY_REGEX = Regex(
        """("id"\s*:\s*\[\s*)"—"(?!\s*,\s*"–")""",
    )

    private val SPACING_RULES_ANCHOR = """"spacingRules": ["""

    fun fixJson(raw: String): String {
        var text = raw

        // Ensure both em dash (—) and en dash (–) are surrounded by spaces (without doubling
        // when a space or line start is already before the cursor). Hyphen (-) keeps stock smart
        // behavior at build time and is dynamically configured at runtime via PunctuationSpacingRuntime.
        if (text.contains(""""—"""")) {
            text = EMDASH_ONLY_REGEX.replace(text, "$1\"—\", \"–\"")
        } else {
            val dashBlock = """                {
                    "CharRule": {
                        "id": [
                            "—",
                            "–"
                        ],
                        "actions": [
                            "INS_PREDICTION",
                            "INS_LANG_SPECIFIC_SPACE",
                            "INS_FOCUS",
                            "INS_LANG_SPECIFIC_SPACE"
                        ],
                        "contextRules": [
                            {
                                "ContextRule": {
                                    "id": [
                                        " $",
                                        "\u200B$",
                                        "^$",
                                        "\n$"
                                    ],
                                    "actions": [
                                        "INS_FOCUS",
                                        "INS_LANG_SPECIFIC_SPACE"
                                    ]
                                }
                            }
                        ]
                    }
                },
"""
            val charRulesIdx = text.indexOf(""""charRules": [""")
            if (charRulesIdx >= 0) {
                val insertPos = text.indexOf('[', charRulesIdx) + 1
                text = text.substring(0, insertPos) + "\n" + dashBlock + text.substring(insertPos)
            }
        }

        // Ensure spacingRules also know about em dash and en dash having spaces on both sides.
        val spIdx = text.indexOf(SPACING_RULES_ANCHOR)
        if (spIdx >= 0 && !text.contains(""""term2":"—"""")) {
            val insertPos = spIdx + SPACING_RULES_ANCHOR.length
            val dashSpacing = "\n        {\"term1\":\"\",\"term2\":\"—\",\"space\":\" \"}, {\"term1\":\"—\",\"term2\":\"\",\"space\":\" \"},\n" +
                "        {\"term1\":\"\",\"term2\":\"–\",\"space\":\" \"}, {\"term1\":\"–\",\"term2\":\"\",\"space\":\" \"},"
            text = text.substring(0, insertPos) + dashSpacing + text.substring(insertPos)
        }

        return text
    }
}
