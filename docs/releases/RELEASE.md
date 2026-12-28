# 🚀 v0.8.0 — Самое крупное обновление SwiftKey Reborn / The Biggest SwiftKey Reborn Update Yet

## Русский

**Самое масштабное обновление SwiftKey Reborn за всю историю проекта.** В стабильную ветку `main` (для **Microsoft SwiftKey `9.13.21.4`**) перенесены все наработки 23 бета-выпусков (`beta.1 → beta.23`) и свежие доработки после живых тестов: новый встроенный голосовой ввод с ультралёгким **TinyASR** и кнопкой **`✨ AI`**, **Liquid Glass v2**, **Keys Cafe 60 FPS**, **Галерея тем**, **Theme Studio**, **Layout Studio**, **Зоны жестов**, обновлённый **Material 3** интерфейс и компактные APK весом **~102 МБ**.

Артефакт патчей теперь называется `swiftkey-reborn-patches-0.8.0.mpp` (удалённый источник `patches-bundle.json` в Morphe Manager продолжает работать без изменений).

### Главное в v0.8.0

- **🎙 Голосовой ввод нового поколения:**
  - Встроенная панель диктовки прямо внутри клавиатуры: живая волна, таймер, пауза без потери надиктованного, быстрый выбор движка, кнопки «Выделить / Копировать / Стереть / Перенос / Удалить слово».
  - Ультралёгкий офлайн-движок **Telegram TinyASR** (~32 МБ, 75 языков, стриминг и пунктуация) рядом с **GigaAM v4 (ONNX)** и **GigaAM-Dev (GGUF)**.
  - Облачные API (**Deepgram Nova-3**, **Groq Whisper v3 Turbo**, **ElevenLabs Scribe v2** с проверкой **Пинг**) и кнопка **`✨ AI`** (Groq) в 1 тап прямо в панели диктовки для чистки и правки текста.
  - Общая папка моделей `Download/GigaAM` (переживает переустановки и делится между обычной сборкой, клоном и бетой) + фильтр фантомных слов выключен по умолчанию для максимальной чувствительности.
- **✨ Liquid Glass v2, Keys Cafe 60 FPS и железобетонная верхняя панель:**
  - **Liquid Glass v2** работает чисто на светлых и тёмных темах, включая полосу подсказок.
  - Эффекты **Keys Cafe** рисуются строго под клавишами в 60 FPS, не перекрывая буквы и верхнюю панель; радужная рябь в «Полном фарше» автоматически ограничивается до 4 колец ради плавности.
  - **0 px скачков** при смене языка, независимые ползунки высоты полосы подсказок (`60%–160%`) и шрифта (`70%–150%`), полное скрытие полосы без пустого зазора, исправлены вылеты в чатах с менее чем 3 подсказками.
- **🎨 Студии, каталог и Material 3:**
  - Полностью обновлённые настройки мода в стиле **Material 3** с векторными иконками, поиском **RU / EN**, пресетами **«Быстрый старт»** (с однотипной 4-рядной парой раскладок RU + EN) и ZIP-бэкапом.
  - **Галерея тем и раскладок** (76 тем с живыми превью, сетка/список, поиск, «Мои темы», импорт My Keyboard), мгновенная **Студия тем**, **Layout Studio** (пресеты 4PDA, свои действия на любой клавише, контрастный интерфейс) и визуальные **Зоны жестов**.
- **📦 Компактные APK (~102 МБ):** только `arm64-v8a`, без встроенной модели Whisper Microsoft и без тяжёлых опциональных патчей (`iOS emoji`, `iOS key sounds`, `GigaAM Ukrainian` остаются опциональными в `.mpp`).

### Что включено по умолчанию в готовых APK (обычный и клон)

| Мод / функция | Обычный APK | Клон APK |
|---|---:|---:|
| Офлайн-голос GigaAM v4 / Dev + TinyASR + Cloud API + `✨ AI` | ✓ | ✓ |
| Брендинг SwiftKey Reborn и настройки мода (Material 3) | ✓ | ✓ |
| Галерея тем (76 тем) и Студия тем (Theme Studio) | ✓ | ✓ |
| Редактор раскладок (Layout Studio) и 31 доп. раскладка | ✓ | ✓ |
| Liquid Glass v2, Keys Cafe 60 FPS, рябь, радужный след, водяные знаки | ✓ | ✓ |
| Панель редактирования текста (5×6) и визуальные зоны жестов | ✓ | ✓ |
| Панель инструментов, вечный буфер обмена, закреплённые сверху, буфер с Mac | ✓ | ✓ |
| Допсимволы на раскладках, заглавная I, ввод двумя пальцами, скрытие логотипа пробела | ✓ | ✓ |
| Отключение телеметрии и трекинга, классическая арабская 123 | ✓ | ✓ |
| Установка рядом с оригиналом (клон) | — | ✓ |
| iOS emoji / iOS key sounds / GigaAM Ukrainian *(опционально в `.mpp`)* | — | — |

- **📥 Готовые APK (~102 МБ, обычный и клон) на Яндекс.Диске:** https://yadi.sk/d/JdJRbO2WQrChTQ
- **🧩 Источник Morphe Manager (`main`):** `https://raw.githubusercontent.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/main/patches-bundle.json`

---

## English

**The biggest SwiftKey Reborn update yet.** Everything built across 23 beta releases (`beta.1 → beta.23`) plus fresh post-test polish now lands on stable **Microsoft SwiftKey `9.13.21.4`** (`main`): an in-keyboard dictation panel with ultra-light **TinyASR** and 1-tap **`✨ AI`** cleanup, **Liquid Glass v2**, **Keys Cafe 60 FPS**, **Theme & Layout Catalog**, **Theme Studio**, **Layout Studio**, **Visual Gesture Zones**, a unified **Material 3** UI, and slimmer **~102 MB** APKs.

The patch bundle is now named `swiftkey-reborn-patches-0.8.0.mpp` (the existing Morphe Manager `patches-bundle.json` URL continues working automatically).

### Highlights in v0.8.0

- **🎙 Next-Generation Voice Input:**
  - Built-in dictation panel inside the keyboard with live waveform, timer, Pause without losing buffered speech, inline engine switcher, and Select / Copy / Clear / Newline / Delete last word controls.
  - Ultra-light offline **Telegram TinyASR** (~32 MB, 75 languages, real-time streaming & punctuation) alongside **GigaAM v4 (ONNX)** and **GigaAM-Dev (GGUF)**.
  - Cloud ASR APIs (**Deepgram Nova-3**, **Groq Whisper v3 Turbo**, **ElevenLabs Scribe v2** with live **Ping** test) plus a 1-tap **`✨ AI`** button (Groq) right in the voice panel to polish dictated or selected text.
  - Shared `Download/GigaAM` models folder (survives reinstalls and works across standard, clone, and beta builds), with the phantom-word filter disabled by default for maximum sensitivity.
- **✨ Liquid Glass v2, Keys Cafe 60 FPS & Rock-Solid Top Bars:**
  - **Liquid Glass v2** across light and dark themes including the suggestion strip.
  - **Keys Cafe** renders strictly under keys at 60 FPS without covering letters or the top bar; key ripple in Full FX is capped to 4 concurrent rings to keep 60 FPS smooth.
  - **0 px jump** on language switch, independent suggestion strip height (`60%–160%`) and font size (`70%–150%`), clean full-collapse toggle, and fixed crashes in chats with fewer than 3 suggestions.
- **🎨 Studios, Catalog & Material 3:**
  - Unified **Material 3** Mod Settings with vector icons, **EN / RU search**, **Quick Start** presets (binding a uniform 4-row RU + EN stock layout pair), and ZIP backup/restore.
  - **Theme & Layout Catalog** (76 themes with live previews, grid/list, My Themes, My Keyboard import), instant **Theme Studio**, **Layout Studio** (4PDA presets, custom actions on any key, high-contrast chips), and **Visual Gesture Zones**.
- **📦 Slimmer APKs (~102 MB):** `arm64-v8a` only, stock Whisper stripped; optional `iOS emoji`, `iOS key sounds`, and `GigaAM Ukrainian` remain selectable in `.mpp`.

### Included by default in prebuilt APKs (Standard & Clone)

| Feature / Mod | Standard APK | Clone APK |
|---|---:|---:|
| Offline voice (GigaAM v4 / Dev + TinyASR) + Cloud APIs + `✨ AI` | ✓ | ✓ |
| SwiftKey Reborn branding & Material 3 Mod Settings | ✓ | ✓ |
| Theme Catalog (76 themes) & Theme Studio | ✓ | ✓ |
| Layout Studio & 31 custom layouts | ✓ | ✓ |
| Liquid Glass v2, Keys Cafe 60 FPS, ripple, rainbow trail, watermarks | ✓ | ✓ |
| Text editing panel (5×6) & Visual Gesture Zones | ✓ | ✓ |
| Toolbar editor, unlimited clipboard, pinned on top, Mac clipboard sync | ✓ | ✓ |
| Extra layout symbols, Capital I, Two-finger input, Hide spacebar logo | ✓ | ✓ |
| Disable telemetry & tracking, Legacy Arabic 123 | ✓ | ✓ |
| Install alongside the original (clone) | — | ✓ |
| iOS emoji / iOS key sounds / GigaAM Ukrainian *(optional in `.mpp`)* | — | — |

- **📥 Ready-made APKs (~102 MB, Standard & Clone) on Yandex Disk:** https://yadi.sk/d/JdJRbO2WQrChTQ
- **🧩 Morphe Manager remote source (`main`):** `https://raw.githubusercontent.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/main/patches-bundle.json`

---

## 0.7.28 (archived preview)

- Edit layouts in Layout Studio, import JBak2 XML or ZIP files and preview keys. Theme Studio edits keyboard styles.
- Use Mod settings to back up settings, test the keyboard and adjust Liquid Glass. If the glass effect does not appear immediately, close and reopen the keyboard.
- Select **Keys Cafe effects** for touch and swipe animations. **iOS key sounds** changes sounds only.
- Select **GigaAM Ukrainian** alongside offline voice input to enable the Ukrainian model, download controls and layout switching. Punctuation depends on the model.
- Extra keyboard themes keeps 9 stock themes and adds 66. Each ID appears once, including `Darkness_Transparent`.

## Archived release notes

# v0.7.25-gigaam-mods

A patch for **Microsoft SwiftKey 9.13.21.4** (and **v0.7.25-beta.1** for SwiftKey Beta 9.13.22.5). The bundle has **19 public patches** (5 enabled by default). Bundle 0.6.0 for 9.13.19.3 is kept in branch `legacy/swiftkey-9.13.19.3`.

## Highlights

- **Runtime custom layout import (`.json` / `.zip`) in Mod settings:** import modified SwiftKey layout files directly on the phone without rebuilding the APK, with auto-detection by filename, manual slot picker, persistence across restarts and one-tap Reset.
- **Device-language mod UI (RU / EN / ES, PR #2 by `50P15`):** mod screens, settings entries, toolbar editor and toasts automatically match the device language (Russian for RU/UK/BE, Spanish for ES, English for all other locales), plus `"voz"` voice button matching.
- **"Not enough space" install fixed:** the patch no longer sets `extractNativeLibs="true"`; the stock `false` is kept and the ready APK stores all `.so` uncompressed (16 KB aligned). The system no longer unpacks ~110 MB into internal storage, so the APK needs roughly its own size in free space instead of ~220–300 MB. The trade-off: the APK file itself is ~171 MB.
- **English repository & docs + author credits:** README, docs, changelog, patch names and descriptions translated to English, with `Author: ElectroUndead · source: …` visible in Morphe Manager.
- **Single-language `Kirhe` layouts returned:** `Kirhe (RU)`, `Kirhe RU (arrows)`, `Kirhe (EN)` and `Kirhe EN (arrows)` are back in the list at users' request (they need a fixed language without the `En`/`Ru` pair). Total custom layouts: **29** (17 Russian + 12 English), including `Kirhe` in five forms: single `RU` and `EN`, paired `RU+EN`/`EN+RU`, and all four with `<` `>` arrows by the space bar.
- fixed `En`/`Ru` button in `Kirhe` layouts, scaled-down digits `0–9` (the `-` key keeps its size), spacing patch for em dash `—`/en dash `–` and hyphen `-` (`PunctuationSpacingPatch`, enabled by default);
- offline dictation GigaAM v4 ONNX (about 247 MB), GigaAM-Dev GGUF (about 255 MB) and GigaAM Ukrainian ONNX CTC int8 (about 225 MB) with RU/EN ↔ UK auto-switching by keyboard layout;
- automatic stripping of the stock 153 MB Microsoft Whisper model (`assets/ggml-small-q4_1.bin`);
- streaming and "On stop" modes; long dictation until retap and hold-to-talk;
- settings inside SwiftKey Settings: **SwiftKey Settings → GigaAM Voice Input (ONNX / GGUF)**; mic on the right of the default toolbar;
- **67 extra keyboard themes** (including `Black Glossy Tight` and `Tanh`'s pack, enabled by default);
- **iOS key sounds**, clipboard history kept forever, pinned clips on top, optional Mac sync;
- toolbar editor, telemetry and cloud sign-in prompt disabled (both by default), Microsoft sign-in without browser check (by default);
- extra long-press symbols on Russian and English layouts;
- Mods settings screen with visual/input toggles and log export;
- fixed **"English (US) by default"** patch: no forced stock `RUSSIAN_WIN`, so choosing a custom Russian layout (`Kirhe`, `Jazzuri`, etc.) does not add a third layout to the space-bar swipe.

## Installation

Connect the remote source in Morphe Manager by the direct URL:

```text
https://raw.githubusercontent.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/main/patches-bundle.json
```

Or download the [ready MPP](https://github.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/releases/download/v0.7.25-gigaam-mods/swiftkey-clipboard-patches-0.7.25.mpp) and import it locally. Apply it to the original SwiftKey 9.13.21.4, install the resulting APK, then open **SwiftKey Settings → GigaAM Voice Input (ONNX / GGUF)** and download a model.

Ready APKs (regular and clone, ~171 MB) and `.mpp` are also on Yandex Disk: https://yadi.sk/d/JdJRbO2WQrChTQ

Full guide: [docs/INSTALL.md](https://github.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/blob/HEAD/docs/INSTALL.md).

Model weights are not in the MPP: they are downloaded to the phone from Hugging Face.

## Limitations

- The bundle targets SwiftKey 9.13.21.4 only. For 9.13.19.3 use bundle 0.6.0 from branch `legacy/swiftkey-9.13.19.3`.
- Clone ("Install alongside the original" patch): Microsoft account sign-in does not work by design — Microsoft's server rejects the request before the password because the clone package's `redirect_uri` is not registered. On the regular package sign-in works with the browser check bypass patch.
- x86/x86_64 emulator builds: no GigaAM libraries (arm64 only), offline dictation does not work in them.
- Extra symbols on the English layout are in the bundle, but only the Russian one has been verified live.

---

# v0.7.16-gigaam-mods

A patch for **Microsoft SwiftKey 9.13.21.4**. The bundle has **19 public patches** (5 enabled by default). Bundle 0.6.0 for 9.13.19.3 is kept in branch `legacy/swiftkey-9.13.19.3`.

## Highlights

- fixed `En` / `Ru` button in `Kirhe` layouts, scaled-down digits `0–9` (the `-` key keeps its size), spacing patch for em dash `—`/en dash `–` and hyphen `-` (`PunctuationSpacingPatch`, enabled by default);
- offline dictation GigaAM v4 ONNX (about 247 MB), GigaAM-Dev GGUF (about 255 MB) and GigaAM Ukrainian ONNX CTC int8 (about 225 MB) with RU/EN ↔ UK auto-switching by keyboard layout;
- automatic stripping of the stock 153 MB Microsoft Whisper model (`assets/ggml-small-q4_1.bin`);
- streaming and "On stop" modes; long dictation until retap and hold-to-talk;
- settings inside SwiftKey Settings: **SwiftKey Settings → GigaAM Voice Input (ONNX / GGUF)**; mic on the right of the default toolbar;
- **67 extra keyboard themes** (including `Black Glossy Tight` and `Tanh`'s pack, enabled by default);
- **25 custom layouts** as separate entries (`Kirhe` as pairs only: `RU+EN`/`EN+RU` and the arrows pair, `Jazzuri`, `Kureichyk`, `Llerik`, `4-row` and the rest of the variants with arrows);
- clipboard: history kept forever (by default), pinned clips on top, optional Mac sync;
- toolbar editor, telemetry and cloud sign-in prompt disabled (both by default), Microsoft sign-in without browser check (by default);
- extra long-press symbols on Russian and English layouts;
- Mods settings screen with visual/input toggles and log export;
- fixed **"English (US) by default"** patch: no forced stock `RUSSIAN_WIN`;
- updated bundle metadata (`SwiftKey GigaAM Offline Voice & Mods`, author `ElectroUndead`).

## Installation

Connect the remote source in Morphe Manager by the direct URL:

```text
https://raw.githubusercontent.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/main/patches-bundle.json
```

Or download the [ready MPP](https://github.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/releases/download/v0.7.25-gigaam-mods/swiftkey-clipboard-patches-0.7.25.mpp) and import it locally. Apply it to the original SwiftKey 9.13.21.4, install the resulting APK, then open **SwiftKey Settings → GigaAM Voice Input (ONNX / GGUF)** and download a model.

Ready APKs (regular and clone) and `.mpp` are also on Yandex Disk: https://yadi.sk/d/JdJRbO2WQrChTQ

Full guide: [docs/INSTALL.md](https://github.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/blob/HEAD/docs/INSTALL.md).

Model weights are not in the MPP: they are downloaded to the phone from Hugging Face.

## Limitations

- The bundle targets SwiftKey 9.13.21.4 only. For 9.13.19.3 use bundle 0.6.0 from branch `legacy/swiftkey-9.13.19.3`.
- Clone ("Install alongside the original" patch): Microsoft account sign-in does not work by design — Microsoft's server rejects the request before the password because the clone package's `redirect_uri` is not registered. On the regular package sign-in works with the browser check bypass patch.
- x86/x86_64 emulator builds: no GigaAM libraries (arm64 only), offline dictation does not work in them.
- Extra symbols on the English layout are in the bundle, but only the Russian one has been verified live.

---

# v0.6.0-gigaam-mods

A patch for **Microsoft SwiftKey 9.13.19.3**. The bundle has 21 public patches, 8 of them enabled by default. The port to SwiftKey 9.13.21.4 was done later in bundle 0.7.1.

## Highlights

- fixed `En` / `Ru` button in `Kirhe` layouts, scaled-down digits `0–9` (the `-` key keeps its size), spacing patch for em dash `—`/en dash `–` and hyphen `-` (`PunctuationSpacingPatch`, enabled by default);
- offline dictation GigaAM v4 ONNX (about 247 MB) and GigaAM-Dev GGUF (about 255 MB) for technical vocabulary;
- Russian and English; streaming and "On stop" modes; long dictation until retap and hold-to-talk;
- settings inside SwiftKey Settings: **SwiftKey Settings → GigaAM Voice Input (SwiftKey)**; mic on the right of the default toolbar;
- 66 extra keyboard themes (enabled by default);
- clipboard: history kept forever (by default), pinned clips on top, optional Mac sync;
- toolbar editor, telemetry and cloud sign-in prompt disabled (both by default), Microsoft sign-in without browser check (by default);
- extra long-press symbols on Russian and English layouts (disabled by default);
- Mods settings screen with visual/input toggles and log export ("Debug" section).

## Installation

Download the [ready MPP](https://github.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/releases/download/v0.6.0-gigaam-mods/swiftkey-clipboard-patches-0.6.0.mpp) and import it in Morphe Manager. Apply it to the original SwiftKey 9.13.19.3, install the resulting APK, then open **SwiftKey Settings → GigaAM Voice Input (SwiftKey)** and download a model.

Ready APKs (regular package, not clone; lite without built-in Whisper) are on Yandex Disk: https://yadi.sk/d/i6POWhwpF8TEBw . MPP folder on Disk: https://yadi.sk/d/IQTELWVcxXFwfQ .

Full guide: [docs/INSTALL.md](https://github.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/blob/HEAD/docs/INSTALL.md).

Model weights are not in the MPP: they are downloaded to the phone from Hugging Face.

## Limitations

- The bundle targets SwiftKey 9.13.19.3; for 9.13.21.4 use bundle 0.7.1 (see the top section).
- Clone ("Install alongside the original" patch): Microsoft account sign-in does not work by design — Microsoft's server rejects the request before the password because the clone package's `redirect_uri` is not registered. On the regular package sign-in works with the browser check bypass patch.
- x86/x86_64 emulator builds: no GigaAM libraries (arm64 only), offline dictation does not work in them.
- Extra symbols on the English layout are in the bundle, but only the Russian one has been verified live.
