# Сборка для разработчиков

## Требования

- JDK 21;
- Python 3.11 или новее;
- `curl`;
- Android SDK с `platforms;android-36`;
- Morphe Desktop 2.1.1 и R8 9.5.29. Скрипт `scripts/bootstrap.py` скачивает их сам и проверяет SHA-256.

Укажи путь к JDK в `JAVA_HOME`, а к Android SDK в `ANDROID_HOME`. Команды запускаются из корня репозитория.

## Собрать `.mpp`

Linux/macOS:

```sh
./scripts/build.sh
```

Windows PowerShell:

```powershell
python scripts/bootstrap.py
.\gradlew.bat buildAndroid :extensions:swiftkey:test --console=plain
```

Готовый файл появится здесь:

```text
patches/build/libs/swiftkey-clipboard-patches-0.5.0.mpp
```

## Пропатчить оригинальный APK

Для локальной проверки нужен оригинальный standalone APK SwiftKey 9.13.19.3. Команда ниже применяет патчи, включённые по умолчанию, в том числе GigaAM:

```sh
java -Xmx3g -jar tools/morphe-desktop-2.1.1-all.jar patch \
  --patches patches/build/libs/swiftkey-clipboard-patches-0.5.0.mpp \
  --validate --bytecode-mode FULL \
  --out artifacts/patched-swiftkey-gigaam.apk \
  /path/to/SwiftKey-9.13.19.3.apk
```

Перед запуском создай папку `artifacts`. Команда записана для Linux/macOS; в PowerShell используй одну строку или обратный апостроф для переноса строк.

Скрипт `scripts/patch.sh` предназначен только для проверки **Keep clipboard history forever** и исключает остальные патчи. Для сборки с GigaAM используй команду выше.

Не применяй патч повторно к уже изменённому APK: каждый запуск должен начинаться с оригинального файла. Для обновления установленной модификации сохраняй ключ подписи.

При ручной подготовке APK для современных Android файлы `.so` и `resources.arsc` нужно упаковать без сжатия, выполнить выравнивание `zipalign -P 16 -f 4`, а затем подписать APK через `apksigner`.

## Что проверяет сборка

- компиляцию Kotlin и Java-кода;
- упаковку `.mpp`;
- JVM-тесты расширения;
- генерацию каталога `patches-list.json` из собранного бандла.

Чтобы проверить, что сохранённый каталог совпадает с результатом сборки, выполни `git diff --exit-code -- patches-list.json`.

Живую проверку на Android нужно выполнять отдельно: установить APK, открыть Google Keep, проверить обе модели и оба режима диктовки, затем посмотреть `logcat`.
