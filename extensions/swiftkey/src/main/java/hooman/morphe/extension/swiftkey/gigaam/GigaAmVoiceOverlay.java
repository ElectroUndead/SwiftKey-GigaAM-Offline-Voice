package hooman.morphe.extension.swiftkey.gigaam;

import android.Manifest;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.mods.settings.ModJournal;

/**
 * Built-in IME dictation overlay for SwiftKey (ported from Gboard GigaAM modal):
 * - Mounts directly inside SwiftKey's inputArea (zero focus loss, no external Activity).
 * - Single owner of InputConnection commits -> eliminates double-insertion races.
 * - Direct AudioRecord capture -> supports long dictation without SwiftKey's native timeout.
 * - Supports ONNX, GGUF, Ukrainian ONNX, and Cloud ASR in both Streaming and After-Stop modes.
 * - Triggered from toolbar mic button OR right-side spacebar long-press.
 */
public final class GigaAmVoiceOverlay {
    private static final String TAG = "SwiftKeyGigaAM";
    private static final String OVERLAY_TAG = "swiftkey_gigaam_voice_overlay";
    private static final int SAMPLE_RATE = 16000;
    private static final long CHUNK_FLUSH_SILENCE_MS = 1800L;
    private static final int CHUNK_MAX_BYTES = 15 * SAMPLE_RATE * 2;
    private static final long IDLE_PROMPT_SILENCE_MS = 10000L;
    private static final long MAX_RECORD_MS = 600000L;
    private static final long STREAM_INTERVAL_MS = 1200L;
    private static final int TINYASR_PUSH_BYTES = 6400; // 200 ms at 16 kHz PCM16
    private static final int TINYASR_LID_MAX_BYTES = 51200; // ~1.6 s max initial probe buffer
    private static final int TINYASR_COALESCE_MAX_BYTES = 32000; // ~1.0 s max coalesced push if PARTIAL_EXEC lags
    private static final long SPACEBAR_HOLD_MS = 320L;

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static final ExecutorService SESSION_EXEC = Executors.newSingleThreadExecutor();
    private static final ExecutorService PARTIAL_EXEC = Executors.newSingleThreadExecutor();

    private static volatile boolean visible = false;
    private static volatile WeakReference<View> overlayRef = new WeakReference<>(null);
    private static volatile WeakReference<InputMethodService> imsRef = new WeakReference<>(null);
    private static final java.util.List<WeakReference<View>> BLURRED_BACKDROP_VIEWS = new java.util.ArrayList<>();
    private static volatile TextView statusTv;
    private static volatile TextView timerTv;
    private static volatile TextView enginePillTv;
    private static volatile TextView modePillTv;
    private static volatile TextView multiLangBtnTv;
    private static volatile FrameLayout pauseBtnBox;
    private static volatile PausePlayIconView pauseIconView;
    private static volatile WaveformView waveformView;
    private static volatile VoiceOverlayIndicator.LiveIndicatorView liveIndicatorView;
    private static volatile VoiceOverlayIndicator.AuroraEdgeView auroraEdgeView;
    private static volatile String activeEngine = GigaAmVoiceConfig.ENGINE_GIGAAM;
    private static volatile VoiceOverlayLayout activeLayout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
    private static volatile boolean editingLayout = false;
    private static volatile boolean previewingLayout = false;
    private static volatile int activeEditorTab = 0;
    private static volatile boolean draggingHandle = false;
    private static volatile WeakReference<View> layoutListenerTargetRef = new WeakReference<>(null);
    private static volatile View.OnLayoutChangeListener activeLayoutChangeListener = null;
    private static volatile Runnable pendingRelayoutRunnable = null;
    private static volatile long lastPunctTapMs = 0L;
    private static volatile int punctCycleIdx = 0;
    private static volatile String detectedTinyAsrLang = "";
    private static volatile boolean showOnboardingHintThisSession = false;
    private static volatile String undoClearedText = "";
    private static volatile long undoClearedAtMs = 0L;
    private static volatile boolean undoBannerActive = false;
    private static Runnable undoExpireRunnable = null;

    private static final AtomicBoolean recording = new AtomicBoolean(false);
    private static final AtomicBoolean paused = new AtomicBoolean(false);
    private static final AtomicBoolean cancelled = new AtomicBoolean(false);
    private static final AtomicBoolean sendAfterCommit = new AtomicBoolean(false);
    private static final AtomicBoolean partialBusy = new AtomicBoolean(false);
    private static final AtomicInteger sessionSeq = new AtomicInteger(0);
    private static final AtomicInteger activeChunkEpoch = new AtomicInteger(0);
    private static final AtomicBoolean resetAudioRequested = new AtomicBoolean(false);
    private static final AtomicBoolean flushOnPauseRequested = new AtomicBoolean(false);
    private static final AtomicInteger sessionCommittedChars = new AtomicInteger(0);
    private static volatile long sessionStartMs = 0L;
    private static volatile long pausedAccumMs = 0L;
    private static volatile long pauseStartedMs = 0L;

    // Right-side spacebar long-press gesture tracking
    private static boolean trackingSpaceRight = false;
    private static float spaceDownX = 0f;
    private static float spaceDownY = 0f;
    private static Runnable spaceHoldRunnable = null;

    private static final Runnable TIMER_TICK = new Runnable() {
        @Override
        public void run() {
            if (!visible || !recording.get()) return;
            if (!paused.get()) {
                long elapsed = Math.max(0L, System.currentTimeMillis() - sessionStartMs - pausedAccumMs);
                long sec = elapsed / 1000L;
                TextView tv = timerTv;
                if (tv != null) {
                    tv.setText(String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L));
                }
            }
            HANDLER.postDelayed(this, 500L);
        }
    };

    private GigaAmVoiceOverlay() {}

    public static boolean isVisible() {
        View v = overlayRef.get();
        return visible && v != null && v.getParent() != null && v.getVisibility() == View.VISIBLE;
    }

    public static boolean isRecording() {
        return recording.get();
    }

    public static boolean toggle(InputMethodService ims) {
        if (ims == null) return false;
        if (isVisible()) {
            if (recording.get()) {
                stopAndCommit();
            } else {
                cancelAndHide();
            }
            return true;
        }
        return start(ims);
    }

    public static boolean start(InputMethodService ims) {
        if (ims == null) return false;
        Context ctx = ims.getApplicationContext();
        if (!GigaAmVoiceConfig.isCustomEngineSelected(ctx)) {
            return false;
        }
        if (!GigaAmVoiceConfig.isSelectedModelReady(ctx)) {
            GigaAmVoiceHook.notifyModelNotReadyIfNeeded(ctx);
            return false;
        }
        if (ims.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ModJournal.record(ModJournal.Event.VOICE_ERROR, "missing_record_audio_permission");
            return false;
        }
        final int mySession = sessionSeq.incrementAndGet();
        imsRef = new WeakReference<>(ims);
        visible = true;
        recording.set(true);
        paused.set(false);
        cancelled.set(false);
        sendAfterCommit.set(false);
        editingLayout = false;
        previewingLayout = false;
        partialBusy.set(false);
        sessionCommittedChars.set(0);
        sessionStartMs = System.currentTimeMillis();
        pausedAccumMs = 0L;
        pauseStartedMs = 0L;
        detectedTinyAsrLang = "";
        undoClearedText = "";
        undoClearedAtMs = 0L;
        clearUndoBannerState();
        if (!GigaAmVoiceConfig.isPanelHintSeen(ctx)) {
            showOnboardingHintThisSession = true;
            GigaAmVoiceConfig.setPanelHintSeen(ctx, true);
        } else {
            showOnboardingHintThisSession = false;
        }

        HANDLER.post(() -> {
            showUi(ims);
            HANDLER.removeCallbacks(TIMER_TICK);
            HANDLER.postDelayed(TIMER_TICK, 500L);
        });

        SESSION_EXEC.execute(() -> runSession(ims, mySession));
        return true;
    }

    public static void togglePause() {
        if (!recording.get()) return;
        boolean nowPaused = !paused.get();
        if (nowPaused) {
            pauseStartedMs = System.currentTimeMillis();
            paused.set(true);
            // In streaming mode, lock in any already-streamed partial so nothing duplicates on resume.
            // For native TinyASR streaming, flush via nativeSessionFinish() so beam punctuation runs cleanly.
            InputMethodService ims = imsRef.get();
            boolean isStreaming = ims != null
                    && !GigaAmVoiceConfig.isCloudEngine(activeEngine)
                    && GigaAmVoiceConfig.isStreamingMode(ims);
            if (isStreaming && !GigaAmVoiceConfig.ENGINE_TINYASR.equals(activeEngine)) {
                int promoted = GigaAmVoiceHook.consumeStreamingPartialLengthSync();
                if (promoted > 0) {
                    sessionCommittedChars.addAndGet(promoted);
                    activeChunkEpoch.incrementAndGet();
                    resetAudioRequested.set(true);
                } else {
                    // Flush any buffered speech that streaming hasn't decoded yet
                    flushOnPauseRequested.set(true);
                }
            } else {
                flushOnPauseRequested.set(true);
            }
            Log.i(TAG, "VoiceOverlay: paused");
        } else {
            if (pauseStartedMs > 0L) {
                pausedAccumMs += Math.max(0L, System.currentTimeMillis() - pauseStartedMs);
                pauseStartedMs = 0L;
            }
            paused.set(false);
            Log.i(TAG, "VoiceOverlay: resumed");
        }
        final boolean isPaused = nowPaused;
        HANDLER.post(() -> {
            InputMethodService curIms = imsRef.get();
            boolean dark = curIms != null && (curIms.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            VoiceOverlayLayout layout = activeLayout != null
                    ? activeLayout : VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
            VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(dark, layout);
            FrameLayout box = pauseBtnBox;
            if (box != null) {
                box.setBackground(VoiceOverlayEditor.makeOvalPressBg(
                        isPaused ? pal.done : pal.accent, pal.ripple));
            }
            PausePlayIconView iv = pauseIconView;
            if (iv != null) {
                iv.setIconColor(isPaused ? pal.doneFg : pal.accentFg);
                iv.setPaused(isPaused);
            }
            VoiceOverlayIndicator.LiveIndicatorView ind = liveIndicatorView;
            if (ind != null) {
                ind.setPaused(isPaused);
            }
            VoiceOverlayIndicator.AuroraEdgeView aur = auroraEdgeView;
            if (aur != null) {
                aur.setPaused(isPaused);
            }
            WaveformView wv = waveformView;
            if (wv != null) {
                wv.setPaused(isPaused);
            }
            TextView st = statusTv;
            if (st != null) {
                setStatusTextSafe(curIms, st, isPaused
                        ? I18n.tr("На паузе", "Paused", "En pausa")
                        : I18n.tr("Слушаю дальше…", "Listening…", "Escuchando…"));
            }
            TextView tm = timerTv;
            if (tm != null) {
                tm.setTextColor(isPaused ? pal.sub : pal.accent);
            }
        });
    }

    public static void stopAndCommit() {
        paused.set(false);
        if (recording.compareAndSet(true, false)) {
            Log.i(TAG, "VoiceOverlay: stopAndCommit requested");
            HANDLER.removeCallbacks(TIMER_TICK);
            HANDLER.post(() -> {
                TextView st = statusTv;
                if (st != null) {
                    setStatusTextSafe(imsRef.get(), st, I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
                }
            });
        }
    }

    public static void cancelAndHide() {
        Log.i(TAG, "VoiceOverlay: cancelAndHide");
        cancelled.set(true);
        recording.set(false);
        paused.set(false);
        sessionSeq.incrementAndGet();
        HANDLER.removeCallbacks(TIMER_TICK);
        GigaAmVoiceHook.setComposingDirect("");
        InputMethodService ims = imsRef.get();
        hide(ims);
    }

    /** Called when the IME rebinds / hides: stops any active recording so dictation never leaks invisibly. */
    public static void cancelAndHideForIms(InputMethodService ims) {
        if (recording.get() || visible) {
            Log.i(TAG, "VoiceOverlay: cancelAndHideForIms (stopping active session)");
            cancelled.set(true);
            recording.set(false);
            paused.set(false);
            sessionSeq.incrementAndGet();
            HANDLER.removeCallbacks(TIMER_TICK);
            // Preserve any text already streamed into the field (e.g. user tapped Android's
            // landscape ExtractView "Done" button or hid the keyboard); only clear composing state.
            GigaAmVoiceHook.finishComposingOnStart();
        }
        hide(ims);
    }

    private static void hideIfSession(InputMethodService ims, int mySession) {
        if (sessionSeq.get() == mySession) {
            boolean shouldSend = !cancelled.get() && sendAfterCommit.getAndSet(false);
            hide(ims);
            if (shouldSend && ims != null) {
                HANDLER.postDelayed(() -> performSendEditorAction(ims), 80L);
            }
        }
    }

    public static void hide(InputMethodService ims) {
        visible = false;
        editingLayout = false;
        previewingLayout = false;
        draggingHandle = false;
        sendAfterCommit.set(false);
        detectedTinyAsrLang = "";
        showOnboardingHintThisSession = false;
        undoClearedText = "";
        undoClearedAtMs = 0L;
        clearUndoBannerState();
        HANDLER.removeCallbacks(TIMER_TICK);
        clearSpacebarTracking();
        HANDLER.post(() -> {
            try {
                detachLayoutChangeListener();
                View prev = overlayRef.get();
                if (prev != null && prev.getParent() instanceof ViewGroup) {
                    ViewGroup parent = (ViewGroup) prev.getParent();
                    try { TransitionManager.endTransitions(parent); } catch (Throwable ignored) {}
                    parent.removeView(prev);
                    clearBackdropBlur(ims, parent);
                }
                if (ims != null) {
                    Dialog dlg = ims.getWindow();
                    if (dlg != null && dlg.getWindow() != null) {
                        ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                        if (inputArea != null) {
                            View tagged = inputArea.findViewWithTag(OVERLAY_TAG);
                            if (tagged != null) inputArea.removeView(tagged);
                            clearBackdropBlur(ims, inputArea);
                        }
                    }
                }
                clearBackdropBlur(ims, null);
            } catch (Throwable ignored) {
            } finally {
                overlayRef = new WeakReference<>(null);
                statusTv = null;
                timerTv = null;
                enginePillTv = null;
                modePillTv = null;
                multiLangBtnTv = null;
                pauseBtnBox = null;
                pauseIconView = null;
                waveformView = null;
                liveIndicatorView = null;
                auroraEdgeView = null;
            }
        });
    }

    private static final int[] SPACE_LOC_BUF = new int[2];
    private static int cachedKeyboardFrameId = -1;
    private static int[] cachedContentFrameIds;

    /**
     * Detects a long-press on the right half of the spacebar to start voice dictation
     * cleanly without interfering with normal spaces, cursor sliding, or swipe-down TextEditOverlay.
     */
    public static boolean handleSpacebarTouch(InputMethodService ims, Window win, MotionEvent ev) {
        if (ims == null || win == null || ev == null) return false;
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            if (!trackingSpaceRight) return false;
            float density = ims.getResources().getDisplayMetrics().density;
            float dx = ev.getRawX() - spaceDownX;
            float dy = ev.getRawY() - spaceDownY;
            float maxSlop = 18f * density;
            if (Math.hypot(dx, dy) > maxSlop) {
                clearSpacebarTracking();
            }
            return false;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (trackingSpaceRight) clearSpacebarTracking();
            return false;
        }
        if (action != MotionEvent.ACTION_DOWN) {
            return false;
        }
        if (isVisible()) {
            clearSpacebarTracking();
            return false;
        }
        Context ctx = ims.getApplicationContext();
        if (!GigaAmVoiceConfig.isVoiceOverlayEnabled(ctx)
                || !GigaAmVoiceConfig.isSpacebarRightVoiceEnabled(ctx)
                || !GigaAmVoiceConfig.isCustomEngineSelected(ctx)) {
            clearSpacebarTracking();
            return false;
        }

        clearSpacebarTracking();
        View inputArea = win.getDecorView().findViewById(android.R.id.inputArea);
        if (inputArea == null || inputArea.getWidth() <= 0 || inputArea.getHeight() <= 0) {
            return false;
        }
        View target = findKeyboardContentFrame(ims, inputArea);
        if (target == null || target.getWidth() <= 0 || target.getHeight() <= 0) {
            target = findKeyboardFrame(ims, inputArea);
        }
        boolean isKeyFrame = target != null && target.getWidth() > 0 && target.getHeight() > 0;
        if (!isKeyFrame) {
            target = inputArea;
        }
        target.getLocationOnScreen(SPACE_LOC_BUF);
        float rx = ev.getRawX() - SPACE_LOC_BUF[0];
        float ry = ev.getRawY() - SPACE_LOC_BUF[1];
        int w = target.getWidth();
        int h = target.getHeight();
        float density = ims.getResources().getDisplayMetrics().density;
        // keyboard_frame already sits above the nav bar on Android 15-17; only inputArea needs nav bar inset subtracted
        int bottomInset = isKeyFrame ? target.getPaddingBottom() : resolveBottomInset(target);
        float kbdBottom = Math.max(0f, h - bottomInset);
        // Scale spacebar row band proportionally so it tracks both 0.6x compact and 2.1x tall keyboards
        float spaceRowHeight = Math.max(44f * density, Math.min(124f * density, kbdBottom * 0.25f));
        float spaceTop = Math.max(kbdBottom - spaceRowHeight, kbdBottom * 0.75f);

        // Right half of spacebar (or right-side spacebar on split/thumb tablet layouts >= 540dp)
        boolean inRightSpaceX = (rx >= w * 0.48f && rx <= w * 0.66f)
                || (w >= 540f * density && rx >= w * 0.59f && rx <= w * 0.78f);
        boolean inSpaceY = ry >= spaceTop && ry <= kbdBottom;
        if (!inRightSpaceX || !inSpaceY) {
            return false;
        }
        if (!GigaAmVoiceConfig.isSelectedModelReadyCached(ctx)) {
            return false;
        }
        if (ims.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }

        trackingSpaceRight = true;
        spaceDownX = ev.getRawX();
        spaceDownY = ev.getRawY();
        final MotionEvent cancelTemplate = MotionEvent.obtain(ev);
        spaceHoldRunnable = () -> {
            if (!trackingSpaceRight) {
                cancelTemplate.recycle();
                return;
            }
            trackingSpaceRight = false;
            spaceHoldRunnable = null;
            try {
                cancelTemplate.setAction(MotionEvent.ACTION_CANCEL);
                win.superDispatchTouchEvent(cancelTemplate);
            } catch (Throwable ignored) {
            } finally {
                cancelTemplate.recycle();
            }
            try {
                win.getDecorView().performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            } catch (Throwable ignored) {}
            Log.i(TAG, "Right-spacebar hold triggered GigaAmVoiceOverlay");
            start(ims);
        };
        HANDLER.postDelayed(spaceHoldRunnable, SPACEBAR_HOLD_MS);
        return false;
    }

    private static void clearSpacebarTracking() {
        trackingSpaceRight = false;
        if (spaceHoldRunnable != null) {
            HANDLER.removeCallbacks(spaceHoldRunnable);
            spaceHoldRunnable = null;
        }
    }

    private static void runSession(InputMethodService ims, int mySession) {
        Context ctx = ims.getApplicationContext();
        GigaAmVoiceConfig.init(ctx);
        GigaAmVoiceHook.finishComposingOnStart();

        String kbLang = GigaAmVoiceHook.detectActiveKeyboardLanguage(ctx);
        String activeLang = "uk".equals(kbLang) ? "uk" : ("en".equals(kbLang) ? "en" : "ru");
        String configured = GigaAmVoiceConfig.getEngine(ctx);
        String engine;
        if (GigaAmVoiceConfig.isCloudEngine(configured)) {
            engine = configured;
        } else if (GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(configured)) {
            engine = GigaAmVoiceConfig.ENGINE_UKRAINIAN;
        } else if (GigaAmVoiceConfig.isAutoUkByLayout(ctx)
                && "uk".equals(activeLang)
                && GigaAmVoiceConfig.findUkrainianModelDirectory(ctx) != null) {
            engine = GigaAmVoiceConfig.ENGINE_UKRAINIAN;
        } else {
            engine = configured;
        }

        String startLabel = formatEngineLabel(ctx) + " (раскл. " + activeLang.toUpperCase(Locale.US) + ")";
        ModJournal.record(GigaAmVoiceConfig.isCloudEngine(engine)
                ? ModJournal.Event.VOICE_CLOUD
                : (GigaAmVoiceConfig.ENGINE_GGUF.equals(engine)
                        ? ModJournal.Event.VOICE_GGUF
                        : ModJournal.Event.VOICE_ONNX), startLabel);

        boolean isCloud = GigaAmVoiceConfig.isCloudEngine(engine);
        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf * 2, SAMPLE_RATE);
        AudioRecord record = null;
        ByteArrayOutputStream pcm = new ByteArrayOutputStream(SAMPLE_RATE * 4);
        ByteArrayOutputStream tinyPendingPcm = new ByteArrayOutputStream(TINYASR_PUSH_BYTES * 2);
        // Accessed exclusively on single-threaded PARTIAL_EXEC (AtomicLong ensures safe cross-thread visibility)
        final java.util.concurrent.atomic.AtomicLong tinySessionHandle = new java.util.concurrent.atomic.AtomicLong(0L);
        final String[] tinySessionLang = {null};
        final AtomicBoolean tinySessionActive = new AtomicBoolean(false);
        final AtomicBoolean tinySessionFailed = new AtomicBoolean(false);
        final AtomicInteger tinyQueuedPushes = new AtomicInteger(0);
        final boolean[] tinyLidPending = {
                GigaAmVoiceConfig.isTinyAsrAutoVoice(ctx) && GigaAmVoiceConfig.isTinyAsrLidReady(ctx)
        };
        final AtomicBoolean tinyLidRetryPending = new AtomicBoolean(false);
        ByteArrayOutputStream tinyRetryPcm = new ByteArrayOutputStream(TinyAsrNative.LID_SPEECH_BYTES * 2);
        boolean tinySessionDispatched = false;
        boolean lidSpeechStarted = false;
        int lidSpeechFrames = 0;
        long lidWaitStartMs = System.currentTimeMillis();
        final AtomicInteger chunkEpoch = activeChunkEpoch;
        chunkEpoch.incrementAndGet();
        resetAudioRequested.set(false);
        flushOnPauseRequested.set(false);
        final AtomicBoolean hasComposing = new AtomicBoolean(false);
        activeEngine = engine;
        final String finalLang = activeLang;

        if (cancelled.get() || sessionSeq.get() != mySession) {
            return;
        }
        try {
            record = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize);
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                showToast(ctx, I18n.tr("Не удалось открыть микрофон", "Could not open microphone", "No se pudo abrir el micrófono"));
                hideIfSession(ims, mySession);
                return;
            }
            record.startRecording();
            byte[] chunk = new byte[1600];
            boolean speechStarted = false;
            boolean idlePromptShown = false;
            int voiceFramesStreak = 0;
            float noiseFloor = Float.NaN;
            int calibrationFrames = 0;
            final AtomicBoolean firstDecodeShown = new AtomicBoolean(false);
            long startMs = System.currentTimeMillis();
            long lastVoiceMs = startMs;
            long lastPartialMs = startMs;
            long lastWaveMs = 0L;
            int lastPartialBytes = 0;
            int zeroReadStreak = 0;

            while (recording.get() && !cancelled.get() && sessionSeq.get() == mySession) {
                if (resetAudioRequested.getAndSet(false)) {
                    pcm.reset();
                    tinyPendingPcm.reset();
                    tinyRetryPcm.reset();
                    tinyLidPending[0] = GigaAmVoiceConfig.isTinyAsrAutoVoice(ctx)
                            && GigaAmVoiceConfig.isTinyAsrLidReady(ctx);
                    tinyLidRetryPending.set(false);
                    tinySessionDispatched = false;
                    lidSpeechStarted = false;
                    lidSpeechFrames = 0;
                    lidWaitStartMs = System.currentTimeMillis();
                    if (tinySessionActive.getAndSet(false)) {
                        PARTIAL_EXEC.execute(() -> {
                            closeTinySessionQuietly(tinySessionHandle);
                            tinySessionLang[0] = null;
                        });
                    }
                    speechStarted = false;
                    voiceFramesStreak = 0;
                    hasComposing.set(false);
                    lastPartialBytes = 0;
                    lastPartialMs = System.currentTimeMillis();
                    lastVoiceMs = lastPartialMs;
                }
                int read = record.read(chunk, 0, chunk.length);
                if (read < 0) {
                    Log.w(TAG, "AudioRecord.read error code=" + read + " — stopping capture");
                    ModJournal.record(ModJournal.Event.VOICE_ERROR, "audiorecord_read_" + read);
                    break;
                }
                if (read == 0) {
                    zeroReadStreak++;
                    if (zeroReadStreak >= 200 || (System.currentTimeMillis() - startMs) >= MAX_RECORD_MS) {
                        Log.w(TAG, "AudioRecord.read returned 0 repeatedly — stopping capture");
                        break;
                    }
                    try { Thread.sleep(10L); } catch (InterruptedException ignored) { break; }
                    continue;
                }
                zeroReadStreak = 0;
                if (resetAudioRequested.getAndSet(false)) {
                    pcm.reset();
                    tinyPendingPcm.reset();
                    tinyRetryPcm.reset();
                    tinyLidPending[0] = GigaAmVoiceConfig.isTinyAsrAutoVoice(ctx)
                            && GigaAmVoiceConfig.isTinyAsrLidReady(ctx);
                    tinyLidRetryPending.set(false);
                    tinySessionDispatched = false;
                    lidSpeechStarted = false;
                    lidSpeechFrames = 0;
                    lidWaitStartMs = System.currentTimeMillis();
                    if (tinySessionActive.getAndSet(false)) {
                        PARTIAL_EXEC.execute(() -> {
                            closeTinySessionQuietly(tinySessionHandle);
                            tinySessionLang[0] = null;
                        });
                    }
                    speechStarted = false;
                    voiceFramesStreak = 0;
                    hasComposing.set(false);
                    lastPartialBytes = 0;
                    lastPartialMs = System.currentTimeMillis();
                    lastVoiceMs = lastPartialMs;
                    continue;
                }
                if (read > 0) {
                    if (paused.get()) {
                        idlePromptShown = false;
                        if (flushOnPauseRequested.getAndSet(false)) {
                            if (tinySessionActive.getAndSet(false) || tinyPendingPcm.size() > 0) {
                                final byte[] tailSnap = tinyPendingPcm.toByteArray();
                                tinyPendingPcm.reset();
                                tinyRetryPcm.reset();
                                tinyLidPending[0] = GigaAmVoiceConfig.isTinyAsrAutoVoice(ctx)
                                        && GigaAmVoiceConfig.isTinyAsrLidReady(ctx);
                                tinyLidRetryPending.set(false);
                                tinySessionDispatched = false;
                                lidSpeechStarted = false;
                                lidSpeechFrames = 0;
                                speechStarted = false;
                                final int pauseEpoch = chunkEpoch.incrementAndGet();
                                HANDLER.post(() -> {
                                    TextView st = statusTv;
                                    if (st != null && recording.get()) {
                                        setStatusTextSafe(imsRef.get(), st, I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
                                    }
                                });
                                PARTIAL_EXEC.execute(() -> {
                                    try {
                                        finishTinySessionAndCommit(ctx, tinySessionHandle, tailSnap, finalLang, mySession, pauseEpoch, chunkEpoch, hasComposing, true);
                                        HANDLER.post(() -> {
                                            TextView st = statusTv;
                                            if (st != null && recording.get() && paused.get()) {
                                                setStatusTextSafe(imsRef.get(), st, I18n.tr("На паузе", "Paused", "En pausa"));
                                            }
                                        });
                                    } catch (Throwable ignored) {}
                                });
                            } else if (pcm.size() >= 8000) {
                                final byte[] pauseSnap = pcm.toByteArray();
                                pcm.reset();
                                speechStarted = false;
                                lastPartialBytes = 0;
                                final int pauseEpoch = chunkEpoch.incrementAndGet();
                                final String pauseEngine = activeEngine;
                                HANDLER.post(() -> {
                                    TextView st = statusTv;
                                    if (st != null && recording.get()) {
                                        setStatusTextSafe(imsRef.get(), st, I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
                                    }
                                });
                                PARTIAL_EXEC.execute(() -> {
                                    try {
                                        if (cancelled.get() || sessionSeq.get() != mySession) return;
                                        String phrase = GigaAmRecognitionService.decodeAudioStatic(ctx, pauseEngine, finalLang, pauseSnap);
                                        if (cancelled.get() || sessionSeq.get() != mySession) return;
                                        if (phrase != null && !phrase.isEmpty()) {
                                            hasComposing.set(false);
                                            GigaAmVoiceHook.commitStreamingFinal(phrase);
                                            sessionCommittedChars.addAndGet(phrase.length() + 1);
                                        }
                                        HANDLER.post(() -> {
                                            TextView st = statusTv;
                                            if (st != null && recording.get() && paused.get()) {
                                                setStatusTextSafe(imsRef.get(), st, I18n.tr("На паузе", "Paused", "En pausa"));
                                            }
                                        });
                                    } catch (Throwable ignored) {}
                                });
                            }
                        }
                        long nowP = System.currentTimeMillis();
                        if (nowP - lastWaveMs >= 80L) {
                            lastWaveMs = nowP;
                            HANDLER.post(() -> {
                                WaveformView wv = waveformView;
                                if (wv != null) wv.pushLevel(0.12f);
                                VoiceOverlayIndicator.LiveIndicatorView ind = liveIndicatorView;
                                if (ind != null) ind.pushLevel(0.12f);
                                VoiceOverlayIndicator.AuroraEdgeView aur = auroraEdgeView;
                                if (aur != null) aur.pushEnergy(0.12f);
                            });
                        }
                        lastVoiceMs = nowP;
                        lidWaitStartMs = nowP;
                        continue;
                    }
                    float rms = GigaAmRecognitionService.computeRmsDbStatic(chunk, read);
                    long now = System.currentTimeMillis();
                    if (now - lastWaveMs >= 40L) {
                        lastWaveMs = now;
                        float norm = Math.max(0f, Math.min(1f, (rms - 1.2f) / 10.5f));
                        final float level = (float) Math.pow(norm, 0.72);
                        HANDLER.post(() -> {
                            WaveformView wv = waveformView;
                            if (wv != null) wv.pushLevel(level);
                            VoiceOverlayIndicator.LiveIndicatorView ind = liveIndicatorView;
                            if (ind != null) ind.pushLevel(level);
                            VoiceOverlayIndicator.AuroraEdgeView aur = auroraEdgeView;
                            if (aur != null) aur.pushEnergy(level);
                        });
                    }
                    if (Float.isNaN(noiseFloor)) {
                        noiseFloor = Math.min(rms, 6.0f);
                    } else if (calibrationFrames < 6) {
                        noiseFloor = Math.min(noiseFloor, rms);
                        calibrationFrames++;
                    } else if (!speechStarted && rms < noiseFloor) {
                        noiseFloor = noiseFloor * 0.85f + rms * 0.15f;
                    }
                    int vadLevel = GigaAmVoiceConfig.getVadNoiseGateLevel(ctx);
                    float vadThreshold = vadLevel == 0
                            ? Math.max(1.5f, Math.min(6.0f, noiseFloor + 1.5f))
                            : Math.max(noiseFloor + 1.5f, 3.0f) + vadLevel * 0.6f;
                    int minStreak = vadLevel == 0 ? 1 : (vadLevel >= 5 ? 3 : 2);
                    if (rms > vadThreshold) {
                        voiceFramesStreak++;
                        if (voiceFramesStreak >= minStreak) {
                            speechStarted = true;
                        }
                        if (idlePromptShown) {
                            idlePromptShown = false;
                            HANDLER.post(() -> {
                                TextView st = statusTv;
                                if (st != null && recording.get() && !paused.get()) {
                                    setStatusTextSafe(imsRef.get(), st, I18n.tr("Слушаю…", "Listening…", "Escuchando…"));
                                }
                            });
                        }
                        lastVoiceMs = now;
                    } else {
                        voiceFramesStreak = 0;
                        if (!idlePromptShown && (now - lastVoiceMs) >= IDLE_PROMPT_SILENCE_MS) {
                            idlePromptShown = true;
                            HANDLER.post(() -> {
                                TextView st = statusTv;
                                if (st != null && recording.get() && !paused.get()) {
                                    setStatusTextSafe(imsRef.get(), st, I18n.tr("Вы ещё здесь?", "Are you still there?", "¿Sigues ahí?"));
                                }
                            });
                        }
                    }
                    boolean streaming = !GigaAmVoiceConfig.isCloudEngine(activeEngine) && GigaAmVoiceConfig.isStreamingMode(ctx);
                    boolean useTinyNativeStream = streaming
                            && GigaAmVoiceConfig.ENGINE_TINYASR.equals(activeEngine)
                            && !tinySessionFailed.get();
                    long silenceTimeoutMs = GigaAmVoiceConfig.getSilenceTimeoutMs(ctx);

                    if (useTinyNativeStream) {
                        tinyPendingPcm.write(chunk, 0, read);
                        // Decouple TinyLID speech trigger from user's RMS noise-gate slider (TinyLID
                        // already runs neural Silero VAD internally), require ~150 ms of sustained
                        // voice so single 50 ms mic-tap clicks don't fire LID prematurely on silence,
                        // and enforce a hard wait deadline so Auto-Voice never stalls.
                        if (TinyAsrNative.isLidSpeechEnergy(rms, noiseFloor)) {
                            lidSpeechFrames++;
                            if (!lidSpeechStarted && lidSpeechFrames >= TinyAsrNative.LID_SPEECH_MIN_FRAMES) {
                                lidSpeechStarted = true;
                            }
                        } else if (!lidSpeechStarted) {
                            lidSpeechFrames = 0;
                        }
                        // If initial LID ran during silence/pause and fell back to keyboard layout,
                        // collect ~0.9s of real speech once the user actually speaks and re-check
                        // TinyLID once so Auto-Voice never stays stuck in the wrong language.
                        if (tinyLidRetryPending.get() && (lidSpeechStarted || speechStarted)) {
                            tinyRetryPcm.write(chunk, 0, read);
                            if (tinyRetryPcm.size() >= TinyAsrNative.LID_SPEECH_BYTES
                                    && tinyLidRetryPending.compareAndSet(true, false)) {
                                final byte[] retryBytes = tinyRetryPcm.toByteArray();
                                tinyRetryPcm.reset();
                                final int retryEpoch = chunkEpoch.get();
                                PARTIAL_EXEC.execute(() -> {
                                    try {
                                        if (cancelled.get() || sessionSeq.get() != mySession || chunkEpoch.get() != retryEpoch) return;
                                        float[] retrySamples = GigaAmRecognitionService.pcm16ToFloatStatic(retryBytes);
                                        String curLang = tinySessionLang[0] != null ? tinySessionLang[0] : finalLang;
                                        GigaAmRecognitionService.LidProbeResult probe =
                                                GigaAmRecognitionService.detectTinyAsrVoiceLangDetailed(
                                                        ctx, retrySamples, curLang, TinyAsrNative.LID_RETRY_CONFIDENCE);
                                        if (probe.confirmed && probe.lang != null && !probe.lang.isEmpty()) {
                                            detectedTinyAsrLang = probe.lang;
                                            refreshLiveHeader(ctx);
                                            if (!probe.lang.equalsIgnoreCase(curLang)) {
                                                Log.i(TAG, "TinyLID retry switched session " + curLang + " -> " + probe.lang
                                                        + " (p=" + probe.probability + ")");
                                                ModJournal.record(ModJournal.Event.VOICE_ONNX,
                                                        String.format(Locale.US, "TinyLID повтор: %s \u2192 %s (%d%%)",
                                                                curLang.toUpperCase(Locale.US),
                                                                probe.lang.toUpperCase(Locale.US),
                                                                Math.round(probe.probability * 100f)));
                                                closeTinySessionQuietly(tinySessionHandle);
                                                long newH = GigaAmRecognitionService.openTinyAsrSessionWithExactLang(ctx, probe.lang);
                                                if (newH != 0L) {
                                                    tinySessionHandle.set(newH);
                                                    tinySessionLang[0] = probe.lang;
                                                    String evJson = TinyAsrNative.nativeSessionPush(newH, retrySamples);
                                                    applyTinySessionUpdate(ctx, TinyAsrNative.parseSessionEvents(evJson),
                                                            mySession, retryEpoch, chunkEpoch, hasComposing, true);
                                                }
                                            }
                                        }
                                    } catch (Throwable t) {
                                        Log.e(TAG, "TinyLID retry error", t);
                                    }
                                });
                            }
                        }
                        boolean lidWaiting = tinyLidPending[0] && !tinySessionDispatched;
                        long lidWaitedMs = now - lidWaitStartMs;
                        if (lidWaiting && !lidSpeechStarted && !speechStarted
                                && lidWaitedMs < TinyAsrNative.LID_MAX_WAIT_MS
                                && tinyPendingPcm.size() > TINYASR_LID_MAX_BYTES) {
                            byte[] all = tinyPendingPcm.toByteArray();
                            int keepBytes = Math.min(all.length, 16000); // keep ~0.5s pre-roll while truly silent
                            tinyPendingPcm.reset();
                            tinyPendingPcm.write(all, all.length - keepBytes, keepBytes);
                        }
                        boolean readyToPush;
                        if (lidWaiting) {
                            readyToPush = TinyAsrNative.shouldFlushLidProbe(
                                    lidSpeechStarted || speechStarted, tinyPendingPcm.size(), lidWaitedMs);
                        } else {
                            // Coalesce into a larger chunk if PARTIAL_EXEC is busy so queue never piles up
                            boolean queueBusy = tinyQueuedPushes.get() >= 2;
                            readyToPush = tinyPendingPcm.size() >= (queueBusy ? TINYASR_COALESCE_MAX_BYTES : TINYASR_PUSH_BYTES);
                        }
                        if (readyToPush) {
                            final boolean runLidNow = lidWaiting;
                            if (runLidNow) tinyLidPending[0] = false;
                            tinySessionDispatched = true;
                            final byte[] pushBytes = tinyPendingPcm.toByteArray();
                            tinyPendingPcm.reset();
                            tinySessionActive.set(true);
                            final int pushEpoch = chunkEpoch.get();
                            tinyQueuedPushes.incrementAndGet();
                            PARTIAL_EXEC.execute(() -> {
                                try {
                                    if (cancelled.get() || sessionSeq.get() != mySession || chunkEpoch.get() != pushEpoch) return;
                                    float[] samples = GigaAmRecognitionService.pcm16ToFloatStatic(pushBytes);
                                    long curHandle = tinySessionHandle.get();
                                    if (curHandle == 0L) {
                                        long h;
                                        String resolvedLang = finalLang;
                                        if (runLidNow) {
                                            GigaAmRecognitionService.LidProbeResult probe =
                                                    GigaAmRecognitionService.detectTinyAsrVoiceLangDetailed(
                                                            ctx, samples, finalLang, TinyAsrNative.MIN_LID_CONFIDENCE);
                                            resolvedLang = probe.lang;
                                            if (!probe.confirmed) {
                                                // Initial probe had silence or low confidence: arm one-shot retry once real speech arrives
                                                tinyLidRetryPending.set(true);
                                            }
                                            h = GigaAmRecognitionService.openTinyAsrSessionWithExactLang(ctx, resolvedLang);
                                            if (h != 0L && resolvedLang != null && !resolvedLang.isEmpty()) {
                                                detectedTinyAsrLang = resolvedLang;
                                                refreshLiveHeader(ctx);
                                            }
                                        } else {
                                            String cfgLang = GigaAmVoiceConfig.getTinyAsrLang(ctx);
                                            if (!GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE.equalsIgnoreCase(cfgLang)
                                                    && !GigaAmVoiceConfig.TINYASR_LANG_AUTO_LAYOUT.equalsIgnoreCase(cfgLang)) {
                                                resolvedLang = cfgLang;
                                            }
                                            h = GigaAmRecognitionService.openTinyAsrSession(ctx, finalLang);
                                        }
                                        if (h == 0L) {
                                            Log.e(TAG, "Failed to open TinyASR streaming session (lang=" + resolvedLang + ")");
                                            ModJournal.record(ModJournal.Event.VOICE_ERROR, "tinyasr_session_open_failed");
                                            tinySessionFailed.set(true);
                                            tinySessionActive.set(false);
                                            tinySessionLang[0] = null;
                                            return;
                                        }
                                        tinySessionHandle.set(h);
                                        tinySessionLang[0] = resolvedLang;
                                        curHandle = h;
                                    }
                                    String evJson = TinyAsrNative.nativeSessionPush(curHandle, samples);
                                    applyTinySessionUpdate(ctx, TinyAsrNative.parseSessionEvents(evJson),
                                            mySession, pushEpoch, chunkEpoch, hasComposing, true);
                                } catch (Throwable t) {
                                    Log.e(TAG, "TinyASR streaming push error", t);
                                    ModJournal.record(ModJournal.Event.VOICE_ERROR, "tinyasr_push_" + t.getClass().getSimpleName());
                                } finally {
                                    tinyQueuedPushes.decrementAndGet();
                                }
                            });
                        }
                        if (speechStarted && silenceTimeoutMs > 0L && (now - lastVoiceMs) >= silenceTimeoutMs) {
                            break;
                        }
                        if ((now - startMs) >= MAX_RECORD_MS) {
                            break;
                        }
                        continue;
                    } else if (tinySessionActive.getAndSet(false) || tinyPendingPcm.size() > 0) {
                        // User switched engine or toggled After-Stop mid-session: finalize current TinyASR stream cleanly
                        final byte[] switchTail = tinyPendingPcm.toByteArray();
                        tinyPendingPcm.reset();
                        tinyRetryPcm.reset();
                        tinyLidPending[0] = GigaAmVoiceConfig.isTinyAsrAutoVoice(ctx)
                                && GigaAmVoiceConfig.isTinyAsrLidReady(ctx);
                        tinyLidRetryPending.set(false);
                        tinySessionDispatched = false;
                        lidSpeechStarted = false;
                        lidSpeechFrames = 0;
                        lidWaitStartMs = now;
                        final int switchEpoch = chunkEpoch.incrementAndGet();
                        PARTIAL_EXEC.execute(() -> finishTinySessionAndCommit(
                                ctx, tinySessionHandle, switchTail, finalLang, mySession, switchEpoch, chunkEpoch, hasComposing, true));
                    }

                    pcm.write(chunk, 0, read);

                    if (streaming && speechStarted
                            && (now - lastPartialMs) >= STREAM_INTERVAL_MS
                            && (pcm.size() - lastPartialBytes) >= 16000
                            && partialBusy.compareAndSet(false, true)) {
                        lastPartialMs = now;
                        lastPartialBytes = pcm.size();
                        final byte[] snap = pcm.toByteArray();
                        final int myEpoch = chunkEpoch.get();
                        final String snapEngine = activeEngine;
                        PARTIAL_EXEC.execute(() -> {
                            try {
                                if (myEpoch != chunkEpoch.get() || !recording.get() || cancelled.get() || sessionSeq.get() != mySession) return;
                                if (firstDecodeShown.compareAndSet(false, true)) {
                                    HANDLER.post(() -> {
                                        TextView st = statusTv;
                                        if (st != null && recording.get() && !paused.get()) {
                                            setStatusTextSafe(imsRef.get(), st, I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
                                        }
                                    });
                                }
                                String partial = GigaAmRecognitionService.decodeAudioStatic(ctx, snapEngine, finalLang, snap);
                                if (partial != null && !partial.isEmpty()
                                        && myEpoch == chunkEpoch.get()
                                        && recording.get() && !cancelled.get()
                                        && sessionSeq.get() == mySession) {
                                    hasComposing.set(true);
                                    GigaAmVoiceHook.setComposingDirectIfEpoch(partial, myEpoch, chunkEpoch);
                                    final String pText = partial;
                                    HANDLER.post(() -> {
                                        if (chunkEpoch.get() != myEpoch) return;
                                        TextView st = statusTv;
                                        if (st != null && recording.get()) setStatusTextSafe(imsRef.get(), st, pText);
                                    });
                                }
                            } catch (Throwable ignored) {
                            } finally {
                                partialBusy.set(false);
                            }
                        });
                    }

                    if (streaming && speechStarted) {
                        if (silenceTimeoutMs > 0L && (now - lastVoiceMs) >= silenceTimeoutMs) {
                            break;
                        }
                        if (silenceTimeoutMs == 0L
                                && ((now - lastVoiceMs) >= CHUNK_FLUSH_SILENCE_MS || pcm.size() >= CHUNK_MAX_BYTES)
                                && pcm.size() >= 16000) {
                            final byte[] phraseSnap = pcm.toByteArray();
                            pcm.reset();
                            speechStarted = false;
                            lastPartialBytes = 0;
                            lastPartialMs = now;
                            lastVoiceMs = now;
                            final int flushEpoch = chunkEpoch.incrementAndGet();
                            final String flushEngine = activeEngine;
                            PARTIAL_EXEC.execute(() -> {
                                try {
                                    if (cancelled.get() || sessionSeq.get() != mySession) return;
                                    String phrase = GigaAmRecognitionService.decodeAudioStatic(ctx, flushEngine, finalLang, phraseSnap);
                                    if (cancelled.get() || sessionSeq.get() != mySession) return;
                                    if (phrase != null && !phrase.isEmpty()) {
                                        hasComposing.set(false);
                                        GigaAmVoiceHook.commitStreamingFinal(phrase);
                                        sessionCommittedChars.addAndGet(phrase.length() + 1);
                                        HANDLER.post(() -> {
                                            if (chunkEpoch.get() != flushEpoch) return;
                                            TextView st = statusTv;
                                            if (st != null && recording.get()) {
                                                setStatusTextSafe(imsRef.get(), st, I18n.tr("Слушаю дальше…", "Listening…", "Escuchando…"));
                                            }
                                        });
                                    } else if (hasComposing.getAndSet(false)) {
                                        GigaAmVoiceHook.setComposingDirectIfEpoch("", flushEpoch, chunkEpoch);
                                    }
                                } catch (Throwable ignored) {}
                            });
                        }
                    }

                    if ((now - startMs) >= MAX_RECORD_MS) {
                        break;
                    }
                }
            }
            if (!tinySessionActive.get() && tinyPendingPcm.size() == 0) {
                chunkEpoch.incrementAndGet();
            }
        } catch (Throwable t) {
            Log.e(TAG, "VoiceOverlay capture error", t);
            if (tinySessionActive.getAndSet(false) || tinySessionHandle.get() != 0L) {
                PARTIAL_EXEC.execute(() -> closeTinySessionQuietly(tinySessionHandle));
            }
            showToast(ctx, I18n.tr("Ошибка записи аудио", "Audio recording error", "Error de grabación"));
            hideIfSession(ims, mySession);
            return;
        } finally {
            if (sessionSeq.get() == mySession) {
                recording.set(false);
            }
            if (record != null) {
                try { record.stop(); } catch (Throwable ignored) {}
                try { record.release(); } catch (Throwable ignored) {}
            }
        }

        if (cancelled.get() || sessionSeq.get() != mySession) {
            if (tinySessionActive.getAndSet(false)) {
                PARTIAL_EXEC.execute(() -> closeTinySessionQuietly(tinySessionHandle));
            }
            if (sessionSeq.get() == mySession) {
                if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
                hideIfSession(ims, mySession);
            }
            return;
        }

        if (tinySessionActive.getAndSet(false) || tinyPendingPcm.size() > 0) {
            final byte[] finalTail = tinyPendingPcm.toByteArray();
            tinyPendingPcm.reset();
            final int finishEpoch = chunkEpoch.get();
            try {
                PARTIAL_EXEC.submit(() -> finishTinySessionAndCommit(
                        ctx, tinySessionHandle, finalTail, finalLang, mySession, finishEpoch, chunkEpoch, hasComposing, false))
                        .get(12L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Throwable t) {
                Log.e(TAG, "TinyASR streaming finish failed/timed out", t);
                PARTIAL_EXEC.execute(() -> closeTinySessionQuietly(tinySessionHandle));
                if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
            } finally {
                hideIfSession(ims, mySession);
            }
            return;
        }

        final byte[] raw = pcm.toByteArray();
        final String finalEngine = activeEngine;
        if (raw.length < 3200) {
            // Drain any in-flight CHUNK_FLUSH / pause flush before hiding
            PARTIAL_EXEC.execute(() -> {
                if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
                hideIfSession(ims, mySession);
            });
            return;
        }

        // Offload final decode to PARTIAL_EXEC so SESSION_EXEC is immediately free for a new recording
        // if the user taps the mic again while a slow Cloud/GGUF request is finishing.
        PARTIAL_EXEC.execute(() -> {
            try {
                if (cancelled.get() || sessionSeq.get() != mySession) {
                    if (sessionSeq.get() == mySession) {
                        if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
                        hideIfSession(ims, mySession);
                    }
                    return;
                }
                String text = GigaAmRecognitionService.decodeAudioStatic(ctx, finalEngine, finalLang, raw);
                if (cancelled.get() || sessionSeq.get() != mySession) {
                    if (sessionSeq.get() == mySession) {
                        if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
                        hideIfSession(ims, mySession);
                    }
                    return;
                }
                if (text != null && !text.isEmpty()) {
                    ModJournal.record(ModJournal.Event.VOICE_RESULT, "Текст: " + text.length() + " симв.");
                    if (hasComposing.get()) {
                        GigaAmVoiceHook.commitStreamingFinal(text);
                    } else {
                        GigaAmVoiceHook.commitTextDirect(text);
                    }
                    sessionCommittedChars.addAndGet(text.length() + 1);
                } else if (text != null && hasComposing.get()) {
                    // Only clear composing on confirmed empty decode, not on null error
                    GigaAmVoiceHook.setComposingDirect("");
                }
            } catch (Throwable t) {
                Log.e(TAG, "VoiceOverlay decode failed", t);
            } finally {
                hideIfSession(ims, mySession);
            }
        });
    }

    private static void closeTinySessionQuietly(java.util.concurrent.atomic.AtomicLong handleBox) {
        long h = handleBox.getAndSet(0L);
        if (h != 0L) {
            try {
                GigaAmRecognitionService.closeTinyAsrSession(h);
            } catch (Throwable ignored) {}
        }
    }

    private static void applyTinySessionUpdate(
            Context ctx,
            TinyAsrNative.SessionUpdate update,
            int mySession,
            int expectedEpoch,
            AtomicInteger epochRef,
            AtomicBoolean hasComposing,
            boolean checkEpoch) {
        if (update == null || cancelled.get() || sessionSeq.get() != mySession) return;
        if (checkEpoch && epochRef.get() != expectedEpoch) return;
        boolean filterHallucinations = GigaAmVoiceConfig.isSilenceHallucinationFilterEnabled(ctx);
        String committed = update.committedText;
        if (filterHallucinations && !committed.isEmpty()) {
            committed = GigaAmRecognitionService.stripSilenceHallucination(committed, null);
        }
        if (!committed.isEmpty()) {
            ModJournal.record(ModJournal.Event.VOICE_RESULT, "Текст: " + committed.length() + " симв.");
            hasComposing.set(false);
            if (checkEpoch) {
                GigaAmVoiceHook.commitStreamingFinalIfEpoch(committed, expectedEpoch, epochRef);
            } else {
                GigaAmVoiceHook.commitStreamingFinal(committed);
            }
            sessionCommittedChars.addAndGet(committed.length() + 1);
            if (!update.hasPartial || update.partialText.isEmpty()) {
                HANDLER.post(() -> {
                    if (checkEpoch && epochRef.get() != expectedEpoch) return;
                    TextView st = statusTv;
                    if (st != null && recording.get() && !paused.get()) {
                        setStatusTextSafe(imsRef.get(), st, I18n.tr("Слушаю дальше…", "Listening…", "Escuchando…"));
                    }
                });
            }
        }
        if (update.hasPartial) {
            String partial = update.partialText;
            if (!partial.isEmpty()) {
                hasComposing.set(true);
                if (checkEpoch) {
                    GigaAmVoiceHook.setComposingDirectIfEpoch(partial, expectedEpoch, epochRef);
                } else {
                    GigaAmVoiceHook.setComposingDirect(partial);
                }
                final String pText = partial;
                HANDLER.post(() -> {
                    if (checkEpoch && epochRef.get() != expectedEpoch) return;
                    TextView st = statusTv;
                    if (st != null && recording.get()) setStatusTextSafe(imsRef.get(), st, pText);
                });
            } else if (committed.isEmpty() && hasComposing.getAndSet(false)) {
                if (checkEpoch) {
                    GigaAmVoiceHook.setComposingDirectIfEpoch("", expectedEpoch, epochRef);
                } else {
                    GigaAmVoiceHook.setComposingDirect("");
                }
            }
        }
    }

    private static void finishTinySessionAndCommit(
            Context ctx,
            java.util.concurrent.atomic.AtomicLong handleBox,
            byte[] tailPcm,
            String fallbackLang,
            int mySession,
            int expectedEpoch,
            AtomicInteger epochRef,
            AtomicBoolean hasComposing,
            boolean checkEpoch) {
        long h = handleBox.getAndSet(0L);
        if (h == 0L) {
            if (tailPcm != null && tailPcm.length >= 3200 && !cancelled.get() && sessionSeq.get() == mySession) {
                String text = GigaAmRecognitionService.decodeAudioStatic(
                        ctx, GigaAmVoiceConfig.ENGINE_TINYASR, fallbackLang, tailPcm);
                if (text != null && !text.isEmpty() && !cancelled.get() && sessionSeq.get() == mySession) {
                    applyTinySessionUpdate(ctx, new TinyAsrNative.SessionUpdate(text, false, "", true),
                            mySession, expectedEpoch, epochRef, hasComposing, checkEpoch);
                    return;
                }
            }
            if (hasComposing.getAndSet(false)) {
                if (checkEpoch) {
                    GigaAmVoiceHook.setComposingDirectIfEpoch("", expectedEpoch, epochRef);
                } else {
                    GigaAmVoiceHook.setComposingDirect("");
                }
            }
            return;
        }
        try {
            if (tailPcm != null && tailPcm.length > 0 && !cancelled.get() && sessionSeq.get() == mySession) {
                float[] samples = GigaAmRecognitionService.pcm16ToFloatStatic(tailPcm);
                String pushJson = TinyAsrNative.nativeSessionPush(h, samples);
                applyTinySessionUpdate(ctx, TinyAsrNative.parseSessionEvents(pushJson),
                        mySession, expectedEpoch, epochRef, hasComposing, checkEpoch);
            }
            if (cancelled.get() || sessionSeq.get() != mySession) return;
            String finishJson = TinyAsrNative.nativeSessionFinish(h);
            TinyAsrNative.SessionUpdate fin = TinyAsrNative.parseSessionEvents(finishJson);
            if (!fin.committedText.isEmpty()) {
                applyTinySessionUpdate(ctx, new TinyAsrNative.SessionUpdate(fin.committedText, false, "", fin.hasEou),
                        mySession, expectedEpoch, epochRef, hasComposing, checkEpoch);
            } else if (!fin.partialText.isEmpty()) {
                applyTinySessionUpdate(ctx, new TinyAsrNative.SessionUpdate(fin.partialText, false, "", fin.hasEou),
                        mySession, expectedEpoch, epochRef, hasComposing, checkEpoch);
            } else if (hasComposing.getAndSet(false)) {
                if (checkEpoch) {
                    GigaAmVoiceHook.setComposingDirectIfEpoch("", expectedEpoch, epochRef);
                } else {
                    GigaAmVoiceHook.setComposingDirect("");
                }
            }
        } finally {
            try {
                GigaAmRecognitionService.closeTinyAsrSession(h);
            } catch (Throwable ignored) {}
        }
    }

    private static void showUi(InputMethodService ims) {
        try {
            VoiceOverlayLayout layout = VoiceOverlayLayout.load(ims);
            activeLayout = layout;
            editingLayout = false;
            previewingLayout = false;
            mountLivePanel(ims, layout, false, null, null);
        } catch (Throwable t) {
            Log.e(TAG, "VoiceOverlay showUi failed", t);
        }
    }

    private static void updateBackdropBlur(
            InputMethodService ims,
            ViewGroup inputArea,
            VoiceOverlayLayout layout,
            boolean isEditor,
            int coveredH,
            float density) {
        clearBackdropBlur(ims, inputArea);
        if (Build.VERSION.SDK_INT < 31 || inputArea == null || layout == null) return;
        if (!VoiceOverlayLayout.STYLE_GLASS.equals(layout.surfaceStyle)) return;
        try {
            // Option A: Frosted Blur — blur every SwiftKey child view that lies under the glass panel
            // (both keyboard_frame AND the prediction strip when covered), while keeping uncovered
            // toolbar/predictions razor-sharp.
            float radiusPx = Math.max(12f, 12f * density);
            RenderEffect blur = RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP);
            int bottomInset = resolveBottomInset(inputArea);
            int kfBodyH = ims != null ? computeKeyboardBodyHeight(ims, inputArea, bottomInset) : 0;
            boolean strictlyInsideKf = !isEditor && kfBodyH > 0 && coveredH <= kfBodyH + dp(density, 4);
            if (strictlyInsideKf) {
                View keyFrame = ims != null ? findKeyboardFrame(ims, inputArea) : null;
                if (keyFrame != null) {
                    keyFrame.setRenderEffect(blur);
                    BLURRED_BACKDROP_VIEWS.add(new WeakReference<>(keyFrame));
                    return;
                }
            }
            if (coveredH > 0 && inputArea.getHeight() > 0) {
                int[] iaLoc = new int[2];
                inputArea.getLocationInWindow(iaLoc);
                int overlayTopWin = iaLoc[1] + inputArea.getHeight() - coveredH;
                int tolPx = dp(density, 10);
                for (int i = 0; i < inputArea.getChildCount(); i++) {
                    blurViewsUnderOverlay(inputArea.getChildAt(i), overlayTopWin, tolPx, blur);
                }
                if (!BLURRED_BACKDROP_VIEWS.isEmpty()) {
                    return;
                }
                View keyFrame = ims != null ? findKeyboardFrame(ims, inputArea) : null;
                if (keyFrame != null) {
                    keyFrame.setRenderEffect(blur);
                    BLURRED_BACKDROP_VIEWS.add(new WeakReference<>(keyFrame));
                    return;
                }
            }
            for (int i = 0; i < inputArea.getChildCount(); i++) {
                View child = inputArea.getChildAt(i);
                if (child == null || OVERLAY_TAG.equals(child.getTag())) continue;
                child.setRenderEffect(blur);
                BLURRED_BACKDROP_VIEWS.add(new WeakReference<>(child));
            }
        } catch (Throwable t) {
            Log.w(TAG, "VoiceOverlay backdrop blur skipped: " + t.getMessage());
            clearBackdropBlur(ims, inputArea);
        }
    }

    private static void blurViewsUnderOverlay(View v, int overlayTopWin, int tolPx, RenderEffect blur) {
        if (v == null || OVERLAY_TAG.equals(v.getTag())) return;
        if (v.getVisibility() != View.VISIBLE || v.getHeight() <= 0 || v.getWidth() <= 0) return;
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        int top = loc[1];
        int bot = top + v.getHeight();
        if (bot <= overlayTopWin + tolPx) {
            // Strictly above the overlay (e.g. SwiftKey toolbar) — keep sharp
            return;
        }
        if (top >= overlayTopWin - tolPx) {
            // Entirely under the glass panel (keyboard_frame or prediction strip) — blur cleanly
            v.setRenderEffect(blur);
            BLURRED_BACKDROP_VIEWS.add(new WeakReference<>(v));
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                blurViewsUnderOverlay(vg.getChildAt(i), overlayTopWin, tolPx, blur);
            }
        }
    }

    private static void clearRenderEffectTree(View v) {
        if (v == null || OVERLAY_TAG.equals(v.getTag())) return;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                v.setRenderEffect(null);
            }
        } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                clearRenderEffectTree(vg.getChildAt(i));
            }
        }
    }

    private static void clearBackdropBlur(InputMethodService ims, ViewGroup inputArea) {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            for (int i = 0; i < BLURRED_BACKDROP_VIEWS.size(); i++) {
                View v = BLURRED_BACKDROP_VIEWS.get(i).get();
                if (v != null) {
                    v.setRenderEffect(null);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            BLURRED_BACKDROP_VIEWS.clear();
        }
        if (inputArea != null) {
            try {
                for (int i = 0; i < inputArea.getChildCount(); i++) {
                    clearRenderEffectTree(inputArea.getChildAt(i));
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void detachLayoutChangeListener() {
        if (pendingRelayoutRunnable != null) {
            HANDLER.removeCallbacks(pendingRelayoutRunnable);
            pendingRelayoutRunnable = null;
        }
        View target = layoutListenerTargetRef.get();
        View.OnLayoutChangeListener listener = activeLayoutChangeListener;
        if (target != null && listener != null) {
            try {
                target.removeOnLayoutChangeListener(listener);
            } catch (Throwable ignored) {}
        }
        layoutListenerTargetRef = new WeakReference<>(null);
        activeLayoutChangeListener = null;
    }

    private static void attachLayoutChangeListener(InputMethodService ims, ViewGroup inputArea, float d) {
        detachLayoutChangeListener();
        if (ims == null || inputArea == null) return;
        final int[] lastDims = {inputArea.getWidth(), inputArea.getHeight(), resolveBottomInset(inputArea)};
        final int threshold = Math.max(6, dp(d, 6));
        View.OnLayoutChangeListener listener = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (!visible || draggingHandle) return;
            int nw = right - left;
            int nh = bottom - top;
            int ni = resolveBottomInset(v);
            if (nw <= 0 || nh <= 0) return;
            if (Math.abs(nw - lastDims[0]) < threshold
                    && Math.abs(nh - lastDims[1]) < threshold
                    && Math.abs(ni - lastDims[2]) < threshold) {
                return;
            }
            lastDims[0] = nw;
            lastDims[1] = nh;
            lastDims[2] = ni;
            if (pendingRelayoutRunnable != null) {
                HANDLER.removeCallbacks(pendingRelayoutRunnable);
            }
            pendingRelayoutRunnable = () -> {
                pendingRelayoutRunnable = null;
                if (!visible || draggingHandle) return;
                if (editingLayout && !previewingLayout) {
                    openLayoutEditor(ims, activeLayout, activeEditorTab);
                } else if (!previewingLayout) {
                    VoiceOverlayLayout cur = activeLayout != null ? activeLayout : VoiceOverlayLayout.load(ims);
                    mountLivePanel(ims, cur, false, null, null);
                }
            };
            HANDLER.postDelayed(pendingRelayoutRunnable, 100L);
        };
        inputArea.addOnLayoutChangeListener(listener);
        layoutListenerTargetRef = new WeakReference<>(inputArea);
        activeLayoutChangeListener = listener;
    }

    private static TransitionSet makeSmoothTransition(long boundsMs, long fadeInMs, long fadeOutMs) {
        TransitionSet set = new TransitionSet();
        set.setOrdering(TransitionSet.ORDERING_TOGETHER);
        PathInterpolator interp = new PathInterpolator(0.2f, 0f, 0f, 1f);
        ChangeBounds cb = new ChangeBounds();
        cb.setDuration(boundsMs);
        cb.setInterpolator(interp);
        Fade fadeOut = new Fade(Fade.OUT);
        fadeOut.setDuration(fadeOutMs);
        fadeOut.setInterpolator(interp);
        Fade fadeIn = new Fade(Fade.IN);
        fadeIn.setDuration(fadeInMs);
        fadeIn.setInterpolator(interp);
        set.addTransition(cb);
        set.addTransition(fadeOut);
        set.addTransition(fadeIn);
        return set;
    }

    private static ChangeBounds makeBoundsOnlyTransition(long boundsMs) {
        ChangeBounds cb = new ChangeBounds();
        cb.setDuration(boundsMs);
        cb.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        return cb;
    }

    private static void beginSwitcherTransition(ViewGroup container) {
        if (container == null || !container.isLaidOut()) return;
        try {
            TransitionManager.endTransitions(container);
            TransitionManager.beginDelayedTransition(container, makeSmoothTransition(150L, 120L, 80L));
        } catch (Throwable ignored) {}
    }

    private static void mountOverlayView(
            InputMethodService ims,
            View panel,
            int containerH,
            int blurCoverH,
            VoiceOverlayLayout layout,
            boolean isEditor,
            KeyboardAnchorBounds anchor) {
        Dialog dlg = ims.getWindow();
        if (dlg == null || dlg.getWindow() == null) return;
        ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
        if (inputArea == null) return;

        float d = ims.getResources().getDisplayMetrics().density;
        View existing = inputArea.findViewWithTag(OVERLAY_TAG);
        boolean replacing = existing != null;
        if (replacing && !draggingHandle && inputArea.isLaidOut()) {
            try {
                TransitionManager.endTransitions(inputArea);
                TransitionManager.beginDelayedTransition(inputArea, makeBoundsOnlyTransition(160L));
            } catch (Throwable ignored) {}
        }
        // Update overlayRef BEFORE removing the previous view so its onViewDetachedFromWindow
        // does not mistake an intentional relayout/editor replacement for an external IME destroy.
        overlayRef = new WeakReference<>(panel);
        if (existing != null) inputArea.removeView(existing);

        panel.setTag(OVERLAY_TAG);
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                // Safety net: never leave blur, mic recording, timers, or static View refs active
                // if SwiftKey destroys/detaches the IME window externally without calling hide().
                if (overlayRef.get() == v) {
                    clearBackdropBlur(ims, inputArea);
                    detachLayoutChangeListener();
                    HANDLER.removeCallbacks(TIMER_TICK);
                    if (recording.get()) {
                        cancelled.set(true);
                        recording.set(false);
                        paused.set(false);
                        sessionSeq.incrementAndGet();
                    }
                    visible = false;
                    overlayRef = new WeakReference<>(null);
                    statusTv = null;
                    timerTv = null;
                    enginePillTv = null;
                    modePillTv = null;
                    multiLangBtnTv = null;
                    pauseBtnBox = null;
                    pauseIconView = null;
                    waveformView = null;
                    liveIndicatorView = null;
                    auroraEdgeView = null;
                }
            }
        });
        int mountW = ViewGroup.LayoutParams.MATCH_PARENT;
        int mountGravity = Gravity.BOTTOM;
        int leftMargin = 0;
        int bottomMargin = 0;
        if (anchor != null && (anchor.isFloating || (anchor.isSwiftKeyOneHand && (isEditor || !layout.isOneHandActive())))) {
            mountW = anchor.width;
            mountGravity = Gravity.BOTTOM | Gravity.LEFT;
            leftMargin = Math.max(0, anchor.leftInArea);
            if (anchor.isFloating) {
                bottomMargin = Math.max(0, anchor.floatBottomGap);
            }
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(mountW, containerH);
        lp.gravity = mountGravity;
        lp.leftMargin = leftMargin;
        lp.bottomMargin = bottomMargin;
        inputArea.addView(panel, lp);
        if (!replacing) {
            // Frequent-action entrance (emil-design-eng): crisp 110ms ease-out with minimal 4dp lift
            panel.setAlpha(0f);
            panel.setTranslationY(dp(d, 4));
            panel.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(110L)
                    .setInterpolator(new PathInterpolator(0.25f, 1f, 0.5f, 1f))
                    .start();
        }
        overlayRef = new WeakReference<>(panel);
        visible = true;
        updateBackdropBlur(ims, inputArea, layout, isEditor, blurCoverH, d);
        attachLayoutChangeListener(ims, inputArea, d);
    }

    private static void mountLivePanel(
            InputMethodService ims,
            VoiceOverlayLayout layout,
            boolean isPreview,
            Runnable previewBackFn,
            Runnable previewSaveFn) {
        Dialog dlg = ims.getWindow();
        if (dlg == null || dlg.getWindow() == null) return;
        ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
        if (inputArea == null) return;
        float d = ims.getResources().getDisplayMetrics().density;
        int bottomInset = resolveBottomInset(inputArea);
        KeyboardAnchorBounds anchor = resolveKeyboardAnchor(ims, inputArea, bottomInset, d);
        int effectiveInset = anchor.isFloating ? 0 : bottomInset;
        int baseH = anchor.bodyHeight;
        int maxCeilingH = anchor.isFloating
                ? (layout.matchKeyboardHeight
                        ? baseH
                        : Math.max(baseH, Math.min(anchor.areaH - anchor.floatBottomGap, baseH + dp(d, 56))))
                : computeLiveMaxCeilingHeight(ims, inputArea, baseH, effectiveInset, d);
        int effMarginDp = computeEffectiveBottomMarginDp(baseH, effectiveInset, d, layout, anchor.isFloating);
        int cardH = computeLiveCardHeightForBounds(baseH, maxCeilingH, effectiveInset, d, layout, isPreview);
        int rawAreaW = inputArea.getWidth() > 0
                ? inputArea.getWidth()
                : ims.getResources().getDisplayMetrics().widthPixels;
        int availW = (anchor.isFloating || (anchor.isSwiftKeyOneHand && !layout.isOneHandActive()))
                ? anchor.width : rawAreaW;
        View panel = buildPanel(ims, inputArea, layout, cardH, baseH, maxCeilingH, availW, effectiveInset,
                effMarginDp, anchor.isFloating, isPreview, previewBackFn, previewSaveFn);
        mountOverlayView(ims, panel, cardH, cardH, layout, false, anchor);
        dismissNativeVoiceBar(ims, inputArea);
        HANDLER.postDelayed(() -> dismissNativeVoiceBar(ims, inputArea), 90L);
    }

    private static void dismissNativeVoiceBar(InputMethodService ims, ViewGroup inputArea) {
        if (ims == null || inputArea == null) return;
        try {
            String pkg = ims.getPackageName();
            int statusId = ims.getResources().getIdentifier("voice_status", "id", pkg);
            if (statusId == 0) return;
            View status = inputArea.findViewById(statusId);
            if (status == null || !status.isShown()) return;
            int backId = ims.getResources().getIdentifier("back_button", "id", pkg);
            if (backId == 0) return;
            View backBtn = null;
            if (status.getParent() instanceof View) {
                backBtn = ((View) status.getParent()).findViewById(backId);
            }
            if (backBtn == null) {
                backBtn = inputArea.findViewById(backId);
            }
            if (backBtn != null && backBtn.isShown()) {
                backBtn.performClick();
                Log.i(TAG, "Dismissed SwiftKey native voice bar cleanly");
            }
        } catch (Throwable ignored) {}
    }

    private static void openLayoutEditor(InputMethodService ims, VoiceOverlayLayout initialOverride) {
        openLayoutEditor(ims, initialOverride, 0);
    }

    private static void openLayoutEditor(InputMethodService ims, VoiceOverlayLayout initialOverride, int initialTab) {
        if (ims == null) return;
        if (recording.get() && !paused.get()) {
            togglePause();
        }
        Dialog dlg = ims.getWindow();
        if (dlg == null || dlg.getWindow() == null) return;
        ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
        if (inputArea == null) return;

        editingLayout = true;
        previewingLayout = false;
        activeEditorTab = initialTab;
        statusTv = null;
        timerTv = null;
        enginePillTv = null;
        modePillTv = null;
        multiLangBtnTv = null;
        pauseBtnBox = null;
        pauseIconView = null;
        waveformView = null;
        liveIndicatorView = null;
        auroraEdgeView = null;

        float d = ims.getResources().getDisplayMetrics().density;
        int bottomInset = resolveBottomInset(inputArea);
        KeyboardAnchorBounds anchor = resolveKeyboardAnchor(ims, inputArea, bottomInset, d);
        int effectiveInset = anchor.isFloating ? 0 : bottomInset;
        int baseH = anchor.bodyHeight;
        VoiceOverlayLayout startLayout = initialOverride != null ? initialOverride.copy() : VoiceOverlayLayout.load(ims);
        activeLayout = startLayout;
        int editorH = anchor.isFloating
                ? Math.min(anchor.areaH - anchor.floatBottomGap, Math.max(baseH, dp(d, 250)))
                : computeOverlayContainerHeight(ims, inputArea, baseH, effectiveInset, startLayout, true);
        boolean compactEditor = (editorH - effectiveInset) < dp(d, 232);

        View editorView = VoiceOverlayEditor.build(ims, startLayout, effectiveInset, initialTab, compactEditor, anchor.isFloating, new VoiceOverlayEditor.Callbacks() {
            @Override
            public void onSave(VoiceOverlayLayout saved) {
                VoiceOverlayLayout.save(ims, saved);
                activeLayout = saved;
                editingLayout = false;
                previewingLayout = false;
                mountLivePanel(ims, saved, false, null, null);
                showToast(ims, I18n.tr(
                        "Раскладка панели сохранена",
                        "Panel layout saved",
                        "Diseño del panel guardado"));
            }

            @Override
            public void onCancel() {
                editingLayout = false;
                previewingLayout = false;
                VoiceOverlayLayout current = VoiceOverlayLayout.load(ims);
                activeLayout = current;
                mountLivePanel(ims, current, false, null, null);
            }

            @Override
            public void onPreviewRequested(VoiceOverlayLayout working, Runnable unusedReturn) {
                previewingLayout = true;
                mountLivePanel(ims, working, true,
                        () -> openLayoutEditor(ims, working, initialTab),
                        () -> {
                            VoiceOverlayLayout.save(ims, working);
                            activeLayout = working;
                            editingLayout = false;
                            previewingLayout = false;
                            mountLivePanel(ims, working, false, null, null);
                            showToast(ims, I18n.tr(
                                    "Раскладка панели сохранена",
                                    "Panel layout saved",
                                    "Diseño del panel guardado"));
                        });
            }

            @Override
            public void onLiveChromeChanged(VoiceOverlayLayout working) {
                float density = ims.getResources().getDisplayMetrics().density;
                updateBackdropBlur(ims, inputArea, working, true, editorH, density);
            }
        });
        mountOverlayView(ims, editorView, editorH, editorH, startLayout, true, anchor);
    }

    private static View buildPanel(
            InputMethodService ims,
            ViewGroup inputArea,
            VoiceOverlayLayout layout,
            int cardH,
            int baseBodyH,
            int maxCeilingH,
            int availW,
            int bottomInset,
            int effectiveBottomMarginDp,
            boolean isFloating,
            boolean isPreview,
            Runnable previewBackFn,
            Runnable previewSaveFn) {
        boolean dark = (ims.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        float d = ims.getResources().getDisplayMetrics().density;
        VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(dark, layout);
        boolean isOneHand = !isFloating && layout.isOneHandActive();
        boolean isOneHandLeft = VoiceOverlayLayout.SIDE_LEFT.equals(layout.panelSide);
        boolean isCapsuleSurface = VoiceOverlayLayout.STYLE_CAPSULE.equals(layout.surfaceStyle);
        boolean liftedCard = isFloating || effectiveBottomMarginDp > 0;

        boolean groqEmpty = GigaAmVoiceConfig.getGroqApiKey(ims).isEmpty();
        boolean willHaveTools = layout.showToolsRow
                && countVisibleActions(layout.toolsRow, layout, isPreview, groqEmpty) > 0;
        boolean willHaveBottom = layout.showBottomRow
                && countVisibleActions(layout.bottomRow, layout, isPreview, groqEmpty) > 0;

        final VerticalMetrics vmNormal = computeVerticalMetrics(
                cardH, bottomInset, d, layout, effectiveBottomMarginDp, willHaveTools, willHaveBottom, false, isPreview);
        final VerticalMetrics vmPicker = computeVerticalMetrics(
                cardH, bottomInset, d, layout, effectiveBottomMarginDp, willHaveTools, willHaveBottom, true, isPreview);

        FrameLayout wrapper = new FrameLayout(ims);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);

        final VoiceOverlayGestureController.CustomGestureRectOverlay[] customRectOverlayRef = {null};
        LinearLayout root = new LinearLayout(ims);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClickable(true);
        root.setFocusable(true);
        if (!isPreview) {
            root.setOnLongClickListener(v -> {
                if (customRectOverlayRef[0] != null && customRectOverlayRef[0].isTrackingLongPress()) {
                    return false;
                }
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                openLayoutEditor(ims, null);
                return true;
            });
        }

        int cardW = ViewGroup.LayoutParams.MATCH_PARENT;
        int cardGravity = Gravity.BOTTOM;
        if (isOneHand && availW > 0) {
            int minW = dp(d, 236);
            int maxW = Math.max(minW, availW - dp(d, 44));
            int desiredW = Math.round(availW * (layout.widthPercent / 100f));
            int narrowed = Math.max(minW, Math.min(maxW, desiredW));
            if (narrowed < availW - dp(d, 40)) {
                cardW = narrowed;
                cardGravity = Gravity.BOTTOM | (isOneHandLeft ? Gravity.LEFT : Gravity.RIGHT);
            } else {
                isOneHand = false;
            }
        }
        final boolean isOneHandFinal = isOneHand;
        final int cardWFinal = cardW;

        final FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                cardW, ViewGroup.LayoutParams.MATCH_PARENT);
        cardLp.gravity = cardGravity;
        wrapper.addView(root, cardLp);
        VoiceOverlayEditor.applySurface(wrapper, root, pal, layout, d, bottomInset, false, isFloating, effectiveBottomMarginDp);

        final boolean insetInMargin = isCapsuleSurface || liftedCard;
        final int padH = dp(d, isCapsuleSurface ? (isOneHand ? 10 : 12) : (isOneHand ? 10 : 14));
        root.setPadding(padH, vmNormal.padTopPx, padH,
                vmNormal.padBotPx + (insetInMargin ? 0 : bottomInset));

        // Optional Apple-Intelligence style top edge glow for Aurora indicator mode
        final VoiceOverlayIndicator.AuroraEdgeView[] auroraRef = {null};
        if (VoiceOverlayLayout.IND_AURORA.equals(layout.indicatorStyle)) {
            VoiceOverlayIndicator.AuroraEdgeView localAurora =
                    new VoiceOverlayIndicator.AuroraEdgeView(ims, pal.accent, dark, isPreview);
            localAurora.setPaused(!isPreview && paused.get());
            FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(cardW, dp(d, 22));
            alp.gravity = Gravity.TOP | (isOneHand ? (isOneHandLeft ? Gravity.LEFT : Gravity.RIGHT) : 0);
            if (isCapsuleSurface) {
                int hm = dp(d, isOneHand ? 6 : 8);
                alp.leftMargin = hm;
                alp.rightMargin = hm;
                alp.topMargin = dp(d, 3);
            } else if (liftedCard && !isFloating) {
                int hm = dp(d, 4);
                alp.leftMargin = hm;
                alp.rightMargin = hm;
            }
            wrapper.addView(localAurora, alp);
            auroraRef[0] = localAurora;
            if (!isPreview) auroraEdgeView = localAurora;
        } else if (!isPreview) {
            auroraEdgeView = null;
        }

        // One-handed side rail on the open margin: flip left/right + expand full width + quick size
        final LinearLayout[] railRef = {null};
        if (isOneHand && cardW > 0) {
            int railW = Math.max(dp(d, 44), availW - cardW);
            int availRailH = Math.max(dp(d, 100), cardH - bottomInset - dp(d, effectiveBottomMarginDp));
            int railBtnDp = availRailH >= dp(d, 162) ? 38 : (availRailH >= dp(d, 134) ? 34 : 30);
            int railGapDp = availRailH >= dp(d, 162) ? 8 : 5;
            int railIconDp = railBtnDp >= 36 ? 17 : 15;

            LinearLayout rail = new LinearLayout(ims);
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setGravity(Gravity.CENTER);
            rail.setPadding(0, 0, 0, bottomInset + dp(d, effectiveBottomMarginDp));

            FrameLayout expandBtn = VoiceOverlayIcons.makeIconButton(ims,
                    VoiceOverlayIcons.ICON_EXPAND,
                    railIconDp, railIconDp, pal.card, pal.stroke, pal.fg, pal.ripple, d, 11, 1);
            expandBtn.setContentDescription(I18n.tr("На всю ширину", "Full width", "Ancho completo"));
            expandBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                VoiceOverlayLayout next = layout.copy();
                next.setPanelSideWithWidth(VoiceOverlayLayout.SIDE_FULL);
                if (!isPreview) {
                    VoiceOverlayLayout.save(ims, next);
                    activeLayout = next;
                }
                mountLivePanel(ims, next, isPreview, previewBackFn, previewSaveFn);
            });
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(d, railBtnDp), dp(d, railBtnDp));
            elp.bottomMargin = dp(d, railGapDp);
            rail.addView(expandBtn, elp);

            FrameLayout flipBtn = VoiceOverlayIcons.makeIconButton(ims,
                    isOneHandLeft ? VoiceOverlayIcons.ICON_CHEVRON_RIGHT : VoiceOverlayIcons.ICON_CHEVRON_LEFT,
                    railIconDp, railIconDp, pal.card, pal.stroke, pal.fg, pal.ripple, d, 11, 1);
            flipBtn.setContentDescription(isOneHandLeft
                    ? I18n.tr("Перенести вправо", "Move to right", "Mover a la derecha")
                    : I18n.tr("Перенести влево", "Move to left", "Mover a la izquierda"));
            flipBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                VoiceOverlayLayout next = layout.copy();
                next.panelSide = isOneHandLeft ? VoiceOverlayLayout.SIDE_RIGHT : VoiceOverlayLayout.SIDE_LEFT;
                next.pauseAlign = isOneHandLeft ? VoiceOverlayLayout.ALIGN_RIGHT : VoiceOverlayLayout.ALIGN_LEFT;
                if (!isPreview) {
                    VoiceOverlayLayout.save(ims, next);
                    activeLayout = next;
                }
                mountLivePanel(ims, next, isPreview, previewBackFn, previewSaveFn);
            });
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(d, railBtnDp), dp(d, railBtnDp));
            if (!isPreview) flp.bottomMargin = dp(d, railGapDp);
            rail.addView(flipBtn, flp);

            if (!isPreview) {
                FrameLayout sizeBtn = VoiceOverlayIcons.makeIconButton(ims,
                        VoiceOverlayIcons.ICON_RESIZE_V,
                        railIconDp, railIconDp, pal.card, pal.stroke, pal.accent, pal.ripple, d, 11, 1);
                sizeBtn.setContentDescription(I18n.tr("Размер и блоки", "Size & blocks", "Tamaño"));
                sizeBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    openLayoutEditor(ims, null, 1);
                });
                rail.addView(sizeBtn, new LinearLayout.LayoutParams(dp(d, railBtnDp), dp(d, railBtnDp)));
            }

            FrameLayout.LayoutParams railLp = new FrameLayout.LayoutParams(
                    railW, ViewGroup.LayoutParams.MATCH_PARENT);
            railLp.gravity = Gravity.BOTTOM | (isOneHandLeft ? Gravity.RIGHT : Gravity.LEFT);
            wrapper.addView(rail, railLp);
            railRef[0] = rail;
        }

        final IntCallback[] liveHeightApply = new IntCallback[1];
        final IntCallback[] liveWidthApply = new IntCallback[1];
        final FrameLayout[] topDragHitRef = {null};

        // Top live-resize drag handle (strictly bounded above topBar so it never steals taps from top-bar chips)
        final FrameLayout topHandleStrip;
        if (!isPreview && vmNormal.dragHandlePx > 0) {
            topHandleStrip = new FrameLayout(ims);
            View handlePill = new View(ims);
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setColor(VoiceOverlayIndicator.withAlpha(pal.sub, dark ? 135 : 110));
            pillBg.setCornerRadius(dp(d, 3));
            handlePill.setBackground(pillBg);
            FrameLayout.LayoutParams hpLp = new FrameLayout.LayoutParams(dp(d, 38), Math.max(dp(d, 3), Math.round(3f * d)));
            hpLp.gravity = Gravity.CENTER;
            topHandleStrip.addView(handlePill, hpLp);
            root.addView(topHandleStrip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, vmNormal.dragHandlePx));

            final FrameLayout topDragHit = new FrameLayout(ims);
            topDragHitRef[0] = topDragHit;
            topDragHit.setContentDescription(I18n.tr(
                    "Потяните вверх или вниз для изменения высоты",
                    "Drag up or down to resize height",
                    "Arrastra para cambiar la altura"));
            final int extraMarginPx = dp(d, effectiveBottomMarginDp);
            final int baseContentH = Math.max(dp(d, 130), baseBodyH - bottomInset);
            final int minDragH = Math.min(maxCeilingH,
                    Math.max(dp(d, willHaveTools ? 148 : 118), Math.round(baseContentH * (VoiceOverlayLayout.MIN_HEIGHT_PERCENT / 100f)))
                            + bottomInset + extraMarginPx);
            final float[] dragState = new float[3]; // [0]=startRawY, [1]=startH, [2]=lastPct
            final boolean[] dragMoved = {false};
            topDragHit.setOnTouchListener((v, ev) -> {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    draggingHandle = true;
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                    dragState[0] = ev.getRawY();
                    dragState[1] = wrapper.getHeight() > 0 ? wrapper.getHeight() : cardH;
                    dragState[2] = layout.heightPercent;
                    dragMoved[0] = false;
                    pillBg.setColor(pal.accent);
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    return true;
                }
                if (act == MotionEvent.ACTION_MOVE) {
                    float dy = dragState[0] - ev.getRawY();
                    if (!dragMoved[0] && Math.abs(dy) >= 4f * d) {
                        dragMoved[0] = true;
                    }
                    if (dragMoved[0]) {
                        float rawH = dragState[1] + dy;
                        // Gentle elastic rubber-band resistance past min/max bounds (gestures skill)
                        float overscrollY = 0f;
                        if (rawH < minDragH) {
                            overscrollY = (minDragH - rawH) * 0.20f;
                        } else if (rawH > maxCeilingH) {
                            overscrollY = -(rawH - maxCeilingH) * 0.20f;
                        }
                        wrapper.setTranslationY(overscrollY);
                        int targetH = Math.max(minDragH, Math.min(maxCeilingH, Math.round(rawH)));
                        int targetContentH = Math.max(1, targetH - bottomInset - extraMarginPx);
                        int pct = Math.max(VoiceOverlayLayout.MIN_HEIGHT_PERCENT,
                                Math.min(VoiceOverlayLayout.MAX_HEIGHT_PERCENT,
                                        Math.round(targetContentH * 100f / baseContentH)));
                        if (Math.abs(pct - 100) <= 2) {
                            pct = 100;
                            targetH = Math.max(minDragH, Math.min(maxCeilingH, baseContentH + bottomInset + extraMarginPx));
                        }
                        ViewGroup.LayoutParams wlp = wrapper.getLayoutParams();
                        if (wlp != null && wlp.height != targetH) {
                            wlp.height = targetH;
                            wrapper.setLayoutParams(wlp);
                        }
                        if (liveHeightApply[0] != null) {
                            liveHeightApply[0].accept(targetH);
                        }
                        dragState[2] = pct;
                        TextView st = statusTv;
                        if (st != null) {
                            setStatusTextSafe(ims, st, I18n.tr("Высота · ", "Height · ", "Altura · ") + pct + "%");
                        }
                        updateBackdropBlur(ims, inputArea, layout, false, targetH, d);
                    }
                    return true;
                }
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    draggingHandle = false;
                    pillBg.setColor(VoiceOverlayIndicator.withAlpha(pal.sub, dark ? 135 : 110));
                    if (wrapper.getTranslationY() != 0f) {
                        wrapper.animate()
                                .translationY(0f)
                                .setDuration(160L)
                                .setInterpolator(new PathInterpolator(0.25f, 1f, 0.5f, 1f))
                                .start();
                    }
                    if (dragMoved[0]) {
                        int newPct = Math.round(dragState[2]);
                        VoiceOverlayLayout next = layout.copy();
                        next.setHeightPercentClamped(newPct);
                        VoiceOverlayLayout.save(ims, next);
                        activeLayout = next;
                        TextView st = statusTv;
                        if (st != null) {
                            setStatusTextSafe(ims, st, paused.get()
                                    ? I18n.tr("На паузе", "Paused", "En pausa")
                                    : I18n.tr("Слушаю…", "Listening…", "Escuchando…"));
                        }
                    }
                    return true;
                }
                return false;
            });

            int hitW = (isOneHandFinal && cardWFinal > 0)
                    ? Math.max(dp(d, 112), Math.round(cardWFinal * 0.52f))
                    : dp(d, 168);
            int safeHitH = Math.max(dp(d, 20), Math.min(dp(d, 26),
                    vmNormal.padTopPx + vmNormal.dragHandlePx + dp(d, 8)));
            FrameLayout.LayoutParams hitLp = new FrameLayout.LayoutParams(hitW, safeHitH);
            if (isOneHandFinal && cardWFinal > 0) {
                hitLp.gravity = Gravity.TOP | (isOneHandLeft ? Gravity.LEFT : Gravity.RIGHT);
                int sidePad = Math.max(0, (cardWFinal - hitW) / 2);
                if (isOneHandLeft) hitLp.leftMargin = sidePad;
                else hitLp.rightMargin = sidePad;
            } else {
                hitLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            }
            wrapper.addView(topDragHit, hitLp);
        } else {
            topHandleStrip = null;
        }

        // Inner-edge live-resize drag handle for one-hand width adjustment
        if (!isPreview && isOneHand && availW > 0 && cardW > 0) {
            FrameLayout sideHandle = new FrameLayout(ims);
            sideHandle.setContentDescription(I18n.tr(
                    "Потяните край для изменения ширины",
                    "Drag edge to resize width",
                    "Arrastra para cambiar el ancho"));
            View sidePill = new View(ims);
            GradientDrawable spBg = new GradientDrawable();
            spBg.setColor(VoiceOverlayIndicator.withAlpha(pal.accent, dark ? 175 : 155));
            spBg.setCornerRadius(dp(d, 3));
            sidePill.setBackground(spBg);
            FrameLayout.LayoutParams spLp = new FrameLayout.LayoutParams(Math.max(dp(d, 3), Math.round(3.2f * d)), dp(d, 34));
            spLp.gravity = Gravity.CENTER;
            sideHandle.addView(sidePill, spLp);

            final int minCardW = dp(d, 236);
            final float[] wState = new float[3]; // [0]=startRawX, [1]=startW, [2]=lastPct
            final boolean[] wMoved = {false};
            sideHandle.setOnTouchListener((v, ev) -> {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    draggingHandle = true;
                    wState[0] = ev.getRawX();
                    View cardHost = customRectOverlayRef[0] != null ? customRectOverlayRef[0] : root;
                    wState[1] = cardHost.getWidth() > 0 ? cardHost.getWidth() : cardWFinal;
                    wState[2] = layout.widthPercent;
                    wMoved[0] = false;
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    return true;
                }
                if (act == MotionEvent.ACTION_MOVE) {
                    float dx = isOneHandLeft ? (ev.getRawX() - wState[0]) : (wState[0] - ev.getRawX());
                    if (!wMoved[0] && Math.abs(dx) >= 4f * d) {
                        wMoved[0] = true;
                    }
                    if (wMoved[0]) {
                        int targetW = Math.max(minCardW, Math.min(availW, Math.round(wState[1] + dx)));
                        View cardHost = customRectOverlayRef[0] != null ? customRectOverlayRef[0] : root;
                        ViewGroup.LayoutParams hostLp = cardHost.getLayoutParams();
                        if (hostLp != null) {
                            hostLp.width = targetW;
                            cardHost.setLayoutParams(hostLp);
                        }
                        if (auroraRef[0] != null) {
                            ViewGroup.LayoutParams alp = auroraRef[0].getLayoutParams();
                            if (alp != null) {
                                alp.width = targetW;
                                auroraRef[0].setLayoutParams(alp);
                            }
                        }
                        if (topDragHitRef[0] != null) {
                            FrameLayout.LayoutParams hlp = (FrameLayout.LayoutParams) topDragHitRef[0].getLayoutParams();
                            if (hlp != null) {
                                int newHitW = Math.max(dp(d, 96), Math.round(targetW * 0.44f));
                                hlp.width = newHitW;
                                int sidePad = Math.max(0, (targetW - newHitW) / 2);
                                if (isOneHandLeft) hlp.leftMargin = sidePad;
                                else hlp.rightMargin = sidePad;
                                topDragHitRef[0].setLayoutParams(hlp);
                            }
                        }
                        if (railRef[0] != null) {
                            int remW = availW - targetW;
                            if (remW < dp(d, 40)) {
                                railRef[0].setVisibility(View.GONE);
                            } else {
                                railRef[0].setVisibility(View.VISIBLE);
                                ViewGroup.LayoutParams rlp = railRef[0].getLayoutParams();
                                if (rlp != null) {
                                    rlp.width = remW;
                                    railRef[0].setLayoutParams(rlp);
                                }
                            }
                        }
                        if (liveWidthApply[0] != null) {
                            liveWidthApply[0].accept(targetW);
                        }
                        FrameLayout.LayoutParams curShLp = (FrameLayout.LayoutParams) sideHandle.getLayoutParams();
                        if (curShLp != null) {
                            int newEdge = Math.max(0, targetW - dp(d, 8));
                            if (isOneHandLeft) curShLp.leftMargin = newEdge;
                            else curShLp.rightMargin = newEdge;
                            sideHandle.setLayoutParams(curShLp);
                        }
                        int pct = Math.max(VoiceOverlayLayout.MIN_WIDTH_PERCENT,
                                Math.min(VoiceOverlayLayout.MAX_WIDTH_PERCENT,
                                        Math.round(targetW * 100f / availW)));
                        wState[2] = pct;
                        TextView st = statusTv;
                        if (st != null) {
                            setStatusTextSafe(ims, st, pct >= 96
                                    ? I18n.tr("Ширина · На всю (100%)", "Width · Full (100%)", "Ancho · 100%")
                                    : (I18n.tr("Ширина · ", "Width · ", "Ancho · ") + pct + "%"));
                        }
                    }
                    return true;
                }
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    draggingHandle = false;
                    if (wMoved[0]) {
                        int newPct = Math.round(wState[2]);
                        VoiceOverlayLayout next = layout.copy();
                        next.setWidthPercentClamped(newPct);
                        VoiceOverlayLayout.save(ims, next);
                        activeLayout = next;
                        mountLivePanel(ims, next, false, null, null);
                    }
                    return true;
                }
                return false;
            });

            FrameLayout.LayoutParams shLp = new FrameLayout.LayoutParams(dp(d, 16), dp(d, 64));
            shLp.gravity = Gravity.CENTER_VERTICAL | (isOneHandLeft ? Gravity.LEFT : Gravity.RIGHT);
            int edgeOffset = Math.max(0, cardW - dp(d, 8));
            if (isOneHandLeft) {
                shLp.leftMargin = edgeOffset;
            } else {
                shLp.rightMargin = edgeOffset;
            }
            shLp.bottomMargin = bottomInset / 2;
            wrapper.addView(sideHandle, shLp);
        }

        // Preview header bar when inspecting live layout from editor
        final TextView[] prevRectToggleRef = {null};
        final LinearLayout[] prevBarRef = {null};
        if (isPreview) {
            LinearLayout prevBar = new LinearLayout(ims);
            prevBarRef[0] = prevBar;
            prevBar.setOrientation(LinearLayout.HORIZONTAL);
            prevBar.setGravity(Gravity.CENTER_VERTICAL);

            TextView prevBack = VoiceOverlayEditor.makeChip(ims,
                    I18n.tr("В редактор", "Back to editor", "Al editor"),
                    pal.card, pal.stroke, pal.fg, pal.ripple, d, 11, 10, 4, 10);
            VoiceOverlayIcons.setStartIcon(prevBack, VoiceOverlayIcons.ICON_ARROW_LEFT, 13, pal.fg, 5);
            prevBack.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (previewBackFn != null) previewBackFn.run();
            });
            prevBar.addView(prevBack);

            if (layout.isCustomGestureRectMode()) {
                TextView rectToggle = VoiceOverlayEditor.makeChip(ims,
                        I18n.tr("Тест жестов", "Test gestures", "Probar"),
                        pal.card, pal.accent, pal.accent, pal.ripple, d, 10, 8, 4, 10);
                rectToggle.setSingleLine(true);
                rectToggle.setEllipsize(TextUtils.TruncateAt.END);
                rectToggle.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    VoiceOverlayGestureController.CustomGestureRectOverlay ov = customRectOverlayRef[0];
                    if (ov == null) return;
                    boolean nextEdit = !ov.isEditBoundsMode();
                    ov.setEditBoundsMode(nextEdit);
                    rectToggle.setText(nextEdit
                            ? I18n.tr("Тест жестов", "Test gestures", "Probar")
                            : I18n.tr("Двигать зону", "Move zone", "Mover zona"));
                });
                LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rtLp.leftMargin = dp(d, 5);
                prevBar.addView(rectToggle, rtLp);
                prevRectToggleRef[0] = rectToggle;
            }

            prevBar.addView(new View(ims), new LinearLayout.LayoutParams(0, 1, 1f));

            TextView prevSave = VoiceOverlayEditor.makeChip(ims,
                    I18n.tr("Сохранить", "Save", "Guardar"),
                    pal.done, pal.done, pal.doneFg, pal.ripple, d, 11, 10, 4, 10);
            VoiceOverlayIcons.setStartIcon(prevSave, VoiceOverlayIcons.ICON_CHECK, 13, pal.doneFg, 5);
            prevSave.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (previewSaveFn != null) previewSaveFn.run();
            });
            prevBar.addView(prevSave);

            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pbLp.bottomMargin = dp(d, 4);
            root.addView(prevBar, pbLp);
        }

        // Floating switcher card (engine & language strips float over the panel so opening them never causes layout jump)
        final LinearLayout floatingSwitcherCard = new LinearLayout(ims);
        floatingSwitcherCard.setOrientation(LinearLayout.VERTICAL);
        floatingSwitcherCard.setVisibility(View.GONE);
        floatingSwitcherCard.setClickable(true);
        floatingSwitcherCard.setElevation(dp(d, 8));
        floatingSwitcherCard.setPadding(dp(d, 8), dp(d, 5), dp(d, 8), dp(d, 5));
        GradientDrawable swBg = new GradientDrawable();
        swBg.setColor(pal.card);
        swBg.setCornerRadius(dp(d, 12));
        swBg.setStroke(dp(d, 1), pal.stroke);
        floatingSwitcherCard.setBackground(swBg);

        final android.widget.HorizontalScrollView enginePickerScroll = new android.widget.HorizontalScrollView(ims);
        enginePickerScroll.setHorizontalScrollBarEnabled(false);
        enginePickerScroll.setVisibility(View.GONE);
        final LinearLayout enginePickerRow = new LinearLayout(ims);
        enginePickerRow.setOrientation(LinearLayout.HORIZONTAL);
        enginePickerRow.setGravity(Gravity.CENTER_VERTICAL);
        enginePickerRow.setPadding(0, dp(d, 2), 0, dp(d, 2));
        enginePickerScroll.addView(enginePickerRow);

        final android.widget.HorizontalScrollView multiLangScroll = new android.widget.HorizontalScrollView(ims);
        multiLangScroll.setHorizontalScrollBarEnabled(false);
        multiLangScroll.setVisibility(View.GONE);
        final LinearLayout multiLangRow = new LinearLayout(ims);
        multiLangRow.setOrientation(LinearLayout.HORIZONTAL);
        multiLangRow.setGravity(Gravity.CENTER_VERTICAL);
        multiLangRow.setPadding(0, dp(d, 2), 0, dp(d, 2));
        multiLangScroll.addView(multiLangRow);

        floatingSwitcherCard.addView(enginePickerScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        floatingSwitcherCard.addView(multiLangScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable syncFloatingSwitcherVisibility = () -> {
            boolean anyVisible = enginePickerScroll.getVisibility() == View.VISIBLE
                    || multiLangScroll.getVisibility() == View.VISIBLE;
            if (anyVisible) {
                if (floatingSwitcherCard.getVisibility() != View.VISIBLE) {
                    floatingSwitcherCard.setPivotX(0f);
                    floatingSwitcherCard.setPivotY(0f);
                    floatingSwitcherCard.setAlpha(0f);
                    floatingSwitcherCard.setScaleX(0.96f);
                    floatingSwitcherCard.setScaleY(0.96f);
                    floatingSwitcherCard.setTranslationY(-dp(d, 4));
                    floatingSwitcherCard.setVisibility(View.VISIBLE);
                    floatingSwitcherCard.animate()
                            .alpha(1f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .translationY(0f)
                            .setDuration(140L)
                            .setInterpolator(new PathInterpolator(0.25f, 1f, 0.5f, 1f))
                            .start();
                }
            } else if (floatingSwitcherCard.getVisibility() == View.VISIBLE) {
                floatingSwitcherCard.animate()
                        .alpha(0f)
                        .scaleX(0.97f)
                        .scaleY(0.97f)
                        .translationY(-dp(d, 3))
                        .setDuration(90L)
                        .withEndAction(() -> floatingSwitcherCard.setVisibility(View.GONE))
                        .start();
            }
        };

        final Runnable[] applyCompactMode = new Runnable[3]; // kept for API compatibility; floating switcher never squishes layout
        applyCompactMode[0] = syncFloatingSwitcherVisibility;
        applyCompactMode[1] = syncFloatingSwitcherVisibility;
        applyCompactMode[2] = syncFloatingSwitcherVisibility;
        final Runnable[] rebuildEnginePickerRef = {null};
        final Runnable[] rebuildMultiLangPickerRef = {null};

        final Runnable rebuildEnginePicker = () -> {
            enginePickerRow.removeAllViews();
            java.util.List<String> ready = listReadyEngines(ims);
            String cur = GigaAmVoiceConfig.getEngine(ims);
            for (String eng : ready) {
                boolean selected = eng.equals(cur);
                TextView chip = VoiceOverlayEditor.makeChip(ims, formatEngineChipLabel(ims, eng),
                        selected ? pal.accent : pal.card,
                        selected ? pal.accent : pal.stroke,
                        selected ? pal.accentFg : pal.fg,
                        pal.ripple, d, 11, 9, 4, 10);
                chip.setOnClickListener(cv -> {
                    cv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    boolean wasSelected = eng.equals(GigaAmVoiceConfig.getEngine(ims));
                    boolean hasLangStrip = supportsInlineLangPicker(eng);
                    if (wasSelected && hasLangStrip && multiLangScroll.getVisibility() == View.VISIBLE) {
                        // Tapping the already-active multi-lang engine chip while its language row is open closes both
                        beginSwitcherTransition(root);
                        enginePickerScroll.setVisibility(View.GONE);
                        multiLangScroll.setVisibility(View.GONE);
                        TextView ep = enginePillTv;
                        if (ep != null) {
                            ep.setText(formatEngineLabel(ims));
                            VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                        }
                        if (applyCompactMode[0] != null) applyCompactMode[0].run();
                        return;
                    }
                    GigaAmVoiceConfig.setEngine(ims, eng);
                    activeEngine = eng;
                    detectedTinyAsrLang = "";
                    if (!wasSelected && recording.get()) {
                        resetCurrentPhraseBuffer();
                    }
                    TextView mp = modePillTv;
                    if (mp != null) mp.setText(formatModeOnlyLabel(ims));
                    TextView ml = multiLangBtnTv;
                    if (ml != null) ml.setText(formatMultiLangBtnLabel(ims));
                    beginSwitcherTransition(root);
                    if (hasLangStrip) {
                        // Immediately show language choices right below TinyASR / Multi v2 so user can pick in 1 tap
                        if (rebuildEnginePickerRef[0] != null) rebuildEnginePickerRef[0].run();
                        if (rebuildMultiLangPickerRef[0] != null) rebuildMultiLangPickerRef[0].run();
                        multiLangScroll.setVisibility(View.VISIBLE);
                        TextView ep = enginePillTv;
                        if (ep != null) {
                            ep.setText(formatEngineLabel(ims));
                            VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_UP, 11, pal.fg, 4);
                        }
                        if (applyCompactMode[2] != null) applyCompactMode[2].run();
                    } else {
                        enginePickerScroll.setVisibility(View.GONE);
                        multiLangScroll.setVisibility(View.GONE);
                        TextView ep = enginePillTv;
                        if (ep != null) {
                            ep.setText(formatEngineLabel(ims));
                            VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                        }
                        if (applyCompactMode[0] != null) applyCompactMode[0].run();
                    }
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(d, 5);
                enginePickerRow.addView(chip, clp);
            }
            TextView gearChip = VoiceOverlayEditor.makeChip(ims,
                    I18n.tr("API / модели", "API / models", "API / modelos"),
                    pal.card, pal.stroke, pal.sub, pal.ripple, d, 11, 8, 4, 10);
            VoiceOverlayIcons.setStartIcon(gearChip, VoiceOverlayIcons.ICON_GEAR, 13, pal.sub, 5);
            gearChip.setOnClickListener(cv -> {
                cv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openVoiceSettings(ims);
            });
            enginePickerRow.addView(gearChip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        };
        rebuildEnginePickerRef[0] = rebuildEnginePicker;

        final Runnable rebuildMultiLangPicker = () -> {
            multiLangRow.removeAllViews();
            TextView langPrefix = new TextView(ims);
            langPrefix.setText(I18n.tr("Язык:", "Lang:", "Idioma:"));
            langPrefix.setTextColor(pal.sub);
            langPrefix.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
            langPrefix.setTypeface(Typeface.DEFAULT_BOLD);
            langPrefix.setIncludeFontPadding(false);
            LinearLayout.LayoutParams lpPrefix = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lpPrefix.rightMargin = dp(d, 6);
            multiLangRow.addView(langPrefix, lpPrefix);

            boolean isTiny = GigaAmVoiceConfig.ENGINE_TINYASR.equals(GigaAmVoiceConfig.getEngine(ims));
            if (isTiny) {
                String curLang = GigaAmVoiceConfig.getTinyAsrLang(ims);
                String pack = GigaAmVoiceConfig.getTinyAsrPack(ims);
                String[] packLangs = GigaAmVoiceConfig.tinyAsrPackLangs(pack);
                java.util.ArrayList<String> allCodes = new java.util.ArrayList<>();
                allCodes.add(GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE);
                allCodes.add(GigaAmVoiceConfig.TINYASR_LANG_AUTO_LAYOUT);
                for (String code : packLangs) {
                    String c = code.trim();
                    if (!c.isEmpty() && !allCodes.contains(c)) allCodes.add(c);
                }
                for (String code : allCodes) {
                    boolean selected = code.equalsIgnoreCase(curLang);
                    String chipTxt = GigaAmVoiceConfig.formatTinyAsrLangShort(code);
                    TextView chip = VoiceOverlayEditor.makeChip(ims, chipTxt,
                            selected ? pal.accent : pal.card,
                            selected ? pal.accent : pal.stroke,
                            selected ? pal.accentFg : pal.fg,
                            pal.ripple, d, 11, 10, 5, 12);
                    chip.setOnClickListener(cv -> {
                        cv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        GigaAmVoiceConfig.setTinyAsrLang(ims, code);
                        detectedTinyAsrLang = "";
                        if (recording.get()) {
                            resetCurrentPhraseBuffer();
                        }
                        TextView ep = enginePillTv;
                        if (ep != null) {
                            ep.setText(formatEngineLabel(ims));
                            VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                        }
                        TextView ml = multiLangBtnTv;
                        if (ml != null) ml.setText(formatMultiLangBtnLabel(ims));
                        if (GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE.equals(code)
                                && !GigaAmVoiceConfig.isTinyAsrLidReady(ims)) {
                            showToast(ims, I18n.tr(
                                    "Докачайте TinyLID (~3.7 МБ) в настройках голоса — пока работает авто по раскладке",
                                    "Download TinyLID (~3.7 MB) in voice settings — using layout auto for now",
                                    "Descarga TinyLID (~3.7 MB) en ajustes"));
                        }
                        beginSwitcherTransition(root);
                        enginePickerScroll.setVisibility(View.GONE);
                        multiLangScroll.setVisibility(View.GONE);
                        if (applyCompactMode[0] != null) applyCompactMode[0].run();
                    });
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.rightMargin = dp(d, 5);
                    multiLangRow.addView(chip, clp);
                }
                return;
            }
            String curLang = GigaAmVoiceConfig.getMultilingualLang(ims);
            java.util.ArrayList<String> allCodes = new java.util.ArrayList<>();
            allCodes.add(GigaAmVoiceConfig.MULTILINGUAL_LANG_AUTO);
            for (String code : GigaAmVoiceConfig.MULTILINGUAL_LANG_CODES) {
                if (!GigaAmVoiceConfig.MULTILINGUAL_LANG_AUTO.equals(code)) {
                    allCodes.add(code);
                }
            }
            for (String code : allCodes) {
                boolean selected = code.equals(curLang);
                String chipTxt = GigaAmVoiceConfig.MULTILINGUAL_LANG_AUTO.equals(code)
                        ? I18n.tr("Авто", "Auto", "Auto")
                        : code.toUpperCase(Locale.US);
                TextView chip = VoiceOverlayEditor.makeChip(ims, chipTxt,
                        selected ? pal.accent : pal.card,
                        selected ? pal.accent : pal.stroke,
                        selected ? pal.accentFg : pal.fg,
                        pal.ripple, d, 11, 10, 5, 12);
                chip.setOnClickListener(cv -> {
                    cv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    GigaAmVoiceConfig.setMultilingualLang(ims, code);
                    if (GigaAmVoiceConfig.isMultilingualReady(ims)
                            && !GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(GigaAmVoiceConfig.getEngine(ims))) {
                        GigaAmVoiceConfig.setEngine(ims, GigaAmVoiceConfig.ENGINE_MULTILINGUAL);
                        activeEngine = GigaAmVoiceConfig.ENGINE_MULTILINGUAL;
                        TextView mp = modePillTv;
                        if (mp != null) mp.setText(formatModeOnlyLabel(ims));
                    }
                    TextView ep = enginePillTv;
                    if (ep != null) {
                        ep.setText(formatEngineLabel(ims));
                        VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                    }
                    TextView ml = multiLangBtnTv;
                    if (ml != null) ml.setText(formatMultiLangBtnLabel(ims));
                    beginSwitcherTransition(root);
                    enginePickerScroll.setVisibility(View.GONE);
                    multiLangScroll.setVisibility(View.GONE);
                    if (applyCompactMode[0] != null) applyCompactMode[0].run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(d, 5);
                multiLangRow.addView(chip, clp);
            }
        };
        rebuildMultiLangPickerRef[0] = rebuildMultiLangPicker;

        final Runnable toggleEnginePicker = () -> {
            if (isPreview) return;
            beginSwitcherTransition(root);
            TextView ep = enginePillTv;
            if (enginePickerScroll.getVisibility() == View.VISIBLE) {
                enginePickerScroll.setVisibility(View.GONE);
                multiLangScroll.setVisibility(View.GONE);
                if (ep != null) {
                    ep.setText(formatEngineLabel(ims));
                    VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                }
                if (applyCompactMode[0] != null) {
                    applyCompactMode[0].run();
                }
            } else {
                rebuildEnginePicker.run();
                enginePickerScroll.setVisibility(View.VISIBLE);
                boolean showLangRow = supportsInlineLangPicker(GigaAmVoiceConfig.getEngine(ims));
                if (showLangRow) {
                    rebuildMultiLangPicker.run();
                    multiLangScroll.setVisibility(View.VISIBLE);
                } else {
                    multiLangScroll.setVisibility(View.GONE);
                }
                if (ep != null) {
                    ep.setText(formatEngineLabel(ims));
                    VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_UP, 11, pal.fg, 4);
                }
                if (showLangRow && applyCompactMode[2] != null) {
                    applyCompactMode[2].run();
                } else if (applyCompactMode[1] != null) {
                    applyCompactMode[1].run();
                }
            }
        };

        final Runnable toggleMultiLangPicker = () -> {
            if (isPreview) return;
            beginSwitcherTransition(root);
            if (multiLangScroll.getVisibility() == View.VISIBLE && enginePickerScroll.getVisibility() != View.VISIBLE) {
                multiLangScroll.setVisibility(View.GONE);
                if (applyCompactMode[0] != null) {
                    applyCompactMode[0].run();
                }
            } else {
                enginePickerScroll.setVisibility(View.GONE);
                TextView ep = enginePillTv;
                if (ep != null) {
                    ep.setText(formatEngineLabel(ims));
                    VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                }
                rebuildMultiLangPicker.run();
                multiLangScroll.setVisibility(View.VISIBLE);
                if (applyCompactMode[1] != null) applyCompactMode[1].run();
            }
        };

        // 1. Top bar (optional; when hidden, show a subtle top-right corner edit+close cluster)
        final View[] topBarRef = {null};
        if (layout.showTopBar) {
            LinearLayout topBar = new LinearLayout(ims);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            int chipPadH = isOneHandFinal ? 7 : 9;
            int chipPadV = vmNormal.topChipPadVDp;
            int topBtnPx = Math.max(dp(d, 24), Math.min(dp(d, 32), vmNormal.topBarPx));

            TextView epTv = VoiceOverlayEditor.makeChip(ims, formatEngineLabel(ims),
                    pal.card, pal.stroke, pal.fg, pal.ripple, d, isOneHandFinal ? 11 : 12, chipPadH, chipPadV, 11);
            VoiceOverlayIcons.setEndIcon(epTv, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
            epTv.setSingleLine(true);
            epTv.setEllipsize(TextUtils.TruncateAt.END);
            if (!isPreview) {
                epTv.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    toggleEnginePicker.run();
                });
                epTv.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    openVoiceSettings(ims);
                    return true;
                });
                enginePillTv = epTv;
            }
            android.widget.HorizontalScrollView pillsScroll = new android.widget.HorizontalScrollView(ims);
            pillsScroll.setHorizontalScrollBarEnabled(false);
            pillsScroll.setHorizontalFadingEdgeEnabled(true);
            pillsScroll.setFadingEdgeLength(dp(d, 12));
            pillsScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            LinearLayout pillsRow = new LinearLayout(ims);
            pillsRow.setOrientation(LinearLayout.HORIZONTAL);
            pillsRow.setGravity(Gravity.CENTER_VERTICAL);
            pillsScroll.addView(pillsRow, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams epLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            epLp.rightMargin = dp(d, 5);
            pillsRow.addView(epTv, epLp);

            if (layout.showModePill) {
                TextView mpTv = VoiceOverlayEditor.makeChip(ims, formatModeOnlyLabel(ims),
                        pal.card, pal.stroke, pal.sub, pal.ripple, d, isOneHandFinal ? 10 : 11, chipPadH - 1, chipPadV, 11);
                mpTv.setSingleLine(true);
                mpTv.setEllipsize(TextUtils.TruncateAt.END);
                if (!isPreview) {
                    mpTv.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        if (!GigaAmVoiceConfig.isCloudEngineSelected(ims)) {
                            boolean nextStream = !GigaAmVoiceConfig.isStreamingMode(ims);
                            GigaAmVoiceConfig.setDictationMode(ims, nextStream
                                    ? GigaAmVoiceConfig.MODE_STREAMING : GigaAmVoiceConfig.MODE_ON_STOP);
                            mpTv.setText(formatModeOnlyLabel(ims));
                        }
                    });
                    modePillTv = mpTv;
                }
                pillsRow.addView(mpTv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else if (!isPreview) {
                modePillTv = null;
            }

            LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            psLp.rightMargin = dp(d, 4);
            topBar.addView(pillsScroll, psLp);

            if (layout.showTimer) {
                TextView tmTv = new TextView(ims);
                tmTv.setFontFeatureSettings("tnum");
                tmTv.setText(isPreview ? "00:12" : formatCurrentTimer());
                tmTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP,
                        VoiceOverlayEditor.clampedTextDp(ims, isOneHandFinal ? 11.5f : 12.5f, 1.10f));
                tmTv.setIncludeFontPadding(false);
                tmTv.setTextColor(paused.get() && !isPreview ? pal.sub : pal.accent);
                tmTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                tmTv.setPadding(dp(d, 4), 0, dp(d, 4), 0);
                if (!isPreview) timerTv = tmTv;
                topBar.addView(tmTv);
            } else if (!isPreview) {
                timerTv = null;
            }

            if (!isPreview) {
                FrameLayout editBtn = VoiceOverlayIcons.makeIconButton(ims,
                        VoiceOverlayIcons.ICON_EDIT, 15, 15,
                        Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 14, 0);
                editBtn.setContentDescription(I18n.tr("Редактировать панель", "Edit panel", "Editar panel"));
                editBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    openLayoutEditor(ims, null);
                });
                topBar.addView(editBtn, new LinearLayout.LayoutParams(topBtnPx, topBtnPx));
            }

            FrameLayout closeBtn = VoiceOverlayIcons.makeIconButton(ims,
                    VoiceOverlayIcons.ICON_CLOSE, 14, 14,
                    Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 14, 0);
            closeBtn.setContentDescription(I18n.tr("Закрыть", "Close", "Cerrar"));
            if (!isPreview) {
                closeBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    cancelAndHide();
                });
            }
            topBar.addView(closeBtn, new LinearLayout.LayoutParams(topBtnPx, topBtnPx));

            root.addView(topBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, vmNormal.topBarPx));
            topBarRef[0] = topBar;
        } else {
            if (!isPreview) {
                enginePillTv = null;
                modePillTv = null;
                timerTv = null;
                // Subtle corner edit + close strip so user can never lock themselves out
                LinearLayout corner = new LinearLayout(ims);
                corner.setOrientation(LinearLayout.HORIZONTAL);
                corner.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                int cornerBtnPx = Math.max(dp(d, 22), Math.min(dp(d, 28), vmNormal.topBarPx));

                FrameLayout editBtn = VoiceOverlayIcons.makeIconButton(ims,
                        VoiceOverlayIcons.ICON_EDIT, 14, 14,
                        Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 13, 0);
                editBtn.setContentDescription(I18n.tr("Редактировать панель", "Edit panel", "Editar panel"));
                editBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    openLayoutEditor(ims, null);
                });
                corner.addView(editBtn, new LinearLayout.LayoutParams(cornerBtnPx, cornerBtnPx));

                FrameLayout closeBtn = VoiceOverlayIcons.makeIconButton(ims,
                        VoiceOverlayIcons.ICON_CLOSE, 13, 13,
                        Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 13, 0);
                closeBtn.setContentDescription(I18n.tr("Закрыть", "Close", "Cerrar"));
                closeBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    cancelAndHide();
                });
                corner.addView(closeBtn, new LinearLayout.LayoutParams(cornerBtnPx, cornerBtnPx));

                root.addView(corner, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, vmNormal.topBarPx));
                topBarRef[0] = corner;
            }
        }

        // Mount floating engine/language switcher over the panel right below the top bar (zero layout jump)
        int swTopMargin = vmNormal.padTopPx + vmNormal.dragHandlePx + vmNormal.topBarPx + dp(d, isCapsuleSurface ? 6 : 3);
        int swW = (isOneHandFinal && cardWFinal > 0)
                ? Math.max(dp(d, 180), cardWFinal - padH * 2)
                : ViewGroup.LayoutParams.MATCH_PARENT;
        FrameLayout.LayoutParams swLp = new FrameLayout.LayoutParams(swW, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (isOneHandFinal && cardWFinal > 0) {
            swLp.gravity = Gravity.TOP | (isOneHandLeft ? Gravity.LEFT : Gravity.RIGHT);
            if (isOneHandLeft) swLp.leftMargin = padH;
            else swLp.rightMargin = padH;
        } else {
            swLp.gravity = Gravity.TOP;
            swLp.leftMargin = padH;
            swLp.rightMargin = padH;
        }
        swLp.topMargin = swTopMargin;
        wrapper.addView(floatingSwitcherCard, swLp);

        // 2. Center: status + modern Glow indicator (or strictly bounded classic Play/Pause button)
        // BoundedCenterLayout guarantees at measure-time that the indicator / circular Play button
        // NEVER clips or overlaps buttons even when model picker opens or font scale is increased.
        final BoundedCenterLayout center = new BoundedCenterLayout(ims, d);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setClipChildren(true);
        center.setClipToPadding(true);

        boolean isClassicBtn = VoiceOverlayLayout.IND_BUTTON.equals(layout.indicatorStyle);
        final TextView localStatusTv = new TextView(ims);
        String initialStatus;
        if (isPreview) {
            initialStatus = formatPreviewStatus(layout, effectiveBottomMarginDp);
        } else if (paused.get()) {
            initialStatus = I18n.tr("На паузе", "Paused", "En pausa");
        } else if (showOnboardingHintThisSession) {
            initialStatus = I18n.tr(
                    "Совет: тяните ручку для размера · ✎ — редактор",
                    "Tip: drag handle to resize · ✎ editor",
                    "Consejo: arrastra para tamaño · ✎ editor");
        } else {
            initialStatus = I18n.tr("Говорите…", "Speak now…", "Habla ahora…");
        }
        localStatusTv.setText(initialStatus);
        localStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP,
                safeStatusTextDp(ims, vmNormal.statusTextSp, vmNormal.statusPx, d));
        localStatusTv.setIncludeFontPadding(false);
        localStatusTv.setTextColor(isClassicBtn ? pal.fg : pal.sub);
        localStatusTv.setGravity(Gravity.CENTER);
        localStatusTv.setSingleLine(true);
        localStatusTv.setEllipsize(isPreview ? TextUtils.TruncateAt.END : TextUtils.TruncateAt.START);
        localStatusTv.setPadding(dp(d, 8), 0, dp(d, 8), 0);
        final LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, vmNormal.statusPx));
        stLp.bottomMargin = vmNormal.statusGapPx;
        if (layout.showStatus) {
            localStatusTv.setVisibility(vmNormal.showStatusEffective ? View.VISIBLE : View.GONE);
            center.addView(localStatusTv, stLp);
            if (!isPreview) statusTv = localStatusTv;
        } else if (!isPreview) {
            statusTv = null;
        }

        boolean isPausedNow = !isPreview && paused.get();
        final VoiceOverlayIndicator.LiveIndicatorView[] indHolder = new VoiceOverlayIndicator.LiveIndicatorView[1];
        final LinearLayout.LayoutParams[] indLpHolder = new LinearLayout.LayoutParams[1];
        final WaveformView[] waveHolder = new WaveformView[1];
        final LinearLayout.LayoutParams[] waveLpHolder = new LinearLayout.LayoutParams[1];
        final FrameLayout[] pauseBoxHolder = new FrameLayout[1];
        final LinearLayout.LayoutParams[] pauseLpHolder = new LinearLayout.LayoutParams[1];

        if (!isClassicBtn) {
            VoiceOverlayIndicator.LiveIndicatorView localInd =
                    new VoiceOverlayIndicator.LiveIndicatorView(
                            ims, layout.indicatorStyle, pal, layout.showWaveform, isPausedNow, isPreview);
            localInd.setContentDescription(isPausedNow
                    ? I18n.tr("Продолжить запись", "Resume recording", "Reanudar")
                    : I18n.tr("Поставить на паузу", "Pause recording", "Pausar"));
            if (!isPreview) {
                if (layout.gesturesEnabled && !layout.isCustomGestureRectMode()) {
                    localInd.setClickable(false);
                } else {
                    localInd.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        togglePause();
                    });
                }
                liveIndicatorView = localInd;
                pauseBtnBox = null;
                pauseIconView = null;
                waveformView = null;
            }
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, vmNormal.indicatorPx);
            ilp.leftMargin = dp(d, isOneHandFinal ? 2 : 6);
            ilp.rightMargin = dp(d, isOneHandFinal ? 2 : 6);
            center.addView(localInd, ilp);
            indHolder[0] = localInd;
            indLpHolder[0] = ilp;
        } else {
            LinearLayout waveRow = new LinearLayout(ims);
            waveRow.setOrientation(LinearLayout.HORIZONTAL);
            waveRow.setClipChildren(true);
            waveRow.setClipToPadding(true);
            if (VoiceOverlayLayout.ALIGN_LEFT.equals(layout.pauseAlign)) {
                waveRow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            } else if (VoiceOverlayLayout.ALIGN_RIGHT.equals(layout.pauseAlign)) {
                waveRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            } else {
                waveRow.setGravity(Gravity.CENTER);
            }

            int waveCol = VoiceOverlayLayout.ACCENT_RED.equals(layout.accentColor)
                    ? (dark ? 0xFF60A5FA : 0xFF2563EB) : pal.accent;
            final WaveformView localWave = new WaveformView(ims, waveCol);
            localWave.setPaused(isPausedNow);
            if (isPreview) localWave.setPreviewBars();
            final LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    dp(d, isOneHandFinal ? 92 : 118), Math.min(dp(d, 34), Math.max(dp(d, 20), vmNormal.indicatorPx - dp(d, 4))));

            final int initialPausePx = vmNormal.indicatorPx;
            final FrameLayout localPauseBox = new FrameLayout(ims) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    int wSize = MeasureSpec.getSize(widthMeasureSpec);
                    int hSize = MeasureSpec.getSize(heightMeasureSpec);
                    int hMode = MeasureSpec.getMode(heightMeasureSpec);
                    int side = wSize > 0 ? wSize : initialPausePx;
                    if (hMode != MeasureSpec.UNSPECIFIED && hSize > 0) {
                        side = Math.min(side, Math.max(dp(d, 20), hSize - dp(d, 2)));
                    }
                    side = Math.max(dp(d, 20), side);
                    int exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
                    super.onMeasure(exact, exact);
                }
            };
            localPauseBox.setBackground(VoiceOverlayEditor.makeOvalPressBg(
                    isPausedNow ? pal.done : pal.accent, pal.ripple));
            PausePlayIconView localPauseIcon = new PausePlayIconView(ims,
                    isPausedNow ? pal.doneFg : pal.accentFg);
            localPauseIcon.setPaused(isPausedNow);
            localPauseBox.addView(localPauseIcon, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (!isPreview) {
                if (layout.gesturesEnabled && !layout.isCustomGestureRectMode()) {
                    localPauseBox.setClickable(false);
                } else {
                    localPauseBox.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        togglePause();
                    });
                }
                pauseBtnBox = localPauseBox;
                pauseIconView = localPauseIcon;
                waveformView = layout.showWaveform ? localWave : null;
                liveIndicatorView = null;
            }
            final LinearLayout.LayoutParams pauseLp = new LinearLayout.LayoutParams(
                    initialPausePx, initialPausePx);

            if (VoiceOverlayLayout.ALIGN_LEFT.equals(layout.pauseAlign)) {
                if (layout.showWaveform) {
                    pauseLp.rightMargin = dp(d, 10);
                    waveRow.addView(localPauseBox, pauseLp);
                    waveRow.addView(localWave, wlp);
                } else {
                    waveRow.addView(localPauseBox, pauseLp);
                }
            } else {
                if (layout.showWaveform) {
                    wlp.rightMargin = dp(d, 10);
                    waveRow.addView(localWave, wlp);
                }
                waveRow.addView(localPauseBox, pauseLp);
            }

            center.addView(waveRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, vmNormal.indicatorPx));
            waveHolder[0] = localWave;
            waveLpHolder[0] = wlp;
            pauseBoxHolder[0] = localPauseBox;
            pauseLpHolder[0] = pauseLp;
        }

        final VoiceOverlayGestureController.Listener gestureListener = (dir, actId) -> {
            if (isPreview) {
                setStatusTextSafe(ims, localStatusTv,
                        I18n.tr("Жест ", "Gesture ", "Gesto ")
                                + VoiceOverlayGestureController.formatPillLabel(dir, actId));
                return;
            }
            // If an inline engine/language picker is open, a center tap cleanly dismisses it first.
            if (dir == VoiceOverlayGestureController.DIR_TAP) {
                if (enginePickerScroll.getVisibility() == View.VISIBLE) {
                    toggleEnginePicker.run();
                    return;
                }
                if (multiLangScroll.getVisibility() == View.VISIBLE) {
                    toggleMultiLangPicker.run();
                    return;
                }
            }
            dispatchGestureAction(ims, actId, toggleMultiLangPicker, toggleEnginePicker);
        };

        final VoiceOverlayGestureController.GestureStageFrame centerHost =
                new VoiceOverlayGestureController.GestureStageFrame(
                        ims, layout, pal, d, gestureListener, () -> draggingHandle, android.os.SystemClock.uptimeMillis());
        centerHost.setClipChildren(true);
        centerHost.setClipToPadding(true);
        centerHost.addView(center, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        centerHost.mountFeedbackPill();

        final LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        centerLp.bottomMargin = vmNormal.centerGapPx;
        root.addView(centerHost, centerLp);

        // 3. Dynamic Row 1 (Tools)
        final LinearLayout toolsBar = new LinearLayout(ims);
        toolsBar.setOrientation(LinearLayout.HORIZONTAL);
        toolsBar.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout.LayoutParams toolsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toolsLp.bottomMargin = vmNormal.toolsGapPx;

        int effectiveCardPx = cardW > 0 ? cardW : (availW > 0 ? availW : dp(d, 360));
        int outerHorizPx = (isCapsuleSurface ? dp(d, isOneHandFinal ? 12 : 16) : (liftedCard && !isFloating ? dp(d, 8) : 0));
        float cardWidthDp = Math.max(180f, (effectiveCardPx - outerHorizPx) / Math.max(0.5f, d));
        float rowAvailDp = Math.max(160f, (effectiveCardPx - outerHorizPx - padH * 2) / Math.max(0.5f, d));

        boolean hasTools = false;
        if (layout.showToolsRow && !layout.toolsRow.isEmpty()) {
            hasTools = populateActionRow(ims, toolsBar, layout.toolsRow, true, layout, pal, d,
                    vmNormal.toolsBtnPx, vmNormal.toolsTextSp, cardWidthDp, rowAvailDp, isPreview,
                    toggleMultiLangPicker, centerHost, gestureListener);
        }
        if (hasTools) {
            root.addView(toolsBar, toolsLp);
        }

        // 4. Dynamic Row 2 (Bottom bar)
        final LinearLayout bottomBar = new LinearLayout(ims);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        boolean hasBottom = false;
        if (layout.showBottomRow && !layout.bottomRow.isEmpty()) {
            hasBottom = populateActionRow(ims, bottomBar, layout.bottomRow, false, layout, pal, d,
                    vmNormal.bottomBtnPx, vmNormal.bottomTextSp, cardWidthDp, rowAvailDp, isPreview,
                    toggleMultiLangPicker, centerHost, gestureListener);
        }
        if (hasBottom) {
            root.addView(bottomBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        final boolean hasToolsFinal = hasTools;
        final boolean hasBottomFinal = hasBottom;
        final int[] currentCardHRef = {cardH};
        final int[] pickerRowsRef = {0};

        final MetricsApplier applyMetrics = (VerticalMetrics m, boolean keepHandleVisible) -> {
            root.setPadding(padH, m.padTopPx, padH,
                    m.padBotPx + (insetInMargin ? 0 : bottomInset));
            if (topHandleStrip != null) {
                boolean showHandle = keepHandleVisible || m.dragHandlePx > 0;
                topHandleStrip.setVisibility(showHandle ? View.VISIBLE : View.GONE);
                if (topDragHitRef[0] != null) {
                    topDragHitRef[0].setVisibility(showHandle ? View.VISIBLE : View.GONE);
                }
                int hh = m.dragHandlePx > 0 ? m.dragHandlePx : dp(d, 7);
                if (showHandle) {
                    ViewGroup.LayoutParams hlp = topHandleStrip.getLayoutParams();
                    if (hlp != null && hlp.height != hh) {
                        hlp.height = hh;
                        topHandleStrip.setLayoutParams(hlp);
                    }
                }
            }
            if (topBarRef[0] != null) {
                ViewGroup.LayoutParams tlp = topBarRef[0].getLayoutParams();
                if (tlp != null && tlp.height != m.topBarPx) {
                    tlp.height = m.topBarPx;
                    topBarRef[0].setLayoutParams(tlp);
                }
            }
            if (layout.showStatus) {
                localStatusTv.setVisibility(m.showStatusEffective ? View.VISIBLE : View.GONE);
                localStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP,
                        safeStatusTextDp(ims, m.statusTextSp, m.statusPx, d));
                stLp.height = Math.max(1, m.statusPx);
                stLp.bottomMargin = m.statusGapPx;
                localStatusTv.setLayoutParams(stLp);
            }
            if (indHolder[0] != null && indLpHolder[0] != null) {
                indLpHolder[0].height = m.indicatorPx;
                indHolder[0].setLayoutParams(indLpHolder[0]);
            }
            if (waveHolder[0] != null && waveLpHolder[0] != null && layout.showWaveform) {
                waveLpHolder[0].height = Math.min(dp(d, 34), Math.max(dp(d, 20), m.indicatorPx - dp(d, 4)));
                waveHolder[0].setLayoutParams(waveLpHolder[0]);
            }
            if (pauseBoxHolder[0] != null && pauseLpHolder[0] != null) {
                pauseLpHolder[0].width = m.indicatorPx;
                pauseLpHolder[0].height = m.indicatorPx;
                pauseBoxHolder[0].setLayoutParams(pauseLpHolder[0]);
                if (pauseBoxHolder[0].getParent() instanceof View) {
                    View wr = (View) pauseBoxHolder[0].getParent();
                    ViewGroup.LayoutParams wrLp = wr.getLayoutParams();
                    if (wrLp != null) {
                        wrLp.height = m.indicatorPx;
                        wr.setLayoutParams(wrLp);
                    }
                }
            }
            centerLp.bottomMargin = m.centerGapPx;
            centerHost.setLayoutParams(centerLp);
            if (hasToolsFinal) {
                toolsLp.bottomMargin = m.toolsGapPx;
                toolsBar.setLayoutParams(toolsLp);
                resizeActionRow(toolsBar, m.toolsBtnPx, m.toolsTextSp, d);
            }
            if (hasBottomFinal) {
                resizeActionRow(bottomBar, m.bottomBtnPx, m.bottomTextSp, d);
            }
        };

        applyCompactMode[0] = () -> {
            pickerRowsRef[0] = 0;
            syncFloatingSwitcherVisibility.run();
        };
        applyCompactMode[1] = () -> {
            pickerRowsRef[0] = 1;
            syncFloatingSwitcherVisibility.run();
        };
        applyCompactMode[2] = () -> {
            pickerRowsRef[0] = 2;
            syncFloatingSwitcherVisibility.run();
        };
        liveHeightApply[0] = newH -> {
            currentCardHRef[0] = newH;
            VerticalMetrics m = computeVerticalMetrics(
                    newH, bottomInset, d, layout, effectiveBottomMarginDp, hasToolsFinal, hasBottomFinal, pickerRowsRef[0], false);
            applyMetrics.apply(m, true);
        };
        liveWidthApply[0] = newW -> {
            boolean narrow = newW < dp(d, 265);
            float tSp = narrow ? 9.5f : vmNormal.toolsTextSp;
            float bSp = narrow ? 11.0f : vmNormal.bottomTextSp;
            if (hasToolsFinal) adaptActionRowText(toolsBar, tSp, dp(d, narrow ? 2 : 4), vmNormal.toolsBtnPx, d);
            if (hasBottomFinal) adaptActionRowText(bottomBar, bSp, dp(d, narrow ? 3 : 5), vmNormal.bottomBtnPx, d);
        };

        if (layout.isCustomGestureRectMode()) {
            VoiceOverlayGestureController.CustomGestureRectOverlay rectOverlay =
                    new VoiceOverlayGestureController.CustomGestureRectOverlay(
                            ims,
                            layout,
                            pal,
                            d,
                            isPreview,
                            gestureListener,
                            () -> draggingHandle
                                    || enginePickerScroll.getVisibility() == View.VISIBLE
                                    || multiLangScroll.getVisibility() == View.VISIBLE,
                            () -> {
                                if (isPreview) {
                                    int wp = Math.round((layout.gestureRectRight - layout.gestureRectLeft) * 100f);
                                    int hp = Math.round((layout.gestureRectBottom - layout.gestureRectTop) * 100f);
                                    setStatusTextSafe(ims, localStatusTv,
                                            I18n.tr("Зона жестов · ", "Gesture zone · ", "Zona · ")
                                                    + wp + "%×" + hp + "%");
                                }
                            },
                            android.os.SystemClock.uptimeMillis());
            if (isPreview && prevBarRef[0] != null) {
                rectOverlay.setTopExclusionView(prevBarRef[0]);
            }
            int rootIdx = wrapper.indexOfChild(root);
            FrameLayout.LayoutParams curRootLp = (FrameLayout.LayoutParams) root.getLayoutParams();
            FrameLayout.LayoutParams ovLp = new FrameLayout.LayoutParams(
                    curRootLp != null ? curRootLp.width : cardLp.width,
                    curRootLp != null ? curRootLp.height : ViewGroup.LayoutParams.MATCH_PARENT,
                    curRootLp != null ? curRootLp.gravity : cardLp.gravity);
            if (curRootLp != null) {
                ovLp.leftMargin = curRootLp.leftMargin;
                ovLp.topMargin = curRootLp.topMargin;
                ovLp.rightMargin = curRootLp.rightMargin;
                ovLp.bottomMargin = curRootLp.bottomMargin;
            }
            wrapper.removeView(root);
            rectOverlay.addView(root, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            wrapper.addView(rectOverlay, Math.max(0, rootIdx), ovLp);
            customRectOverlayRef[0] = rectOverlay;
        }

        return wrapper;
    }

    private interface IntCallback {
        void accept(int value);
    }

    private interface MetricsApplier {
        void apply(VerticalMetrics m, boolean keepHandleVisible);
    }

    private static float safeStatusTextDp(Context ctx, float baseSp, int statusPx, float d) {
        float desired = VoiceOverlayEditor.clampedTextDp(ctx, baseSp, 1.12f);
        float maxByHeight = statusPx > 0 ? Math.max(9.5f, (statusPx / Math.max(0.5f, d)) * 0.76f) : desired;
        return Math.min(desired, maxByHeight);
    }

    private static TextView findChildTextView(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                TextView found = findChildTextView(vg.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void resizeActionRow(LinearLayout row, int btnHeightPx, float textSp, float d) {
        if (row == null || btnHeightPx <= 0) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            ViewGroup.LayoutParams lp = child.getLayoutParams();
            if (lp != null && lp.height != btnHeightPx) {
                lp.height = btnHeightPx;
                child.setLayoutParams(lp);
            }
            TextView tv = findChildTextView(child);
            if (tv != null && textSp > 0f) {
                applyActionButtonAutoSize(tv, textSp, btnHeightPx, d);
            }
        }
    }

    private static void adaptActionRowText(LinearLayout row, float textSp, int padHPx, int btnHeightPx, float d) {
        if (row == null) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof TextView) {
                TextView tv = (TextView) child;
                applyActionButtonAutoSize(tv, textSp, btnHeightPx, d);
                tv.setPadding(padHPx, 0, padHPx, 0);
            } else {
                TextView tv = findChildTextView(child);
                if (tv != null) {
                    applyActionButtonAutoSize(tv, textSp, btnHeightPx, d);
                    child.setPadding(padHPx, 0, padHPx, 0);
                }
            }
        }
    }

    interface WidthMeasurer {
        float measure(float textSizePx);
    }

    /**
     * Binary-searches the largest text size in [minPx, maxPx] whose measured single-line width fits
     * within {@code availWidthPx}. Works identically on stock Roboto and wide custom serif/display
     * system fonts where Android's built-in autoSizeText fails under setSingleLine/WRAP_CONTENT.
     */
    static float computeFitTextSizePx(float availWidthPx, float minPx, float maxPx, WidthMeasurer measurer) {
        float lo = Math.max(1f, minPx);
        float hi = Math.max(lo, maxPx);
        if (availWidthPx <= 0f || measurer == null) return hi;
        if (measurer.measure(hi) <= availWidthPx) return hi;
        if (measurer.measure(lo) >= availWidthPx) return lo;
        for (int i = 0; i < 10; i++) {
            float mid = (lo + hi) * 0.5f;
            if (measurer.measure(mid) <= availWidthPx) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /**
     * Single-line button label that always fits its measured width (including inside icon+text
     * horizontal LinearLayouts and on wide custom system fonts) without premature "..." ellipsis.
     */
    static final class FitTextView extends TextView {
        private float minSizePx;
        private float maxSizePx;

        FitTextView(Context ctx) {
            super(ctx);
            setIncludeFontPadding(false);
            setMaxLines(1);
            setHorizontallyScrolling(false);
            setEllipsize(TextUtils.TruncateAt.END);
        }

        void setFitRangePx(float minPx, float maxPx) {
            minSizePx = Math.max(1f, minPx);
            maxSizePx = Math.max(minSizePx, maxPx);
            if (getWidth() > 0) {
                refit(getText(), getWidth());
            } else {
                super.setTextSize(TypedValue.COMPLEX_UNIT_PX, maxSizePx);
            }
        }

        private void refit(CharSequence cs, int viewWidth) {
            if (viewWidth <= 0 || maxSizePx <= 0f) return;
            float avail = viewWidth - getTotalPaddingLeft() - getTotalPaddingRight() - 1f;
            if (avail <= 0f) return;
            final String text = cs != null ? cs.toString() : "";
            if (text.isEmpty()) return;
            final android.text.TextPaint tp = new android.text.TextPaint(getPaint());
            float best = computeFitTextSizePx(avail, minSizePx, maxSizePx, sizePx -> {
                tp.setTextSize(sizePx);
                return tp.measureText(text);
            });
            if (Math.abs(getTextSize() - best) > 0.25f) {
                super.setTextSize(TypedValue.COMPLEX_UNIT_PX, best);
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int mode = MeasureSpec.getMode(widthMeasureSpec);
            int size = MeasureSpec.getSize(widthMeasureSpec);
            if (mode != MeasureSpec.UNSPECIFIED && size > 0 && maxSizePx > 0f) {
                refit(getText(), size);
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w != oldw && w > 0) refit(getText(), w);
        }

        @Override
        protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
            super.onTextChanged(text, start, lengthBefore, lengthAfter);
            if (getWidth() > 0) refit(text, getWidth());
        }
    }

    static void applyActionButtonAutoSize(TextView tv, float maxDp, int btnHeightPx, float d) {
        applyActionButtonAutoSize(tv, maxDp, btnHeightPx, d, 6);
    }

    static void applyActionButtonAutoSize(TextView tv, float maxDp, int btnHeightPx, float d, int minFloorDp) {
        if (tv == null) return;
        tv.setIncludeFontPadding(false);
        float btnHeightDp = btnHeightPx > 0 ? (btnHeightPx / Math.max(0.5f, d)) : 34f;
        int heightCap = Math.max(7, (int) Math.floor(btnHeightDp * 0.44f));
        int maxInt = Math.max(7, Math.min(Math.round(maxDp), heightCap));
        int minInt = Math.min(maxInt, Math.max(5, minFloorDp));
        if (tv instanceof FitTextView) {
            ((FitTextView) tv).setFitRangePx(minInt * d, maxInt * d);
            return;
        }
        // setSingleLine(true) sets horizontallyScrolling=true which disables Android's autoSizeText!
        tv.setSingleLine(false);
        tv.setMaxLines(1);
        tv.setHorizontallyScrolling(false);
        if (Build.VERSION.SDK_INT >= 26) {
            if (maxInt > minInt) {
                tv.setAutoSizeTextTypeUniformWithConfiguration(
                        minInt, maxInt, 1, TypedValue.COMPLEX_UNIT_DIP);
            } else {
                tv.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, maxInt);
            }
        } else {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, maxInt);
        }
    }

    /**
     * Computes a proportional horizontal LinearLayout weight for a text action button so long
     * labels like "Копировать" / "Авто·голос" borrow excess empty space from short or narrow
     * punctuation buttons like ". , ? !" / "✨ AI" and never ellipsize even on wide serif fonts.
     */
    static float computeActionButtonWeight(String act, String label, boolean hasStartIcon, boolean isToolsRow) {
        if (!isToolsRow && VoiceOverlayLayout.ACT_DONE.equals(act)) {
            return 1.24f;
        }
        if (VoiceOverlayLayout.ACT_PUNCT.equals(act)) {
            return 0.78f;
        }
        int len = label != null ? label.trim().length() : 4;
        int effectiveLen = len + (hasStartIcon ? 2 : 0);
        float w = 0.52f + 0.075f * effectiveLen;
        return Math.max(0.72f, Math.min(1.42f, w));
    }

    private static int countVisibleActions(
            java.util.List<String> actions,
            VoiceOverlayLayout layout,
            boolean isPreview,
            boolean groqEmpty) {
        if (actions == null || actions.isEmpty()) return 0;
        int n = 0;
        for (String act : actions) {
            if (!isPreview && VoiceOverlayLayout.ACT_AI.equals(act)
                    && VoiceOverlayLayout.PRESET_STANDARD.equals(layout.presetId)
                    && groqEmpty) {
                continue;
            }
            n++;
        }
        return n;
    }

    static String formatPreviewStatus(VoiceOverlayLayout layout, int effectiveBottomMarginDp) {
        int effW = (layout != null && layout.isOneHandActive()) ? layout.widthPercent : 100;
        int effH = layout != null ? layout.heightPercent : 100;
        int effMargin = Math.max(0, effectiveBottomMarginDp);
        String dims = effW + "%\u00d7" + effH + "%"
                + (effMargin > 0 ? " +" + effMargin + "dp" : "");
        String style = layout != null ? VoiceOverlayLayout.getStyleLabel(layout.surfaceStyle) : "";
        String tail = style.isEmpty() ? "" : (" \u00b7 " + style);
        return I18n.tr(
                "\u041f\u0440\u0435\u0432\u044c\u044e \u00b7 " + dims + tail,
                "Preview \u00b7 " + dims + tail,
                "Vista \u00b7 " + dims + tail);
    }

    /** Subtle scale(0.96) tactile press feedback (emil-design-eng / ui-cheatsheet) without blocking clicks. */
    private static void attachTactilePress(View v) {
        if (v == null) return;
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90L)
                        .setInterpolator(new PathInterpolator(0.25f, 1f, 0.5f, 1f)).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(120L)
                        .setInterpolator(new PathInterpolator(0.25f, 1f, 0.5f, 1f)).start();
            }
            return false;
        });
    }

    static boolean isNarrowCardWidthDp(float cardWidthDp) {
        return cardWidthDp <= 340f;
    }

    private static boolean populateActionRow(
            InputMethodService ims,
            LinearLayout rowView,
            java.util.List<String> actions,
            boolean isToolsRow,
            VoiceOverlayLayout layout,
            VoiceOverlayEditor.Palette pal,
            float d,
            int btnH,
            float textSp,
            float cardWidthDp,
            float rowAvailDp,
            boolean isPreview,
            Runnable toggleMultiLangPicker,
            VoiceOverlayGestureController.GestureStageFrame feedbackStage,
            VoiceOverlayGestureController.Listener gestureListener) {
        java.util.ArrayList<String> visibleActions = new java.util.ArrayList<>();
        boolean groqEmpty = GigaAmVoiceConfig.getGroqApiKey(ims).isEmpty();
        for (String act : actions) {
            // Preserve v0.8.1 standard default: hide AI button automatically only on unmodified Standard preset without Groq key
            if (!isPreview && VoiceOverlayLayout.ACT_AI.equals(act)
                    && VoiceOverlayLayout.PRESET_STANDARD.equals(layout.presetId)
                    && groqEmpty) {
                continue;
            }
            visibleActions.add(act);
        }
        if (visibleActions.isEmpty()) return false;

        int count = visibleActions.size();
        float avgSlotDp = rowAvailDp / Math.max(1, count);
        boolean narrow = isNarrowCardWidthDp(cardWidthDp);
        boolean tightRow = avgSlotDp < 62f;
        boolean ultraTightRow = avgSlotDp < 46f;

        int gap = dp(d, ultraTightRow ? 2 : (tightRow ? 4 : (isToolsRow ? 5 : 7)));
        int radius = dp(d, isToolsRow ? 8 : 10);
        boolean dense = count >= 5 || tightRow;
        int iconW = dp(d, ultraTightRow ? 28 : (isToolsRow ? (dense ? 36 : 44) : (dense ? 40 : 50)));

        boolean allIconOnly = true;
        for (String act : visibleActions) {
            if (!shouldUseActionIcon(layout, act, narrow, count, ultraTightRow)) {
                allIconOnly = false;
                break;
            }
        }

        for (int i = 0; i < count; i++) {
            final String act = visibleActions.get(i);
            boolean iconOnly = shouldUseActionIcon(layout, act, narrow, count, ultraTightRow);
            String resolvedLabel = resolveActionButtonLabel(ims, act, isToolsRow, tightRow, ultraTightRow);
            View btn = buildActionButton(ims, act, resolvedLabel, iconOnly, isToolsRow, tightRow, ultraTightRow,
                    pal, d, btnH, radius, textSp, isPreview, toggleMultiLangPicker);
            if (VoiceOverlayLayout.ACT_DONE.equals(act)) {
                VoiceOverlayGestureController.attachDoneButtonSwipeLeft(
                        btn, layout, d, feedbackStage, () -> draggingHandle, gestureListener);
            }
            boolean fixedIcon = iconOnly && VoiceOverlayIcons.isIconOnlyAction(act) && count <= 4 && !allIconOnly;
            float weight = 1f;
            if (!fixedIcon) {
                if (iconOnly) {
                    weight = VoiceOverlayLayout.ACT_DONE.equals(act) ? 1.15f : 0.85f;
                } else {
                    boolean hasStartIcon = VoiceOverlayIcons.iconForAction(act) != VoiceOverlayIcons.ICON_NONE;
                    weight = computeActionButtonWeight(act, resolvedLabel, hasStartIcon, isToolsRow);
                }
            }
            LinearLayout.LayoutParams lp = fixedIcon
                    ? new LinearLayout.LayoutParams(iconW, btnH)
                    : new LinearLayout.LayoutParams(0, btnH, weight);
            if (i < count - 1) lp.rightMargin = gap;
            rowView.addView(btn, lp);
        }
        return true;
    }

    static boolean shouldUseActionIcon(
            VoiceOverlayLayout layout,
            String act,
            boolean narrow,
            int totalSlots,
            boolean ultraTightRow) {
        if (VoiceOverlayLayout.ACT_NEWLINE.equals(act)
                || VoiceOverlayLayout.ACT_BACKSPACE_WORD.equals(act)) {
            return true;
        }
        String style = layout != null ? layout.buttonLabelStyle : VoiceOverlayLayout.BTN_STYLE_AUTO;
        if (VoiceOverlayLayout.BTN_STYLE_ICONS.equals(style)) {
            return VoiceOverlayIcons.actionButtonIcon(act) != VoiceOverlayIcons.ICON_NONE;
        }
        if (VoiceOverlayLayout.BTN_STYLE_TEXT.equals(style)) {
            return false;
        }
        if (VoiceOverlayIcons.isIconOnlyAction(act)) {
            return true;
        }
        if ((narrow && totalSlots >= 5) || ultraTightRow) {
            return VoiceOverlayLayout.ACT_COPY.equals(act)
                    || VoiceOverlayLayout.ACT_PASTE.equals(act)
                    || VoiceOverlayLayout.ACT_CLEAR.equals(act)
                    || VoiceOverlayLayout.ACT_CLEAR_ALL.equals(act)
                    || VoiceOverlayLayout.ACT_SELECT.equals(act)
                    || VoiceOverlayLayout.ACT_CANCEL.equals(act)
                    || VoiceOverlayLayout.ACT_AI.equals(act);
        }
        return false;
    }

    static String resolveActionButtonLabel(
            Context ctx,
            String act,
            boolean isToolsRow,
            boolean tightRow,
            boolean ultraTightRow) {
        if (VoiceOverlayLayout.ACT_MULTI_LANG.equals(act)) {
            return formatMultiLangBtnLabel(ctx);
        }
        if (ultraTightRow) {
            return VoiceOverlayLayout.getActionCompactLabel(act);
        }
        if (tightRow) {
            return VoiceOverlayLayout.getActionShortLabel(act);
        }
        if (VoiceOverlayLayout.ACT_DONE.equals(act)) return I18n.tr("Готово", "Done", "Listo");
        if (VoiceOverlayLayout.ACT_CANCEL.equals(act)) return I18n.tr("Отмена", "Cancel", "Cancelar");
        if (VoiceOverlayLayout.ACT_SELECT.equals(act)) return I18n.tr("Выделить", "Select", "Selec.");
        if (VoiceOverlayLayout.ACT_COPY.equals(act)) return I18n.tr("Копировать", "Copy", "Copiar");
        if (VoiceOverlayLayout.ACT_CLEAR.equals(act)) return I18n.tr("Стереть", "Clear", "Borrar");
        return isToolsRow ? VoiceOverlayLayout.getActionShortLabel(act) : VoiceOverlayLayout.getActionLabel(act);
    }

    private static View buildActionButton(
            InputMethodService ims,
            String act,
            String label,
            boolean iconOnly,
            boolean isToolsRow,
            boolean tightRow,
            boolean ultraTightRow,
            VoiceOverlayEditor.Palette pal,
            float d,
            int btnH,
            int radiusPx,
            float textSp,
            boolean isPreview,
            Runnable toggleMultiLangPicker) {
        boolean isAi = VoiceOverlayLayout.ACT_AI.equals(act);
        if (iconOnly) {
            FrameLayout box = new FrameLayout(ims);
            boolean isPrimary = VoiceOverlayLayout.ACT_DONE.equals(act) || VoiceOverlayLayout.ACT_SEND.equals(act);
            int fill = isPrimary ? pal.done : pal.card;
            int stroke = isPrimary ? pal.done : (isAi ? pal.accent : pal.stroke);
            int iconCol = isPrimary ? pal.doneFg : (isAi ? pal.accent : pal.fg);
            box.setBackground(VoiceOverlayEditor.makePressBg(fill, stroke, pal.ripple, radiusPx, dp(d, 1)));
            int iconId = VoiceOverlayIcons.actionButtonIcon(act);
            int iw = (iconId == VoiceOverlayIcons.ICON_BACKSPACE || iconId == VoiceOverlayIcons.ICON_ENTER) ? 19 : 16;
            int ih = (iconId == VoiceOverlayIcons.ICON_BACKSPACE || iconId == VoiceOverlayIcons.ICON_ENTER) ? 13 : 16;
            View icon = VoiceOverlayIcons.iconView(ims, iconId, iw, ih, iconCol);
            box.addView(icon, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.setContentDescription(VoiceOverlayLayout.getActionLabel(act));
            if (VoiceOverlayLayout.ACT_MULTI_LANG.equals(act) && !isPreview) {
                multiLangBtnTv = null;
            }
            if (!isPreview) {
                attachTactilePress(box);
                box.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    dispatchAction(ims, act, false, toggleMultiLangPicker);
                });
                if (VoiceOverlayLayout.ACT_SELECT.equals(act) || VoiceOverlayLayout.ACT_CLEAR.equals(act)) {
                    box.setOnLongClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        dispatchAction(ims, act, true, toggleMultiLangPicker);
                        return true;
                    });
                }
            }
            return box;
        }

        boolean isDone = VoiceOverlayLayout.ACT_DONE.equals(act);
        int fill = isDone ? pal.done : pal.card;
        int stroke = isDone ? pal.done : (isAi ? pal.accent : pal.stroke);
        int fg = isDone ? pal.doneFg : (isAi ? pal.accent : pal.fg);
        int padH = dp(d, ultraTightRow ? 1 : (tightRow ? 3 : (isToolsRow ? 4 : 5)));
        int startIcon = VoiceOverlayIcons.iconForAction(act);

        FitTextView tv = new FitTextView(ims);
        if (!isPreview) attachTactilePress(tv);
        tv.setText(label);
        tv.setTextColor(fg);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        applyActionButtonAutoSize(tv, textSp, btnH, d, ultraTightRow ? 5 : 6);

        View buttonRoot;
        if (startIcon != VoiceOverlayIcons.ICON_NONE && !ultraTightRow) {
            // Centered horizontal container so icon and label stay grouped together even on wide buttons
            LinearLayout group = new LinearLayout(ims);
            group.setOrientation(LinearLayout.HORIZONTAL);
            group.setGravity(Gravity.CENTER);
            group.setClickable(true);
            group.setFocusable(false);
            group.setPadding(padH, 0, padH, 0);
            group.setBackground(VoiceOverlayEditor.makePressBg(fill, stroke, pal.ripple, radiusPx, dp(d, 1)));
            int icDp = isToolsRow ? 12 : 13;
            View iv = VoiceOverlayIcons.iconView(ims, startIcon, icDp, icDp, fg);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(d, icDp), dp(d, icDp));
            ivLp.rightMargin = dp(d, tightRow ? 3 : 4);
            group.addView(iv, ivLp);
            tv.setPadding(0, 0, 0, 0);
            group.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            group.setContentDescription(VoiceOverlayLayout.getActionLabel(act));
            buttonRoot = group;
        } else {
            tv.setPadding(padH, 0, padH, 0);
            tv.setBackground(VoiceOverlayEditor.makePressBg(fill, stroke, pal.ripple, radiusPx, dp(d, 1)));
            buttonRoot = tv;
        }

        if (VoiceOverlayLayout.ACT_MULTI_LANG.equals(act) && !isPreview) {
            multiLangBtnTv = tv;
        }
        if (!isPreview) {
            buttonRoot.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                dispatchAction(ims, act, false, toggleMultiLangPicker);
            });
            if (VoiceOverlayLayout.ACT_SELECT.equals(act) || VoiceOverlayLayout.ACT_CLEAR.equals(act)) {
                buttonRoot.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    dispatchAction(ims, act, true, toggleMultiLangPicker);
                    return true;
                });
            }
        }
        return buttonRoot;
    }

    private static void dispatchAction(
            InputMethodService ims,
            String act,
            boolean longPress,
            Runnable toggleMultiLangPicker) {
        if (VoiceOverlayLayout.ACT_SELECT.equals(act)) {
            selectDictatedOrAll(ims, longPress);
        } else if (VoiceOverlayLayout.ACT_COPY.equals(act)) {
            copyDictatedOrSelection(ims);
        } else if (VoiceOverlayLayout.ACT_PASTE.equals(act)) {
            pasteClipboard(ims);
        } else if (VoiceOverlayLayout.ACT_CLEAR.equals(act)) {
            if (longPress) clearAllField(ims);
            else clearDictated(ims);
        } else if (VoiceOverlayLayout.ACT_CLEAR_ALL.equals(act)) {
            clearAllField(ims);
        } else if (VoiceOverlayLayout.ACT_AI.equals(act)) {
            refineSelectedOrDictated(ims);
        } else if (VoiceOverlayLayout.ACT_NEWLINE.equals(act)) {
            insertNewline(ims);
        } else if (VoiceOverlayLayout.ACT_SEND.equals(act)) {
            sendDictatedMessage(ims);
        } else if (VoiceOverlayLayout.ACT_PUNCT.equals(act)) {
            insertSmartPunctuation(ims);
        } else if (VoiceOverlayLayout.ACT_SPACE.equals(act)) {
            insertSpace(ims);
        } else if (VoiceOverlayLayout.ACT_MULTI_LANG.equals(act)) {
            if (toggleMultiLangPicker != null) toggleMultiLangPicker.run();
        } else if (VoiceOverlayLayout.ACT_UNDO.equals(act)) {
            performUndo(ims);
        } else if (VoiceOverlayLayout.ACT_BACKSPACE_WORD.equals(act)) {
            deleteLastWord(ims);
        } else if (VoiceOverlayLayout.ACT_ONE_HAND.equals(act)) {
            VoiceOverlayLayout cur = activeLayout != null ? activeLayout.copy() : VoiceOverlayLayout.load(ims);
            if (!cur.isOneHandActive()) {
                cur.setPanelSideWithWidth(VoiceOverlayLayout.SIDE_RIGHT);
                cur.pauseAlign = VoiceOverlayLayout.ALIGN_RIGHT;
            } else if (VoiceOverlayLayout.SIDE_RIGHT.equals(cur.panelSide)) {
                cur.setPanelSideWithWidth(VoiceOverlayLayout.SIDE_LEFT);
                cur.pauseAlign = VoiceOverlayLayout.ALIGN_LEFT;
            } else {
                cur.setPanelSideWithWidth(VoiceOverlayLayout.SIDE_FULL);
                cur.pauseAlign = VoiceOverlayLayout.ALIGN_CENTER;
            }
            VoiceOverlayLayout.save(ims, cur);
            activeLayout = cur;
            mountLivePanel(ims, cur, false, null, null);
        } else if (VoiceOverlayLayout.ACT_CANCEL.equals(act)) {
            cancelAndHide();
        } else if (VoiceOverlayLayout.ACT_DONE.equals(act)) {
            stopAndCommit();
        } else if (VoiceOverlayLayout.ACT_SETTINGS.equals(act)) {
            openVoiceSettings(ims);
        }
    }

    private static void dispatchGestureAction(
            InputMethodService ims,
            String act,
            Runnable toggleMultiLangPicker,
            Runnable toggleEnginePicker) {
        if (ims == null || !VoiceOverlayLayout.isActiveGestureAction(act)) return;
        if (VoiceOverlayLayout.GEST_PAUSE.equals(act)) {
            togglePause();
            return;
        }
        if (VoiceOverlayLayout.GEST_SWITCH_ENGINE.equals(act)) {
            if (toggleEnginePicker != null) toggleEnginePicker.run();
            return;
        }
        if (VoiceOverlayLayout.GEST_TTS_SPEAK.equals(act)) {
            app.morphe.extension.swiftkey.mods.tts.TtsBridge.speakOrStop(ims);
            return;
        }
        if (VoiceOverlayLayout.ACT_DONE.equals(act) && !recording.get()) {
            hide(ims);
            return;
        }
        dispatchAction(ims, act, false, toggleMultiLangPicker);
    }

    private static String formatCurrentTimer() {
        if (sessionStartMs <= 0L) return "00:00";
        long now = paused.get() && pauseStartedMs > 0L ? pauseStartedMs : System.currentTimeMillis();
        long elapsed = Math.max(0L, now - sessionStartMs - pausedAccumMs);
        long sec = elapsed / 1000L;
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L);
    }

    private static String formatMultiLangBtnLabel(Context ctx) {
        if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(GigaAmVoiceConfig.getEngine(ctx))) {
            return GigaAmVoiceConfig.formatTinyAsrLangShort(GigaAmVoiceConfig.getTinyAsrLang(ctx));
        }
        String code = GigaAmVoiceConfig.getMultilingualLang(ctx);
        if (GigaAmVoiceConfig.MULTILINGUAL_LANG_AUTO.equals(code)) {
            return I18n.tr("Язык: авто", "Lang: auto", "Idiom: auto");
        }
        return I18n.tr("Язык: ", "Lang: ", "Idiom: ") + code.toUpperCase(Locale.US);
    }

    private static void openVoiceSettings(InputMethodService ims) {
        try {
            android.content.Intent i = new android.content.Intent(ims, GigaAmSettingsActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ims.startActivity(i);
            cancelAndHide();
        } catch (Throwable ignored) {}
    }

    private static void pasteClipboard(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            resetCurrentPhraseBuffer();
            ic.finishComposingText();
            ClipboardManager cm = (ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence txt = clip.getItemAt(0).coerceToText(ims);
                    if (txt != null && txt.length() > 0) {
                        ic.commitText(txt, 1);
                        sessionCommittedChars.addAndGet(txt.length());
                        showToast(ims, I18n.tr("Вставлено", "Pasted", "Pegado"));
                        return;
                    }
                }
            }
            ic.performContextMenuAction(android.R.id.paste);
        } catch (Throwable ignored) {}
    }

    private static void sendDictatedMessage(InputMethodService ims) {
        if (ims == null) return;
        if (recording.get()) {
            sendAfterCommit.set(true);
            stopAndCommit();
        } else {
            hide(ims);
            HANDLER.postDelayed(() -> performSendEditorAction(ims), 60L);
        }
    }

    private static void performSendEditorAction(InputMethodService ims) {
        try {
            if (ims == null) return;
            if (!ims.sendDefaultEditorAction(true)) {
                InputConnection ic = ims.getCurrentInputConnection();
                if (ic != null) {
                    if (!ic.performEditorAction(EditorInfo.IME_ACTION_SEND)) {
                        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
                        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void insertSmartPunctuation(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            resetCurrentPhraseBuffer();
            ic.finishComposingText();
            String[] marks = {". ", ", ", "? ", "! "};
            long now = System.currentTimeMillis();
            boolean cycling = (now - lastPunctTapMs) < 2500L;
            if (cycling) {
                CharSequence before = ic.getTextBeforeCursor(2, 0);
                String prev = marks[punctCycleIdx % marks.length];
                if (before != null && prev.contentEquals(before)) {
                    punctCycleIdx = (punctCycleIdx + 1) % marks.length;
                    ic.beginBatchEdit();
                    try {
                        ic.deleteSurroundingText(prev.length(), 0);
                        ic.commitText(marks[punctCycleIdx], 1);
                    } finally {
                        ic.endBatchEdit();
                    }
                    lastPunctTapMs = now;
                    return;
                }
            }
            punctCycleIdx = 0;
            ic.commitText(marks[0], 1);
            sessionCommittedChars.addAndGet(marks[0].length());
            lastPunctTapMs = now;
        } catch (Throwable ignored) {}
    }

    private static void insertSpace(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            resetCurrentPhraseBuffer();
            ic.finishComposingText();
            ic.commitText(" ", 1);
            sessionCommittedChars.addAndGet(1);
        } catch (Throwable ignored) {}
    }

    private static void performUndo(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            resetCurrentPhraseBuffer();
            ic.finishComposingText();
            ic.performContextMenuAction(android.R.id.undo);
        } catch (Throwable ignored) {}
    }

    private static int computeTouchableImeHeight(InputMethodService ims) {
        try {
            Dialog dlg = ims.getWindow();
            if (dlg == null || dlg.getWindow() == null) return 0;
            View decor = dlg.getWindow().getDecorView();
            int winH = decor != null ? decor.getHeight() : 0;
            if (winH <= 0) return 0;
            InputMethodService.Insets ins = new InputMethodService.Insets();
            ims.onComputeInsets(ins);
            int top = -1;
            if (ins.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_REGION
                    && ins.touchableRegion != null && !ins.touchableRegion.isEmpty()) {
                top = ins.touchableRegion.getBounds().top;
            } else if (ins.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE) {
                top = ins.visibleTopInsets;
            } else if (ins.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_CONTENT) {
                top = ins.contentTopInsets;
            }
            if (top >= 0 && top < winH) {
                return winH - top;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    static int computeEditorHeightForBounds(int areaH, int touchH, int baseBodyH, int bottomInset, float d) {
        int desired = dp(d, 286) + bottomInset;
        int minComfortable = dp(d, 268) + bottomInset;
        int hardCeiling = areaH > 0 ? areaH : desired;
        if (touchH > 0 && touchH < hardCeiling) {
            // Stay strictly within touchable IME bounds so header/tabs/close always respond on first tap
            hardCeiling = Math.max(baseBodyH, touchH);
            if (areaH > 0) hardCeiling = Math.min(hardCeiling, areaH);
        }
        if (baseBodyH >= minComfortable) {
            return Math.min(baseBodyH, hardCeiling);
        }
        int candidate = Math.max(baseBodyH, Math.min(desired, hardCeiling));
        return Math.min(candidate, hardCeiling);
    }

    private static int computeOverlayContainerHeight(
            InputMethodService ims,
            ViewGroup inputArea,
            int baseBodyH,
            int bottomInset,
            VoiceOverlayLayout layout,
            boolean isEditor) {
        float d = ims.getResources().getDisplayMetrics().density;
        int areaH = inputArea != null ? inputArea.getHeight() : 0;
        int touchH = computeTouchableImeHeight(ims);
        if (isEditor) {
            return computeEditorHeightForBounds(areaH, touchH, baseBodyH, bottomInset, d);
        }
        // Live panel NEVER climbs above keyboard_frame (never covers the prediction strip)
        return baseBodyH;
    }

    static int computeEffectiveBottomMarginDp(
            int keyboardBodyH,
            int bottomInset,
            float d,
            VoiceOverlayLayout layout,
            boolean isFloating) {
        if (layout == null || isFloating) return 0;
        int requested = Math.max(0, Math.min(VoiceOverlayLayout.MAX_BOTTOM_MARGIN_DP, layout.bottomMarginDp));
        if (requested == 0) return 0;
        float contentDp = Math.max(0f, (keyboardBodyH - bottomInset) / Math.max(0.5f, d));
        // Reserve enough room on compact/landscape keyboards so bottomMargin never crushes the overlay
        float minKeepDp = layout.showToolsRow ? 142f : 114f;
        int maxAllowed = Math.max(0, (int) Math.floor(contentDp - minKeepDp));
        return Math.min(requested, maxAllowed);
    }

    private static int computeLiveMaxCeilingHeight(
            InputMethodService ims,
            ViewGroup inputArea,
            int baseBodyH,
            int bottomInset,
            float d) {
        int touchH = computeTouchableImeHeight(ims);
        int areaH = inputArea != null ? inputArea.getHeight() : 0;
        int maxDragTarget = Math.round(baseBodyH * (VoiceOverlayLayout.MAX_HEIGHT_PERCENT / 100f));
        int desiredCeiling = Math.max(baseBodyH, Math.max(touchH, maxDragTarget));
        if (areaH > 0) {
            return Math.max(baseBodyH, Math.min(desiredCeiling, areaH));
        }
        return desiredCeiling;
    }

    static int computeLiveCardHeightForBounds(
            int keyboardBodyH,
            int bottomInset,
            float d,
            VoiceOverlayLayout layout,
            boolean isPreview) {
        return computeLiveCardHeightForBounds(keyboardBodyH, keyboardBodyH, bottomInset, d, layout, isPreview);
    }

    static int computeLiveCardHeightForBounds(
            int keyboardBodyH,
            int maxCeilingH,
            int bottomInset,
            float d,
            VoiceOverlayLayout layout,
            boolean isPreview) {
        int ceiling = Math.max(keyboardBodyH, maxCeilingH);
        if (layout != null && layout.matchKeyboardHeight) {
            return ceiling;
        }
        int effMarginDp = computeEffectiveBottomMarginDp(keyboardBodyH, bottomInset, d, layout, false);
        int extraMargin = dp(d, effMarginDp);
        int baseContentH = Math.max(dp(d, 130), keyboardBodyH - bottomInset);
        int minUsableContent = dp(d, layout.showToolsRow ? 146 : 116);
        int pct = layout.heightPercent;
        int targetContentH = Math.round(baseContentH * (pct / 100f));
        if (isPreview) {
            targetContentH += dp(d, 26);
        }
        int clampedContent = Math.max(minUsableContent, targetContentH);
        int desired = clampedContent + bottomInset + extraMargin;
        // At <= 100% (Compact / Standard), stay strictly inside keyboard_frame so lifting bottomMargin
        // never pushes the overlay up over SwiftKey's prediction strip (especially in landscape).
        // Above 100% (Tall / slider / live drag up), allow expanding cleanly into the touchable IME area.
        int effectiveCap = pct <= 100
                ? Math.min(ceiling, keyboardBodyH)
                : ceiling;
        return Math.min(effectiveCap, desired);
    }

    /**
     * Responsive vertical layout budget ensuring buttons NEVER overlap or crush the recording indicator,
     * even on compact phones (e.g. 145–170 dp keyboard_frame) or with engine/language pickers open.
     */
    static final class VerticalMetrics {
        final int padTopPx;
        final int padBotPx;
        final int dragHandlePx;
        final int topBarPx;
        final int topChipPadVDp;
        final int statusPx;
        final int statusGapPx;
        final boolean showStatusEffective;
        final float statusTextSp;
        final int indicatorPx;
        final int centerGapPx;
        final int toolsBtnPx;
        final int toolsGapPx;
        final int bottomBtnPx;
        final float toolsTextSp;
        final float bottomTextSp;

        VerticalMetrics(
                int padTopPx,
                int padBotPx,
                int dragHandlePx,
                int topBarPx,
                int topChipPadVDp,
                int statusPx,
                int statusGapPx,
                boolean showStatusEffective,
                float statusTextSp,
                int indicatorPx,
                int centerGapPx,
                int toolsBtnPx,
                int toolsGapPx,
                int bottomBtnPx,
                float toolsTextSp,
                float bottomTextSp) {
            this.padTopPx = padTopPx;
            this.padBotPx = padBotPx;
            this.dragHandlePx = dragHandlePx;
            this.topBarPx = topBarPx;
            this.topChipPadVDp = topChipPadVDp;
            this.statusPx = statusPx;
            this.statusGapPx = statusGapPx;
            this.showStatusEffective = showStatusEffective;
            this.statusTextSp = statusTextSp;
            this.indicatorPx = indicatorPx;
            this.centerGapPx = centerGapPx;
            this.toolsBtnPx = toolsBtnPx;
            this.toolsGapPx = toolsGapPx;
            this.bottomBtnPx = bottomBtnPx;
            this.toolsTextSp = toolsTextSp;
            this.bottomTextSp = bottomTextSp;
        }

        int totalContentPx() {
            return padTopPx + padBotPx + dragHandlePx + topBarPx
                    + (showStatusEffective ? (statusPx + statusGapPx) : 0)
                    + indicatorPx + centerGapPx + toolsBtnPx + toolsGapPx + bottomBtnPx;
        }
    }

    static VerticalMetrics computeVerticalMetrics(
            int cardH,
            int bottomInset,
            float d,
            VoiceOverlayLayout layout,
            boolean hasTools,
            boolean hasBottom,
            boolean pickerOpen,
            boolean isPreview) {
        return computeVerticalMetrics(
                cardH, bottomInset, d, layout,
                computeEffectiveBottomMarginDp(cardH, bottomInset, d, layout, false),
                hasTools, hasBottom, pickerOpen, isPreview);
    }

    static VerticalMetrics computeVerticalMetrics(
            int cardH,
            int bottomInset,
            float d,
            VoiceOverlayLayout layout,
            int effectiveBottomMarginDp,
            boolean hasTools,
            boolean hasBottom,
            boolean pickerOpen,
            boolean isPreview) {
        return computeVerticalMetrics(
                cardH, bottomInset, d, layout, effectiveBottomMarginDp,
                hasTools, hasBottom, pickerOpen ? 1 : 0, isPreview);
    }

    static VerticalMetrics computeVerticalMetrics(
            int cardH,
            int bottomInset,
            float d,
            VoiceOverlayLayout layout,
            int effectiveBottomMarginDp,
            boolean hasTools,
            boolean hasBottom,
            int pickerRows,
            boolean isPreview) {
        boolean pickerOpen = pickerRows > 0;
        boolean isCapsule = VoiceOverlayLayout.STYLE_CAPSULE.equals(layout.surfaceStyle);
        boolean isClassic = VoiceOverlayLayout.IND_BUTTON.equals(layout.indicatorStyle);
        int extraMarginPx = dp(d, Math.max(0, effectiveBottomMarginDp));
        int capsuleOuterPx = isCapsule ? dp(d, 9) : 0; // topMargin 3dp + bottomMargin 6dp
        int innerH = Math.max(dp(d, 96), cardH - bottomInset - extraMarginPx - capsuleOuterPx);
        int previewPx = isPreview ? dp(d, 28) : 0;
        int pickerPx = pickerRows >= 2 ? dp(d, 72) : (pickerRows == 1 ? dp(d, 38) : 0);
        float availDp = Math.max(76f, (innerH - previewPx - pickerPx) / Math.max(0.5f, d));

        float padV = isCapsule ? 6f : 8f;
        float dragH = (isPreview || pickerOpen) ? 0f : 10f;
        float topBar = layout.showTopBar ? 30f : (isPreview ? 0f : 24f);
        float toolsH = hasTools ? 34f : 0f;
        float toolsGap = (hasTools && hasBottom) ? 6f : 0f;
        float bottomH = hasBottom ? 40f : 0f;
        float centerGap = (hasTools || hasBottom) ? 4f : 0f;
        boolean showStatus = layout.showStatus;
        float statusH = showStatus ? (isClassic ? 18f : 16f) : 0f;
        float statusGap = showStatus ? 2f : 0f;
        float indH = layout.resolveIndicatorDp(pickerOpen);
        float indMin = isClassic ? 30f : 28f;

        float total = 2f * padV + dragH + topBar + (showStatus ? statusH + statusGap : 0f)
                + indH + centerGap + toolsH + toolsGap + bottomH;

        // Stage 1: trim paddings & gaps first
        if (total > availDp) {
            float cut;
            cut = Math.min(total - availDp, (padV - 3f) * 2f);
            if (cut > 0f) { padV -= cut / 2f; total -= cut; }
            if (dragH > 7f && total > availDp) {
                cut = Math.min(total - availDp, dragH - 7f);
                dragH -= cut; total -= cut;
            }
            if (toolsGap > 3f && total > availDp) {
                cut = Math.min(total - availDp, toolsGap - 3f);
                toolsGap -= cut; total -= cut;
            }
            if (centerGap > 2f && total > availDp) {
                cut = Math.min(total - availDp, centerGap - 2f);
                centerGap -= cut; total -= cut;
            }
            if (showStatus && statusGap > 1f && total > availDp) {
                cut = Math.min(total - availDp, statusGap - 1f);
                statusGap -= cut; total -= cut;
            }
        }

        // Stage 2: smoothly compress chrome & button heights before touching indicator
        if (total > availDp) {
            float bRoom = hasBottom ? Math.max(0f, bottomH - 30f) : 0f;
            float tRoom = hasTools ? Math.max(0f, toolsH - 26f) : 0f;
            float topRoom = topBar > 0f ? Math.max(0f, topBar - 24f) : 0f;
            float stRoom = showStatus ? Math.max(0f, statusH - 13f) : 0f;
            float room = bRoom + tRoom + topRoom + stRoom;
            if (room > 0f) {
                float ratio = Math.min(1f, (total - availDp) / room);
                bottomH -= bRoom * ratio;
                toolsH -= tRoom * ratio;
                topBar -= topRoom * ratio;
                statusH -= stRoom * ratio;
                total -= room * ratio;
            }
        }

        // Stage 3: scale indicator smoothly down to crisp minimum (28–30dp)
        if (total > availDp && indH > indMin) {
            float cut = Math.min(total - availDp, indH - indMin);
            indH -= cut;
            total -= cut;
        }

        // Stage 4: ultra-tight fallback (e.g. picker open on compact phone) — hide status line so indicator stays crisp
        if (total > availDp && showStatus) {
            total -= (statusH + statusGap);
            showStatus = false;
            statusH = 0f;
            statusGap = 0f;
        }

        // Stage 5: extreme safety floor — guarantee sum strictly <= availDp
        if (total > availDp) {
            float dragRoom = Math.max(0f, dragH);
            if (dragRoom > 0f) {
                float cut = Math.min(total - availDp, dragRoom);
                dragH -= cut; total -= cut;
            }
        }
        if (total > availDp) {
            float bRoom = hasBottom ? Math.max(0f, bottomH - 24f) : 0f;
            float tRoom = hasTools ? Math.max(0f, toolsH - 22f) : 0f;
            float topRoom = topBar > 0f ? Math.max(0f, topBar - 20f) : 0f;
            float indRoom = Math.max(0f, indH - 22f);
            float padRoom = Math.max(0f, (padV - 2f) * 2f);
            float room = bRoom + tRoom + topRoom + indRoom + padRoom;
            if (room > 0f) {
                float ratio = Math.min(1f, (total - availDp) / room);
                bottomH -= bRoom * ratio;
                toolsH -= tRoom * ratio;
                topBar -= topRoom * ratio;
                indH -= indRoom * ratio;
                padV -= (padRoom * ratio) / 2f;
            }
        }

        int padPx = Math.max(0, Math.round(padV * d));
        int dragPx = Math.max(0, Math.round(dragH * d));
        int topPx = Math.max(0, Math.round(topBar * d));
        int stPx = showStatus ? Math.max(1, Math.round(statusH * d)) : 0;
        int stGapPx = showStatus ? Math.max(0, Math.round(statusGap * d)) : 0;
        int indPx = Math.max(dp(d, 20), Math.round(indH * d));
        int cGapPx = Math.max(0, Math.round(centerGap * d));
        int tBtnPx = hasTools ? Math.max(dp(d, 20), Math.round(toolsH * d)) : 0;
        int tGapPx = (hasTools && hasBottom) ? Math.max(0, Math.round(toolsGap * d)) : 0;
        int bBtnPx = hasBottom ? Math.max(dp(d, 22), Math.round(bottomH * d)) : 0;

        int chipPadVDp = topBar >= 28f ? 4 : (topBar >= 25f ? 3 : 2);
        float statusSp = statusH >= 16f ? (isClassic ? 13.5f : 12.5f) : 11f;
        float toolsSp = toolsH >= 30f ? 11f : 10f;
        float bottomSp = bottomH >= 34f ? 13f : 11.5f;

        return new VerticalMetrics(
                padPx, padPx, dragPx, topPx, chipPadVDp,
                stPx, stGapPx, showStatus, statusSp,
                indPx, cGapPx, tBtnPx, tGapPx, bBtnPx, toolsSp, bottomSp);
    }

    private static void selectDictatedOrAll(InputMethodService ims, boolean forceAll) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            int promoted = GigaAmVoiceHook.consumeStreamingPartialLengthSync();
            if (promoted > 0) {
                sessionCommittedChars.addAndGet(promoted);
                activeChunkEpoch.incrementAndGet();
                resetAudioRequested.set(true);
            }
            ic.finishComposingText();
            int dictated = sessionCommittedChars.get();
            if (!forceAll && dictated > 0) {
                ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
                if (et != null && et.text != null) {
                    int end = Math.max(0, Math.min(et.selectionEnd, et.text.length()));
                    int start = Math.max(0, end - dictated);
                    if (end > start) {
                        ic.setSelection(start, end);
                        showToast(ims, I18n.tr("Выделено надиктованное", "Dictated text selected", "Texto dictado seleccionado"));
                        return;
                    }
                }
            }
            ic.performContextMenuAction(android.R.id.selectAll);
            showToast(ims, I18n.tr("Выделено всё", "All text selected", "Todo seleccionado"));
        } catch (Throwable ignored) {}
    }

    private static void copyDictatedOrSelection(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            int promoted = GigaAmVoiceHook.consumeStreamingPartialLengthSync();
            if (promoted > 0) {
                sessionCommittedChars.addAndGet(promoted);
                activeChunkEpoch.incrementAndGet();
                resetAudioRequested.set(true);
            }
            ic.finishComposingText();
            CharSequence sel = ic.getSelectedText(0);
            String toCopy = sel != null && sel.length() > 0 ? sel.toString() : null;
            if (toCopy == null) {
                int dictated = sessionCommittedChars.get();
                if (dictated > 0) {
                    CharSequence before = ic.getTextBeforeCursor(dictated, 0);
                    if (before != null && before.length() > 0) {
                        toCopy = before.toString();
                    }
                }
            }
            if (toCopy != null && !toCopy.isEmpty()) {
                ClipboardManager cm = (ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("dictation", toCopy));
                    showToast(ims, I18n.tr("Скопировано", "Copied", "Copiado"));
                    return;
                }
            }
            ic.performContextMenuAction(android.R.id.copy);
        } catch (Throwable ignored) {}
    }

    private static void resetCurrentPhraseBuffer() {
        activeChunkEpoch.incrementAndGet();
        resetAudioRequested.set(true);
        int promoted = GigaAmVoiceHook.consumeStreamingPartialLengthSync();
        if (promoted > 0) {
            sessionCommittedChars.addAndGet(promoted);
        }
    }

    private static void clearUndoBannerState() {
        undoBannerActive = false;
        if (undoExpireRunnable != null) {
            HANDLER.removeCallbacks(undoExpireRunnable);
            undoExpireRunnable = null;
        }
    }

    private static void clearUndoBannerVisual(Context ctx, TextView st) {
        if (st == null) return;
        if (!undoBannerActive && !st.isClickable()) return;
        clearUndoBannerState();
        st.setClickable(false);
        st.setOnClickListener(null);
        st.setTypeface(Typeface.DEFAULT);
        boolean dark = ctx != null && (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        VoiceOverlayLayout layout = activeLayout != null
                ? activeLayout : VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(dark, layout);
        boolean isClassicBtn = VoiceOverlayLayout.IND_BUTTON.equals(layout.indicatorStyle);
        st.setTextColor(isClassicBtn ? pal.fg : pal.sub);
    }

    private static void setStatusTextSafe(Context ctx, TextView st, String text) {
        if (st == null) return;
        showOnboardingHintThisSession = false;
        clearUndoBannerVisual(ctx, st);
        st.setText(text);
    }

    private static void showUndoStatus(InputMethodService ims, String message) {
        if (ims == null) return;
        HANDLER.post(() -> {
            try {
                TextView st = statusTv;
                if (st == null || !recording.get() || editingLayout || previewingLayout) return;
                clearUndoBannerState();
                showOnboardingHintThisSession = false;
                boolean dark = (ims.getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                VoiceOverlayLayout layout = activeLayout != null
                        ? activeLayout : VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
                VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(dark, layout);
                String undoText = message + " \u00b7 " + I18n.tr("Вернуть \u21a9", "Undo \u21a9", "Deshacer \u21a9");
                undoBannerActive = true;
                st.setText(undoText);
                st.setTextColor(pal.accent);
                st.setTypeface(Typeface.DEFAULT_BOLD);
                st.setClickable(true);
                st.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    clearUndoBannerVisual(ims, st);
                    undoLastClear(ims);
                });
                Runnable expire = () -> {
                    undoExpireRunnable = null;
                    if (!undoBannerActive) return;
                    TextView curSt = statusTv;
                    if (curSt == null || !recording.get() || editingLayout || previewingLayout) {
                        undoBannerActive = false;
                        return;
                    }
                    clearUndoBannerVisual(ims, curSt);
                    curSt.setText(paused.get()
                            ? I18n.tr("На паузе", "Paused", "En pausa")
                            : I18n.tr("Говорите…", "Speak now…", "Habla ahora…"));
                };
                undoExpireRunnable = expire;
                HANDLER.postDelayed(expire, 5000L);
            } catch (Throwable ignored) {}
        });
    }

    private static void undoLastClear(InputMethodService ims) {
        if (ims == null) return;
        String text = undoClearedText;
        long ageMs = System.currentTimeMillis() - undoClearedAtMs;
        if (text == null || text.isEmpty() || ageMs > 15000L) {
            undoClearedText = "";
            return;
        }
        undoClearedText = "";
        try {
            resetCurrentPhraseBuffer();
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic != null) {
                ic.finishComposingText();
                ic.commitText(text, 1);
                sessionCommittedChars.addAndGet(text.length());
            }
            HANDLER.post(() -> {
                TextView st = statusTv;
                if (st != null && recording.get()) {
                    setStatusTextSafe(ims, st, I18n.tr("Текст возвращён", "Text restored", "Texto restaurado"));
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void clearDictated(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            activeChunkEpoch.incrementAndGet();
            resetAudioRequested.set(true);
            int dictated = sessionCommittedChars.getAndSet(0);
            boolean deletedAny = false;
            String captured = "";
            ic.beginBatchEdit();
            try {
                ic.finishComposingText();
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null && sel.length() > 0) {
                    captured = sel.toString();
                    ic.commitText("", 1);
                    GigaAmVoiceHook.clearStreamingPartialSync();
                    deletedAny = true;
                } else {
                    String trackedPartial = GigaAmVoiceHook.peekStreamingPartialSync();
                    int erasedPartial = GigaAmVoiceHook.eraseTrackedPartialSync(ic);
                    String partialPart = erasedPartial > 0 ? trackedPartial : "";
                    String dictatedPart = "";
                    if (erasedPartial > 0) deletedAny = true;
                    if (dictated > 0) {
                        CharSequence before = ic.getTextBeforeCursor(Math.min(dictated, 4000), 0);
                        if (before != null) dictatedPart = before.toString();
                        ic.deleteSurroundingText(dictated, 0);
                        deletedAny = true;
                    }
                    captured = dictatedPart + partialPart;
                }
            } finally {
                ic.endBatchEdit();
            }
            if (deletedAny) {
                String msg = I18n.tr("Надиктованное удалено", "Dictated text cleared", "Texto borrado");
                if (!captured.isEmpty()) {
                    undoClearedText = captured;
                    undoClearedAtMs = System.currentTimeMillis();
                    showUndoStatus(ims, msg);
                } else {
                    TextView st = statusTv;
                    if (st != null && recording.get()) setStatusTextSafe(ims, st, msg);
                }
            } else {
                showToast(ims, I18n.tr(
                        "Нечего стирать — удержите «Стереть» для очистки всего поля",
                        "Nothing to clear — long-press Clear to wipe field",
                        "Nada que borrar — mantén pulsado para limpiar todo"));
            }
        } catch (Throwable ignored) {}
    }

    private static void clearAllField(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            String prevEditor = "";
            try {
                ic.finishComposingText();
                ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
                if (et != null && et.text != null) {
                    prevEditor = et.text.toString();
                }
                if (prevEditor.isEmpty()) {
                    CharSequence before = ic.getTextBeforeCursor(4000, 0);
                    CharSequence after = ic.getTextAfterCursor(4000, 0);
                    String b = before != null ? before.toString() : "";
                    String a = after != null ? after.toString() : "";
                    prevEditor = b + a;
                }
            } catch (Throwable ignored) {}
            activeChunkEpoch.incrementAndGet();
            resetAudioRequested.set(true);
            GigaAmVoiceHook.clearStreamingPartialSync();
            sessionCommittedChars.set(0);
            ic.finishComposingText();
            ic.performContextMenuAction(android.R.id.selectAll);
            ic.commitText("", 1);
            String msg = I18n.tr("Поле очищено", "Field cleared", "Campo borrado");
            if (!prevEditor.isEmpty()) {
                undoClearedText = prevEditor;
                undoClearedAtMs = System.currentTimeMillis();
                showUndoStatus(ims, msg);
            } else {
                TextView st = statusTv;
                if (st != null && recording.get()) setStatusTextSafe(ims, st, msg);
            }
        } catch (Throwable ignored) {}
    }

    private static void insertNewline(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            // Lock in the already-streamed phrase and drop its audio from pcm so it is never re-decoded on the new line.
            resetCurrentPhraseBuffer();
            ic.finishComposingText();
            ic.commitText("\n", 1);
            sessionCommittedChars.addAndGet(1);
        } catch (Throwable ignored) {}
    }

    private static void deleteLastWord(InputMethodService ims) {
        try {
            InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
            if (ic == null) return;
            resetCurrentPhraseBuffer();
            ic.beginBatchEdit();
            try {
                ic.finishComposingText();
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null && sel.length() > 0) {
                    ic.commitText("", 1);
                    int cur = sessionCommittedChars.get();
                    sessionCommittedChars.set(Math.max(0, cur - sel.length()));
                    return;
                }
                CharSequence before = ic.getTextBeforeCursor(64, 0);
                if (before == null || before.length() == 0) return;
                String s = before.toString();
                int i = s.length() - 1;
                while (i > 0 && Character.isWhitespace(s.charAt(i))) i--;
                while (i > 0 && !Character.isWhitespace(s.charAt(i - 1))) i--;
                int count = Math.max(1, s.length() - i);
                ic.deleteSurroundingText(count, 0);
                int cur = sessionCommittedChars.get();
                sessionCommittedChars.set(Math.max(0, cur - count));
            } finally {
                ic.endBatchEdit();
            }
        } catch (Throwable ignored) {}
    }

    private static void refineSelectedOrDictated(InputMethodService ims) {
        if (ims == null) return;
        final String apiKey = GigaAmVoiceConfig.getGroqApiKey(ims);
        if (apiKey.isEmpty()) {
            showToast(ims, I18n.tr("Укажите API-ключ Groq в настройках", "Set Groq API key in settings", "Configura la clave API de Groq"));
            return;
        }
        InputConnection ic = GigaAmVoiceHook.resolveActiveInputConnection(ims);
        if (ic == null) return;

        // Promote any active streaming partial so it is included in the text to refine
        int promoted = GigaAmVoiceHook.consumeStreamingPartialLengthSync();
        if (promoted > 0) {
            sessionCommittedChars.addAndGet(promoted);
            activeChunkEpoch.incrementAndGet();
            resetAudioRequested.set(true);
        }
        ic.finishComposingText();

        final boolean replaceSelection;
        final boolean replaceEntireField;
        final int charsBeforeCursor;
        final String sourceText;
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) {
            replaceSelection = true;
            replaceEntireField = false;
            charsBeforeCursor = 0;
            sourceText = sel.toString();
        } else {
            int committed = sessionCommittedChars.get();
            int fetchLen = committed > 0 ? Math.min(committed + 4, 2000) : 1000;
            CharSequence before = ic.getTextBeforeCursor(fetchLen, 0);
            if (before != null && before.length() > 0 && !before.toString().trim().isEmpty()) {
                String s = before.toString();
                if (committed > 0 && s.length() > committed) {
                    s = s.substring(s.length() - committed);
                }
                replaceSelection = false;
                replaceEntireField = false;
                charsBeforeCursor = s.length();
                sourceText = s;
            } else {
                // Fallback: read entire field when cursor is at position 0 or getTextBeforeCursor is empty
                ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
                if (et == null || et.text == null || et.text.toString().trim().isEmpty()) {
                    showToast(ims, I18n.tr("Нет текста для правки", "No text to refine", "No hay texto para corregir"));
                    return;
                }
                replaceSelection = false;
                replaceEntireField = true;
                charsBeforeCursor = 0;
                sourceText = et.text.toString();
            }
        }
        if (sourceText.trim().isEmpty()) {
            showToast(ims, I18n.tr("Нет текста для правки", "No text to refine", "No hay texto para corregir"));
            return;
        }
        HANDLER.post(() -> {
            TextView st = statusTv;
            if (st != null) setStatusTextSafe(ims, st, I18n.tr("✨ Исправление…", "✨ Refining…", "✨ Corrigiendo…"));
        });
        new Thread(() -> {
            try {
                final String refined = CloudAsrClient.refineTextWithGroq(apiKey, sourceText);
                Log.i(TAG, "AI refine done: in=" + sourceText.length() + " out=" + (refined == null ? 0 : refined.length()));
                HANDLER.post(() -> {
                    if (refined == null || refined.isEmpty()) {
                        TextView st = statusTv;
                        if (st != null) setStatusTextSafe(ims, st, I18n.tr("Слушаю…", "Listening…", "Escuchando…"));
                        return;
                    }
                    if (refined.trim().equals(sourceText.trim())) {
                        TextView st = statusTv;
                        if (st != null) setStatusTextSafe(ims, st, I18n.tr("✨ Ошибок не найдено", "✨ Already looks good", "✨ Sin errores"));
                        showToast(ims, I18n.tr("✨ Текст уже без ошибок", "✨ No changes needed", "✨ Sin cambios necesarios"));
                        return;
                    }
                    try {
                        InputConnection curIc = GigaAmVoiceHook.resolveActiveInputConnection(ims);
                        if (curIc != null) {
                            curIc.beginBatchEdit();
                            try {
                                curIc.finishComposingText();
                                if (replaceEntireField) {
                                    curIc.performContextMenuAction(android.R.id.selectAll);
                                } else if (!replaceSelection && charsBeforeCursor > 0) {
                                    curIc.deleteSurroundingText(charsBeforeCursor, 0);
                                }
                                String out = sourceText.endsWith(" ") && !refined.endsWith(" ") ? (refined + " ") : refined;
                                curIc.commitText(out, 1);
                                if (!replaceSelection) {
                                    sessionCommittedChars.set(out.length());
                                }
                            } finally {
                                curIc.endBatchEdit();
                            }
                        }
                    } catch (Throwable ignored) {}
                    TextView st = statusTv;
                    if (st != null) setStatusTextSafe(ims, st, I18n.tr("✨ Исправлено", "✨ Refined", "✨ Corregido"));
                });
            } catch (Throwable t) {
                Log.w(TAG, "AI refine failed", t);
                showToast(ims, I18n.tr("Ошибка AI-правки: ", "AI refine error: ", "Error de IA: ") + t.getMessage());
                HANDLER.post(() -> {
                    TextView st = statusTv;
                    if (st != null) setStatusTextSafe(ims, st, I18n.tr("Слушаю…", "Listening…", "Escuchando…"));
                });
            }
        }, "groq-ai-refine").start();
    }

    private static java.util.List<String> listReadyEngines(Context ctx) {
        java.util.ArrayList<String> ready = new java.util.ArrayList<>();
        if (GigaAmVoiceConfig.findModelDirectory(ctx) != null) ready.add(GigaAmVoiceConfig.ENGINE_GIGAAM);
        if (GigaAmVoiceConfig.findGgufModelFile(ctx) != null) ready.add(GigaAmVoiceConfig.ENGINE_GGUF);
        if (GigaAmVoiceConfig.isMultilingualReady(ctx)) ready.add(GigaAmVoiceConfig.ENGINE_MULTILINGUAL);
        if (GigaAmVoiceConfig.isTinyAsrReady(ctx)) ready.add(GigaAmVoiceConfig.ENGINE_TINYASR);
        if (GigaAmVoiceConfig.hasUkrainian() && GigaAmVoiceConfig.findUkrainianModelDirectory(ctx) != null) {
            ready.add(GigaAmVoiceConfig.ENGINE_UKRAINIAN);
        }
        if (!GigaAmVoiceConfig.getDeepgramApiKey(ctx).isEmpty()) ready.add(GigaAmVoiceConfig.ENGINE_DEEPGRAM);
        if (!GigaAmVoiceConfig.getGroqApiKey(ctx).isEmpty()) ready.add(GigaAmVoiceConfig.ENGINE_GROQ);
        if (!GigaAmVoiceConfig.getElevenLabsApiKey(ctx).isEmpty()) ready.add(GigaAmVoiceConfig.ENGINE_ELEVENLABS);
        return ready;
    }

    static boolean supportsInlineLangPicker(String eng) {
        return GigaAmVoiceConfig.ENGINE_TINYASR.equals(eng)
                || GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(eng);
    }

    private static String formatTinyAsrBrand(Context ctx) {
        String pack = ctx != null ? GigaAmVoiceConfig.getTinyAsrPack(ctx) : "";
        return GigaAmVoiceConfig.formatTinyAsrBrand(pack);
    }

    private static String formatEngineChipLabel(Context ctx, String eng) {
        if (GigaAmVoiceConfig.ENGINE_GGUF.equals(eng)) return "GigaAM v4 Dev";
        if (GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(eng)) return "🌐 Multi v2";
        if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(eng)) return "⚡ " + formatTinyAsrBrand(ctx);
        if (GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(eng)) return "GigaAM UK";
        if (GigaAmVoiceConfig.ENGINE_DEEPGRAM.equals(eng)) return "☁ Deepgram";
        if (GigaAmVoiceConfig.ENGINE_GROQ.equals(eng)) return "☁ Groq";
        if (GigaAmVoiceConfig.ENGINE_ELEVENLABS.equals(eng)) return "☁ ElevenLabs";
        return "GigaAM v4";
    }

    private static void cycleReadyEngine(Context ctx) {
        java.util.List<String> ready = listReadyEngines(ctx);

        if (ready.size() <= 1) {
            showToast(ctx, I18n.tr(
                    "Нет других готовых моделей/API — долгое нажатие откроет настройки",
                    "No other ready models/APIs — long-press to open settings",
                    "No hay otros motores listos — mantén pulsado para ajustes"));
            return;
        }
        String cur = GigaAmVoiceConfig.getEngine(ctx);
        int idx = ready.indexOf(cur);
        String next = ready.get((idx + 1) % ready.size());
        GigaAmVoiceConfig.setEngine(ctx, next);
        activeEngine = next;
        detectedTinyAsrLang = "";
        TextView ep = enginePillTv;
        if (ep != null) {
            ep.setText(formatEngineLabel(ctx));
            VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, ep.getCurrentTextColor(), 4);
        }
        TextView mp = modePillTv;
        if (mp != null) mp.setText(formatModeOnlyLabel(ctx));
    }

    public static String getDetectedTinyAsrLang() {
        return detectedTinyAsrLang;
    }

    static void setDetectedTinyAsrLang(String lang) {
        detectedTinyAsrLang = lang != null ? lang : "";
    }

    public static void refreshLiveHeader(Context ctx) {
        if (ctx == null) return;
        HANDLER.post(() -> {
            TextView ep = enginePillTv;
            if (ep != null) {
                ep.setText(formatEngineLabel(ctx));
                VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, ep.getCurrentTextColor(), 4);
            }
        });
    }

    static String formatEngineLabel(Context ctx) {
        String eng = GigaAmVoiceConfig.getEngine(ctx);
        if (GigaAmVoiceConfig.ENGINE_GGUF.equals(eng)) return "GigaAM v4 Dev";
        if (GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(eng)) return "GigaAM Multi v2";
        if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(eng)) {
            String brand = formatTinyAsrBrand(ctx);
            String lang = GigaAmVoiceConfig.getTinyAsrLang(ctx);
            if (GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE.equalsIgnoreCase(lang)) {
                String autoLbl = I18n.tr("Авто", "Auto", "Auto");
                String det = detectedTinyAsrLang;
                if (det != null && !det.isEmpty()) {
                    return brand + " · " + autoLbl + " (" + det.toUpperCase(Locale.US) + ")";
                }
                return brand + " · " + autoLbl;
            }
            if (GigaAmVoiceConfig.TINYASR_LANG_AUTO_LAYOUT.equalsIgnoreCase(lang)) {
                return brand + " · " + I18n.tr("Раскл.", "Layout", "Teclado");
            }
            return brand + " · " + lang.toUpperCase(Locale.US);
        }
        if (GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(eng)) return "GigaAM UK";
        if (GigaAmVoiceConfig.ENGINE_DEEPGRAM.equals(eng)) return "Deepgram";
        if (GigaAmVoiceConfig.ENGINE_GROQ.equals(eng)) return "Groq";
        if (GigaAmVoiceConfig.ENGINE_ELEVENLABS.equals(eng)) return "ElevenLabs";
        return "GigaAM v4";
    }

    private static String formatModeOnlyLabel(Context ctx) {
        String eng = GigaAmVoiceConfig.getEngine(ctx);
        if (GigaAmVoiceConfig.isCloudEngine(eng)) {
            return I18n.tr("Облако", "Cloud", "Nube");
        }
        boolean stream = GigaAmVoiceConfig.isStreamingMode(ctx);
        return stream
                ? I18n.tr("Стриминг", "Streaming", "Directo")
                : I18n.tr("После записи", "After recording", "Al terminar");
    }

    private static GradientDrawable pill(int fill, int stroke, int radius, int strokeW) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (strokeW > 0) g.setStroke(strokeW, stroke);
        return g;
    }

    private static int dp(float density, int v) {
        return Math.round(v * density);
    }

    private static void showToast(Context ctx, String msg) {
        if (ctx == null || msg == null || msg.isEmpty()) return;
        HANDLER.post(() -> {
            try { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) {}
        });
    }

    static final class KeyboardAnchorBounds {
        final int leftInArea;
        final int width;
        final int bodyHeight;
        final int areaW;
        final int areaH;
        final int floatBottomGap;
        final boolean isFloating;
        final boolean isSwiftKeyOneHand;

        KeyboardAnchorBounds(
                int leftInArea,
                int width,
                int bodyHeight,
                int areaW,
                int areaH,
                int floatBottomGap,
                boolean isFloating,
                boolean isSwiftKeyOneHand) {
            this.leftInArea = leftInArea;
            this.width = width;
            this.bodyHeight = bodyHeight;
            this.areaW = areaW;
            this.areaH = areaH;
            this.floatBottomGap = floatBottomGap;
            this.isFloating = isFloating;
            this.isSwiftKeyOneHand = isSwiftKeyOneHand;
        }
    }

    static KeyboardAnchorBounds computeAnchorFromFrames(
            int areaW,
            int areaH,
            int bottomInset,
            int kfLeftInArea,
            int kfTopInArea,
            int kfW,
            int kfH,
            int contentLeftInArea,
            int contentW,
            int fallbackBodyH,
            float d) {
        if (areaW > 0 && areaH > 0 && kfH > 0 && kfW > 0) {
            int kfBottomInArea = kfTopInArea + kfH;
            int gapBelow = areaH - kfBottomInArea;
            // Detect SwiftKey's Floating (undocked) keyboard: either narrower than inputArea and clearly
            // above the nav bar, or hovering well above Android's 24-48dp globe/hide chin bar.
            // Never misclassify a full-width docked keyboard with a gesture chin bar as floating
            // (which would disable One-Hand mode and cap vertical drag resizing).
            boolean narrowerThanArea = kfW < areaW - dp(d, 20);
            boolean floating = kfH >= dp(d, 100)
                    && ((narrowerThanArea && gapBelow > bottomInset + dp(d, 24))
                        || gapBelow > bottomInset + dp(d, 64));
            if (floating) {
                int useLeft = (contentW >= dp(d, 180) && contentW <= kfW) ? contentLeftInArea : kfLeftInArea;
                int useW = (contentW >= dp(d, 180) && contentW <= kfW) ? contentW : kfW;
                return new KeyboardAnchorBounds(
                        Math.max(0, useLeft),
                        Math.min(areaW, useW),
                        kfH,
                        areaW,
                        areaH,
                        Math.max(0, gapBelow),
                        true,
                        false);
            }
            int bodyH = (kfTopInArea >= 0 && kfTopInArea < areaH)
                    ? (areaH - kfTopInArea)
                    : Math.min(kfH + bottomInset, areaH);
            // Detect SwiftKey's own one-handed mode when the key content view is narrower than inputArea
            boolean skOneHand = contentW >= dp(d, 200) && contentW < areaW - dp(d, 32);
            if (skOneHand) {
                int clampedLeft = Math.max(0, Math.min(areaW - contentW, contentLeftInArea));
                return new KeyboardAnchorBounds(
                        clampedLeft,
                        contentW,
                        bodyH,
                        areaW,
                        areaH,
                        0,
                        false,
                        true);
            }
            return new KeyboardAnchorBounds(0, areaW, bodyH, areaW, areaH, 0, false, false);
        }
        return new KeyboardAnchorBounds(0, Math.max(0, areaW), fallbackBodyH,
                Math.max(0, areaW), Math.max(0, areaH), 0, false, false);
    }

    private static View findKeyboardContentFrame(InputMethodService ims, View root) {
        if (ims == null || root == null) return null;
        int[] ids = cachedContentFrameIds;
        if (ids == null) {
            String pkg = ims.getPackageName();
            String[] candidates = {"keyboard_frame_keyboard_view", "keyboard_frame_flow_view", "keyboard_frame"};
            ids = new int[candidates.length];
            for (int i = 0; i < candidates.length; i++) {
                try {
                    ids[i] = ims.getResources().getIdentifier(candidates[i], "id", pkg);
                } catch (Throwable ignored) {}
            }
            cachedContentFrameIds = ids;
        }
        for (int id : ids) {
            if (id != 0) {
                View v = root.findViewById(id);
                if (v != null && v.getVisibility() == View.VISIBLE && v.getHeight() > 0 && v.getWidth() > 0) {
                    // In SwiftKey's one-handed mode, keyboard_frame itself can remain full-width while
                    // an inner child container holds the narrowed keyboard. Scan up to depth 3 for it.
                    float d = ims.getResources().getDisplayMetrics().density;
                    View narrowed = findNarrowedOneHandChild(v, v.getWidth(), dp(d, 200), dp(d, 36), 0);
                    return narrowed != null ? narrowed : v;
                }
            }
        }
        return null;
    }

    private static View findNarrowedOneHandChild(View parent, int fullW, int minW, int marginPx, int depth) {
        if (!(parent instanceof ViewGroup) || depth >= 3) return null;
        ViewGroup vg = (ViewGroup) parent;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            int cw = child.getWidth();
            int ch = child.getHeight();
            if (cw >= minW && cw < fullW - marginPx && ch >= minW / 2) {
                return child;
            }
            View deeper = findNarrowedOneHandChild(child, fullW, minW, marginPx, depth + 1);
            if (deeper != null) return deeper;
        }
        return null;
    }

    private static KeyboardAnchorBounds resolveKeyboardAnchor(
            InputMethodService ims,
            ViewGroup inputArea,
            int bottomInset,
            float d) {
        int areaW = inputArea != null ? inputArea.getWidth() : 0;
        int areaH = inputArea != null ? inputArea.getHeight() : 0;
        int fallbackBodyH = computeKeyboardBodyHeight(ims, inputArea, bottomInset);
        if (inputArea == null || areaW <= 0 || areaH <= 0) {
            return new KeyboardAnchorBounds(0, Math.max(0, areaW), fallbackBodyH,
                    Math.max(0, areaW), Math.max(0, areaH), 0, false, false);
        }
        View kf = findKeyboardFrame(ims, inputArea);
        View content = findKeyboardContentFrame(ims, inputArea);
        if (kf == null) kf = content;
        if (kf == null || kf.getHeight() <= 0 || kf.getWidth() <= 0) {
            return new KeyboardAnchorBounds(0, areaW, fallbackBodyH, areaW, areaH, 0, false, false);
        }
        int[] iaLoc = new int[2];
        int[] kfLoc = new int[2];
        inputArea.getLocationInWindow(iaLoc);
        kf.getLocationInWindow(kfLoc);
        int kfLeft = kfLoc[0] - iaLoc[0];
        int kfTop = kfLoc[1] - iaLoc[1];
        int contentLeft = kfLeft;
        int contentW = kf.getWidth();
        if (content != null && content.getWidth() > 0 && content.getWidth() < contentW) {
            int[] cLoc = new int[2];
            content.getLocationInWindow(cLoc);
            contentLeft = cLoc[0] - iaLoc[0];
            contentW = content.getWidth();
        }
        return computeAnchorFromFrames(
                areaW, areaH, bottomInset,
                kfLeft, kfTop, kf.getWidth(), kf.getHeight(),
                contentLeft, contentW, fallbackBodyH, d);
    }

    private static View findKeyboardFrame(InputMethodService ims, View root) {
        if (ims == null || root == null) return null;
        int id = cachedKeyboardFrameId;
        if (id < 0) {
            try {
                id = ims.getResources().getIdentifier("keyboard_frame", "id", ims.getPackageName());
            } catch (Throwable ignored) {
                id = 0;
            }
            cachedKeyboardFrameId = Math.max(0, id);
        }
        if (id != 0) {
            View v = root.findViewById(id);
            if (v != null && v.getHeight() > 0) return v;
        }
        return null;
    }

    private static int resolveBottomInset(View view) {
        int inset = view.getPaddingBottom();
        try {
            WindowInsets wi = view.getRootWindowInsets();
            if (wi != null) {
                int navBottom = Build.VERSION.SDK_INT >= 30
                        ? wi.getInsets(WindowInsets.Type.navigationBars()).bottom
                        : wi.getSystemWindowInsetBottom();
                if (navBottom > inset) {
                    View rootView = view.getRootView();
                    if (rootView != null && rootView.getHeight() > 0 && view.getHeight() > 0) {
                        int[] rootLoc = new int[2];
                        int[] viewLoc = new int[2];
                        rootView.getLocationInWindow(rootLoc);
                        view.getLocationInWindow(viewLoc);
                        int viewBottomInRoot = (viewLoc[1] - rootLoc[1]) + view.getHeight();
                        int navTopInRoot = rootView.getHeight() - navBottom;
                        int actualOverlap = Math.max(0, viewBottomInRoot - navTopInRoot);
                        if (actualOverlap > inset) inset = actualOverlap;
                    } else {
                        inset = navBottom;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return Math.max(0, inset);
    }

    private static int computeKeyboardBodyHeight(InputMethodService ims, ViewGroup inputArea, int bottomInset) {
        float d = ims.getResources().getDisplayMetrics().density;
        int areaH = inputArea != null ? inputArea.getHeight() : 0;
        View kf = findKeyboardFrame(ims, inputArea);
        if (kf != null && kf.getHeight() > 0) {
            if (areaH > 0) {
                int[] iaLoc = new int[2];
                int[] kfLoc = new int[2];
                inputArea.getLocationInWindow(iaLoc);
                kf.getLocationInWindow(kfLoc);
                int kfTopInArea = kfLoc[1] - iaLoc[1];
                if (kfTopInArea >= 0 && kfTopInArea < areaH) {
                    // Exact height from top of keyboard_frame (number row / top keys) to bottom of inputArea:
                    // strictly never extends 1px above keyboard_frame into the prediction strip.
                    return areaH - kfTopInArea;
                }
            }
            int exact = kf.getHeight() + bottomInset;
            return areaH > 0 ? Math.min(exact, areaH) : exact;
        }
        int h = areaH;
        int minH = dp(d, 228) + bottomInset;
        int maxH = dp(d, 340) + bottomInset;
        if (h < minH) h = Math.max(minH, dp(d, 250) + bottomInset);
        if (h > maxH) h = maxH;
        return h;
    }

    /** Crisp Material-style vector Pause (||) / Play (triangle) icon. */
    private static final class PausePlayIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final RectF r1 = new RectF();
        private final RectF r2 = new RectF();
        private final float d;
        private boolean isPaused = false;

        PausePlayIconView(Context ctx, int color) {
            super(ctx);
            d = ctx.getResources().getDisplayMetrics().density;
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
        }

        void setPaused(boolean pausedState) {
            this.isPaused = pausedState;
            invalidate();
        }

        void setIconColor(int color) {
            paint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f;
            float cy = h / 2f;
            float scale = Math.max(0.65f, Math.min(1.15f, Math.min(w, h) / (48f * d)));
            if (!isPaused) {
                float barW = 4.2f * d * scale;
                float barH = 15f * d * scale;
                float gap = 4.2f * d * scale;
                float cr = 1.5f * d * scale;
                r1.set(cx - gap / 2f - barW, cy - barH / 2f, cx - gap / 2f, cy + barH / 2f);
                r2.set(cx + gap / 2f, cy - barH / 2f, cx + gap / 2f + barW, cy + barH / 2f);
                canvas.drawRoundRect(r1, cr, cr, paint);
                canvas.drawRoundRect(r2, cr, cr, paint);
            } else {
                float sz = 7.5f * d * scale;
                float ox = 1.5f * d * scale;
                path.reset();
                path.moveTo(cx - sz * 0.7f + ox, cy - sz);
                path.lineTo(cx + sz + ox, cy);
                path.lineTo(cx - sz * 0.7f + ox, cy + sz);
                path.close();
                canvas.drawPath(path, paint);
            }
        }
    }

    /**
     * Vertical LinearLayout that strictly bounds its indicator child to the real remaining height
     * so the Play/Pause circle or Glow capsule can NEVER clip vertically (even when the model
     * picker opens or system font scale enlarges text rows).
     */
    static final class BoundedCenterLayout extends LinearLayout {
        private final float d;

        BoundedCenterLayout(Context ctx, float density) {
            super(ctx);
            this.d = density;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int hMode = MeasureSpec.getMode(heightMeasureSpec);
            int availH = MeasureSpec.getSize(heightMeasureSpec);
            int count = getChildCount();
            if (hMode != MeasureSpec.EXACTLY || availH <= 0 || count == 0) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                return;
            }
            int wSize = MeasureSpec.getSize(widthMeasureSpec);
            int padW = getPaddingLeft() + getPaddingRight();
            int padH = getPaddingTop() + getPaddingBottom();
            int innerH = Math.max(0, availH - padH);
            int innerW = Math.max(0, wSize - padW);

            View statusChild = count >= 2 ? getChildAt(0) : null;
            View indChild = getChildAt(count - 1);
            int statusTotalH = 0;
            if (statusChild != null && statusChild.getVisibility() != View.GONE) {
                MarginLayoutParams slp = (MarginLayoutParams) statusChild.getLayoutParams();
                int chWSpec = getChildMeasureSpec(
                        MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY),
                        slp.leftMargin + slp.rightMargin, slp.width);
                int maxStatusH = Math.max(0, innerH - dp(d, 26));
                int prefStatusH = slp.height > 0 ? Math.min(slp.height, maxStatusH) : maxStatusH;
                if (maxStatusH < dp(d, 11)) {
                    statusChild.measure(chWSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY));
                    statusTotalH = 0;
                } else {
                    statusChild.measure(chWSpec, MeasureSpec.makeMeasureSpec(prefStatusH, MeasureSpec.AT_MOST));
                    int sm = statusChild.getMeasuredHeight();
                    int gm = (sm + slp.topMargin + slp.bottomMargin <= maxStatusH)
                            ? (slp.topMargin + slp.bottomMargin) : 0;
                    statusTotalH = sm + gm;
                }
            }

            if (indChild != null && indChild.getVisibility() != View.GONE) {
                MarginLayoutParams ilp = (MarginLayoutParams) indChild.getLayoutParams();
                int remH = Math.max(0, innerH - statusTotalH - ilp.topMargin - ilp.bottomMargin);
                int desiredIndH = ilp.height > 0 ? Math.min(ilp.height, remH) : remH;
                int chWSpec = getChildMeasureSpec(
                        MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY),
                        ilp.leftMargin + ilp.rightMargin, ilp.width);
                indChild.measure(chWSpec, MeasureSpec.makeMeasureSpec(Math.max(0, desiredIndH), MeasureSpec.EXACTLY));
            }
            setMeasuredDimension(wSize, availH);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int count = getChildCount();
            if (count == 0) return;
            int w = r - l;
            int h = b - t;
            int padL = getPaddingLeft();
            int padR = getPaddingRight();
            int padT = getPaddingTop();
            int padB = getPaddingBottom();
            int innerH = Math.max(0, h - padT - padB);

            View statusChild = count >= 2 ? getChildAt(0) : null;
            View indChild = getChildAt(count - 1);
            boolean hasStatus = statusChild != null
                    && statusChild.getVisibility() != View.GONE
                    && statusChild.getMeasuredHeight() > 0;
            boolean hasInd = indChild != null
                    && indChild.getVisibility() != View.GONE
                    && indChild.getMeasuredHeight() > 0;

            int stH = hasStatus ? statusChild.getMeasuredHeight() : 0;
            int stGap = 0;
            if (hasStatus && hasInd) {
                MarginLayoutParams slp = (MarginLayoutParams) statusChild.getLayoutParams();
                int candidateGap = slp.bottomMargin;
                if (stH + candidateGap + indChild.getMeasuredHeight() <= innerH) {
                    stGap = candidateGap;
                }
            }
            int indH = hasInd ? indChild.getMeasuredHeight() : 0;
            int totalH = stH + stGap + indH;
            int curY = padT + Math.max(0, (innerH - totalH) / 2);

            if (statusChild != null) {
                if (hasStatus) {
                    MarginLayoutParams slp = (MarginLayoutParams) statusChild.getLayoutParams();
                    int cw = statusChild.getMeasuredWidth();
                    int cl = padL + slp.leftMargin + Math.max(0, (w - padL - padR - slp.leftMargin - slp.rightMargin - cw) / 2);
                    statusChild.layout(cl, curY, cl + cw, curY + stH);
                    curY += stH + stGap;
                } else {
                    statusChild.layout(0, 0, 0, 0);
                }
            }
            if (hasInd) {
                MarginLayoutParams ilp = (MarginLayoutParams) indChild.getLayoutParams();
                int cw = indChild.getMeasuredWidth();
                int cl = padL + ilp.leftMargin + Math.max(0, (w - padL - padR - ilp.leftMargin - ilp.rightMargin - cw) / 2);
                int topY = Math.max(padT, curY);
                int botY = Math.min(h - padB, topY + indH);
                indChild.layout(cl, topY, cl + cw, botY);
            }
        }
    }

    /** Lightweight animated vertical-bar waveform driven by real RMS audio levels + living ambient motion. */
    private static final class WaveformView extends View {
        private static final int BARS = 14;
        private final float[] levels = new float[BARS];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float wavePhase = 0f;
        private float energy = 0.25f;
        private boolean pausedState = false;
        private boolean animRunning = false;
        private long animStartMs = 0L;

        private final Runnable frameTick = new Runnable() {
            @Override
            public void run() {
                if (!animRunning || pausedState || !isAttachedToWindow()) {
                    animRunning = false;
                    return;
                }
                long elapsed = android.os.SystemClock.uptimeMillis() - animStartMs;
                wavePhase = (elapsed / 1000f) * 4.4f;
                energy = Math.max(0.18f, energy * 0.93f);
                invalidate();
                postOnAnimation(this);
            }
        };

        WaveformView(Context ctx, int barColor) {
            super(ctx);
            paint.setColor(barColor);
            for (int i = 0; i < BARS; i++) levels[i] = 0.16f;
        }

        void setPaused(boolean paused) {
            this.pausedState = paused;
            if (paused) {
                animRunning = false;
                removeCallbacks(frameTick);
                for (int i = 0; i < BARS; i++) levels[i] = 0.14f;
            } else if (isAttachedToWindow()) {
                startAnim();
            }
            invalidate();
        }

        void setPreviewBars() {
            float[] demo = {0.25f, 0.45f, 0.72f, 0.55f, 0.90f, 0.68f, 0.40f, 0.82f, 0.95f, 0.60f, 0.48f, 0.75f, 0.42f, 0.28f};
            System.arraycopy(demo, 0, levels, 0, Math.min(demo.length, BARS));
            invalidate();
        }

        void pushLevel(float lvl) {
            float clamped = Math.max(0.12f, Math.min(1f, lvl));
            System.arraycopy(levels, 1, levels, 0, BARS - 1);
            levels[BARS - 1] = clamped;
            energy = clamped > energy
                    ? (energy * 0.42f + clamped * 0.58f)
                    : (energy * 0.80f + clamped * 0.20f);
            invalidate();
        }

        private void startAnim() {
            if (animRunning) return;
            animRunning = true;
            animStartMs = android.os.SystemClock.uptimeMillis();
            postOnAnimation(frameTick);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!pausedState) startAnim();
        }

        @Override
        protected void onDetachedFromWindow() {
            animRunning = false;
            removeCallbacks(frameTick);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float slot = (float) w / BARS;
            float barW = Math.max(3f, slot * 0.52f);
            float r = barW / 2f;
            for (int i = 0; i < BARS; i++) {
                float normPos = (float) i / (BARS - 1);
                float env = 0.50f + 0.50f * (float) Math.sin(normPos * Math.PI);
                float lvl;
                if (pausedState) {
                    lvl = 0.14f;
                } else {
                    float s1 = 0.5f + 0.5f * (float) Math.sin(wavePhase + i * 0.70f);
                    float s2 = 0.5f + 0.5f * (float) Math.sin(wavePhase * 1.6f - i * 0.45f);
                    float ambient = 0.22f + 0.26f * (0.62f * s1 + 0.38f * s2);
                    float voiceBoost = Math.max(levels[i], energy * (0.55f + 0.45f * s1));
                    lvl = Math.max(ambient, Math.min(1f, voiceBoost));
                }
                float bh = Math.max(barW, h * lvl * env);
                float cx = i * slot + slot / 2f;
                float top = (h - bh) / 2f;
                rect.set(cx - barW / 2f, top, cx + barW / 2f, top + bh);
                canvas.drawRoundRect(rect, r, r, paint);
            }
        }
    }
}
