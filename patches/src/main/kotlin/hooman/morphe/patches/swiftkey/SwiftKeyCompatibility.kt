package hooman.morphe.patches.swiftkey

import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

internal val swiftKeyCompatibility = Compatibility(
    name = "Microsoft SwiftKey Beta",
    packageName = "com.touchtype.swiftkey.beta",
    appIconColor = 0x00A4EF,
    targets = listOf(AppTarget("9.13.22.5")),
)
