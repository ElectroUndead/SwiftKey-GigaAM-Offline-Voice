package hooman.morphe.patches.swiftkey.mods

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import hooman.morphe.patches.swiftkey.swiftKeyCompatibility

private const val GESTURE_ZONES_CLASS = "Lapp/morphe/extension/swiftkey/mods/gestures/GestureZonesManager;"

@Suppress("unused")
val gestureZonesPatch = bytecodePatch(
    name = "Gesture zones",
    description = "Adds customizable hold, swipe-up, and swipe-down gesture zones over the keyboard for quick actions (select all, copy, paste, undo, delete word, hide keyboard).",
    default = false,
) {
    compatibleWith(swiftKeyCompatibility)
    dependsOn(modsSettingsScreenPatch)
    extendWith("extensions/swiftkey.mpe")

    execute {
        val zonesClass = mutableClassDefBy(GESTURE_ZONES_CLASS)
        val isPatchEnabled = zonesClass.methods.singleOrNull { it.name == "isPatchEnabled" }
            ?: throw PatchException("Could not find GestureZonesManager.isPatchEnabled()")

        isPatchEnabled.replaceInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
    }
}
