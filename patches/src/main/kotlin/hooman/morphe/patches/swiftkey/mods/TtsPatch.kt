package hooman.morphe.patches.swiftkey.mods

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import hooman.morphe.patches.swiftkey.swiftKeyCompatibility

private const val TTS_BRIDGE_CLASS = "Lapp/morphe/extension/swiftkey/mods/tts/TtsBridge;"

@Suppress("unused")
val ttsPatch = bytecodePatch(
    name = "Text-to-Speech (TTS)",
    description = "Adds offline and system Text-to-Speech synthesis (Sherpa-ONNX, Silero, system TTS, optional MyTTS), floating mini-player, selection Read Aloud action, and clipboard reading tile.",
    default = false,
) {
    compatibleWith(swiftKeyCompatibility)
    dependsOn(modsSettingsScreenPatch, ttsQueriesResourcePatch)
    extendWith("extensions/swiftkey.mpe")

    execute {
        val bridgeClass = mutableClassDefBy(TTS_BRIDGE_CLASS)
        val isPatchEnabled = bridgeClass.methods.singleOrNull { it.name == "isPatchEnabled" }
            ?: throw PatchException("Could not find TtsBridge.isPatchEnabled()")

        isPatchEnabled.replaceInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
    }
}
