package app.morphe.extension.swiftkey.mods.tts;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;
import app.morphe.extension.swiftkey.mods.settings.ModsSettingsScreen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Bridge between SwiftKey Reborn and Android TextToSpeech engines (including MyTTS
 * {@code com.andreykamd.mykeyboard.tts}, Google TTS, Vivo TTS, RHVoice, etc.).
 *
 * <p>Supports headless speech synthesis with custom voice selection, speech rate, and pitch,
 * engine discovery via {@code TTS_SERVICE}, a Material 3 in-keyboard voice picker, and optional
 * MyTTS helper dialogs ({@code PICK_VOICE}, {@code ADD_STRESS}).</p>
 */
@SuppressWarnings("unused")
public final class TtsBridge {
    private static final String TAG = "SwiftKeyTts";
    private static final String MENU_OVERLAY_TAG = "swiftkey_reborn_tts_menu_overlay";

    public static final String MYTTS_PACKAGE = "com.andreykamd.mykeyboard.tts";
    public static final String MYTTS_SETUP_ACTIVITY = "com.andreykamd.mykeyboard.tts.SetupActivity";
    public static final String ACTION_PICK_VOICE = "com.andreykamd.mykeyboard.tts.PICK_VOICE";
    public static final String ACTION_ADD_STRESS = "com.andreykamd.mykeyboard.tts.ADD_STRESS";
    public static final String EXTRA_WORD = "word";

    public static final String ENGINE_AUTO = "auto";
    public static final String ENGINE_MYTTS = "mytts";
    public static final String ENGINE_SYSTEM = "system";

    private static final int MAX_CHUNK_CHARS = 1800;
    private static final int MAX_TOTAL_CHARS = 20000;
    private static final long SPEAK_GRACE_MS = 900L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Object LOCK = new Object();
    private static TextToSpeech tts;
    private static boolean ttsReady = false;
    private static boolean ttsInitializing = false;
    private static String boundEngineKey = null; // "" for system default, or package name
    private static String appliedVoiceName = null;
    private static boolean allowFallbackOnError = false;
    private static String pendingText = null;
    private static final List<VoicesCallback> pendingVoiceCallbacks = new ArrayList<>();
    private static volatile boolean speaking = false;
    private static volatile long lastSpeakStartMs = 0L;

    /** Descriptor for an installed Android TTS engine. */
    public static final class EngineEntry {
        public final String packageName;
        public final String label;
        public final boolean isMyTts;

        public EngineEntry(String packageName, String label, boolean isMyTts) {
            this.packageName = packageName;
            this.label = label;
            this.isMyTts = isMyTts;
        }
    }

    /** Descriptor for a voice exposed by an Android TTS engine via {@code TextToSpeech.getVoices()}. */
    public static final class VoiceEntry {
        public final String name;
        public final String displayName;
        public final String localeTag;
        public final String languageCode;
        public final boolean offline;
        public final int quality;

        public VoiceEntry(String name, String displayName, String localeTag,
                          String languageCode, boolean offline, int quality) {
            this.name = name;
            this.displayName = displayName;
            this.localeTag = localeTag;
            this.languageCode = languageCode;
            this.offline = offline;
            this.quality = quality;
        }
    }

    public interface VoicesCallback {
        void onVoicesLoaded(List<VoiceEntry> voices);
    }

    private TtsBridge() {}

    public static String normalizeEngineMode(String mode) {
        if (mode == null) return ENGINE_AUTO;
        String m = mode.trim();
        if (m.isEmpty() || ENGINE_AUTO.equals(m)) return ENGINE_AUTO;
        if (ENGINE_MYTTS.equals(m)) return ENGINE_MYTTS;
        if (ENGINE_SYSTEM.equals(m)) return ENGINE_SYSTEM;
        if (m.contains(".")) return m;
        return ENGINE_AUTO;
    }

    public static boolean isMyTtsInstalled(Context context) {
        return isPackageInstalled(context, MYTTS_PACKAGE);
    }

    public static boolean isPackageInstalled(Context context, String pkg) {
        if (context == null || pkg == null || pkg.isEmpty()) return false;
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) return false;
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Resolves the Android TTS engine package to bind, or {@code null} for the system default engine.
     */
    public static String resolveTargetEnginePackage(String engineMode, boolean myTtsInstalled) {
        String mode = normalizeEngineMode(engineMode);
        if (ENGINE_SYSTEM.equals(mode)) return null;
        if (ENGINE_MYTTS.equals(mode)) return myTtsInstalled ? MYTTS_PACKAGE : null;
        if (ENGINE_AUTO.equals(mode)) return myTtsInstalled ? MYTTS_PACKAGE : null;
        // Explicit package name chosen by user
        return mode;
    }

    /**
     * Discovers all installed Android TTS engines via {@code android.intent.action.TTS_SERVICE}.
     * Places MyTTS first if installed, then sorts remaining engines alphabetically by label.
     */
    public static List<EngineEntry> listInstalledEngines(Context context) {
        List<EngineEntry> result = new ArrayList<>();
        if (context == null) return result;
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) return result;
            Intent intent = new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE);
            List<ResolveInfo> services = pm.queryIntentServices(intent, 0);
            Set<String> seen = new HashSet<>();
            if (services != null) {
                for (ResolveInfo ri : services) {
                    if (ri == null || ri.serviceInfo == null) continue;
                    String pkg = ri.serviceInfo.packageName;
                    if (pkg == null || !seen.add(pkg)) continue;
                    CharSequence labelCs = ri.loadLabel(pm);
                    String label = labelCs != null ? labelCs.toString().trim() : "";
                    if (label.isEmpty() && ri.serviceInfo.applicationInfo != null) {
                        CharSequence appLabel = ri.serviceInfo.applicationInfo.loadLabel(pm);
                        if (appLabel != null) label = appLabel.toString().trim();
                    }
                    if (label.isEmpty()) label = pkg;
                    boolean isMyTts = MYTTS_PACKAGE.equals(pkg);
                    if (isMyTts && !label.toLowerCase(Locale.ROOT).contains("mytts")) {
                        label = "MyTTS";
                    }
                    result.add(new EngineEntry(pkg, label, isMyTts));
                }
            }
            Collections.sort(result, (a, b) -> {
                if (a.isMyTts != b.isMyTts) return a.isMyTts ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            });
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query TTS engines", t);
        }
        return result;
    }

    /** Short badge label describing the currently configured TTS engine for UI cards. */
    public static String activeEngineBadgeLabel(Context context) {
        String mode = normalizeEngineMode(ModSettings.ttsEngine());
        if (ENGINE_SYSTEM.equals(mode)) {
            return I18n.tr("Системный", "System", "Sistema");
        }
        if (ENGINE_MYTTS.equals(mode)) {
            return "MyTTS";
        }
        if (ENGINE_AUTO.equals(mode)) {
            return isMyTtsInstalled(context) ? "MyTTS" : I18n.tr("Авто", "Auto", "Auto");
        }
        for (EngineEntry e : listInstalledEngines(context)) {
            if (mode.equals(e.packageName)) return e.label;
        }
        return mode;
    }

    /**
     * Loads available voices from the currently configured TTS engine asynchronously and
     * delivers a sorted list on the main thread.
     */
    public static void loadAvailableVoices(Context context, VoicesCallback callback) {
        if (callback == null) return;
        if (context == null) {
            MAIN.post(() -> callback.onVoicesLoaded(Collections.emptyList()));
            return;
        }
        Context appCtx = context.getApplicationContext();
        if (appCtx == null) appCtx = context;

        String mode = normalizeEngineMode(ModSettings.ttsEngine());
        boolean hasMyTts = isMyTtsInstalled(appCtx);
        String targetEngine = resolveTargetEnginePackage(mode, hasMyTts);
        if (targetEngine != null && !isPackageInstalled(appCtx, targetEngine)) {
            targetEngine = null;
        }
        String targetKey = targetEngine != null ? targetEngine : "";
        boolean allowFallback = ENGINE_AUTO.equals(mode) && targetEngine != null;

        synchronized (LOCK) {
            if (tts != null && boundEngineKey != null && !boundEngineKey.equals(targetKey)) {
                shutdownLocked();
            }
            if (tts != null && ttsReady) {
                List<VoiceEntry> voices = snapshotVoicesLocked();
                MAIN.post(() -> callback.onVoicesLoaded(voices));
                return;
            }
            pendingVoiceCallbacks.add(callback);
            allowFallbackOnError = allowFallback;
            if (!ttsInitializing) {
                initLocked(appCtx, targetEngine);
            }
        }
    }

    private static List<VoiceEntry> snapshotVoicesLocked() {
        if (tts == null || !ttsReady) return Collections.emptyList();
        try {
            Set<Voice> raw = tts.getVoices();
            if (raw == null || raw.isEmpty()) return Collections.emptyList();
            List<VoiceEntry> entries = new ArrayList<>();
            for (Voice v : raw) {
                if (v == null || v.getName() == null) continue;
                Set<String> features = v.getFeatures();
                if (features != null && features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                    continue;
                }
                Locale loc = v.getLocale();
                String lang = loc != null ? loc.getLanguage().toLowerCase(Locale.ROOT) : "";
                String tag = loc != null ? loc.toLanguageTag() : "";
                boolean offline = !v.isNetworkConnectionRequired();
                String display = formatVoiceDisplayName(v.getName(), loc, offline);
                entries.add(new VoiceEntry(v.getName(), display, tag, lang, offline, v.getQuality()));
            }
            sortVoiceEntries(entries, Locale.getDefault().getLanguage().toLowerCase(Locale.ROOT));
            return entries;
        } catch (Throwable t) {
            Log.w(TAG, "getVoices() failed", t);
            return Collections.emptyList();
        }
    }

    /** Formats a raw Android TTS voice identifier into a clean human-friendly label. */
    public static String formatVoiceDisplayName(String rawName, Locale locale, boolean offline) {
        if (rawName == null) return "";
        String cleaned = rawName.trim();
        // Strip common verbose Google/system prefixes while keeping variant distinguishing token
        String lower = cleaned.toLowerCase(Locale.ROOT);
        if (lower.endsWith("-local")) {
            cleaned = cleaned.substring(0, cleaned.length() - 6);
        } else if (lower.endsWith("-network")) {
            cleaned = cleaned.substring(0, cleaned.length() - 8);
        }
        String langLabel = "";
        if (locale != null && !locale.getLanguage().isEmpty()) {
            String disp = locale.getDisplayLanguage(Locale.getDefault());
            if (disp != null && !disp.isEmpty()) {
                langLabel = Character.toUpperCase(disp.charAt(0)) + disp.substring(1);
            }
        }
        // Keep short readable variant id if rawName looks like "ru-ru-x-dfc-local"
        String shortId = cleaned;
        int xIdx = cleaned.toLowerCase(Locale.ROOT).indexOf("-x-");
        if (xIdx > 0 && xIdx + 3 < cleaned.length()) {
            shortId = cleaned.substring(xIdx + 3).toUpperCase(Locale.ROOT);
        }
        if (!langLabel.isEmpty() && !shortId.equalsIgnoreCase(langLabel)) {
            return langLabel + " · " + shortId;
        }
        return shortId;
    }

    /** Sorts voices: preferred language first, then Russian/English, then offline, then higher quality. */
    public static void sortVoiceEntries(List<VoiceEntry> entries, String preferredLang) {
        if (entries == null || entries.size() <= 1) return;
        final String pref = preferredLang != null ? preferredLang.toLowerCase(Locale.ROOT) : "";
        Collections.sort(entries, new Comparator<VoiceEntry>() {
            @Override
            public int compare(VoiceEntry a, VoiceEntry b) {
                int pa = langPriority(a.languageCode, pref);
                int pb = langPriority(b.languageCode, pref);
                if (pa != pb) return Integer.compare(pa, pb);
                if (a.offline != b.offline) return a.offline ? -1 : 1;
                if (a.quality != b.quality) return Integer.compare(b.quality, a.quality);
                return a.displayName.compareToIgnoreCase(b.displayName);
            }
        });
    }

    private static int langPriority(String lang, String preferred) {
        if (lang == null) return 4;
        if (!preferred.isEmpty() && preferred.equals(lang)) return 0;
        if ("ru".equals(lang)) return 1;
        if ("en".equals(lang)) return 2;
        return 3;
    }

    public static boolean isSpeaking() {
        synchronized (LOCK) {
            if (tts != null && ttsReady) {
                try {
                    if (tts.isSpeaking()) return true;
                } catch (Throwable ignored) {
                }
                if (speaking && (SystemClock.uptimeMillis() - lastSpeakStartMs) < SPEAK_GRACE_MS) {
                    return true;
                }
                speaking = false;
                return false;
            }
            return speaking && (SystemClock.uptimeMillis() - lastSpeakStartMs) < SPEAK_GRACE_MS;
        }
    }

    /** Returns true when the EditorInfo represents a password input field (never read aloud). */
    public static boolean isPasswordInputType(int inputType) {
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        int var = inputType & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_TEXT) {
            return var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        }
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            return var == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }

    /**
     * Toggles speech playback: stops if already speaking, otherwise extracts text from
     * selection -> input field -> clipboard and speaks it.
     */
    public static boolean speakOrStop(InputMethodService ims) {
        if (ims == null) return false;
        if (isSpeaking()) {
            stop();
            showToast(ims, I18n.tr("Озвучка остановлена", "Speech stopped", "Lectura detenida"));
            return true;
        }
        EditorInfo ei = ims.getCurrentInputEditorInfo();
        if (ei != null && isPasswordInputType(ei.inputType)) {
            showToast(ims, I18n.tr(
                    "Озвучка отключена в поле пароля",
                    "Read aloud is disabled in password fields",
                    "Lectura desactivada en campos de contraseña"));
            return false;
        }
        String text = extractTextToSpeak(ims);
        if (text == null || text.isEmpty()) {
            showToast(ims, I18n.tr(
                    "Нет текста для озвучки",
                    "No text to read aloud",
                    "No hay texto para leer"));
            return false;
        }
        return speakText(ims, text);
    }

    /** Speaks an arbitrary text string using the configured engine, voice, rate, and pitch. */
    public static boolean speakText(Context context, String rawText) {
        if (context == null) return false;
        String text = sanitizeText(rawText);
        if (text.isEmpty()) return false;

        Context appCtx = context.getApplicationContext();
        if (appCtx == null) appCtx = context;

        String mode = normalizeEngineMode(ModSettings.ttsEngine());
        boolean hasMyTts = isMyTtsInstalled(appCtx);
        if (ENGINE_MYTTS.equals(mode) && !hasMyTts) {
            showToast(appCtx, I18n.tr(
                    "MyTTS не установлен — выберите другой движок в настройках озвучки",
                    "MyTTS is not installed — pick another engine in TTS settings",
                    "MyTTS no está instalado: elige otro motor en ajustes TTS"));
            return false;
        }

        String targetEngine = resolveTargetEnginePackage(mode, hasMyTts);
        if (targetEngine != null && !isPackageInstalled(appCtx, targetEngine)) {
            targetEngine = null;
        }
        String targetKey = targetEngine != null ? targetEngine : "";
        boolean allowFallback = ENGINE_AUTO.equals(mode) && targetEngine != null;

        synchronized (LOCK) {
            if (tts != null && boundEngineKey != null && !boundEngineKey.equals(targetKey)) {
                shutdownLocked();
            }
            if (tts != null && ttsReady) {
                return speakNowLocked(text);
            }
            pendingText = text;
            allowFallbackOnError = allowFallback;
            if (!ttsInitializing) {
                initLocked(appCtx, targetEngine);
            }
            return true;
        }
    }

    public static void stop() {
        synchronized (LOCK) {
            pendingText = null;
            speaking = false;
            if (tts != null) {
                try {
                    tts.stop();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void shutdown() {
        synchronized (LOCK) {
            shutdownLocked();
        }
    }

    private static void shutdownLocked() {
        pendingText = null;
        pendingVoiceCallbacks.clear();
        speaking = false;
        lastSpeakStartMs = 0L;
        ttsReady = false;
        ttsInitializing = false;
        boundEngineKey = null;
        appliedVoiceName = null;
        if (tts != null) {
            try {
                tts.stop();
            } catch (Throwable ignored) {
            }
            try {
                tts.shutdown();
            } catch (Throwable ignored) {
            }
            tts = null;
        }
    }

    private static void initLocked(Context appCtx, String enginePackage) {
        ttsInitializing = true;
        ttsReady = false;
        appliedVoiceName = null;
        boundEngineKey = enginePackage != null ? enginePackage : "";
        final String requestedKey = boundEngineKey;
        final TextToSpeech.OnInitListener listener = status -> onTtsInit(appCtx, requestedKey, status);
        try {
            if (enginePackage != null && !enginePackage.isEmpty()) {
                tts = new TextToSpeech(appCtx, listener, enginePackage);
            } else {
                tts = new TextToSpeech(appCtx, listener);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initialize TextToSpeech (" + requestedKey + ")", t);
            tts = null;
            ttsInitializing = false;
            ttsReady = false;
            if (allowFallbackOnError && !requestedKey.isEmpty()) {
                allowFallbackOnError = false;
                initLocked(appCtx, null);
            } else {
                pendingText = null;
                flushVoiceCallbacksLocked(Collections.emptyList());
                showToast(appCtx, I18n.tr(
                        "Ошибка запуска TTS",
                        "Failed to start TTS",
                        "Error al iniciar TTS"));
            }
        }
    }

    private static void onTtsInit(Context appCtx, String requestedKey, int status) {
        synchronized (LOCK) {
            if (!requestedKey.equals(boundEngineKey) || tts == null) {
                return;
            }
            ttsInitializing = false;
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                attachProgressListenerLocked(tts);
                if (!pendingVoiceCallbacks.isEmpty()) {
                    List<VoiceEntry> voices = snapshotVoicesLocked();
                    flushVoiceCallbacksLocked(voices);
                }
                String textToSpeak = pendingText;
                pendingText = null;
                if (textToSpeak != null && !textToSpeak.isEmpty()) {
                    speakNowLocked(textToSpeak);
                }
                return;
            }
            Log.w(TAG, "TTS init failed for engine=" + requestedKey + " status=" + status);
            String savedPending = pendingText;
            List<VoicesCallback> savedVoiceCbs = new ArrayList<>(pendingVoiceCallbacks);
            pendingVoiceCallbacks.clear();
            boolean fallback = allowFallbackOnError && !requestedKey.isEmpty();
            shutdownLocked();
            if (fallback) {
                pendingText = savedPending;
                pendingVoiceCallbacks.addAll(savedVoiceCbs);
                allowFallbackOnError = false;
                initLocked(appCtx, null);
                return;
            }
            for (VoicesCallback cb : savedVoiceCbs) {
                MAIN.post(() -> cb.onVoicesLoaded(Collections.emptyList()));
            }
        }
        showToast(appCtx, I18n.tr(
                "Не удалось подключиться к TTS-движку",
                "Could not connect to TTS engine",
                "No se pudo conectar al motor TTS"));
    }

    private static void flushVoiceCallbacksLocked(List<VoiceEntry> voices) {
        if (pendingVoiceCallbacks.isEmpty()) return;
        List<VoicesCallback> copy = new ArrayList<>(pendingVoiceCallbacks);
        pendingVoiceCallbacks.clear();
        for (VoicesCallback cb : copy) {
            MAIN.post(() -> cb.onVoicesLoaded(voices));
        }
    }

    private static void attachProgressListenerLocked(TextToSpeech engine) {
        try {
            engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {
                    speaking = true;
                }

                @Override
                public void onDone(String utteranceId) {
                    speaking = false;
                }

                @Override
                @SuppressWarnings("deprecation")
                public void onError(String utteranceId) {
                    speaking = false;
                }

                @Override
                public void onError(String utteranceId, int errorCode) {
                    speaking = false;
                }

                @Override
                public void onStop(String utteranceId, boolean interrupted) {
                    speaking = false;
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static void applySpeechParamsLocked() {
        if (tts == null || !ttsReady) return;
        try {
            tts.setSpeechRate(ModSettings.ttsSpeechRate());
            tts.setPitch(ModSettings.ttsPitch());
        } catch (Throwable ignored) {
        }
        String desiredVoice = ModSettings.ttsVoiceName();
        if (desiredVoice != null && !desiredVoice.isEmpty()) {
            if (!desiredVoice.equals(appliedVoiceName)) {
                try {
                    Set<Voice> voices = tts.getVoices();
                    if (voices != null) {
                        for (Voice v : voices) {
                            if (v != null && desiredVoice.equals(v.getName())) {
                                tts.setVoice(v);
                                appliedVoiceName = desiredVoice;
                                break;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        } else if (appliedVoiceName != null) {
            try {
                Voice def = tts.getDefaultVoice();
                if (def != null) tts.setVoice(def);
            } catch (Throwable ignored) {
            }
            appliedVoiceName = null;
        }
    }

    private static boolean speakNowLocked(String text) {
        if (tts == null || !ttsReady) return false;
        try {
            applySpeechParamsLocked();
            List<String> chunks = splitIntoChunks(text, MAX_CHUNK_CHARS);
            if (chunks.isEmpty()) return false;
            boolean ok = false;
            for (int i = 0; i < chunks.size(); i++) {
                String utteranceId = "sk_tts_" + UUID.randomUUID();
                Bundle params = new Bundle();
                params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId);
                int queueMode = (i == 0) ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
                int rc = tts.speak(chunks.get(i), queueMode, params, utteranceId);
                if (rc == TextToSpeech.SUCCESS) {
                    ok = true;
                } else if (i == 0) {
                    speaking = false;
                    return false;
                }
            }
            if (ok) {
                speaking = true;
                lastSpeakStartMs = SystemClock.uptimeMillis();
            }
            return ok;
        } catch (Throwable t) {
            speaking = false;
            Log.e(TAG, "TTS speak failed", t);
            return false;
        }
    }

    /**
     * Splits long text into sentence/word-aligned chunks of at most {@code maxLen} characters
     * so long notes or articles stream smoothly without hitting Android's 4000-char TTS cap.
     */
    public static List<String> splitIntoChunks(String text, int maxLen) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String clean = text.trim();
        if (clean.isEmpty()) return out;
        int limit = Math.max(64, maxLen);
        int pos = 0;
        int len = clean.length();
        while (pos < len) {
            while (pos < len && Character.isWhitespace(clean.charAt(pos))) pos++;
            if (pos >= len) break;
            if (len - pos <= limit) {
                out.add(clean.substring(pos).trim());
                break;
            }
            int end = pos + limit;
            int splitAt = -1;
            int minSentence = pos + (limit / 2);
            for (int i = end - 1; i >= minSentence; i--) {
                char c = clean.charAt(i);
                if (c == '\n' || c == '.' || c == '!' || c == '?') {
                    splitAt = i + 1;
                    break;
                }
            }
            if (splitAt < 0) {
                for (int i = end - 1; i >= minSentence; i--) {
                    if (Character.isWhitespace(clean.charAt(i))) {
                        splitAt = i;
                        break;
                    }
                }
            }
            if (splitAt <= pos) splitAt = end;
            String part = clean.substring(pos, splitAt).trim();
            if (!part.isEmpty()) out.add(part);
            pos = splitAt;
        }
        return out;
    }

    /**
     * Text extraction priority:
     * 1) Selected text in the current InputConnection
     * 2) Full text of the current input field (ExtractedText, or before+after cursor fallback)
     * 3) Primary clipboard text
     */
    public static String extractTextToSpeak(InputMethodService ims) {
        if (ims == null) return null;
        InputConnection ic = ims.getCurrentInputConnection();
        String selected = null;
        String fieldText = null;
        if (ic != null) {
            try {
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null) selected = sel.toString();
            } catch (Throwable ignored) {
            }
            try {
                ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
                if (et != null && et.text != null) {
                    fieldText = et.text.toString();
                }
            } catch (Throwable ignored) {
            }
            if (fieldText == null || fieldText.trim().isEmpty()) {
                try {
                    CharSequence before = ic.getTextBeforeCursor(2048, 0);
                    CharSequence after = ic.getTextAfterCursor(2048, 0);
                    StringBuilder sb = new StringBuilder();
                    if (before != null) sb.append(before);
                    if (after != null) sb.append(after);
                    if (sb.length() > 0) fieldText = sb.toString();
                } catch (Throwable ignored) {
                }
            }
        }
        String clipboardText = readClipboardText(ims);
        return pickBestText(selected, fieldText, clipboardText);
    }

    /** Pure helper for unit-testing text extraction priority and truncation. */
    public static String pickBestText(String selected, String fieldText, String clipboardText) {
        String s = sanitizeText(selected);
        if (!s.isEmpty()) return s;
        String f = sanitizeText(fieldText);
        if (!f.isEmpty()) return f;
        String c = sanitizeText(clipboardText);
        return c.isEmpty() ? null : c;
    }

    public static String sanitizeText(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        if (trimmed.length() > MAX_TOTAL_CHARS) {
            trimmed = trimmed.substring(0, MAX_TOTAL_CHARS);
        }
        return trimmed;
    }

    /**
     * Extracts the selected word or the word directly under the cursor for MyTTS {@code ADD_STRESS}.
     */
    public static String extractWordForStress(InputMethodService ims) {
        if (ims == null) return "";
        InputConnection ic = ims.getCurrentInputConnection();
        if (ic == null) return "";
        String selected = null;
        String before = null;
        String after = null;
        try {
            CharSequence sel = ic.getSelectedText(0);
            if (sel != null) selected = sel.toString();
        } catch (Throwable ignored) {
        }
        if (selected == null || selected.trim().isEmpty()) {
            try {
                CharSequence b = ic.getTextBeforeCursor(64, 0);
                if (b != null) before = b.toString();
                CharSequence a = ic.getTextAfterCursor(64, 0);
                if (a != null) after = a.toString();
            } catch (Throwable ignored) {
            }
        }
        return extractWordFromContext(selected, before, after);
    }

    /** Pure helper for unit-testing word extraction around cursor or selection. */
    public static String extractWordFromContext(String selected, String beforeCursor, String afterCursor) {
        if (selected != null) {
            String trimmed = selected.trim();
            if (!trimmed.isEmpty()) {
                int end = 0;
                while (end < trimmed.length() && isWordChar(trimmed.charAt(end))) end++;
                if (end > 0) return trimmed.substring(0, end);
                return trimmed.split("\\s+")[0];
            }
        }
        String b = beforeCursor != null ? beforeCursor : "";
        String a = afterCursor != null ? afterCursor : "";
        int start = b.length();
        while (start > 0 && isWordChar(b.charAt(start - 1))) {
            start--;
        }
        int end = 0;
        while (end < a.length() && isWordChar(a.charAt(end))) {
            end++;
        }
        String word = b.substring(start) + a.substring(0, end);
        return word.trim();
    }

    private static boolean isWordChar(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '-' || ch == '\'' || ch == '\u0301';
    }

    private static String readClipboardText(Context ctx) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return null;
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            CharSequence cs = clip.getItemAt(0).coerceToText(ctx);
            return cs != null ? cs.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Builds the explicit MyTTS Pick Voice dialog intent. */
    public static Intent buildPickVoiceIntent() {
        return new Intent(ACTION_PICK_VOICE)
                .setPackage(MYTTS_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Builds the explicit MyTTS Add Stress dialog intent. */
    public static Intent buildAddStressIntent(String word) {
        Intent intent = new Intent(ACTION_ADD_STRESS)
                .setPackage(MYTTS_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (word != null && !word.trim().isEmpty()) {
            intent.putExtra(EXTRA_WORD, word.trim());
        }
        return intent;
    }

    /** True when the currently configured TTS engine resolves to MyTTS. */
    public static boolean isMyTtsActiveEngine(Context context) {
        if (context == null) return false;
        String mode = normalizeEngineMode(ModSettings.ttsEngine());
        String resolved = resolveTargetEnginePackage(mode, isMyTtsInstalled(context));
        return MYTTS_PACKAGE.equals(resolved);
    }

    /**
     * Opens the appropriate voice picker for the active engine:
     * - When MyTTS is active: launches MyTTS's translucent {@code PickVoiceActivity} so PocketTTS,
     *   Kokoro, Matcha, Silero, and MOSS modes can be switched directly.
     * - For any other engine (Google TTS, Vivo TTS, RHVoice): opens the built-in Material 3 picker.
     */
    public static boolean openPickVoice(Context context) {
        if (context == null) return false;
        if (isMyTtsActiveEngine(context)) {
            return openMyTtsPickVoiceDialog(context);
        }
        if (context instanceof InputMethodService) {
            showInlineVoicePicker((InputMethodService) context);
            return true;
        }
        return openMyTtsPickVoiceDialog(context);
    }

    /** Launches MyTTS's native translucent PickVoiceActivity directly (for MyTTS model switching). */
    public static boolean openMyTtsPickVoiceDialog(Context context) {
        if (context == null) return false;
        if (!isMyTtsInstalled(context)) {
            showToast(context, I18n.tr(
                    "Установите MyTTS для выбора его голосов",
                    "Install MyTTS to pick MyTTS voices",
                    "Instala MyTTS para elegir sus voces"));
            return false;
        }
        try {
            context.startActivity(buildPickVoiceIntent());
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to open MyTTS PickVoiceActivity", t);
            showToast(context, I18n.tr(
                    "Не удалось открыть выбор голоса MyTTS",
                    "Could not open MyTTS voice picker",
                    "No se pudo abrir el selector de voz MyTTS"));
            return false;
        }
    }

    public static boolean openAddStress(InputMethodService ims) {
        if (ims == null) return false;
        String word = extractWordForStress(ims);
        if (word == null || word.trim().isEmpty()) {
            showToast(ims, I18n.tr(
                    "Поставьте курсор на слово или выделите его для ударения",
                    "Place cursor on a word or select it to add stress",
                    "Coloca el cursor en una palabra o selecciónala"));
            return false;
        }
        return openAddStress(ims, word);
    }

    public static boolean openAddStress(Context context, String word) {
        if (context == null) return false;
        if (!isMyTtsInstalled(context)) {
            showToast(context, I18n.tr(
                    "Установите MyTTS для словаря ударений",
                    "Install MyTTS to edit stress dictionary",
                    "Instala MyTTS para el diccionario de acentos"));
            return false;
        }
        String cleanWord = extractWordFromContext(word, "", "");
        if (cleanWord.isEmpty()) {
            showToast(context, I18n.tr(
                    "Введите одно слово без пробелов",
                    "Enter a single word without spaces",
                    "Introduce una sola palabra sin espacios"));
            return false;
        }
        try {
            context.startActivity(buildAddStressIntent(cleanWord));
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to open MyTTS AddStressActivity", t);
            showToast(context, I18n.tr(
                    "Не удалось открыть ударения MyTTS",
                    "Could not open MyTTS stress dialog",
                    "No se pudo abrir el diálogo de acentos MyTTS"));
            return false;
        }
    }

    public static boolean openMyTtsApp(Context context) {
        if (context == null) return false;
        if (!isMyTtsInstalled(context)) {
            showToast(context, I18n.tr(
                    "Приложение MyTTS не установлено",
                    "MyTTS app is not installed",
                    "La app MyTTS no está instalada"));
            return false;
        }
        try {
            PackageManager pm = context.getPackageManager();
            Intent intent = pm != null ? pm.getLaunchIntentForPackage(MYTTS_PACKAGE) : null;
            if (intent == null) {
                intent = new Intent(Intent.ACTION_MAIN);
                intent.setComponent(new ComponentName(MYTTS_PACKAGE, MYTTS_SETUP_ACTIVITY));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to open MyTTS app", t);
            showToast(context, I18n.tr(
                    "Не удалось открыть MyTTS",
                    "Could not open MyTTS",
                    "No se pudo abrir MyTTS"));
            return false;
        }
    }

    /**
     * Shows a compact Material 3 inline quick-action menu inside the IME {@code inputArea}.
     */
    public static void showQuickMenu(InputMethodService ims) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                Dialog dlg = ims.getWindow();
                if (dlg == null || dlg.getWindow() == null) return;
                ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                if (inputArea == null) return;

                dismissQuickMenu(inputArea);

                boolean dark = ModUiStyle.isDark(ims);
                int accent = ModUiStyle.accentColor(ims);
                int sheetBg = dark ? Color.parseColor("#181C24") : Color.parseColor("#F5F7FC");
                int sheetStroke = dark ? Color.parseColor("#2B3140") : Color.parseColor("#D5DCEB");
                int itemBg = dark ? Color.parseColor("#232836") : Color.parseColor("#FFFFFF");
                int itemStroke = dark ? Color.parseColor("#32394A") : Color.parseColor("#DCE3F0");
                int textPrimary = ModUiStyle.primaryTextColor(ims);

                FrameLayout scrim = new FrameLayout(ims);
                scrim.setTag(MENU_OVERLAY_TAG);
                scrim.setBackgroundColor(dark ? 0xA6000000 : 0x73000000);
                scrim.setClickable(true);
                scrim.setFocusable(true);
                scrim.setOnClickListener(v -> dismissQuickMenu(inputArea));

                LinearLayout card = new LinearLayout(ims);
                card.setOrientation(LinearLayout.VERTICAL);
                int padH = dp(ims, 14);
                int padV = dp(ims, 12);
                card.setPadding(padH, padV, padH, padV);
                card.setBackground(ModUiStyle.roundedRect(sheetBg, dp(ims, 20), dp(ims, 1), sheetStroke));
                card.setClickable(true);

                boolean myTts = isMyTtsInstalled(ims);
                TextView title = new TextView(ims);
                title.setText(I18n.tr("Озвучка текста · ", "Text-to-Speech · ", "Texto a voz · ")
                        + activeEngineBadgeLabel(ims));
                title.setTextColor(accent);
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setPadding(dp(ims, 4), 0, dp(ims, 4), dp(ims, 8));
                card.addView(title);

                String speakLabel = isSpeaking()
                        ? I18n.tr("Остановить озвучку", "Stop speaking", "Detener lectura")
                        : I18n.tr("Озвучить текст", "Speak text", "Leer texto");
                addMenuRow(ims, card, speakLabel, itemBg, itemStroke, textPrimary, () -> {
                    dismissQuickMenu(inputArea);
                    speakOrStop(ims);
                });
                boolean myTtsActive = isMyTtsActiveEngine(ims);
                if (myTtsActive) {
                    addMenuRow(ims, card,
                            I18n.tr("Выбрать голос / режим MyTTS", "Pick MyTTS voice / mode", "Elegir voz / modo MyTTS"),
                            itemBg, itemStroke, textPrimary,
                            () -> {
                                dismissQuickMenu(inputArea);
                                openMyTtsPickVoiceDialog(ims);
                            });
                } else {
                    addMenuRow(ims, card,
                            I18n.tr("Выбрать голос (Material 3)", "Pick voice (Material 3)", "Elegir voz (Material 3)"),
                            itemBg, itemStroke, textPrimary,
                            () -> showInlineVoicePicker(ims));
                }
                addMenuRow(ims, card,
                        I18n.tr("Настройки озвучки (движок, скорость, тон)", "TTS settings (engine, rate, pitch)", "Ajustes TTS (motor, velocidad, tono)"),
                        itemBg, itemStroke, textPrimary,
                        () -> {
                            dismissQuickMenu(inputArea);
                            try {
                                Intent i = ModsSettingsScreen.ttsIntent(ims);
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                ims.startActivity(i);
                            } catch (Throwable ignored) {
                            }
                        });
                if (myTts) {
                    addMenuRow(ims, card,
                            I18n.tr("Добавить ударение (MyTTS)", "Add word stress (MyTTS)", "Añadir acento (MyTTS)"),
                            itemBg, itemStroke, textPrimary,
                            () -> {
                                dismissQuickMenu(inputArea);
                                openAddStress(ims);
                            });
                }

                FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cardLp.gravity = Gravity.CENTER;
                int margin = dp(ims, 16);
                cardLp.setMargins(margin, dp(ims, 8), margin, dp(ims, 8));
                scrim.addView(card, cardLp);

                inputArea.addView(scrim, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } catch (Throwable t) {
                Log.e(TAG, "Failed to show TTS quick menu", t);
            }
        });
    }

    /**
     * Shows a Material 3 voice selector right inside the IME {@code inputArea} populated from
     * the active TTS engine's {@code getVoices()} (works with Google TTS, Vivo TTS, MyTTS, etc.).
     */
    public static void showInlineVoicePicker(InputMethodService ims) {
        if (ims == null) return;
        MAIN.post(() -> {
            try {
                Dialog dlg = ims.getWindow();
                if (dlg == null || dlg.getWindow() == null) return;
                ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                if (inputArea == null) return;

                dismissQuickMenu(inputArea);

                boolean dark = ModUiStyle.isDark(ims);
                int accent = ModUiStyle.accentColor(ims);
                int sheetBg = dark ? Color.parseColor("#181C24") : Color.parseColor("#F5F7FC");
                int sheetStroke = dark ? Color.parseColor("#2B3140") : Color.parseColor("#D5DCEB");
                int itemBg = dark ? Color.parseColor("#232836") : Color.parseColor("#FFFFFF");
                int itemStroke = dark ? Color.parseColor("#32394A") : Color.parseColor("#DCE3F0");
                int textPrimary = ModUiStyle.primaryTextColor(ims);
                int textSecondary = ModUiStyle.secondaryTextColor(ims);

                FrameLayout scrim = new FrameLayout(ims);
                scrim.setTag(MENU_OVERLAY_TAG);
                scrim.setBackgroundColor(dark ? 0xB8000000 : 0x80000000);
                scrim.setClickable(true);
                scrim.setFocusable(true);
                scrim.setOnClickListener(v -> dismissQuickMenu(inputArea));

                LinearLayout card = new LinearLayout(ims);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(ims, 14), dp(ims, 12), dp(ims, 14), dp(ims, 12));
                card.setBackground(ModUiStyle.roundedRect(sheetBg, dp(ims, 20), dp(ims, 1), sheetStroke));
                card.setClickable(true);

                TextView title = new TextView(ims);
                title.setText(I18n.tr("Выбор голоса · ", "Pick voice · ", "Elegir voz · ")
                        + activeEngineBadgeLabel(ims));
                title.setTextColor(accent);
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setPadding(dp(ims, 4), 0, dp(ims, 4), dp(ims, 8));
                card.addView(title);

                ScrollView scroll = new ScrollView(ims);
                LinearLayout list = new LinearLayout(ims);
                list.setOrientation(LinearLayout.VERTICAL);

                TextView loading = new TextView(ims);
                loading.setText(I18n.tr("Загрузка списка голосов…", "Loading voices…", "Cargando voces…"));
                loading.setTextColor(textSecondary);
                loading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                loading.setPadding(dp(ims, 8), dp(ims, 12), dp(ims, 8), dp(ims, 12));
                list.addView(loading);

                scroll.addView(list);
                card.addView(scroll, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(ims, 210)));

                FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
                int margin = dp(ims, 16);
                cardLp.setMargins(margin, dp(ims, 8), margin, dp(ims, 8));
                scrim.addView(card, cardLp);
                inputArea.addView(scrim, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                String currentVoice = ModSettings.ttsVoiceName();
                loadAvailableVoices(ims, voices -> {
                    if (scrim.getParent() == null) return;
                    list.removeAllViews();

                    String defLabel = (currentVoice.isEmpty() ? "✓ " : "")
                            + I18n.tr("По умолчанию движка", "Engine default", "Predeterminada del motor");
                    addMenuRow(ims, list, defLabel,
                            currentVoice.isEmpty() ? accent : itemBg,
                            currentVoice.isEmpty() ? accent : itemStroke,
                            currentVoice.isEmpty() ? ModUiStyle.onColor(accent) : textPrimary,
                            () -> {
                                ModSettings.preferences(ims).edit().putString(ModSettings.TTS_VOICE_NAME, "").apply();
                                dismissQuickMenu(inputArea);
                                showToast(ims, I18n.tr("Голос: по умолчанию", "Voice: engine default", "Voz: predeterminada"));
                            });

                    if (voices.isEmpty()) {
                        TextView empty = new TextView(ims);
                        empty.setText(I18n.tr(
                                "Движок не вернул список голосов (используется голос по умолчанию).",
                                "Engine did not expose a voice list (using default voice).",
                                "El motor no expuso lista de voces (se usará la predeterminada)."));
                        empty.setTextColor(textSecondary);
                        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                        empty.setPadding(dp(ims, 6), dp(ims, 10), dp(ims, 6), dp(ims, 6));
                        list.addView(empty);
                        if (isMyTtsInstalled(ims)) {
                            addMenuRow(ims, list,
                                    I18n.tr("Открыть выбор моделей MyTTS…", "Open MyTTS model picker…", "Abrir selector MyTTS…"),
                                    itemBg, itemStroke, textPrimary,
                                    () -> {
                                        dismissQuickMenu(inputArea);
                                        openMyTtsPickVoiceDialog(ims);
                                    });
                        }
                        return;
                    }

                    int limit = Math.min(voices.size(), 40);
                    for (int i = 0; i < limit; i++) {
                        VoiceEntry v = voices.get(i);
                        boolean active = v.name.equals(currentVoice);
                        String badge = v.offline
                                ? I18n.tr("офлайн", "offline", "sin red")
                                : I18n.tr("онлайн", "online", "en línea");
                        String rowText = (active ? "✓ " : "") + v.displayName + " (" + badge + ")";
                        addMenuRow(ims, list, rowText,
                                active ? accent : itemBg,
                                active ? accent : itemStroke,
                                active ? ModUiStyle.onColor(accent) : textPrimary,
                                () -> {
                                    ModSettings.preferences(ims).edit().putString(ModSettings.TTS_VOICE_NAME, v.name).apply();
                                    dismissQuickMenu(inputArea);
                                    showToast(ims, v.displayName);
                                });
                    }
                });
            } catch (Throwable t) {
                Log.e(TAG, "Failed to show inline voice picker", t);
            }
        });
    }

    private static void dismissQuickMenu(ViewGroup inputArea) {
        if (inputArea == null) return;
        View existing = inputArea.findViewWithTag(MENU_OVERLAY_TAG);
        if (existing != null) {
            inputArea.removeView(existing);
        }
    }

    private static void addMenuRow(Context ctx, LinearLayout parent, String text,
                                   int fillColor, int strokeColor, int textColor, Runnable action) {
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));
        btn.setBackground(ModUiStyle.roundedRect(fillColor, dp(ctx, 13), dp(ctx, 1), strokeColor));
        btn.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 6);
        parent.addView(btn, lp);
    }

    private static void showToast(Context ctx, String msg) {
        if (ctx == null || msg == null) return;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        MAIN.post(() -> {
            try {
                Toast.makeText(app, msg, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        });
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }
}
