# Fast Dev & QA Workflow (SwiftKey Mods)

## 1. Direct Mod Screen Intents (ADB)

`GigaAmSettingsActivity` (already exported) supports routing directly to any mod settings screen via `--es mod_screen <name>`:

| `mod_screen` value | Target screen |
|---|---|
| *(omitted)* | Голосовой ввод GigaAM (`GigaAmSettingsActivity`) |
| `mods` | Настройки мода (`ModsSettingsScreen`) |
| `appearance` | Внешний вид (`ModsSettingsScreen.appearanceIntent`) |
| `typing` | Ввод (`ModsSettingsScreen.typingIntent`) |
| `backup` | Бэкап и сброс (`ModsSettingsScreen.backupIntent`) |
| `theme_studio` | Студия тем (`ThemeStudioScreen`) |

Example:
```powershell
adb shell am start -n com.touchtype.swiftkey.themeziptest/hooman.morphe.extension.swiftkey.gigaam.GigaAmSettingsActivity --es mod_screen theme_studio
```

## 2. One-Command UI Smoke Test

Captures screenshots of all key mod screens, checks `logcat` for fatal exceptions, and cleans up temporary files on the device:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\ui_smoke.ps1 -Package com.touchtype.swiftkey.themeziptest -OutDir ..\..\shots\smoke
```

Optional parameters:
- `-Device <adb-serial>` — explicit ADB device (auto-detected if omitted)
- `-Screens mods,typing,theme_studio` — subset of screens to capture
