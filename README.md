# SwiftKey GigaAM Offline Voice (Morphe Patches)

Набор Morphe-патчей для **Microsoft SwiftKey (`9.13.19.3`)**, добавляющий полностью офлайн-распознавание речи на базе **GigaAM v4 (ONNX)** и **GigaAM-Dev (GGUF)**, а также патчи буфера обмена, телеметрии и панели инструментов (на базе [`M1zir/swiftkey-clipboard-patches`](https://github.com/M1zir/swiftkey-clipboard-patches)).

---

## Вшитые движки и модели

В патч встроены нативные библиотеки (`arm64-v8a`) для двух офлайн-движков распознавания речи. Сами веса моделей скачиваются в один тап прямо из настроек клавиатуры (без запроса лишних прав на память, в папку приложения `Android/data/com.touchtype.swiftkey/files/`).

| Параметр | GigaAM v4 (ONNX) | GigaAM-Dev (GGUF) |
|---|---|---|
| **Движок** | `sherpa-onnx` (`libsherpa-onnx-jni.so`, `libonnxruntime.so`) | `transcribe.cpp` / `ggml` (`libtranscribe_jni.so`, `libggml*.so`) |
| **Источник модели** | [`Dmitriy-yiu/sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28`](https://huggingface.co/Dmitriy-yiu/sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28) | [`alesha-pro/GigaAM-Dev-GGUF`](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) (`GigaAM-Dev-Q8_0.gguf`) |
| **Файлы и размер** | `encoder.int8.onnx`, `decoder.onnx`, `joiner.onnx`, `tokens.txt` (~247 МБ) | `GigaAM-Dev-Q8_0.gguf` (~250 МБ) |
| **Языки** | Русский + Английский (двуязычная) | Русский + Английский (`lang=ru` / `lang=en` по кнопке `[ RU ] / [ EN ]`) |
| **Пунктуация и регистр** | Автоматическая пунктуация и заглавные буквы | Автоматическая пунктуация и заглавные буквы |
| **Сильная сторона** | Повседневная русская речь, стабильная пунктуация | IT-лексика и смешанная RU+EN речь (`commit`, `Docker`, `API`, `git` латиницей) |
| **Скорость (Snapdragon / Vivo)** | ~0,25–0,30 сек на фразу | ~0,25–0,30 сек на фразу |

Также в настройках доступен третий вариант — **«Встроенный SwiftKey (Google / системный)»**. Пока выбранная офлайн-модель ещё не скачана, клавиатура автоматически откатывается на встроенный ввод SwiftKey без ошибок.

---

## Возможности патча `GigaAM v4 offline voice input`

- **Настройки внутри SwiftKey:** пункт **«GigaAM Voice (ONNX / GGUF)»** встроен прямо на главный экран **Параметров SwiftKey** (отдельного лишнего ярлыка в меню приложений нет).
- **Загрузка моделей в один тап:** кнопки скачивания ONNX и GGUF с прогресс-баром, отображением МБ и отменой.
- **Два режима диктовки:**
  - **Стриминг** — вывод промежуточных слов по ходу речи.
  - **После остановки** — запись без обрыва на паузах, расшифровка и прямая вставка через `InputConnection` после повторного нажатия на микрофон.
- **Долгая непрерывная диктовка («Когда выключать микрофон»):**
  - *Только по нажатию (долгая диктовка)* — по умолчанию; на паузах ~1,8 сек (или каждые 25 сек речи) фраза фиксируется в поле ввода, а микрофон продолжает слушать до 10 минут, пока не нажмёшь стоп.
  - *Через 3 сек молчания* / *Через 5 сек молчания*.
- **Диктовка по зажатию (Hold-to-talk):** опция «Диктовка по зажатию (держи микрофон -> говори -> отпусти)» — удержание ≥ 0,4 сек запускает запись при касании и вставляет текст при отпускании пальца; короткий тап работает как обычно.
- **Кнопка микрофона справа по умолчанию:** патч панели инструментов ставит микрофон в правый край тулбара (перед `...`), чтобы он не «прыгал» при старте диктовки.

---

## Остальные патчи в бандле `.mpp`

- `Customise toolbar` — настройка панели инструментов SwiftKey + микрофон справа по умолчанию.
- `Keep clipboard history forever` — отключение автоудаления буфера обмена.
- `Disable cloud sign-in prompt` — отключение назойливого окна входа в аккаунт Microsoft.
- `Disable telemetry` — отключение телеметрии.
- `Restore Arabic 123 legacy layout` — классическая арабская раскладка 123.

---

## Сборка `.mpp` и патчинг APK

```bash
# 1. Сборка единого .mpp бандла
./gradlew buildAndroid --console=plain
# Результат: patches/build/libs/swiftkey-clipboard-patches-0.5.0.mpp

# 2. Патчинг оригинального SwiftKey 9.13.19.3 APK через Morphe CLI
java -Xmx3g -jar tools/morphe-desktop-2.1.1-all.jar patch \
  --patches patches/build/libs/swiftkey-clipboard-patches-0.5.0.mpp \
  --validate --bytecode-mode FULL \
  --out patched-swiftkey-gigaam.apk \
  base-swiftkey.apk
```

> **Важно для Android 14/15+:** после Morphe перепакуйте `.so` и `resources.arsc` без сжатия (`ZipEntry.STORED`), выровняйте через `zipalign -P 16 -f 4` и подпишите через `apksigner`.

Готовый `.mpp` прикреплён в разделе **Releases** этого репозитория.
