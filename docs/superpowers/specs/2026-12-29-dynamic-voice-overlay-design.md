# Dynamic Customizable Voice Dictation Panel (Beta)

## Intent
Allow users of SwiftKey Reborn to customize the built-in voice dictation modal directly in place (buttons, order, block visibility, panel height, pause button placement/size, surface style, accent color, and presets), save the layout persistently, and carry it across reinstalls/builds via Mod Backup (`.zip`).

## Approach Selected (Hybrid)
1. **In-place live editor directly on the voice modal (`✎`)**:
   - Accessible from a monochrome vector pencil icon in the top bar, or via long-press on the panel (plus a subtle floating edit/close corner cluster if the top bar is hidden).
   - Pauses active recording safely while editing and renders a 3-tab editor (`Buttons`, `Blocks & Size`, `Style & Presets`) completely inline inside the IME overlay (zero `AlertDialog` window-token issues).
   - Updates surface style, accent color, and panel height live as options are tapped, includes an instant Preview toggle, and supports `Reset`, `Cancel`, and `Save`.
2. **Safeguard card in Voice Settings (`GigaAmSettingsActivity`)**:
   - Displays current panel configuration summary, quick 1-tap preset switcher (`Standard`, `Minimal`, `Editor`, `One-Hand`), and a `Reset layout` button so a user can never lock themselves out.
3. **Persistence & ZIP Backup**:
   - Stored as a single compact JSON key (`voice_overlay_layout_json`) inside `GigaAmVoiceConfig.PREFS_NAME`, so `ModBackup` automatically exports and restores it inside `voice_prefs.json` without exposing secret API keys.

## Why Other Approaches Were Rejected
- **Overlay-only without settings safeguard**: risks leaving users unsure how to restore defaults if they hide most elements.
- **Settings-only Studio screen**: forces leaving the active chat app and loses immediate live-sizing feedback over the target app.

## Action Library (16 Actions)
`select`, `copy`, `paste`, `clear`, `clear_all`, `ai`, `newline`, `send`, `punct`, `space`, `multi_lang`, `undo`, `backspace_word`, `cancel`, `done`, `settings`.

## Constraints & Safeguards
- Pure programmatic Android Views + monochrome `Canvas` vector icons + ripple/press visual feedback + haptic feedback.
- Safe JSON deserialization with clamping and fallback to `Standard` preset on malformed or missing data.
- `showTopBar == false` automatically shows a compact floating corner edit+close pill so edit mode and closing are always reachable.
- Backwards compatible: default layout matches `v0.8.1` plus the monochrome edit button.
