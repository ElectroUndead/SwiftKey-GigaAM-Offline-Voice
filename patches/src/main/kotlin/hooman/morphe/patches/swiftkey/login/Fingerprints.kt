package hooman.morphe.patches.swiftkey.login

import app.morphe.patcher.Fingerprint

// 9.13.19.3 inlines the cloud-prompt helper into LauncherActivity.onCreate.
// Match all three preference keys before modifying just the two automatic prompt decisions.
internal object CloudSignInPromptFingerprint : Fingerprint(
    definingClass = "Lcom/touchtype/LauncherActivity;",
    name = "onCreate",
    returnType = "V",
    strings = listOf(
        "onboarding_cloud_sign_in_enabled",
        "onboarding_cloud_sign_in_shown",
        "onboarding_onetime_bypass",
    ),
    parameters = listOf("Landroid/os/Bundle;"),
)

// 9.13.19.3 inlines the MSAL browser pre-flight into a room/d2 coroutine lambda.
internal object MsalBrowserPreflightFingerprint : Fingerprint(
    definingClass = "Landroidx/room/d2;",
    name = "invokeSuspend",
    returnType = "Ljava/lang/Object;",
    strings = listOf(
        "MSAL browser selector threw; blocking sign-in",
    ),
    parameters = listOf("Ljava/lang/Object;"),
)
