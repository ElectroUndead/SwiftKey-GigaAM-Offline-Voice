package app.morphe.extension.swiftkey.mods.settings;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

public final class ModJournal {
    public enum Event {
        ENABLED,
        VOICE_ONNX, VOICE_GGUF, VOICE_CLOUD, VOICE_STOP, VOICE_CANCEL, VOICE_RESULT, VOICE_ERROR,
        THEME_IMPORT, THEME_EXPORT, THEME_ERROR,
        LAYOUT_IMPORT, LAYOUT_EXPORT, LAYOUT_ERROR,
        BACKUP_SAVED, BACKUP_RESTORED, BACKUP_ERROR,
        CLIPBOARD_SYNC, CLIPBOARD_ERROR,
        TTS_SPEAK, TTS_ERROR,
        UPDATE_CHECK, UPDATE_DOWNLOAD, UPDATE_INSTALL, UPDATE_ERROR,
        EDITOR_THEME,
        HYPHEN_SPACING
    }

    private static final int LIMIT = 200;
    private static final int VOICE_LIMIT = 40;
    private static final ArrayDeque<String> entries = new ArrayDeque<>();
    private static final ArrayDeque<String> recentVoiceEvents = new ArrayDeque<>();
    private static final SimpleDateFormat VOICE_TIME_FMT = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private ModJournal() {}

    public static synchronized void record(Event event) {
        record(event, null);
    }

    public static synchronized void record(Event event, String detail) {
        if (event == null) return;
        String pretty = formatReadableLine(event, detail);
        if (isVoiceEvent(event)) {
            if (recentVoiceEvents.size() == VOICE_LIMIT) recentVoiceEvents.removeFirst();
            recentVoiceEvents.addLast(pretty);
        }
        if (!ModSettings.debug()) return;
        if (entries.size() == LIMIT) entries.removeFirst();
        entries.addLast(pretty);
    }

    private static String formatReadableLine(Event event, String detail) {
        String ts = VOICE_TIME_FMT.format(new Date());
        String d = (detail != null && !detail.isEmpty()) ? oneLine(detail) : "";
        String tail = d.isEmpty() ? "" : (" — " + d);
        switch (event) {
            case ENABLED:
                return ts + "  \uD83D\uDCDD Журнал отладки включён";
            case VOICE_ONNX:
            case VOICE_GGUF:
            case VOICE_CLOUD:
                if (d.startsWith("TinyLID")) {
                    return ts + "  \uD83C\uDF10 " + d;
                }
                return ts + "  \uD83C\uDF99 Голос: " + (d.isEmpty() ? event.name() : d);
            case VOICE_RESULT:
                return ts + "  \u2705 Голос: " + (d.isEmpty() ? "Распознано" : d);
            case VOICE_STOP:
                return ts + "  \u23F9 Голос: стоп" + tail;
            case VOICE_CANCEL:
                return ts + "  \u2716 Голос: отмена" + tail;
            case VOICE_ERROR:
                return ts + "  \u274C Голос (ошибка): " + describeVoiceError(d);
            case THEME_IMPORT:
                return ts + "  \uD83C\uDFA8 Тема импортирована" + tail;
            case THEME_EXPORT:
                return ts + "  \uD83C\uDFA8 Тема экспортирована" + tail;
            case THEME_ERROR:
                return ts + "  \u274C Тема (ошибка)" + tail;
            case LAYOUT_IMPORT:
                return ts + "  \u2328\uFE0F Раскладка импортирована" + tail;
            case LAYOUT_EXPORT:
                return ts + "  \u2328\uFE0F Раскладка экспортирована" + tail;
            case LAYOUT_ERROR:
                return ts + "  \u274C Раскладка (ошибка)" + tail;
            case BACKUP_SAVED:
                return ts + "  \uD83D\uDCBE Бэкап сохранён" + tail;
            case BACKUP_RESTORED:
                return ts + "  \uD83D\uDCBE Бэкап восстановлен" + tail;
            case BACKUP_ERROR:
                return ts + "  \u274C Бэкап (ошибка)" + tail;
            case CLIPBOARD_SYNC:
                return ts + "  \uD83D\uDCCB Буфер Mac: синхронизировано" + tail;
            case CLIPBOARD_ERROR:
                return ts + "  \u274C Буфер Mac (ошибка)" + tail;
            case TTS_SPEAK:
                return ts + "  \uD83D\uDD0A Озвучка (TTS)" + tail;
            case TTS_ERROR:
                return ts + "  \u274C Озвучка TTS (ошибка)" + tail;
            case UPDATE_CHECK:
                return ts + "  \uD83D\uDD04 Проверка обновлений" + tail;
            case UPDATE_DOWNLOAD:
                return ts + "  \u2B07\uFE0F Загрузка обновления" + tail;
            case UPDATE_INSTALL:
                return ts + "  \uD83D\uDCE6 Установка обновления" + tail;
            case UPDATE_ERROR:
                return ts + "  \u274C Обновление (ошибка)" + tail;
            case EDITOR_THEME:
                return ts + "  \uD83C\uDFA8 Редактор текста: палитра" + tail;
            case HYPHEN_SPACING:
                return ts + "  \u2328\uFE0F Пунктуация (дефис)" + tail;
            default:
                return ts + "  " + event.name() + tail;
        }
    }

    private static String describeVoiceError(String code) {
        if (code == null || code.isEmpty()) return "неизвестная ошибка";
        if ("missing_record_audio_permission".equals(code)) return "нет разрешения на микрофон";
        if ("tinyasr_session_open_failed".equals(code)) return "не удалось открыть сессию TinyASR";
        if (code.startsWith("audiorecord_read_")) {
            return "обрыв микрофона (" + code + " · Bluetooth / звонок / фокус)";
        }
        return code;
    }

    private static boolean isVoiceEvent(Event e) {
        return e == Event.VOICE_ONNX
                || e == Event.VOICE_GGUF
                || e == Event.VOICE_CLOUD
                || e == Event.VOICE_STOP
                || e == Event.VOICE_CANCEL
                || e == Event.VOICE_RESULT
                || e == Event.VOICE_ERROR;
    }

    public static synchronized String voiceEventsReport() {
        if (recentVoiceEvents.isEmpty()) {
            return "(пока нет событий — попробуйте надиктовать фразу)";
        }
        return String.join("\n", recentVoiceEvents);
    }

    static synchronized void clear() {
        entries.clear();
    }

    static synchronized String report(Context context, String emptyMessage) {
        String version = "?";
        try {
            version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return "Device: " + oneLine(Build.MANUFACTURER) + " " + oneLine(Build.MODEL)
                + "\nAndroid: " + oneLine(Build.VERSION.RELEASE) + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nFirmware: " + oneLine(Build.DISPLAY)
                + "\nSwiftKey: " + oneLine(version) + "\nMod: " + ModBuildVersion.VALUE + "\n\n"
                + (entries.isEmpty() ? emptyMessage : String.join("\n", entries)) + "\n";
    }

    private static String oneLine(String value) {
        return value == null ? "?" : value.replace('\r', ' ').replace('\n', ' ');
    }
}
