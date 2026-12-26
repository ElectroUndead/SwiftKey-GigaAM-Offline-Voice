package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import java.io.File;

public final class GigaAmVoiceConfig {
    public static final String PREFS_NAME = "gigaam_swiftkey_prefs";
    public static final String KEY_ENGINE = "voice_engine";
    public static final String ENGINE_GIGAAM = "gigaam";
    public static final String ENGINE_GGUF = "gguf";
    public static final String ENGINE_UKRAINIAN = "ukrainian";
    public static final String ENGINE_DEEPGRAM = "deepgram";
    public static final String ENGINE_GROQ = "groq";
    public static final String ENGINE_ELEVENLABS = "elevenlabs";
    public static final String ENGINE_SYSTEM = "system";
    public static final String KEY_DICTATION_MODE = "dictation_mode";
    public static final String MODE_STREAMING = "streaming";
    public static final String MODE_ON_STOP = "on_stop";
    public static final String KEY_SILENCE_TIMEOUT_MS = "silence_timeout_ms";
    public static final String KEY_HOLD_TO_TALK = "hold_to_talk";
    public static final String KEY_VOICE_OVERLAY = "voice_overlay_enabled";
    public static final String KEY_SPACEBAR_RIGHT_VOICE = "spacebar_right_voice";
    public static final String KEY_FILTER_SILENCE_HALLUCINATIONS = "filter_silence_hallucinations";
    public static final String KEY_VAD_SENSITIVITY = "vad_noise_gate_level";
    public static final String KEY_AUTO_UK_BY_LAYOUT = "auto_uk_by_layout";
    public static final String KEY_DEEPGRAM_API_KEY = "deepgram_api_key";
    public static final String KEY_GROQ_API_KEY = "groq_api_key";
    public static final String KEY_ELEVENLABS_API_KEY = "elevenlabs_api_key";
    public static final String KEY_CLOUD_LANGUAGE = "cloud_language";

    private static volatile Context appContext;

    private GigaAmVoiceConfig() {}

    public static boolean hasUkrainian() { return false; }

    public static void init(Context context) {
        if (context != null && appContext == null) {
            appContext = context.getApplicationContext();
        }
    }

    public static Context getAppContext() {
        if (appContext != null) return appContext;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                appContext = ((Context) app).getApplicationContext();
                return appContext;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static String getEngine(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return ENGINE_GIGAAM;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String engine = prefs.getString(KEY_ENGINE, ENGINE_GIGAAM);
        return !hasUkrainian() && ENGINE_UKRAINIAN.equals(engine) ? ENGINE_GIGAAM : engine;
    }

    public static boolean isCloudEngine(String engine) {
        return ENGINE_DEEPGRAM.equals(engine)
                || ENGINE_GROQ.equals(engine)
                || ENGINE_ELEVENLABS.equals(engine);
    }

    public static boolean isCloudEngineSelected(Context context) {
        return isCloudEngine(getEngine(context));
    }

    public static boolean isSelectedModelReady(Context context) {
        String eng = getEngine(context);
        if (ENGINE_GGUF.equals(eng)) {
            return findGgufModelFile(context) != null;
        }
        if (ENGINE_UKRAINIAN.equals(eng)) {
            return findUkrainianModelDirectory(context) != null;
        }
        if (ENGINE_GIGAAM.equals(eng)) {
            return findModelDirectory(context) != null;
        }
        if (isCloudEngine(eng)) {
            return !getCloudApiKey(context, eng).isEmpty();
        }
        return false;
    }

    public static boolean isCustomEngineSelected(Context context) {
        String eng = getEngine(context);
        return ENGINE_GIGAAM.equals(eng)
                || ENGINE_GGUF.equals(eng)
                || ENGINE_UKRAINIAN.equals(eng)
                || isCloudEngine(eng);
    }

    public static boolean isGgufSelected(Context context) {
        return ENGINE_GGUF.equals(getEngine(context));
    }

    public static boolean isUkrainianSelected(Context context) {
        return ENGINE_UKRAINIAN.equals(getEngine(context));
    }

    public static void setEngine(Context context, String engine) {
        if (context == null) return;
        String value;
        if (ENGINE_SYSTEM.equals(engine)) {
            value = ENGINE_SYSTEM;
        } else if (ENGINE_GGUF.equals(engine)) {
            value = ENGINE_GGUF;
        } else if (ENGINE_UKRAINIAN.equals(engine)) {
            value = ENGINE_UKRAINIAN;
        } else if (ENGINE_DEEPGRAM.equals(engine)) {
            value = ENGINE_DEEPGRAM;
        } else if (ENGINE_GROQ.equals(engine)) {
            value = ENGINE_GROQ;
        } else if (ENGINE_ELEVENLABS.equals(engine)) {
            value = ENGINE_ELEVENLABS;
        } else {
            value = ENGINE_GIGAAM;
        }
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ENGINE, value)
                .apply();
    }

    public static String getDeepgramApiKey(Context context) {
        return getPrefString(context, KEY_DEEPGRAM_API_KEY, "").trim();
    }

    public static void setDeepgramApiKey(Context context, String key) {
        setPrefString(context, KEY_DEEPGRAM_API_KEY, key == null ? "" : key.trim());
    }

    public static String getGroqApiKey(Context context) {
        return getPrefString(context, KEY_GROQ_API_KEY, "").trim();
    }

    public static void setGroqApiKey(Context context, String key) {
        setPrefString(context, KEY_GROQ_API_KEY, key == null ? "" : key.trim());
    }

    public static String getElevenLabsApiKey(Context context) {
        return getPrefString(context, KEY_ELEVENLABS_API_KEY, "").trim();
    }

    public static void setElevenLabsApiKey(Context context, String key) {
        setPrefString(context, KEY_ELEVENLABS_API_KEY, key == null ? "" : key.trim());
    }

    public static String getCloudApiKey(Context context, String engine) {
        if (ENGINE_DEEPGRAM.equals(engine)) return getDeepgramApiKey(context);
        if (ENGINE_GROQ.equals(engine)) return getGroqApiKey(context);
        if (ENGINE_ELEVENLABS.equals(engine)) return getElevenLabsApiKey(context);
        return "";
    }

    public static String getCloudLanguage(Context context) {
        String lang = getPrefString(context, KEY_CLOUD_LANGUAGE, "auto").trim();
        return lang.isEmpty() ? "auto" : lang;
    }

    public static void setCloudLanguage(Context context, String lang) {
        String value = (lang == null || lang.trim().isEmpty()) ? "auto" : lang.trim();
        setPrefString(context, KEY_CLOUD_LANGUAGE, value);
    }

    private static String getPrefString(Context context, String key, String def) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return def;
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(key, def);
    }

    private static void setPrefString(Context context, String key, String value) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(key, value)
                .apply();
    }

    public static String getDictationMode(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return MODE_STREAMING;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_DICTATION_MODE, MODE_STREAMING);
    }

    public static boolean isStreamingMode(Context context) {
        return MODE_STREAMING.equals(getDictationMode(context));
    }

    public static void setDictationMode(Context context, String mode) {
        if (context == null) return;
        String value = MODE_ON_STOP.equals(mode) ? MODE_ON_STOP : MODE_STREAMING;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DICTATION_MODE, value)
                .apply();
    }

    public static long getSilenceTimeoutMs(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return 0L;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getLong(KEY_SILENCE_TIMEOUT_MS, 0L);
    }

    public static void setSilenceTimeoutMs(Context context, long timeoutMs) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_SILENCE_TIMEOUT_MS, Math.max(0L, timeoutMs))
                .apply();
    }

    public static boolean isHoldToTalk(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return false;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_HOLD_TO_TALK, false);
    }

    public static void setHoldToTalk(Context context, boolean enabled) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_HOLD_TO_TALK, enabled)
                .apply();
    }

    public static boolean isVoiceOverlayEnabled(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return true;
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_VOICE_OVERLAY, true);
    }

    public static void setVoiceOverlayEnabled(Context context, boolean enabled) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_VOICE_OVERLAY, enabled)
                .apply();
    }

    public static boolean isSpacebarRightVoiceEnabled(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return true;
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SPACEBAR_RIGHT_VOICE, true);
    }

    public static void setSpacebarRightVoiceEnabled(Context context, boolean enabled) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SPACEBAR_RIGHT_VOICE, enabled)
                .apply();
    }

    public static boolean isSilenceHallucinationFilterEnabled(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return true;
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_FILTER_SILENCE_HALLUCINATIONS, true);
    }

    public static void setSilenceHallucinationFilterEnabled(Context context, boolean enabled) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_FILTER_SILENCE_HALLUCINATIONS, enabled)
                .apply();
    }

    /** Manual VAD noise gate level: 0 (off / max sensitivity) .. 10 (strongest noise gate). Default 0 (max sensitivity). */
    public static int getVadNoiseGateLevel(Context context) {
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return 0;
        int v = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_VAD_SENSITIVITY, 0);
        return Math.max(0, Math.min(10, v));
    }

    public static void setVadNoiseGateLevel(Context context, int level) {
        if (context == null) return;
        int clamped = Math.max(0, Math.min(10, level));
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_VAD_SENSITIVITY, clamped)
                .apply();
    }

    public static boolean isAutoUkByLayout(Context context) {
        if (!hasUkrainian()) return false;
        Context ctx = context != null ? context.getApplicationContext() : getAppContext();
        if (ctx == null) return true;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_AUTO_UK_BY_LAYOUT, true);
    }

    public static void setAutoUkByLayout(Context context, boolean enabled) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_AUTO_UK_BY_LAYOUT, enabled)
                .apply();
    }

    public static File findModelDirectory(Context context) {
        File ext = Environment.getExternalStorageDirectory();
        File[] candidates = new File[] {
                context != null ? new File(context.getExternalFilesDir(null), "gigaam_v4") : null,
                context != null ? new File(context.getExternalFilesDir(null), "gigaam") : null,
                new File(ext, "Download/GigaAM"),
                new File(ext, "Download/GigaAM_v4"),
                new File(ext, "GigaAM"),
                new File(ext, "GigaAM/v4"),
                new File(ext, "Android/media/gboardsamsung.com.google.android.inputmethod.latin/gigaam_v4"),
                new File(ext, "Android/media/app.whisperian.client.gigaam/gigaam_v4")
        };
        for (File dir : candidates) {
            if (isValidModelDir(dir)) return dir;
        }
        return null;
    }

    public static File findGgufModelFile(Context context) {
        File ext = Environment.getExternalStorageDirectory();
        File[] dirs = new File[] {
                context != null ? new File(context.getExternalFilesDir(null), "gguf") : null,
                context != null ? context.getExternalFilesDir(null) : null,
                new File(ext, "Download/GigaAM"),
                new File(ext, "Download"),
                new File(ext, "GigaAM"),
                new File(ext, "Android/media/gboardsamsung.com.google.android.inputmethod.latin/gguf")
        };
        File fallback = null;
        for (File dir : dirs) {
            if (dir == null || !dir.isDirectory()) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile()) continue;
                String n = f.getName().toLowerCase();
                if (n.endsWith(".gguf")) {
                    if (n.contains("gigaam-dev") || n.contains("gigaam")) return f;
                    if (fallback == null) fallback = f;
                }
            }
        }
        return fallback;
    }

    public static File findUkrainianModelDirectory(Context context) {
        if (!hasUkrainian()) return null;
        File ext = Environment.getExternalStorageDirectory();
        File[] candidates = new File[] {
                context != null ? new File(context.getExternalFilesDir(null), "gigaam_uk") : null,
                new File(ext, "Download/GigaAM_uk"),
                new File(ext, "GigaAM_uk"),
                context != null ? new File(ext, "Android/media/" + context.getPackageName() + "/files/gigaam_uk") : null
        };
        for (File dir : candidates) {
            if (isValidUkrainianModelDir(dir)) return dir;
        }
        return null;
    }

    public static boolean isValidUkrainianModelDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        return findUkrainianModelFile(dir) != null
                && new File(dir, "tokens.txt").isFile();
    }

    public static File findUkrainianModelFile(File dir) {
        if (dir == null || !dir.isDirectory()) return null;
        File exact = new File(dir, "model.int8.onnx");
        if (exact.isFile()) return exact;
        return findFile(dir, "model");
    }

    public static boolean isValidModelDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        return findFile(dir, "encoder") != null
                && findFile(dir, "decoder") != null
                && findFile(dir, "joiner") != null
                && new File(dir, "tokens.txt").isFile();
    }

    public static File findFile(File dir, String prefix) {
        if (dir == null || !dir.isDirectory()) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        File fallback = null;
        for (File f : files) {
            String n = f.getName().toLowerCase();
            if (f.isFile() && n.startsWith(prefix) && n.endsWith(".onnx")) {
                if (n.contains("int8")) return f;
                fallback = f;
            }
        }
        return fallback;
    }
}
