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
        ENABLED, VOICE_ONNX, VOICE_GGUF, VOICE_CLOUD, VOICE_STOP, VOICE_CANCEL, VOICE_RESULT, VOICE_ERROR,
        THEME_IMPORT, THEME_EXPORT, THEME_ERROR, LAYOUT_IMPORT, LAYOUT_EXPORT, LAYOUT_ERROR,
        BACKUP_SAVED, BACKUP_RESTORED, BACKUP_ERROR, CLIPBOARD_SYNC, CLIPBOARD_ERROR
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
        String suffix = (detail != null && !detail.isEmpty()) ? ("  " + oneLine(detail)) : "";
        String line = Instant.now() + "  " + event.name() + suffix;
        if (isVoiceEvent(event)) {
            String pretty = formatVoiceLine(event, detail);
            if (recentVoiceEvents.size() == VOICE_LIMIT) recentVoiceEvents.removeFirst();
            recentVoiceEvents.addLast(pretty);
        }
        if (!ModSettings.debug()) return;
        if (entries.size() == LIMIT) entries.removeFirst();
        entries.addLast(line);
    }

    private static String formatVoiceLine(Event event, String detail) {
        String ts = VOICE_TIME_FMT.format(new Date());
        String d = (detail != null && !detail.isEmpty()) ? oneLine(detail) : "";
        switch (event) {
            case VOICE_ONNX:
            case VOICE_GGUF:
            case VOICE_CLOUD:
                if (d.startsWith("TinyLID")) {
                    return ts + "  \uD83C\uDF10 " + d;
                }
                return ts + "  \uD83C\uDF99 " + (d.isEmpty() ? event.name() : d);
            case VOICE_RESULT:
                return ts + "  \u2705 " + (d.isEmpty() ? "Распознано" : d);
            case VOICE_STOP:
                return ts + "  \u23F9 Стоп" + (d.isEmpty() ? "" : (" (" + d + ")"));
            case VOICE_CANCEL:
                return ts + "  \u2716 Отмена" + (d.isEmpty() ? "" : (" (" + d + ")"));
            case VOICE_ERROR:
                return ts + "  \u274C Ошибка: " + describeVoiceError(d);
            default:
                return ts + "  " + event.name() + (d.isEmpty() ? "" : ("  " + d));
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
