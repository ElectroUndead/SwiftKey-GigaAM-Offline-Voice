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
    private static volatile long lastPunctTapMs = 0L;
    private static volatile int punctCycleIdx = 0;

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
        if (!GigaAmVoiceConfig.isCustomEngineSelected(ctx) || !GigaAmVoiceConfig.isSelectedModelReady(ctx)) {
            return false;
        }
        if (ims.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        final int mySession = sessionSeq.incrementAndGet();
        imsRef = new WeakReference<>(ims);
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
            TextView st = statusTv;
            if (st != null) {
                st.setText(isPaused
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
                    st.setText(I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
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
            GigaAmVoiceHook.setComposingDirect("");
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
        sendAfterCommit.set(false);
        HANDLER.removeCallbacks(TIMER_TICK);
        clearSpacebarTracking();
        HANDLER.post(() -> {
            try {
                View prev = overlayRef.get();
                if (prev != null && prev.getParent() instanceof ViewGroup) {
                    ViewGroup parent = (ViewGroup) prev.getParent();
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

    /**
     * Detects a long-press on the right half of the spacebar to start voice dictation
     * cleanly without interfering with normal spaces, cursor sliding, or swipe-down TextEditOverlay.
     */
    public static boolean handleSpacebarTouch(InputMethodService ims, Window win, MotionEvent ev) {
        if (ims == null || win == null || ev == null) return false;
        if (isVisible()) {
            clearSpacebarTracking();
            return false;
        }
        Context ctx = ims.getApplicationContext();
        if (!GigaAmVoiceConfig.isVoiceOverlayEnabled(ctx)
                || !GigaAmVoiceConfig.isSpacebarRightVoiceEnabled(ctx)
                || !GigaAmVoiceConfig.isCustomEngineSelected(ctx)
                || !GigaAmVoiceConfig.isSelectedModelReady(ctx)) {
            clearSpacebarTracking();
            return false;
        }
        if (ims.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }

        int action = ev.getActionMasked();
        float density = ims.getResources().getDisplayMetrics().density;

        if (action == MotionEvent.ACTION_DOWN) {
            clearSpacebarTracking();
            View inputArea = win.getDecorView().findViewById(android.R.id.inputArea);
            if (inputArea == null || inputArea.getWidth() <= 0 || inputArea.getHeight() <= 0) {
                return false;
            }
            View target = findKeyboardFrame(ims, inputArea);
            boolean isKeyFrame = target != null && target.getWidth() > 0 && target.getHeight() > 0;
            if (!isKeyFrame) {
                target = inputArea;
            }
            int[] loc = new int[2];
            target.getLocationOnScreen(loc);
            float rx = ev.getRawX() - loc[0];
            float ry = ev.getRawY() - loc[1];
            int w = target.getWidth();
            int h = target.getHeight();
            // keyboard_frame already sits above the nav bar on Android 15-17; only inputArea needs nav bar inset subtracted
            int bottomInset = isKeyFrame ? target.getPaddingBottom() : resolveBottomInset(target);
            float kbdBottom = Math.max(0f, h - bottomInset);
            float spaceRowHeight = 62f * density;
            float spaceTop = Math.max(kbdBottom - spaceRowHeight, kbdBottom * 0.78f);

            // Right half of the spacebar (safely left of '>' / '.' / Enter)
            boolean inRightSpaceX = rx >= w * 0.48f && rx <= w * 0.66f;
            boolean inSpaceY = ry >= spaceTop && ry <= kbdBottom;
            if (inRightSpaceX && inSpaceY) {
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
            }
            return false;
        }

        if (trackingSpaceRight && action == MotionEvent.ACTION_MOVE) {
            float dx = ev.getRawX() - spaceDownX;
            float dy = ev.getRawY() - spaceDownY;
            float maxSlop = 18f * density;
            if (Math.hypot(dx, dy) > maxSlop) {
                clearSpacebarTracking();
            }
            return false;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            clearSpacebarTracking();
        }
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

        ModJournal.record(GigaAmVoiceConfig.isCloudEngine(engine)
                ? ModJournal.Event.VOICE_CLOUD
                : (GigaAmVoiceConfig.ENGINE_GGUF.equals(engine)
                        ? ModJournal.Event.VOICE_GGUF
                        : ModJournal.Event.VOICE_ONNX));

        boolean isCloud = GigaAmVoiceConfig.isCloudEngine(engine);
        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf * 2, SAMPLE_RATE);
        AudioRecord record = null;
        ByteArrayOutputStream pcm = new ByteArrayOutputStream(SAMPLE_RATE * 4);
        ByteArrayOutputStream tinyPendingPcm = new ByteArrayOutputStream(TINYASR_PUSH_BYTES * 2);
        // Accessed exclusively on single-threaded PARTIAL_EXEC
        final long[] tinySessionHandle = {0L};
        final AtomicBoolean tinySessionActive = new AtomicBoolean(false);
        final AtomicBoolean tinySessionFailed = new AtomicBoolean(false);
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

            while (recording.get() && !cancelled.get() && sessionSeq.get() == mySession) {
                if (resetAudioRequested.getAndSet(false)) {
                    pcm.reset();
                    tinyPendingPcm.reset();
                    if (tinySessionActive.getAndSet(false)) {
                        PARTIAL_EXEC.execute(() -> closeTinySessionQuietly(tinySessionHandle));
                    }
                    speechStarted = false;
                    voiceFramesStreak = 0;
                    hasComposing.set(false);
                    lastPartialBytes = 0;
                    lastPartialMs = System.currentTimeMillis();
                    lastVoiceMs = lastPartialMs;
                }
                int read = record.read(chunk, 0, chunk.length);
                if (resetAudioRequested.getAndSet(false)) {
                    pcm.reset();
                    tinyPendingPcm.reset();
                    if (tinySessionActive.getAndSet(false)) {
                        PARTIAL_EXEC.execute(() -> closeTinySessionQuietly(tinySessionHandle));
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
                                speechStarted = false;
                                final int pauseEpoch = chunkEpoch.incrementAndGet();
                                HANDLER.post(() -> {
                                    TextView st = statusTv;
                                    if (st != null && recording.get()) {
                                        st.setText(I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
                                    }
                                });
                                PARTIAL_EXEC.execute(() -> {
                                    try {
                                        finishTinySessionAndCommit(ctx, tinySessionHandle, tailSnap, mySession, pauseEpoch, chunkEpoch, hasComposing, true);
                                        HANDLER.post(() -> {
                                            TextView st = statusTv;
                                            if (st != null && recording.get() && paused.get()) {
                                                st.setText(I18n.tr("На паузе", "Paused", "En pausa"));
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
                                        st.setText(I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
                                    }
                                });
                                PARTIAL_EXEC.execute(() -> {
                                    try {
                                        if (cancelled.get() || sessionSeq.get() != mySession || chunkEpoch.get() != pauseEpoch) return;
                                        String phrase = GigaAmRecognitionService.decodeAudioStatic(ctx, pauseEngine, finalLang, pauseSnap);
                                        if (cancelled.get() || sessionSeq.get() != mySession || chunkEpoch.get() != pauseEpoch) return;
                                        if (phrase != null && !phrase.isEmpty()) {
                                            hasComposing.set(false);
                                            GigaAmVoiceHook.commitStreamingFinalIfEpoch(phrase, pauseEpoch, chunkEpoch);
                                            sessionCommittedChars.addAndGet(phrase.length() + 1);
                                        }
                                        HANDLER.post(() -> {
                                            TextView st = statusTv;
                                            if (st != null && recording.get() && paused.get()) {
                                                st.setText(I18n.tr("На паузе", "Paused", "En pausa"));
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
                        continue;
                    }
                    float rms = GigaAmRecognitionService.computeRmsDbStatic(chunk, read);
                    long now = System.currentTimeMillis();
                    if (now - lastWaveMs >= 40L) {
                        lastWaveMs = now;
                        final float level = Math.max(0f, Math.min(1f, rms / 18f));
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
                                    st.setText(I18n.tr("Слушаю…", "Listening…", "Escuchando…"));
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
                                    st.setText(I18n.tr("Вы ещё здесь?", "Are you still there?", "¿Sigues ahí?"));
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
                        if (tinyPendingPcm.size() >= TINYASR_PUSH_BYTES) {
                            final byte[] pushBytes = tinyPendingPcm.toByteArray();
                            tinyPendingPcm.reset();
                            tinySessionActive.set(true);
                            final int pushEpoch = chunkEpoch.get();
                            PARTIAL_EXEC.execute(() -> {
                                if (cancelled.get() || sessionSeq.get() != mySession || chunkEpoch.get() != pushEpoch) return;
                                if (tinySessionHandle[0] == 0L) {
                                    long h = GigaAmRecognitionService.openTinyAsrSession(ctx, finalLang);
                                    if (h == 0L) {
                                        tinySessionFailed.set(true);
                                        tinySessionActive.set(false);
                                        return;
                                    }
                                    tinySessionHandle[0] = h;
                                }
                                float[] samples = GigaAmRecognitionService.pcm16ToFloatStatic(pushBytes);
                                String evJson = TinyAsrNative.nativeSessionPush(tinySessionHandle[0], samples);
                                applyTinySessionUpdate(ctx, TinyAsrNative.parseSessionEvents(evJson),
                                        mySession, pushEpoch, chunkEpoch, hasComposing, true);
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
                        final int switchEpoch = chunkEpoch.incrementAndGet();
                        PARTIAL_EXEC.execute(() -> finishTinySessionAndCommit(
                                ctx, tinySessionHandle, switchTail, mySession, switchEpoch, chunkEpoch, hasComposing, true));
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
                                            st.setText(I18n.tr("Расшифровка…", "Transcribing…", "Transcribiendo…"));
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
                                        if (st != null && recording.get()) st.setText(pText);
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
                                    if (cancelled.get() || sessionSeq.get() != mySession || chunkEpoch.get() != flushEpoch) return;
                                    String phrase = GigaAmRecognitionService.decodeAudioStatic(ctx, flushEngine, finalLang, phraseSnap);
                                    if (cancelled.get() || sessionSeq.get() != mySession || chunkEpoch.get() != flushEpoch) return;
                                    if (phrase != null && !phrase.isEmpty()) {
                                        hasComposing.set(false);
                                        GigaAmVoiceHook.commitStreamingFinalIfEpoch(phrase, flushEpoch, chunkEpoch);
                                        sessionCommittedChars.addAndGet(phrase.length() + 1);
                                        HANDLER.post(() -> {
                                            if (chunkEpoch.get() != flushEpoch) return;
                                            TextView st = statusTv;
                                            if (st != null && recording.get()) {
                                                st.setText(I18n.tr("Слушаю дальше…", "Listening…", "Escuchando…"));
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
                        ctx, tinySessionHandle, finalTail, mySession, finishEpoch, chunkEpoch, hasComposing, false)).get();
            } catch (Throwable t) {
                Log.e(TAG, "TinyASR streaming finish failed", t);
                if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
            } finally {
                hideIfSession(ims, mySession);
            }
            return;
        }

        byte[] raw = pcm.toByteArray();
        if (raw.length < 3200) {
            if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
            hideIfSession(ims, mySession);
            return;
        }

        try {
            String text = GigaAmRecognitionService.decodeAudioStatic(ctx, activeEngine, finalLang, raw);
            if (cancelled.get() || sessionSeq.get() != mySession) {
                if (sessionSeq.get() == mySession) {
                    if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
                    hideIfSession(ims, mySession);
                }
                return;
            }
            if (text != null && !text.isEmpty()) {
                ModJournal.record(ModJournal.Event.VOICE_RESULT);
                if (hasComposing.get()) {
                    GigaAmVoiceHook.commitStreamingFinal(text);
                } else {
                    GigaAmVoiceHook.commitTextDirect(text);
                }
                sessionCommittedChars.addAndGet(text.length() + 1);
            } else if (hasComposing.get()) {
                GigaAmVoiceHook.setComposingDirect("");
            }
        } catch (Throwable t) {
            Log.e(TAG, "VoiceOverlay decode failed", t);
            if (hasComposing.get()) GigaAmVoiceHook.setComposingDirect("");
        } finally {
            hideIfSession(ims, mySession);
        }
    }

    private static void closeTinySessionQuietly(long[] handleBox) {
        long h = handleBox[0];
        handleBox[0] = 0L;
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
            ModJournal.record(ModJournal.Event.VOICE_RESULT);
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
                        st.setText(I18n.tr("Слушаю дальше…", "Listening…", "Escuchando…"));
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
                    if (st != null && recording.get()) st.setText(pText);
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
            long[] handleBox,
            byte[] tailPcm,
            int mySession,
            int expectedEpoch,
            AtomicInteger epochRef,
            AtomicBoolean hasComposing,
            boolean checkEpoch) {
        long h = handleBox[0];
        handleBox[0] = 0L;
        if (h == 0L) {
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
            // (both keyboard_frame AND the prediction strip when covered), while keeping the toolbar
            // above the live panel razor-sharp.
            float radiusPx = Math.max(12f, 12f * density);
            RenderEffect blur = RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP);
            // In live mode the overlay stays strictly within keyboard_frame (never covers predictions),
            // so blur only keyboard_frame and keep predictions + toolbar razor-sharp.
            if (!isEditor) {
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

    private static void mountOverlayView(
            InputMethodService ims,
            View panel,
            int containerH,
            int blurCoverH,
            VoiceOverlayLayout layout,
            boolean isEditor) {
        Dialog dlg = ims.getWindow();
        if (dlg == null || dlg.getWindow() == null) return;
        ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
        if (inputArea == null) return;

        View existing = inputArea.findViewWithTag(OVERLAY_TAG);
        if (existing != null) inputArea.removeView(existing);

        panel.setTag(OVERLAY_TAG);
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                // Safety net: never leave the keyboard blurred if the overlay is detached externally
                if (overlayRef.get() == v) {
                    clearBackdropBlur(ims, inputArea);
                }
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, containerH);
        lp.gravity = Gravity.BOTTOM;
        inputArea.addView(panel, lp);
        overlayRef = new WeakReference<>(panel);
        visible = true;
        float d = ims.getResources().getDisplayMetrics().density;
        updateBackdropBlur(ims, inputArea, layout, isEditor, blurCoverH, d);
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
        int bottomInset = resolveBottomInset(inputArea);
        int baseH = computeKeyboardBodyHeight(ims, inputArea, bottomInset);
        int cardH = computeLiveCardHeight(ims, baseH, baseH, bottomInset, layout, isPreview);
        int availW = inputArea.getWidth();
        View panel = buildPanel(ims, layout, cardH, availW, bottomInset, isPreview, previewBackFn, previewSaveFn);
        mountOverlayView(ims, panel, cardH, cardH, layout, false);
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

        int bottomInset = resolveBottomInset(inputArea);
        int baseH = computeKeyboardBodyHeight(ims, inputArea, bottomInset);
        VoiceOverlayLayout startLayout = initialOverride != null ? initialOverride.copy() : VoiceOverlayLayout.load(ims);
        int editorH = computeOverlayContainerHeight(ims, inputArea, baseH, bottomInset, startLayout, true);

        View editorView = VoiceOverlayEditor.build(ims, startLayout, bottomInset, new VoiceOverlayEditor.Callbacks() {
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
                        () -> openLayoutEditor(ims, working),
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
        mountOverlayView(ims, editorView, editorH, editorH, startLayout, true);
    }

    private static View buildPanel(
            InputMethodService ims,
            VoiceOverlayLayout layout,
            int cardH,
            int availW,
            int bottomInset,
            boolean isPreview,
            Runnable previewBackFn,
            Runnable previewSaveFn) {
        boolean dark = (ims.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        float d = ims.getResources().getDisplayMetrics().density;
        VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(dark, layout);
        boolean isOneHand = !VoiceOverlayLayout.SIDE_FULL.equals(layout.panelSide);
        boolean isOneHandLeft = VoiceOverlayLayout.SIDE_LEFT.equals(layout.panelSide);

        FrameLayout wrapper = new FrameLayout(ims);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);

        LinearLayout root = new LinearLayout(ims);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClickable(true);
        root.setFocusable(true);
        if (!isPreview) {
            root.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                openLayoutEditor(ims, null);
                return true;
            });
        }

        int cardW = ViewGroup.LayoutParams.MATCH_PARENT;
        int cardGravity = Gravity.BOTTOM;
        if (isOneHand && availW > 0) {
            int narrowed = Math.max(dp(d, 268), Math.round(availW * 0.78f));
            if (narrowed < availW - dp(d, 44)) {
                cardW = narrowed;
                cardGravity = Gravity.BOTTOM | (isOneHandLeft ? Gravity.LEFT : Gravity.RIGHT);
            } else {
                isOneHand = false;
            }
        }

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                cardW, ViewGroup.LayoutParams.MATCH_PARENT);
        cardLp.gravity = cardGravity;
        wrapper.addView(root, cardLp);
        VoiceOverlayEditor.applySurface(wrapper, root, pal, layout, d, bottomInset, false);

        // Optional Apple-Intelligence style top edge glow for Aurora indicator mode
        if (VoiceOverlayLayout.IND_AURORA.equals(layout.indicatorStyle)) {
            VoiceOverlayIndicator.AuroraEdgeView localAurora =
                    new VoiceOverlayIndicator.AuroraEdgeView(ims, pal.accent, dark, isPreview);
            localAurora.setPaused(!isPreview && paused.get());
            FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(cardW, dp(d, 26));
            alp.gravity = Gravity.TOP | (isOneHand ? (isOneHandLeft ? Gravity.LEFT : Gravity.RIGHT) : 0);
            if (VoiceOverlayLayout.STYLE_CAPSULE.equals(layout.surfaceStyle)) {
                int hm = dp(d, isOneHand ? 6 : 8);
                alp.leftMargin = hm;
                alp.rightMargin = hm;
                alp.topMargin = dp(d, 4);
            }
            wrapper.addView(localAurora, alp);
            if (!isPreview) auroraEdgeView = localAurora;
        } else if (!isPreview) {
            auroraEdgeView = null;
        }

        // One-handed side rail on the open margin: flip left/right + expand full width
        if (isOneHand && cardW > 0) {
            int railW = Math.max(dp(d, 44), availW - cardW);
            LinearLayout rail = new LinearLayout(ims);
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setGravity(Gravity.CENTER);
            rail.setPadding(0, 0, 0, bottomInset);

            FrameLayout flipBtn = VoiceOverlayIcons.makeIconButton(ims,
                    isOneHandLeft ? VoiceOverlayIcons.ICON_CHEVRON_RIGHT : VoiceOverlayIcons.ICON_CHEVRON_LEFT,
                    18, 18, pal.card, pal.stroke, pal.fg, pal.ripple, d, 12, 1);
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
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(d, 40), dp(d, 40));
            flp.bottomMargin = dp(d, 10);
            rail.addView(flipBtn, flp);

            FrameLayout expandBtn = VoiceOverlayIcons.makeIconButton(ims,
                    VoiceOverlayIcons.ICON_EXPAND,
                    18, 18, pal.card, pal.stroke, pal.sub, pal.ripple, d, 12, 1);
            expandBtn.setContentDescription(I18n.tr("На всю ширину", "Full width", "Ancho completo"));
            expandBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                VoiceOverlayLayout next = layout.copy();
                next.panelSide = VoiceOverlayLayout.SIDE_FULL;
                next.markCustom();
                if (!isPreview) {
                    VoiceOverlayLayout.save(ims, next);
                    activeLayout = next;
                }
                mountLivePanel(ims, next, isPreview, previewBackFn, previewSaveFn);
            });
            rail.addView(expandBtn, new LinearLayout.LayoutParams(dp(d, 40), dp(d, 40)));

            FrameLayout.LayoutParams railLp = new FrameLayout.LayoutParams(
                    railW, ViewGroup.LayoutParams.MATCH_PARENT);
            railLp.gravity = Gravity.BOTTOM | (isOneHandLeft ? Gravity.RIGHT : Gravity.LEFT);
            wrapper.addView(rail, railLp);
        }

        // Preview header bar when inspecting live layout from editor
        if (isPreview) {
            LinearLayout prevBar = new LinearLayout(ims);
            prevBar.setOrientation(LinearLayout.HORIZONTAL);
            prevBar.setGravity(Gravity.CENTER_VERTICAL);

            TextView prevBack = VoiceOverlayEditor.makeChip(ims,
                    I18n.tr("В редактор", "Back to editor", "Al editor"),
                    pal.card, pal.stroke, pal.fg, pal.ripple, d, 11, 10, 5, 10);
            VoiceOverlayIcons.setStartIcon(prevBack, VoiceOverlayIcons.ICON_ARROW_LEFT, 13, pal.fg, 5);
            prevBack.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (previewBackFn != null) previewBackFn.run();
            });
            prevBar.addView(prevBack);

            prevBar.addView(new View(ims), new LinearLayout.LayoutParams(0, 1, 1f));

            TextView prevSave = VoiceOverlayEditor.makeChip(ims,
                    I18n.tr("Сохранить", "Save", "Guardar"),
                    pal.done, pal.done, pal.doneFg, pal.ripple, d, 11, 10, 5, 10);
            VoiceOverlayIcons.setStartIcon(prevSave, VoiceOverlayIcons.ICON_CHECK, 13, pal.doneFg, 5);
            prevSave.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (previewSaveFn != null) previewSaveFn.run();
            });
            prevBar.addView(prevSave);

            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pbLp.bottomMargin = dp(d, 6);
            root.addView(prevBar, pbLp);
        }

        // Expandable inline strips: engine picker & Multilingual v2 language picker
        final android.widget.HorizontalScrollView enginePickerScroll = new android.widget.HorizontalScrollView(ims);
        enginePickerScroll.setHorizontalScrollBarEnabled(false);
        enginePickerScroll.setVisibility(View.GONE);
        final LinearLayout enginePickerRow = new LinearLayout(ims);
        enginePickerRow.setOrientation(LinearLayout.HORIZONTAL);
        enginePickerRow.setGravity(Gravity.CENTER_VERTICAL);
        enginePickerRow.setPadding(0, dp(d, 4), 0, dp(d, 2));
        enginePickerScroll.addView(enginePickerRow);

        final android.widget.HorizontalScrollView multiLangScroll = new android.widget.HorizontalScrollView(ims);
        multiLangScroll.setHorizontalScrollBarEnabled(false);
        multiLangScroll.setVisibility(View.GONE);
        final LinearLayout multiLangRow = new LinearLayout(ims);
        multiLangRow.setOrientation(LinearLayout.HORIZONTAL);
        multiLangRow.setGravity(Gravity.CENTER_VERTICAL);
        multiLangRow.setPadding(0, dp(d, 4), 0, dp(d, 2));
        multiLangScroll.addView(multiLangRow);

        final Runnable[] applyCompactMode = new Runnable[2]; // [0] = normal, [1] = compact (picker open)

        final Runnable rebuildEnginePicker = () -> {
            enginePickerRow.removeAllViews();
            java.util.List<String> ready = listReadyEngines(ims);
            String cur = GigaAmVoiceConfig.getEngine(ims);
            for (String eng : ready) {
                boolean selected = eng.equals(cur);
                TextView chip = VoiceOverlayEditor.makeChip(ims, formatEngineChipLabel(eng),
                        selected ? pal.accent : pal.card,
                        selected ? pal.accent : pal.stroke,
                        selected ? pal.accentFg : pal.fg,
                        pal.ripple, d, 12, 10, 5, 12);
                chip.setOnClickListener(cv -> {
                    cv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    GigaAmVoiceConfig.setEngine(ims, eng);
                    activeEngine = eng;
                    TextView ep = enginePillTv;
                    if (ep != null) {
                        ep.setText(formatEngineLabel(ims));
                        VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                    }
                    TextView mp = modePillTv;
                    if (mp != null) mp.setText(formatModeOnlyLabel(ims));
                    enginePickerScroll.setVisibility(View.GONE);
                    if (applyCompactMode[0] != null) applyCompactMode[0].run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(d, 6);
                enginePickerRow.addView(chip, clp);
            }
            TextView gearChip = VoiceOverlayEditor.makeChip(ims,
                    I18n.tr("API / модели", "API / models", "API / modelos"),
                    pal.card, pal.stroke, pal.sub, pal.ripple, d, 11, 9, 5, 12);
            VoiceOverlayIcons.setStartIcon(gearChip, VoiceOverlayIcons.ICON_GEAR, 13, pal.sub, 5);
            gearChip.setOnClickListener(cv -> {
                cv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openVoiceSettings(ims);
            });
            enginePickerRow.addView(gearChip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        };

        final Runnable rebuildMultiLangPicker = () -> {
            multiLangRow.removeAllViews();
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
                        TextView ep = enginePillTv;
                        if (ep != null) {
                            ep.setText(formatEngineLabel(ims));
                            VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                        }
                        TextView mp = modePillTv;
                        if (mp != null) mp.setText(formatModeOnlyLabel(ims));
                    }
                    TextView ml = multiLangBtnTv;
                    if (ml != null) ml.setText(formatMultiLangBtnLabel(ims));
                    multiLangScroll.setVisibility(View.GONE);
                    if (applyCompactMode[0] != null) applyCompactMode[0].run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(d, 5);
                multiLangRow.addView(chip, clp);
            }
        };

        final Runnable toggleMultiLangPicker = () -> {
            if (isPreview) return;
            if (multiLangScroll.getVisibility() == View.VISIBLE) {
                multiLangScroll.setVisibility(View.GONE);
                if (enginePickerScroll.getVisibility() != View.VISIBLE && applyCompactMode[0] != null) {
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
        if (layout.showTopBar) {
            LinearLayout topBar = new LinearLayout(ims);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            TextView epTv = VoiceOverlayEditor.makeChip(ims, formatEngineLabel(ims),
                    pal.card, pal.stroke, pal.fg, pal.ripple, d, 12, 10, 5, 12);
            VoiceOverlayIcons.setEndIcon(epTv, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
            epTv.setSingleLine(true);
            epTv.setEllipsize(TextUtils.TruncateAt.END);
            if (!isPreview) {
                epTv.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (enginePickerScroll.getVisibility() == View.VISIBLE) {
                        enginePickerScroll.setVisibility(View.GONE);
                        epTv.setText(formatEngineLabel(ims));
                        VoiceOverlayIcons.setEndIcon(epTv, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, pal.fg, 4);
                        if (multiLangScroll.getVisibility() != View.VISIBLE && applyCompactMode[0] != null) {
                            applyCompactMode[0].run();
                        }
                    } else {
                        multiLangScroll.setVisibility(View.GONE);
                        rebuildEnginePicker.run();
                        enginePickerScroll.setVisibility(View.VISIBLE);
                        epTv.setText(formatEngineLabel(ims));
                        VoiceOverlayIcons.setEndIcon(epTv, VoiceOverlayIcons.ICON_CHEVRON_UP, 11, pal.fg, 4);
                        if (applyCompactMode[1] != null) applyCompactMode[1].run();
                    }
                });
                epTv.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    openVoiceSettings(ims);
                    return true;
                });
                enginePillTv = epTv;
            }
            LinearLayout.LayoutParams epLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            epLp.rightMargin = dp(d, 6);
            topBar.addView(epTv, epLp);

            if (layout.showModePill) {
                TextView mpTv = VoiceOverlayEditor.makeChip(ims, formatModeOnlyLabel(ims),
                        pal.card, pal.stroke, pal.sub, pal.ripple, d, 11, 9, 5, 12);
                mpTv.setSingleLine(true);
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
                topBar.addView(mpTv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else if (!isPreview) {
                modePillTv = null;
            }

            topBar.addView(new View(ims), new LinearLayout.LayoutParams(0, 1, 1f));

            if (layout.showTimer) {
                TextView tmTv = new TextView(ims);
                tmTv.setText(isPreview ? "00:12" : formatCurrentTimer());
                tmTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tmTv.setTextColor(paused.get() && !isPreview ? pal.sub : pal.accent);
                tmTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                tmTv.setPadding(dp(d, 6), 0, dp(d, 6), 0);
                if (!isPreview) timerTv = tmTv;
                topBar.addView(tmTv);
            } else if (!isPreview) {
                timerTv = null;
            }

            if (!isPreview) {
                FrameLayout editBtn = VoiceOverlayIcons.makeIconButton(ims,
                        VoiceOverlayIcons.ICON_EDIT, 16, 16,
                        Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 16, 0);
                editBtn.setContentDescription(I18n.tr("Редактировать панель", "Edit panel", "Editar panel"));
                editBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    openLayoutEditor(ims, null);
                });
                topBar.addView(editBtn, new LinearLayout.LayoutParams(dp(d, 32), dp(d, 32)));
            }

            FrameLayout closeBtn = VoiceOverlayIcons.makeIconButton(ims,
                    VoiceOverlayIcons.ICON_CLOSE, 15, 15,
                    Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 16, 0);
            closeBtn.setContentDescription(I18n.tr("Закрыть", "Close", "Cerrar"));
            if (!isPreview) {
                closeBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    cancelAndHide();
                });
            }
            topBar.addView(closeBtn, new LinearLayout.LayoutParams(dp(d, 32), dp(d, 32)));

            root.addView(topBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            if (!isPreview) {
                enginePillTv = null;
                modePillTv = null;
                timerTv = null;
                // Subtle corner edit + close strip so user can never lock themselves out
                LinearLayout corner = new LinearLayout(ims);
                corner.setOrientation(LinearLayout.HORIZONTAL);
                corner.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

                FrameLayout editBtn = VoiceOverlayIcons.makeIconButton(ims,
                        VoiceOverlayIcons.ICON_EDIT, 15, 15,
                        Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 14, 0);
                editBtn.setContentDescription(I18n.tr("Редактировать панель", "Edit panel", "Editar panel"));
                editBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    openLayoutEditor(ims, null);
                });
                corner.addView(editBtn, new LinearLayout.LayoutParams(dp(d, 28), dp(d, 28)));

                FrameLayout closeBtn = VoiceOverlayIcons.makeIconButton(ims,
                        VoiceOverlayIcons.ICON_CLOSE, 14, 14,
                        Color.TRANSPARENT, Color.TRANSPARENT, pal.sub, pal.ripple, d, 14, 0);
                closeBtn.setContentDescription(I18n.tr("Закрыть", "Close", "Cerrar"));
                closeBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    cancelAndHide();
                });
                corner.addView(closeBtn, new LinearLayout.LayoutParams(dp(d, 28), dp(d, 28)));

                root.addView(corner, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }

        root.addView(enginePickerScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(multiLangScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Center: status + modern Glow indicator (or strictly bounded classic Play/Pause button)
        LinearLayout center = new LinearLayout(ims);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setClipChildren(true);
        center.setClipToPadding(true);

        boolean isClassicBtn = VoiceOverlayLayout.IND_BUTTON.equals(layout.indicatorStyle);
        final TextView localStatusTv = new TextView(ims);
        localStatusTv.setText(isPreview
                ? I18n.tr("Предпросмотр раскладки…", "Layout preview…", "Vista previa…")
                : (paused.get()
                        ? I18n.tr("На паузе", "Paused", "En pausa")
                        : I18n.tr("Говорите…", "Speak now…", "Habla ahora…")));
        localStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, isClassicBtn ? 14 : 12.5f);
        localStatusTv.setTextColor(isClassicBtn ? pal.fg : pal.sub);
        localStatusTv.setGravity(Gravity.CENTER);
        localStatusTv.setSingleLine(true);
        localStatusTv.setEllipsize(TextUtils.TruncateAt.START);
        localStatusTv.setPadding(dp(d, 8), 0, dp(d, 8), 0);
        final LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(d, isClassicBtn ? 20 : 18));
        stLp.bottomMargin = dp(d, isClassicBtn ? 4 : 3);
        if (layout.showStatus) {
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
        final int expandedIndDp = VoiceOverlayLayout.IND_CAPSULE.equals(layout.indicatorStyle) ? 44
                : (VoiceOverlayLayout.IND_MINIMAL.equals(layout.indicatorStyle) ? 40 : 38);
        final int compactIndDp = VoiceOverlayLayout.IND_CAPSULE.equals(layout.indicatorStyle) ? 36
                : (VoiceOverlayLayout.IND_MINIMAL.equals(layout.indicatorStyle) ? 34 : 30);

        if (!isClassicBtn) {
            VoiceOverlayIndicator.LiveIndicatorView localInd =
                    new VoiceOverlayIndicator.LiveIndicatorView(
                            ims, layout.indicatorStyle, pal, layout.showWaveform, isPausedNow, isPreview);
            localInd.setContentDescription(isPausedNow
                    ? I18n.tr("Продолжить запись", "Resume recording", "Reanudar")
                    : I18n.tr("Поставить на паузу", "Pause recording", "Pausar"));
            if (!isPreview) {
                localInd.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    togglePause();
                });
                liveIndicatorView = localInd;
                pauseBtnBox = null;
                pauseIconView = null;
                waveformView = null;
            }
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(d, expandedIndDp));
            ilp.leftMargin = dp(d, isOneHand ? 2 : 6);
            ilp.rightMargin = dp(d, isOneHand ? 2 : 6);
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
            if (isPreview) localWave.setPreviewBars();
            final LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    dp(d, isOneHand ? 96 : 120), dp(d, 34));

            int basePauseDp = Math.min(layout.resolvePauseDp(isOneHand), isOneHand ? 44 : 52);
            final FrameLayout localPauseBox = new FrameLayout(ims) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    int wSize = MeasureSpec.getSize(widthMeasureSpec);
                    int hSize = MeasureSpec.getSize(heightMeasureSpec);
                    int hMode = MeasureSpec.getMode(heightMeasureSpec);
                    int side = wSize > 0 ? wSize : dp(d, basePauseDp);
                    if (hMode != MeasureSpec.UNSPECIFIED && hSize > 0) {
                        side = Math.min(side, Math.max(dp(d, 28), hSize - dp(d, 2)));
                    }
                    side = Math.max(dp(d, 28), side);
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
                localPauseBox.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    togglePause();
                });
                pauseBtnBox = localPauseBox;
                pauseIconView = localPauseIcon;
                waveformView = layout.showWaveform ? localWave : null;
                liveIndicatorView = null;
            }
            final LinearLayout.LayoutParams pauseLp = new LinearLayout.LayoutParams(
                    dp(d, basePauseDp), dp(d, basePauseDp));

            if (VoiceOverlayLayout.ALIGN_LEFT.equals(layout.pauseAlign)) {
                if (layout.showWaveform) {
                    pauseLp.rightMargin = dp(d, 12);
                    waveRow.addView(localPauseBox, pauseLp);
                    waveRow.addView(localWave, wlp);
                } else {
                    waveRow.addView(localPauseBox, pauseLp);
                }
            } else {
                if (layout.showWaveform) {
                    wlp.rightMargin = dp(d, 12);
                    waveRow.addView(localWave, wlp);
                }
                waveRow.addView(localPauseBox, pauseLp);
            }

            center.addView(waveRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            waveHolder[0] = localWave;
            waveLpHolder[0] = wlp;
            pauseBoxHolder[0] = localPauseBox;
            pauseLpHolder[0] = pauseLp;
        }

        LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        centerLp.bottomMargin = dp(d, 4);
        root.addView(center, centerLp);

        // 3. Dynamic Row 1 (Tools)
        LinearLayout toolsBar = new LinearLayout(ims);
        toolsBar.setOrientation(LinearLayout.HORIZONTAL);
        toolsBar.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout.LayoutParams toolsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toolsLp.bottomMargin = dp(d, 7);

        boolean hasTools = false;
        if (layout.showToolsRow && !layout.toolsRow.isEmpty()) {
            hasTools = populateActionRow(ims, toolsBar, layout.toolsRow, true, layout, pal, d, isPreview, toggleMultiLangPicker);
        }
        if (hasTools) {
            root.addView(toolsBar, toolsLp);
        }

        // 4. Dynamic Row 2 (Bottom bar)
        LinearLayout bottomBar = new LinearLayout(ims);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        boolean hasBottom = false;
        if (layout.showBottomRow && !layout.bottomRow.isEmpty()) {
            hasBottom = populateActionRow(ims, bottomBar, layout.bottomRow, false, layout, pal, d, isPreview, toggleMultiLangPicker);
        }
        if (hasBottom) {
            root.addView(bottomBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        final int expandedPausePx = dp(d, Math.min(layout.resolvePauseDp(isOneHand), isOneHand ? 44 : 52));
        final int compactPausePx = dp(d, Math.min(layout.resolvePauseDp(true), 38));
        final boolean hasToolsFinal = hasTools;
        applyCompactMode[0] = () -> {
            stLp.height = dp(d, isClassicBtn ? 20 : 18);
            stLp.bottomMargin = dp(d, isClassicBtn ? 4 : 3);
            if (layout.showStatus) localStatusTv.setLayoutParams(stLp);
            if (indHolder[0] != null && indLpHolder[0] != null) {
                indLpHolder[0].height = dp(d, expandedIndDp);
                indHolder[0].setLayoutParams(indLpHolder[0]);
            }
            if (waveHolder[0] != null && waveLpHolder[0] != null && layout.showWaveform) {
                waveLpHolder[0].height = dp(d, 34);
                waveHolder[0].setLayoutParams(waveLpHolder[0]);
            }
            if (pauseBoxHolder[0] != null && pauseLpHolder[0] != null) {
                pauseLpHolder[0].width = expandedPausePx;
                pauseLpHolder[0].height = expandedPausePx;
                pauseBoxHolder[0].setLayoutParams(pauseLpHolder[0]);
            }
            if (hasToolsFinal) {
                toolsLp.bottomMargin = dp(d, 7);
                toolsBar.setLayoutParams(toolsLp);
            }
        };
        applyCompactMode[1] = () -> {
            stLp.height = dp(d, 16);
            stLp.bottomMargin = dp(d, 2);
            if (layout.showStatus) localStatusTv.setLayoutParams(stLp);
            if (indHolder[0] != null && indLpHolder[0] != null) {
                indLpHolder[0].height = dp(d, compactIndDp);
                indHolder[0].setLayoutParams(indLpHolder[0]);
            }
            if (waveHolder[0] != null && waveLpHolder[0] != null && layout.showWaveform) {
                waveLpHolder[0].height = dp(d, 26);
                waveHolder[0].setLayoutParams(waveLpHolder[0]);
            }
            if (pauseBoxHolder[0] != null && pauseLpHolder[0] != null) {
                pauseLpHolder[0].width = compactPausePx;
                pauseLpHolder[0].height = compactPausePx;
                pauseBoxHolder[0].setLayoutParams(pauseLpHolder[0]);
            }
            if (hasToolsFinal) {
                toolsLp.bottomMargin = dp(d, 4);
                toolsBar.setLayoutParams(toolsLp);
            }
        };

        return wrapper;
    }

    private static boolean populateActionRow(
            InputMethodService ims,
            LinearLayout rowView,
            java.util.List<String> actions,
            boolean isToolsRow,
            VoiceOverlayLayout layout,
            VoiceOverlayEditor.Palette pal,
            float d,
            boolean isPreview,
            Runnable toggleMultiLangPicker) {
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

        int btnH = dp(d, isToolsRow ? 34 : 40);
        int gap = dp(d, isToolsRow ? 6 : 8);
        int radius = dp(d, isToolsRow ? 8 : 10);
        boolean dense = visibleActions.size() >= 5;
        int iconW = dp(d, isToolsRow ? (dense ? 42 : 48) : (dense ? 46 : 54));

        boolean allIconOnly = true;
        for (String act : visibleActions) {
            if (!isCompactIconAction(act)) {
                allIconOnly = false;
                break;
            }
        }

        for (int i = 0; i < visibleActions.size(); i++) {
            final String act = visibleActions.get(i);
            View btn = buildActionButton(ims, act, isToolsRow, pal, d, radius, isPreview, toggleMultiLangPicker);
            boolean fixedIcon = isCompactIconAction(act) && !allIconOnly;
            LinearLayout.LayoutParams lp = fixedIcon
                    ? new LinearLayout.LayoutParams(iconW, btnH)
                    : new LinearLayout.LayoutParams(0, btnH, 1f);
            if (i < visibleActions.size() - 1) lp.rightMargin = gap;
            rowView.addView(btn, lp);
        }
        return true;
    }

    private static boolean isCompactIconAction(String act) {
        return VoiceOverlayIcons.isIconOnlyAction(act);
    }

    private static View buildActionButton(
            InputMethodService ims,
            String act,
            boolean isToolsRow,
            VoiceOverlayEditor.Palette pal,
            float d,
            int radiusPx,
            boolean isPreview,
            Runnable toggleMultiLangPicker) {
        if (isCompactIconAction(act)) {
            FrameLayout box = new FrameLayout(ims);
            boolean isSend = VoiceOverlayLayout.ACT_SEND.equals(act);
            int fill = isSend ? pal.done : pal.card;
            int stroke = isSend ? pal.done : pal.stroke;
            int iconCol = isSend ? pal.doneFg : pal.fg;
            box.setBackground(VoiceOverlayEditor.makePressBg(fill, stroke, pal.ripple, radiusPx, dp(d, 1)));
            int iconId = VoiceOverlayIcons.iconForAction(act);
            int iw = (iconId == VoiceOverlayIcons.ICON_BACKSPACE || iconId == VoiceOverlayIcons.ICON_ENTER) ? 21 : 17;
            int ih = (iconId == VoiceOverlayIcons.ICON_BACKSPACE || iconId == VoiceOverlayIcons.ICON_ENTER) ? 15 : 17;
            View icon = VoiceOverlayIcons.iconView(ims, iconId, iw, ih, iconCol);
            box.addView(icon, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.setContentDescription(VoiceOverlayLayout.getActionLabel(act));
            if (!isPreview) {
                box.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    dispatchAction(ims, act, false, toggleMultiLangPicker);
                });
            }
            return box;
        }

        boolean isDone = VoiceOverlayLayout.ACT_DONE.equals(act);
        boolean isAi = VoiceOverlayLayout.ACT_AI.equals(act);
        int fill = isDone ? pal.done : pal.card;
        int stroke = isDone ? pal.done : (isAi ? pal.accent : pal.stroke);
        int fg = isDone ? pal.doneFg : (isAi ? pal.accent : pal.fg);
        String label = VoiceOverlayLayout.ACT_MULTI_LANG.equals(act)
                ? formatMultiLangBtnLabel(ims)
                : (isToolsRow ? VoiceOverlayLayout.getActionShortLabel(act) : VoiceOverlayLayout.getActionLabel(act));
        if (VoiceOverlayLayout.ACT_DONE.equals(act)) label = I18n.tr("Готово", "Done", "Listo");
        else if (VoiceOverlayLayout.ACT_CANCEL.equals(act)) label = I18n.tr("Отмена", "Cancel", "Cancelar");
        else if (VoiceOverlayLayout.ACT_SELECT.equals(act)) label = I18n.tr("Выделить", "Select", "Selec.");
        else if (VoiceOverlayLayout.ACT_COPY.equals(act)) label = I18n.tr("Копировать", "Copy", "Copiar");
        else if (VoiceOverlayLayout.ACT_CLEAR.equals(act)) label = I18n.tr("Стереть", "Clear", "Borrar");

        TextView tv = new TextView(ims);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, isToolsRow ? 11 : 13);
        tv.setTextColor(fg);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(d, 6), 0, dp(d, 6), 0);
        int startIcon = VoiceOverlayIcons.iconForAction(act);
        if (startIcon != VoiceOverlayIcons.ICON_NONE) {
            VoiceOverlayIcons.setStartIcon(tv, startIcon, isToolsRow ? 13 : 15, fg, 5);
        }
        tv.setBackground(VoiceOverlayEditor.makePressBg(fill, stroke, pal.ripple, radiusPx, dp(d, 1)));
        if (VoiceOverlayLayout.ACT_MULTI_LANG.equals(act) && !isPreview) {
            multiLangBtnTv = tv;
        }
        if (!isPreview) {
            tv.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                dispatchAction(ims, act, false, toggleMultiLangPicker);
            });
            if (VoiceOverlayLayout.ACT_SELECT.equals(act) || VoiceOverlayLayout.ACT_CLEAR.equals(act)) {
                tv.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    dispatchAction(ims, act, true, toggleMultiLangPicker);
                    return true;
                });
            }
        }
        return tv;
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
        } else if (VoiceOverlayLayout.ACT_CANCEL.equals(act)) {
            cancelAndHide();
        } else if (VoiceOverlayLayout.ACT_DONE.equals(act)) {
            stopAndCommit();
        } else if (VoiceOverlayLayout.ACT_SETTINGS.equals(act)) {
            openVoiceSettings(ims);
        }
    }

    private static String formatCurrentTimer() {
        if (sessionStartMs <= 0L) return "00:00";
        long now = paused.get() && pauseStartedMs > 0L ? pauseStartedMs : System.currentTimeMillis();
        long elapsed = Math.max(0L, now - sessionStartMs - pausedAccumMs);
        long sec = elapsed / 1000L;
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L);
    }

    private static String formatMultiLangBtnLabel(Context ctx) {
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
            InputConnection ic = ims.getCurrentInputConnection();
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
            InputConnection ic = ims.getCurrentInputConnection();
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
            InputConnection ic = ims.getCurrentInputConnection();
            if (ic == null) return;
            resetCurrentPhraseBuffer();
            ic.finishComposingText();
            ic.commitText(" ", 1);
            sessionCommittedChars.addAndGet(1);
        } catch (Throwable ignored) {}
    }

    private static void performUndo(InputMethodService ims) {
        try {
            InputConnection ic = ims.getCurrentInputConnection();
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
            // Keep editor inside keyboard_frame when tall enough so predictions stay visible;
            // otherwise stay strictly inside SwiftKey's touchable IME bounds so header buttons respond on first tap.
            int minComfortableEditor = dp(d, 268) + bottomInset;
            if (baseBodyH >= minComfortableEditor) {
                return baseBodyH;
            }
            if (touchH >= dp(d, 256) + bottomInset) {
                return Math.min(touchH, Math.max(baseBodyH, dp(d, 286) + bottomInset));
            }
            int desired = dp(d, 286) + bottomInset;
            int minEd = Math.max(baseBodyH, dp(d, 268) + bottomInset);
            return areaH > 0 ? Math.max(minEd, Math.min(desired, areaH)) : desired;
        }
        // Live panel NEVER climbs above keyboard_frame (never covers the prediction strip)
        return baseBodyH;
    }

    static int computeLiveCardHeightForBounds(
            int keyboardBodyH,
            int bottomInset,
            float d,
            VoiceOverlayLayout layout,
            boolean isPreview) {
        if (VoiceOverlayLayout.HEIGHT_COMPACT.equals(layout.heightMode)) {
            int extra = isPreview ? dp(d, 34) : 0;
            int compact = dp(d, layout.showToolsRow ? 214 : 176) + bottomInset + extra;
            return Math.min(keyboardBodyH, compact);
        }
        // Both STANDARD and TALL strictly cap at keyboardBodyH (top of keyboard_frame / number row)
        return keyboardBodyH;
    }

    private static int computeLiveCardHeight(
            InputMethodService ims,
            int baseBodyH,
            int containerH,
            int bottomInset,
            VoiceOverlayLayout layout,
            boolean isPreview) {
        float d = ims.getResources().getDisplayMetrics().density;
        int cappedBase = Math.min(baseBodyH, containerH);
        return computeLiveCardHeightForBounds(cappedBase, bottomInset, d, layout, isPreview);
    }

    private static void selectDictatedOrAll(InputMethodService ims, boolean forceAll) {
        try {
            InputConnection ic = ims.getCurrentInputConnection();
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
            InputConnection ic = ims.getCurrentInputConnection();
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

    private static void clearDictated(InputMethodService ims) {
        try {
            InputConnection ic = ims.getCurrentInputConnection();
            if (ic == null) return;
            activeChunkEpoch.incrementAndGet();
            resetAudioRequested.set(true);
            int dictated = sessionCommittedChars.getAndSet(0);
            boolean deletedAny = false;
            ic.beginBatchEdit();
            try {
                ic.finishComposingText();
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null && sel.length() > 0) {
                    ic.commitText("", 1);
                    GigaAmVoiceHook.clearStreamingPartialSync();
                    deletedAny = true;
                } else {
                    int erasedPartial = GigaAmVoiceHook.eraseTrackedPartialSync(ic);
                    if (erasedPartial > 0) deletedAny = true;
                    if (dictated > 0) {
                        ic.deleteSurroundingText(dictated, 0);
                        deletedAny = true;
                    }
                }
            } finally {
                ic.endBatchEdit();
            }
            if (deletedAny) {
                TextView st = statusTv;
                if (st != null && recording.get()) {
                    st.setText(I18n.tr("Надиктованное удалено", "Dictated text cleared", "Texto borrado"));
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
            InputConnection ic = ims.getCurrentInputConnection();
            if (ic == null) return;
            activeChunkEpoch.incrementAndGet();
            resetAudioRequested.set(true);
            GigaAmVoiceHook.clearStreamingPartialSync();
            sessionCommittedChars.set(0);
            ic.finishComposingText();
            ic.performContextMenuAction(android.R.id.selectAll);
            ic.commitText("", 1);
            TextView st = statusTv;
            if (st != null && recording.get()) {
                st.setText(I18n.tr("Поле очищено", "Field cleared", "Campo borrado"));
            }
        } catch (Throwable ignored) {}
    }

    private static void insertNewline(InputMethodService ims) {
        try {
            InputConnection ic = ims.getCurrentInputConnection();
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
            InputConnection ic = ims.getCurrentInputConnection();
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
        InputConnection ic = ims.getCurrentInputConnection();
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
            if (st != null) st.setText(I18n.tr("✨ Исправление…", "✨ Refining…", "✨ Corrigiendo…"));
        });
        new Thread(() -> {
            try {
                final String refined = CloudAsrClient.refineTextWithGroq(apiKey, sourceText);
                Log.i(TAG, "AI refine done: in=" + sourceText.length() + " out=" + (refined == null ? 0 : refined.length()));
                HANDLER.post(() -> {
                    if (refined == null || refined.isEmpty()) {
                        TextView st = statusTv;
                        if (st != null) st.setText(I18n.tr("Слушаю…", "Listening…", "Escuchando…"));
                        return;
                    }
                    if (refined.trim().equals(sourceText.trim())) {
                        TextView st = statusTv;
                        if (st != null) st.setText(I18n.tr("✨ Ошибок не найдено", "✨ Already looks good", "✨ Sin errores"));
                        showToast(ims, I18n.tr("✨ Текст уже без ошибок", "✨ No changes needed", "✨ Sin cambios necesarios"));
                        return;
                    }
                    try {
                        InputConnection curIc = ims.getCurrentInputConnection();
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
                    if (st != null) st.setText(I18n.tr("✨ Исправлено", "✨ Refined", "✨ Corregido"));
                });
            } catch (Throwable t) {
                Log.w(TAG, "AI refine failed", t);
                showToast(ims, I18n.tr("Ошибка AI-правки: ", "AI refine error: ", "Error de IA: ") + t.getMessage());
                HANDLER.post(() -> {
                    TextView st = statusTv;
                    if (st != null) st.setText(I18n.tr("Слушаю…", "Listening…", "Escuchando…"));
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

    private static String formatEngineChipLabel(String eng) {
        if (GigaAmVoiceConfig.ENGINE_GGUF.equals(eng)) return "GigaAM v4 Dev";
        if (GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(eng)) return "🌐 Multi v2";
        if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(eng)) return "⚡ TinyASR";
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
        TextView ep = enginePillTv;
        if (ep != null) {
            ep.setText(formatEngineLabel(ctx));
            VoiceOverlayIcons.setEndIcon(ep, VoiceOverlayIcons.ICON_CHEVRON_DOWN, 11, ep.getCurrentTextColor(), 4);
        }
        TextView mp = modePillTv;
        if (mp != null) mp.setText(formatModeOnlyLabel(ctx));
    }

    private static String formatEngineLabel(Context ctx) {
        String eng = GigaAmVoiceConfig.getEngine(ctx);
        if (GigaAmVoiceConfig.ENGINE_GGUF.equals(eng)) return "GigaAM v4 Dev";
        if (GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(eng)) return "GigaAM Multi v2";
        if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(eng)) return "TinyASR";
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
                : I18n.tr("После стопа", "After stop", "Al parar");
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

    private static View findKeyboardFrame(InputMethodService ims, View root) {
        try {
            int id = ims.getResources().getIdentifier("keyboard_frame", "id", ims.getPackageName());
            if (id != 0) {
                View v = root.findViewById(id);
                if (v != null && v.getHeight() > 0) return v;
            }
        } catch (Throwable ignored) {}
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
                if (navBottom > inset) inset = navBottom;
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

    /** Lightweight animated vertical-bar waveform driven by real RMS audio levels. */
    private static final class WaveformView extends View {
        private static final int BARS = 14;
        private final float[] levels = new float[BARS];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        WaveformView(Context ctx, int barColor) {
            super(ctx);
            paint.setColor(barColor);
            for (int i = 0; i < BARS; i++) levels[i] = 0.15f;
        }

        void setPreviewBars() {
            float[] demo = {0.25f, 0.45f, 0.72f, 0.55f, 0.90f, 0.68f, 0.40f, 0.82f, 0.95f, 0.60f, 0.48f, 0.75f, 0.42f, 0.28f};
            System.arraycopy(demo, 0, levels, 0, Math.min(demo.length, BARS));
            invalidate();
        }

        void pushLevel(float lvl) {
            System.arraycopy(levels, 1, levels, 0, BARS - 1);
            levels[BARS - 1] = Math.max(0.12f, Math.min(1f, lvl));
            invalidate();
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
                float bh = Math.max(barW, h * levels[i]);
                float cx = i * slot + slot / 2f;
                float top = (h - bh) / 2f;
                rect.set(cx - barW / 2f, top, cx + barW / 2f, top + bh);
                canvas.drawRoundRect(rect, r, r, paint);
            }
        }
    }
}
