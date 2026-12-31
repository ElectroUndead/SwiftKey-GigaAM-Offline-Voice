package hooman.morphe.patches.swiftkey.mods

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import hooman.morphe.patches.swiftkey.swiftKeyCompatibility

private const val LIQUID_GLASS_CLASS = "Lapp/morphe/extension/swiftkey/mods/visual/LiquidGlassShader;"

@Suppress("unused")
val liquidGlassPatch = bytecodePatch(
    name = "Liquid Glass keys",
    description = "Adds translucent Liquid Glass keycap shader with rim-lighting, pressed key lens, jelly spring response, and glass toolbar/candidate pills.",
    default = false,
) {
    compatibleWith(swiftKeyCompatibility)
    dependsOn(modsSettingsScreenPatch, keyDrawHookPatch)
    extendWith("extensions/swiftkey.mpe")

    execute {
        val glassClass = mutableClassDefBy(LIQUID_GLASS_CLASS)
        val isPatchEnabled = glassClass.methods.singleOrNull { it.name == "isPatchEnabled" }
            ?: throw PatchException("Could not find LiquidGlassShader.isPatchEnabled()")

        isPatchEnabled.replaceInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
    }
}
