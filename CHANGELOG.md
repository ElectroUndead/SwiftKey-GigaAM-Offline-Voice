# Обновление от 2026-12-16 (вечер)

- Добавлен патч «Дополнительные символы на раскладках» (по умолчанию выключен): дополнительные символы по долгому нажатию на русской и английской раскладках без перехода на цифро-символьную панель. Файлы раскладок взяты из пробной сборки автора M@D--->M@X на 4PDA (на базе M1zir v0.5.0); на Redmi живо проверена русская раскладка (С → «, П → —).
- Всего публичных патчей теперь 21. Готовые APK пересобраны и включают патч дополнительных символов.
- SwiftKey 9.13.21.4 пока не поддерживается и отложена в бэклог: бандл остаётся на 9.13.19.3. Файлы раскладок в стоке у обеих версий одинаковые, остальные патчи под 21.4 ещё не адаптированы.

# 0.6.0 SwiftKey mods (2026-12-16)

- Портированы патчи из gusruben/swiftkey-mods под Morphe и SwiftKey 9.13.19.3: Hide space bar branding (структурная адаптация), Disable tracking (слой поверх Disable telemetry), Enable backups (модели GigaAM исключены из бэкапа), Install alongside original (клон), Mods settings screen.
- Ранее в этом релизе: Capital I toggle, Rainbow swipe trail, Key press ripple, Watermark key hints, Two-finger swipe (Nintype).
- `patches-bundle.json` указывает на релиз v0.6.0-gigaam-mods; бандл содержит 18 публичных патчей.
- Проверено на Redmi Note 7 на каждой стадии, включая чистую установку с нуля; JVM-тесты 18/18.

# Документация и источник Morphe (2026-12-16)

- Добавлены простая инструкция установки и отдельное описание моделей.
- Техническая сборка вынесена из README в docs/BUILDING.md.
- Исправлены ссылки Morphe на существующий релиз этого репозитория.
- Генератор каталога поддерживает тег релиза с суффиксом, например v0.5.0-gigaam.
- Эта правка не меняет поведение диктовки и не выпускает новый APK.

# 0.5.0 Keep pinned clipboard items at top (2026-12-09)

- Add an optional patch that keeps pinned clips above new copies in SwiftKey.
- Group existing pins on load and move unpinned clips back to the regular list.
- Allow manual reordering within each group.

# 0.4.0 Mac clipboard sync (2026-11-24)

- Add the optional Mac clipboard sync patch for SyncClipboard on macOS.
- Text copied on the phone goes to the Mac in the background. Text copied on the Mac reaches the phone when the keyboard opens.
- HTTPS with a pinned certificate key and a password. Works over Wi-Fi or Tailscale.
- Clips Android marks as sensitive are not sent.
- Add Mac setup and pairing QR scripts in scripts/mac.
- Experimental: Android device validation pending.

# 0.3.1 — Correct Arabic legacy variant (2026-11-11)

- Fix the restored variant: SwiftKey has two layouts with the same Arabic 123 - Legacy label.
- Select the arrangement ending the middle row with ط, with و as the third bottom-row letter and no dedicated ؤ key.
- Keep ؤ available on long-press and preserve the native key maps.
- Add binary key-map assertions for standard, compact and PC modes to distinguish primary keys from alternatives.
- When updating from v0.3.0, reselect Arabic 123 - Legacy in Languages.

# 0.3.0 — Arabic 123 legacy layout (2026-11-11)

- Add the separately selectable Restore Arabic 123 legacy layout patch.
- Expose the built-in legacy choice when Arabic 123 is available; preserve defaults and modern layouts.
- Add emitted-DEX tests for Arabic packs, repeated reads, existing legacy selections and other languages.
- Retain clipboard history and all three upstream patches.
- Experimental: Android device validation pending.

# 0.2.0 — Custom clipboard fork (2026-11-10)

- Add Keep clipboard history forever for SwiftKey 9.13.19.3.
- Fix clipboard timestamp comparison overflow for long-lived history.
- Add emitted-DEX verification and own-source publishing configuration.
- Retain the three existing patches and upstream licensing.
- Experimental: Android device validation pending.

# Changelog

## [0.1.1](https://github.com/murilosimao/swiftkey-patch/releases/tag/v0.1.1) (2026-11-09)

- Route the keyboard's native Reorder items button to the variable-count editor.
- Clarify the shortcut count and removal instructions in the editor.
- Regression checks for reducing six shortcuts to two and for the emitted native entry hook.

## [0.1.0](https://github.com/murilosimao/swiftkey-patch/releases/tag/v0.1.0) (2026-11-09)

Initial experimental release for SwiftKey 9.13.19.3.

- Local toolbar editor with shortcut selection, ordering and native layout.
- Adapted Hooman's automatic cloud sign-in prompt and telemetry patches.
- JVM tests, emitted DEX checks and local APK packaging validation.

The keyboard has not yet been validated on a physical Android device.
