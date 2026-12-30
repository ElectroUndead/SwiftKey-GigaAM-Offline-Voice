package app.morphe.extension.swiftkey.mods.tts;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.util.UUID;

/**
 * Bridge between SwiftKey Reborn and Android TextToSpeech / MyTTS
 * ({@code com.andreykamd.mykeyboard.tts}).
 *
 * <p>Supports headless speech synthesis (preferring MyTTS when installed, with automatic
 * fallback to the system TTS engine), plus launching MyTTS translucent helper dialogs
 * ({@code PICK_VOICE}, {@code ADD_STRESS}) and settings.</p>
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

    private static final int MAX_SPEAK_CHARS = 4000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Object LOCK = new Object();
    private static TextToSpeech tts;
    private static boolean ttsReady = false;
    private static boolean ttsInitializing = false;
    private static String boundEngineKey = null; // "" for system default, or package name
    private static boolean allowFallbackOnError = false;
    private static String pendingText = null;
    private static volatile boolean speaking = false;

    private TtsBridge() {}

    public static String normalizeEngineMode(String mode) {
        if (ENGINE_MYTTS.equals(mode)) return ENGINE_MYTTS;
        if (ENGINE_SYSTEM.equals(mode)) return ENGINE_SYSTEM;
        return ENGINE_AUTO;
    }

    public static boolean isMyTtsInstalled(Context context) {
        if (context == null) return false;
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) return false;
            pm.getPackageInfo(MYTTS_PACKAGE, 0);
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
        return myTtsInstalled ? MYTTS_PACKAGE : null;
    }

    public static boolean isSpeaking() {
        synchronized (LOCK) {
            if (speaking) return true;
            if (tts != null && ttsReady) {
                try {
                    return tts.isSpeaking();
                } catch (Throwable ignored) {
                }
            }
            return false;
        }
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

    /** Speaks an arbitrary text string using the configured engine (useful for test button). */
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
                    "MyTTS не установлен — переключите движок на Авто или Системный",
                    "MyTTS is not installed — switch engine to Auto or System",
                    "MyTTS no está instalado: cambia el motor a Auto o Sistema"));
            return false;
        }

        String targetEngine = resolveTargetEnginePackage(mode, hasMyTts);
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
        speaking = false;
        ttsReady = false;
        ttsInitializing = false;
        boundEngineKey = null;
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
                showToast(appCtx, I18n.tr(
                        "Ошибка запуска TTS",
                        "Failed to start TTS",
                        "Error al iniciar TTS"));
            }
        }
    }

    private static void onTtsInit(Context appCtx, String requestedKey, int status) {
        String textToSpeak = null;
        synchronized (LOCK) {
            if (!requestedKey.equals(boundEngineKey) || tts == null) {
                return;
            }
            ttsInitializing = false;
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                attachProgressListenerLocked(tts);
                textToSpeak = pendingText;
                pendingText = null;
                if (textToSpeak != null && !textToSpeak.isEmpty()) {
                    speakNowLocked(textToSpeak);
                }
                return;
            }
            Log.w(TAG, "TTS init failed for engine=" + requestedKey + " status=" + status);
            String savedPending = pendingText;
            boolean fallback = allowFallbackOnError && !requestedKey.isEmpty();
            shutdownLocked();
            if (fallback) {
                pendingText = savedPending;
                allowFallbackOnError = false;
                initLocked(appCtx, null);
                return;
            }
        }
        showToast(appCtx, I18n.tr(
                "Не удалось подключиться к TTS-движку",
                "Could not connect to TTS engine",
                "No se pudo conectar al motor TTS"));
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

    private static boolean speakNowLocked(String text) {
        if (tts == null || !ttsReady) return false;
        try {
            String utteranceId = "sk_tts_" + UUID.randomUUID();
            Bundle params = new Bundle();
            params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId);
            int rc = tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId);
            if (rc == TextToSpeech.SUCCESS) {
                speaking = true;
                return true;
            }
            speaking = false;
            return false;
        } catch (Throwable t) {
            speaking = false;
            Log.e(TAG, "TTS speak failed", t);
            return false;
        }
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
        if (trimmed.length() > MAX_SPEAK_CHARS) {
            trimmed = trimmed.substring(0, MAX_SPEAK_CHARS);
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

    public static boolean openPickVoice(Context context) {
        if (context == null) return false;
        if (!isMyTtsInstalled(context)) {
            showToast(context, I18n.tr(
                    "Установите MyTTS для выбора голоса",
                    "Install MyTTS to pick a voice",
                    "Instala MyTTS para elegir una voz"));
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
        return openAddStress(ims, extractWordForStress(ims));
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
        try {
            context.startActivity(buildAddStressIntent(word));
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
     * Shows a compact inline quick-action menu inside the IME {@code inputArea} so it works
     * reliably on all Android versions without requiring an Activity token.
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
                title.setText(myTts
                        ? I18n.tr("Озвучка (MyTTS)", "Read aloud (MyTTS)", "Lectura (MyTTS)")
                        : I18n.tr("Озвучка (TTS)", "Read aloud (TTS)", "Lectura (TTS)"));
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
                if (myTts) {
                    addMenuRow(ims, card,
                            I18n.tr("Выбрать голос MyTTS", "Pick MyTTS voice", "Elegir voz MyTTS"),
                            itemBg, itemStroke, textPrimary,
                            () -> {
                                dismissQuickMenu(inputArea);
                                openPickVoice(ims);
                            });
                    addMenuRow(ims, card,
                            I18n.tr("Добавить ударение (слово)", "Add word stress (MyTTS)", "Añadir acento (MyTTS)"),
                            itemBg, itemStroke, textPrimary,
                            () -> {
                                dismissQuickMenu(inputArea);
                                openAddStress(ims);
                            });
                    addMenuRow(ims, card,
                            I18n.tr("Открыть настройки MyTTS", "Open MyTTS settings", "Abrir ajustes MyTTS"),
                            itemBg, itemStroke, textPrimary,
                            () -> {
                                dismissQuickMenu(inputArea);
                                openMyTtsApp(ims);
                            });
                }

                FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cardLp.gravity = Gravity.CENTER;
                int margin = dp(ims, 18);
                cardLp.setMargins(margin, dp(ims, 8), margin, dp(ims, 8));
                scrim.addView(card, cardLp);

                inputArea.addView(scrim, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } catch (Throwable t) {
                Log.e(TAG, "Failed to show TTS quick menu", t);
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
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btn.setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 11));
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
