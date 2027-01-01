package hooman.morphe.extension.swiftkey.gigaam;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.EditText;

import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;

public final class GigaAmVoiceHook {
    private static final String TAG = "SwiftKeyGigaAM";
    private static volatile Handler mainHandler;
    private static volatile WeakReference<InputMethodService> activeIms;

    private static Handler mainHandler() {
        Handler h = mainHandler;
        if (h == null) {
            h = new Handler(Looper.getMainLooper());
            mainHandler = h;
        }
        return h;
    }
    private static volatile int hookedWindowHash = 0;
    private static volatile WeakReference<View> cachedToolbarRef = new WeakReference<>(null);
    private static int cachedToolbarId = -1;
    private static int cachedRibbonId = -1;
    private static volatile boolean holdActive = false;
    private static volatile long holdDownMs = 0L;
    private static volatile boolean interceptedMicTap = false;
    private static volatile SpeechRecognizer activeCustomRecognizer;
    private static volatile WeakReference<Activity> activeCustomActivityRef = new WeakReference<>(null);
    private static volatile boolean customRecognizerFinished = true;
    private static volatile long customRecognizerStartMs = 0L;
    private static volatile long lastNotReadyToastMs = 0L;
    private static volatile String streamingPartialText = "";
    private static final int[] MIC_LOC_BUF = new int[2];

    private GigaAmVoiceHook() {}

    public static InputMethodService getActiveInputMethodService() {
        WeakReference<InputMethodService> ref = activeIms;
        return ref == null ? null : ref.get();
    }

    /**
     * Resolves the active {@link InputConnection} for voice dictation and overlay actions.
     * When SwiftKey has an internal editor open inside the IME window (such as Translator's
     * {@code KeyboardTextFieldEditText}, or emoji/GIF/sticker search), returns an
     * {@link InputConnection} backed by that {@link EditText} so dictated text flows into
     * SwiftKey's live Translator / search bar instead of bypassing it directly into the host app.
     * Otherwise falls back to {@link InputMethodService#getCurrentInputConnection()}.
     */
    public static InputConnection resolveActiveInputConnection(InputMethodService ims) {
        if (ims == null) return null;
        try {
            EditText internal = findActiveInternalEditText(ims);
            if (internal != null) {
                InputConnection internalIc = createInternalEditTextConnection(internal);
                if (internalIc != null) {
                    return internalIc;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "resolveActiveInputConnection: internal EditText lookup failed", t);
        }
        return ims.getCurrentInputConnection();
    }

    static EditText findActiveInternalEditText(InputMethodService ims) {
        if (ims == null) return null;
        Dialog dlg = ims.getWindow();
        if (dlg == null) return null;
        Window win = dlg.getWindow();
        if (win == null) return null;
        return findActiveInternalEditTextInTree(win.getDecorView());
    }

    static EditText findActiveInternalEditTextInTree(View root) {
        if (root == null) return null;
        EditText[] fallback = new EditText[1];
        EditText preferred = searchInternalEditText(root, fallback);
        return preferred != null ? preferred : fallback[0];
    }

    private static EditText searchInternalEditText(View v, EditText[] fallback) {
        if (v == null || v.getVisibility() != View.VISIBLE) return null;
        if ("swiftkey_gigaam_voice_overlay".equals(v.getTag())) return null;
        // Never target Android's fullscreen ExtractView / ExtractEditText (landscape SMS/Notes):
        // writing to ExtractEditText's local InputConnection bypasses the host app's IC so all
        // dictated text vanishes as soon as ExtractView closes.
        int id = v.getId();
        if (id == android.R.id.extractArea
                || id == android.R.id.inputExtractEditText) {
            return null;
        }
        if (v instanceof android.inputmethodservice.ExtractEditText) return null;
        if (v instanceof EditText) {
            EditText et = (EditText) v;
            String clsName = et.getClass().getName();
            if (clsName.endsWith(".ExtractEditText")
                    || "ExtractEditText".equals(et.getClass().getSimpleName())) {
                return null;
            }
            if (et.isShown() && et.isEnabled() && et.getWidth() > 0 && et.getHeight() > 0) {
                if (clsName.endsWith(".KeyboardTextFieldEditText")
                        || "KeyboardTextFieldEditText".equals(et.getClass().getSimpleName())) {
                    return et;
                }
                if (fallback[0] == null && et.isFocusable()) {
                    fallback[0] = et;
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                EditText found = searchInternalEditText(vg.getChildAt(i), fallback);
                if (found != null) return found;
            }
        }
        return null;
    }

    static InputConnection createInternalEditTextConnection(EditText et) {
        if (et == null || !et.isEnabled()) return null;
        android.text.Editable editable = et.getText();
        if (editable != null) {
            int selStart = android.text.Selection.getSelectionStart(editable);
            int selEnd = android.text.Selection.getSelectionEnd(editable);
            if (selStart < 0 || selEnd < 0) {
                android.text.Selection.setSelection(editable, editable.length());
            }
        }
        EditorInfo ei = new EditorInfo();
        Context ctx = et.getContext();
        if (ctx != null) ei.packageName = ctx.getPackageName();
        return et.onCreateInputConnection(ei);
    }

    public static void setInputMethodService(InputMethodService ims) {
        if (ims != null) {
            activeIms = new WeakReference<>(ims);
            GigaAmVoiceConfig.init(ims);
            syncStockAiVoicePrefIfNeeded(ims);
            app.morphe.extension.swiftkey.mods.settings.ModSettings.refreshStockSwiftKeyPrefs(ims);
            installHoldToTalkHook(ims);
            app.morphe.extension.swiftkey.mods.editor.TextEditOverlay.hide(ims);
            GigaAmVoiceOverlay.cancelAndHideForIms(ims);
            try {
                app.morphe.extension.swiftkey.mods.visual.KeyDrawHook.refreshCandidateSizing();
            } catch (Throwable ignored) {}
        }
    }

    /** Hooked from KeyboardService.onFinishInputView(boolean) to release mic, repeaters, and tilt sensor immediately. */
    public static void onFinishInputView(InputMethodService ims) {
        try {
            app.morphe.extension.swiftkey.mods.editor.TextEditOverlay.hide(ims);
        } catch (Throwable ignored) {}
        try {
            GigaAmVoiceOverlay.cancelAndHideForIms(ims);
        } catch (Throwable ignored) {}
        try {
            app.morphe.extension.swiftkey.mods.visual.GlassTilt.unregister();
        } catch (Throwable ignored) {}
    }

    /** Hooked from KeyboardService.onDestroy() to guarantee zero leaked mic/sensors/overlays. */
    public static void onServiceDestroy(InputMethodService ims) {
        onFinishInputView(ims);
        WeakReference<InputMethodService> ref = activeIms;
        if (ref != null && ref.get() == ims) {
            activeIms = new WeakReference<>(null);
            hookedWindowHash = 0;
        }
    }

    private static void installHoldToTalkHook(InputMethodService ims) {
        try {
            Dialog dlg = ims.getWindow();
            if (dlg == null) return;
            Window win = dlg.getWindow();
            if (win == null) return;
            int hash = System.identityHashCode(win);
            if (hash == hookedWindowHash) return;
            Window.Callback orig = win.getCallback();
            if (orig == null) return;
            win.setCallback(new DirectWindowCallback(orig, ims, win));
            hookedWindowHash = hash;
            cachedToolbarRef = new WeakReference<>(null);
        } catch (Throwable t) {
            Log.w(TAG, "installHoldToTalkHook failed", t);
        }
    }

    private static boolean handleInterceptedTouch(InputMethodService ims, Window win, MotionEvent ev) {
        if (!GigaAmVoiceOverlay.isVisible()) {
            if (app.morphe.extension.swiftkey.mods.gestures.GestureZonesManager.handleWindowTouch(ims, win, ev)) {
                return true;
            }
            if (app.morphe.extension.swiftkey.mods.editor.TextEditOverlay.handleWindowTouch(ims, win, ev)) {
                return true;
            }
            if (GigaAmVoiceOverlay.handleSpacebarTouch(ims, win, ev)) {
                return true;
            }
            if (app.morphe.extension.swiftkey.mods.input.SpacebarSwipeGuard.shouldFilterTouch(ims, win, ev)) {
                return true;
            }
        }
        int action = ev.getActionMasked();
        if (GigaAmVoiceConfig.isHoldToTalk(ims)) {
            if (action == MotionEvent.ACTION_DOWN) {
                View mic = findMicViewInToolbar(ims, win.getDecorView(), ev.getRawX(), ev.getRawY());
                if (mic != null) {
                    if (GigaAmVoiceOverlay.isVisible()) {
                        GigaAmVoiceOverlay.toggle(ims);
                        interceptedMicTap = true;
                        Log.i(TAG, "Hold-to-talk toolbar mic tap while overlay visible -> toggle");
                        return true;
                    }
                    Log.i(TAG, "Hold-to-talk DOWN on mic view");
                    if (GigaAmVoiceConfig.isVoiceOverlayEnabled(ims) && GigaAmVoiceOverlay.start(ims)) {
                        holdActive = true;
                        holdDownMs = System.currentTimeMillis();
                        return true;
                    }
                    notifyModelNotReadyIfNeeded(ims);
                    if (GigaAmVoiceConfig.isCustomEngineSelected(ims)) {
                        interceptedMicTap = true;
                        return true;
                    }
                    mic.performClick();
                    return true;
                }
            } else if (interceptedMicTap) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    interceptedMicTap = false;
                }
                return true;
            } else if (holdActive && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                holdActive = false;
                long held = System.currentTimeMillis() - holdDownMs;
                if (held >= 400L) {
                    if (GigaAmVoiceOverlay.isRecording()) {
                        GigaAmVoiceOverlay.stopAndCommit();
                    } else {
                        GigaAmRecognitionService.requestHoldStop();
                    }
                }
                return true;
            } else if (holdActive && action == MotionEvent.ACTION_MOVE) {
                return true;
            }
        } else if (interceptedMicTap) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                interceptedMicTap = false;
            }
            return true;
        } else if (GigaAmVoiceConfig.isVoiceOverlayEnabled(ims)
                && action == MotionEvent.ACTION_DOWN) {
            View mic = findMicViewInToolbar(ims, win.getDecorView(), ev.getRawX(), ev.getRawY());
            if (mic != null) {
                if (GigaAmVoiceOverlay.isVisible()) {
                    GigaAmVoiceOverlay.toggle(ims);
                    interceptedMicTap = true;
                    Log.i(TAG, "Toolbar mic tap while overlay visible -> toggle GigaAmVoiceOverlay");
                    return true;
                }
                if (GigaAmVoiceOverlay.start(ims)) {
                    interceptedMicTap = true;
                    Log.i(TAG, "Toolbar mic tap intercepted -> GigaAmVoiceOverlay");
                    return true;
                }
                notifyModelNotReadyIfNeeded(ims);
                if (GigaAmVoiceConfig.isCustomEngineSelected(ims)) {
                    // Never fall through to SwiftKey's stock AI Voice when a custom ASR engine is selected.
                    interceptedMicTap = true;
                    return true;
                }
            }
        }
        return false;
    }

    /** Direct Window.Callback wrapper (zero Proxy/reflection boxing on every MotionEvent). */
    private static final class DirectWindowCallback implements Window.Callback {
        private final Window.Callback orig;
        private final WeakReference<InputMethodService> imsRef;
        private final WeakReference<Window> winRef;

        DirectWindowCallback(Window.Callback orig, InputMethodService ims, Window win) {
            this.orig = orig;
            this.imsRef = new WeakReference<>(ims);
            this.winRef = new WeakReference<>(win);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            InputMethodService ims = imsRef.get();
            Window win = winRef.get();
            if (ims != null && win != null && ev != null && handleInterceptedTouch(ims, win, ev)) {
                return true;
            }
            return orig.dispatchTouchEvent(ev);
        }

        @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) { return orig.dispatchKeyEvent(e); }
        @Override public boolean dispatchKeyShortcutEvent(android.view.KeyEvent e) { return orig.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return orig.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return orig.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(android.view.accessibility.AccessibilityEvent e) { return orig.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int featureId) { return orig.onCreatePanelView(featureId); }
        @Override public boolean onCreatePanelMenu(int featureId, android.view.Menu menu) { return orig.onCreatePanelMenu(featureId, menu); }
        @Override public boolean onPreparePanel(int featureId, View view, android.view.Menu menu) { return orig.onPreparePanel(featureId, view, menu); }
        @Override public boolean onMenuOpened(int featureId, android.view.Menu menu) { return orig.onMenuOpened(featureId, menu); }
        @Override public boolean onMenuItemSelected(int featureId, android.view.MenuItem item) { return orig.onMenuItemSelected(featureId, item); }
        @Override public void onWindowAttributesChanged(android.view.WindowManager.LayoutParams attrs) { orig.onWindowAttributesChanged(attrs); }
        @Override public void onContentChanged() { orig.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean hasFocus) { orig.onWindowFocusChanged(hasFocus); }
        @Override public void onAttachedToWindow() { orig.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { orig.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int featureId, android.view.Menu menu) { orig.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return orig.onSearchRequested(); }
        @Override public boolean onSearchRequested(android.view.SearchEvent e) { return orig.onSearchRequested(e); }
        @Override public android.view.ActionMode onWindowStartingActionMode(android.view.ActionMode.Callback cb) { return orig.onWindowStartingActionMode(cb); }
        @Override public android.view.ActionMode onWindowStartingActionMode(android.view.ActionMode.Callback cb, int type) { return orig.onWindowStartingActionMode(cb, type); }
        @Override public void onActionModeStarted(android.view.ActionMode mode) { orig.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(android.view.ActionMode mode) { orig.onActionModeFinished(mode); }
    }

    /**
     * Scopes mic hit-testing to the cached toolbar/ribbon frame so regular typing on letter
     * or spacebar keys exits in a single bounds check instead of recursing all of DecorView.
     */
    private static View findMicViewInToolbar(InputMethodService ims, View decor, float rawX, float rawY) {
        if (decor == null) return null;
        View bar = cachedToolbarRef.get();
        if (bar == null || !bar.isAttachedToWindow() || bar.getVisibility() != View.VISIBLE
                || bar.getWidth() <= 0 || bar.getHeight() <= 0) {
            if (cachedToolbarId < 0) {
                String pkg = ims.getPackageName();
                cachedToolbarId = ims.getResources().getIdentifier("toolbar_frame", "id", pkg);
                cachedRibbonId = ims.getResources().getIdentifier("ribbon_model_tracking_frame", "id", pkg);
            }
            bar = cachedToolbarId > 0 ? decor.findViewById(cachedToolbarId) : null;
            if ((bar == null || bar.getVisibility() != View.VISIBLE || bar.getHeight() <= 0) && cachedRibbonId > 0) {
                bar = decor.findViewById(cachedRibbonId);
            }
            if (bar != null && bar.isAttachedToWindow() && bar.getVisibility() == View.VISIBLE && bar.getHeight() > 0) {
                cachedToolbarRef = new WeakReference<>(bar);
            } else {
                bar = null;
            }
        }
        if (bar != null) {
            // Fast bounds rejection for 99% of taps (letter/spacebar keys sit below the toolbar)
            bar.getLocationOnScreen(MIC_LOC_BUF);
            int top = MIC_LOC_BUF[1];
            if (rawY < top || rawY > top + bar.getHeight()) {
                return null;
            }
            return findMicViewAt(bar, rawX, rawY);
        }
        return findMicViewAt(decor, rawX, rawY);
    }

    private static View findMicViewAt(View root, float rawX, float rawY) {
        if (root == null || root.getVisibility() != View.VISIBLE) return null;
        int w = root.getWidth();
        int h = root.getHeight();
        if (w <= 0 || h <= 0) return null;
        root.getLocationOnScreen(MIC_LOC_BUF);
        int left = MIC_LOC_BUF[0];
        int top = MIC_LOC_BUF[1];
        if (rawX < left || rawX > left + w || rawY < top || rawY > top + h) {
            return null;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                View found = findMicViewAt(vg.getChildAt(i), rawX, rawY);
                if (found != null) return found;
            }
        }
        if (isVoiceMicView(root)) {
            return root;
        }
        return null;
    }

    static boolean isVoiceMicView(View v) {
        if (v == null) return false;
        String simpleName = v.getClass().getSimpleName();
        if (simpleName != null && simpleName.contains("VoiceMicrophone")) {
            return true;
        }
        CharSequence desc = v.getContentDescription();
        return desc != null && desc.length() > 0 && isVoiceMicDescription(desc);
    }

    /**
     * Matches voice/microphone accessibility labels without false-positiving on
     * substrings like "Microsoft" (e.g. "Открыть панель инструментов Microsoft SwiftKey").
     */
    public static boolean isVoiceMicDescription(CharSequence desc) {
        if (desc == null || desc.length() == 0) return false;
        String s = desc.toString().toLowerCase(java.util.Locale.ROOT);
        return s.contains("microphone")
                || s.contains("микрофон")
                || s.contains("voice")
                || s.contains("голос")
                || containsWholeWord(s, "mic")
                || containsWholeWord(s, "voz");
    }

    private static boolean containsWholeWord(String text, String word) {
        int len = word.length();
        int idx = 0;
        while ((idx = text.indexOf(word, idx)) >= 0) {
            boolean startOk = idx == 0 || !Character.isLetter(text.charAt(idx - 1));
            int end = idx + len;
            boolean endOk = end == text.length() || !Character.isLetter(text.charAt(end));
            if (startOk && endOk) return true;
            idx = end;
        }
        return false;
    }

    public static void clearStreamingPartialSync() {
        streamingPartialText = "";
    }

    public static String peekStreamingPartialSync() {
        return streamingPartialText != null ? streamingPartialText : "";
    }

    public static int consumeStreamingPartialLengthSync() {
        String prev = streamingPartialText;
        streamingPartialText = "";
        return prev != null ? prev.length() : 0;
    }

    public static int eraseTrackedPartialSync(InputConnection ic) {
        String prev = streamingPartialText;
        streamingPartialText = "";
        if (ic == null || prev == null || prev.isEmpty()) return 0;
        int len = prev.length();
        CharSequence before = ic.getTextBeforeCursor(len, 0);
        if (before != null && prev.equals(before.toString())) {
            ic.deleteSurroundingText(len, 0);
            return len;
        }
        return 0;
    }

    public static void finishComposingOnStart() {
        streamingPartialText = "";
        WeakReference<InputMethodService> ref = activeIms;
        InputMethodService ims = ref != null ? ref.get() : null;
        if (ims == null) return;
        mainHandler().post(() -> {
            streamingPartialText = "";
            try {
                InputConnection ic = resolveActiveInputConnection(ims);
                if (ic != null) {
                    ic.finishComposingText();
                }
            } catch (Throwable ignored) {}
        });
    }

    public static boolean setComposingDirectIfEpoch(String text, int expectedEpoch, java.util.concurrent.atomic.AtomicInteger epochRef) {
        WeakReference<InputMethodService> ref = activeIms;
        InputMethodService ims = ref != null ? ref.get() : null;
        if (ims == null) return false;
        final String value = text == null ? "" : text;
        mainHandler().post(() -> {
            if (epochRef != null && epochRef.get() != expectedEpoch) return;
            try {
                InputConnection ic = resolveActiveInputConnection(ims);
                if (ic != null) {
                    if (value.equals(streamingPartialText)) return;
                    ic.beginBatchEdit();
                    try {
                        ic.finishComposingText();
                        eraseTrackedPartial(ic);
                        if (!value.isEmpty()) {
                            ic.commitText(value, 1);
                        }
                        streamingPartialText = value;
                    } finally {
                        ic.endBatchEdit();
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "setComposingDirectIfEpoch failed", t);
            }
        });
        return true;
    }

    public static boolean commitStreamingFinalIfEpoch(String text, int expectedEpoch, java.util.concurrent.atomic.AtomicInteger epochRef) {
        if (text == null || text.isEmpty()) return false;
        WeakReference<InputMethodService> ref = activeIms;
        InputMethodService ims = ref != null ? ref.get() : null;
        if (ims == null) return false;
        mainHandler().post(() -> {
            if (epochRef != null && epochRef.get() != expectedEpoch) return;
            try {
                InputConnection ic = resolveActiveInputConnection(ims);
                if (ic != null) {
                    ic.beginBatchEdit();
                    try {
                        ic.finishComposingText();
                        eraseTrackedPartial(ic);
                        ic.commitText(text + " ", 1);
                        streamingPartialText = "";
                    } finally {
                        ic.endBatchEdit();
                    }
                    Log.i(TAG, "commitStreamingFinal: committed " + text.length() + " chars");
                }
            } catch (Throwable t) {
                Log.e(TAG, "commitStreamingFinalIfEpoch failed", t);
            }
        });
        return true;
    }

    public static boolean setComposingDirect(String text) {
        WeakReference<InputMethodService> ref = activeIms;
        InputMethodService ims = ref != null ? ref.get() : null;
        if (ims == null) return false;
        final String value = text == null ? "" : text;
        mainHandler().post(() -> {
            try {
                InputConnection ic = resolveActiveInputConnection(ims);
                if (ic != null) {
                    if (value.equals(streamingPartialText)) return;
                    ic.beginBatchEdit();
                    try {
                        ic.finishComposingText();
                        eraseTrackedPartial(ic);
                        if (!value.isEmpty()) {
                            ic.commitText(value, 1);
                        }
                        streamingPartialText = value;
                    } finally {
                        ic.endBatchEdit();
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "setComposingDirect failed", t);
            }
        });
        return true;
    }

    public static boolean commitStreamingFinal(String text) {
        if (text == null || text.isEmpty()) return false;
        WeakReference<InputMethodService> ref = activeIms;
        InputMethodService ims = ref != null ? ref.get() : null;
        if (ims == null) {
            Log.w(TAG, "commitStreamingFinal: no active InputMethodService");
            return false;
        }
        mainHandler().post(() -> {
            try {
                InputConnection ic = resolveActiveInputConnection(ims);
                if (ic != null) {
                    ic.beginBatchEdit();
                    try {
                        ic.finishComposingText();
                        eraseTrackedPartial(ic);
                        ic.commitText(text + " ", 1);
                        streamingPartialText = "";
                    } finally {
                        ic.endBatchEdit();
                    }
                    Log.i(TAG, "commitStreamingFinal: committed " + text.length() + " chars");
                } else {
                    Log.w(TAG, "commitStreamingFinal: InputConnection is null");
                }
            } catch (Throwable t) {
                Log.e(TAG, "commitStreamingFinal failed", t);
            }
        });
        return true;
    }

    private static void eraseTrackedPartial(InputConnection ic) {
        String prev = streamingPartialText;
        if (prev == null || prev.isEmpty()) return;
        int len = prev.length();
        CharSequence before = ic.getTextBeforeCursor(len, 0);
        if (before != null && prev.equals(before.toString())) {
            ic.deleteSurroundingText(len, 0);
        }
        streamingPartialText = "";
    }

    private static volatile String observedLayoutLang;

    /**
     * Records the active language name drawn on SwiftKey's spacebar (e.g. "Русский", "English",
     * "Українська") so layout-based auto-language switching works immediately after spacebar swipes
     * even when Android's InputMethodSubtype is unchanged.
     */
    public static void recordObservedSpacebarLabel(String rawLabel) {
        String iso = mapKeyboardLabelToIsoLang(rawLabel);
        if (iso != null) {
            observedLayoutLang = iso;
        }
    }

    /** Maps a SwiftKey spacebar / subtype language label into a TinyASR/ISO-639-1 language code. */
    public static String mapKeyboardLabelToIsoLang(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (s.isEmpty() || s.equals("swiftkey") || s.equals("microsoft swiftkey")) return null;
        if (s.contains("украин") || s.contains("україн") || s.contains("ukrain")) return "uk";
        if (s.contains("русск") || s.contains("russian")) return "ru";
        if (s.contains("english") || s.contains("англ") || s.contains("qwerty") || s.equals("en") || s.startsWith("en-") || s.startsWith("en_")) return "en";
        if (s.contains("беларус") || s.contains("belarus")) return "be";
        if (s.contains("қазақ") || s.contains("казах") || s.contains("kazakh")) return "kk";
        if (s.contains("кыргыз") || s.contains("киргиз") || s.contains("kyrgyz")) return "ky";
        if (s.contains("oʻzbek") || s.contains("o'zbek") || s.contains("uzbek") || s.contains("узбек")) return "uz";
        if (s.contains("тоҷик") || s.contains("таджик") || s.contains("tajik")) return "tg";
        if (s.contains("türkmen") || s.contains("туркмен") || s.contains("turkmen")) return "tk";
        if (s.contains("татар") || s.contains("tatar")) return "tt";
        if (s.contains("башқ") || s.contains("башкир") || s.contains("bashkir")) return "ba";
        if (s.contains("azərbay") || s.contains("азерб") || s.contains("azerbaij")) return "az";
        if (s.contains("türk") || s.contains("турец") || s.contains("turkish")) return "tr";
        if (s.contains("ქართ") || s.contains("грузин") || s.contains("georgian")) return "ka";
        if (s.contains("հայ") || s.contains("армян") || s.contains("armenian")) return "hy";
        if (s.contains("deutsch") || s.contains("немец") || s.contains("german")) return "de";
        if (s.contains("français") || s.contains("франц") || s.contains("french")) return "fr";
        if (s.contains("español") || s.contains("испан") || s.contains("spanish")) return "es";
        if (s.contains("italiano") || s.contains("итал") || s.contains("italian")) return "it";
        if (s.contains("portugu") || s.contains("португ")) return "pt";
        if (s.contains("polski") || s.contains("польск") || s.contains("polish")) return "pl";
        if (s.contains("češt") || s.contains("чешск") || s.contains("czech")) return "cs";
        if (s.contains("slovenč") || s.contains("словац") || s.contains("slovak")) return "sk";
        if (s.contains("българ") || s.contains("болгар") || s.contains("bulgarian")) return "bg";
        if (s.contains("српск") || s.contains("серб") || s.contains("serbian")) return "sr";
        if (s.contains("hrvat") || s.contains("хорват") || s.contains("croatian")) return "hr";
        if (s.contains("العرب") || s.contains("араб") || s.contains("arabic")) return "ar";
        if (s.contains("עבר") || s.contains("иврит") || s.contains("hebrew")) return "he";
        if (s.contains("中文") || s.contains("китай") || s.contains("chinese")) return "zh";
        if (s.contains("日本") || s.contains("япон") || s.contains("japanese")) return "ja";
        if (s.contains("한국") || s.contains("корей") || s.contains("korean")) return "ko";
        return null;
    }

    public static String detectActiveKeyboardLanguage(Context context) {
        String live = observedLayoutLang;
        if (live != null && !live.isEmpty()) {
            return live;
        }
        try {
            Context ctx = context != null ? context : GigaAmVoiceConfig.getAppContext();
            if (ctx == null) return null;
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm == null) return null;
            InputMethodSubtype sub = imm.getCurrentInputMethodSubtype();
            if (sub == null) return null;
            String tag = "";
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                String lt = sub.getLanguageTag();
                if (lt != null) tag = lt.toLowerCase();
            }
            String loc = sub.getLocale() != null ? sub.getLocale().toLowerCase() : "";
            CharSequence dn = null;
            try {
                dn = sub.getDisplayName(ctx, ctx.getPackageName(), ctx.getApplicationInfo());
            } catch (Throwable ignored) {}
            String name = dn != null ? dn.toString().toLowerCase() : "";
            String byName = mapKeyboardLabelToIsoLang(name);
            if (byName != null) return byName;
            String primary = !tag.isEmpty() ? tag : loc;
            if (primary != null && primary.length() >= 2) {
                int sep = primary.indexOf('-');
                if (sep < 0) sep = primary.indexOf('_');
                String base = sep > 0 ? primary.substring(0, sep) : primary;
                if (base.length() == 2 || base.length() == 3) return base;
            }
        } catch (Throwable t) {
            Log.w(TAG, "detectActiveKeyboardLanguage failed", t);
        }
        return null;
    }

    public static boolean commitTextDirect(String text) {
        if (text == null || text.isEmpty()) return false;
        WeakReference<InputMethodService> ref = activeIms;
        InputMethodService ims = ref != null ? ref.get() : null;
        if (ims == null) {
            Log.w(TAG, "commitTextDirect: no active InputMethodService");
            return false;
        }
        mainHandler().post(() -> {
            try {
                InputConnection ic = resolveActiveInputConnection(ims);
                if (ic != null) {
                    // Solidify any composing word first (e.g. an open two-thumb swipe word):
                    // commitText would replace the composing region and lose it.
                    try { ic.finishComposingText(); } catch (Throwable ignored) { }
                    ic.commitText(text + " ", 1);
                    Log.i(TAG, "commitTextDirect: committed " + text.length() + " chars");
                } else {
                    Log.w(TAG, "commitTextDirect: InputConnection is null");
                }
            } catch (Throwable t) {
                Log.e(TAG, "commitTextDirect failed", t);
            }
        });
        return true;
    }

    private static volatile Boolean stockWhisperAssetPresent;

    /**
     * Returns true when SwiftKey's built-in Microsoft AI Voice (Whisper / Play Feature Delivery
     * split module) should be disabled so its walkthrough modal ("AI voice" / "Голосовой ввод с ИИ")
     * and failing unsigned dynamic-module loader never hijack or break voice input.
     *
     * <p>Active whenever a custom ASR engine is selected OR when the bundled 153 MB
     * {@code assets/ggml-small-q4_1.bin} model was stripped from the APK (in which case choosing
     * "System" cleanly falls back to Google Voice Typing via {@code VoiceInputHelperActivity}).
     */
    public static boolean shouldDisableStockAiVoice() {
        Context ctx = GigaAmVoiceConfig.getAppContext();
        if (ctx == null) {
            InputMethodService ims = getActiveInputMethodService();
            ctx = ims != null ? ims.getApplicationContext() : null;
        }
        return shouldDisableStockAiVoiceForContext(ctx);
    }

    static boolean shouldDisableStockAiVoiceForContext(Context ctx) {
        if (ctx == null) return true;
        if (GigaAmVoiceConfig.isCustomEngineSelected(ctx)) return true;
        return !hasBundledStockWhisperAsset(ctx);
    }

    static boolean hasBundledStockWhisperAsset(Context ctx) {
        Boolean cached = stockWhisperAssetPresent;
        if (cached != null) return cached;
        boolean present = false;
        if (ctx != null) {
            try (java.io.InputStream is = ctx.getAssets().open("ggml-small-q4_1.bin")) {
                present = is != null;
            } catch (Throwable ignored) {
                present = false;
            }
        }
        stockWhisperAssetPresent = present;
        return present;
    }

    static void resetStockWhisperAssetCacheForTests() {
        stockWhisperAssetPresent = null;
    }

    private static void syncStockAiVoicePrefIfNeeded(Context ctx) {
        if (ctx == null || !shouldDisableStockAiVoiceForContext(ctx)) return;
        try {
            android.content.SharedPreferences prefs = ctx.getSharedPreferences(
                    ctx.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            if (prefs.getBoolean("pref_whisper_voice_typing_enabled", true)) {
                prefs.edit().putBoolean("pref_whisper_voice_typing_enabled", false).apply();
                Log.i(TAG, "Disabled stock SwiftKey AI Voice (pref_whisper_voice_typing_enabled=false)");
            }
        } catch (Throwable ignored) {
        }
    }

    public static ComponentName resolveRecognitionService(PackageManager pm) {
        Context ctx = GigaAmVoiceConfig.getAppContext();
        if (ctx != null && GigaAmVoiceConfig.isCustomEngineSelected(ctx) && GigaAmVoiceConfig.isSelectedModelReady(ctx)) {
            return new ComponentName(ctx.getPackageName(), GigaAmRecognitionService.class.getName());
        }
        return null;
    }

    /**
     * Called from VoiceInputHelperActivity.onCreate (toolbar mic). When a
     * custom engine is selected and its model is downloaded, start our
     * RecognitionService through SpeechRecognizer and consume the tap
     * (returns true) instead of letting the stock flow delegate to an
     * external recognizer activity. A second tap while listening stops it.
     */
    public static void notifyModelNotReadyIfNeeded(Context context) {
        if (context == null) return;
        String msg = GigaAmVoiceConfig.getMissingModelMessage(context);
        if (msg == null || msg.isEmpty()) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastNotReadyToastMs < 4000L) return;
        lastNotReadyToastMs = now;
        String eng = GigaAmVoiceConfig.getEngine(context);
        boolean hiddenHint = GigaAmVoiceConfig.hasHiddenSharedModelsHint(context);
        String reason = "engine=" + eng + " hiddenShared=" + hiddenHint
                + " allFiles=" + GigaAmVoiceConfig.hasAllFilesAccess()
                + " sharedPref=" + GigaAmVoiceConfig.isUseSharedFolder(context);
        Log.w(TAG, "Custom voice engine not ready: " + reason);
        app.morphe.extension.swiftkey.mods.settings.ModJournal.record(
                app.morphe.extension.swiftkey.mods.settings.ModJournal.Event.VOICE_ERROR,
                "not_ready " + reason);
        final Context appCtx = context.getApplicationContext();
        mainHandler().post(() -> {
            try {
                android.widget.Toast.makeText(appCtx, msg, android.widget.Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {}
        });
    }

    public static boolean tryStartCustom(Activity activity) {
        try {
            Context ctx = activity != null ? activity.getApplicationContext() : GigaAmVoiceConfig.getAppContext();
            if (ctx == null || !GigaAmVoiceConfig.isCustomEngineSelected(ctx)) {
                return false;
            }
            if (!GigaAmVoiceConfig.isSelectedModelReady(ctx)) {
                notifyModelNotReadyIfNeeded(ctx);
                return false;
            }
            if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 4242);
                return true;
            }
            if (GigaAmVoiceConfig.isVoiceOverlayEnabled(ctx)) {
                InputMethodService ims = getActiveInputMethodService();
                if (ims != null && GigaAmVoiceOverlay.toggle(ims)) {
                    if (activity != null) {
                        try { activity.finish(); } catch (Throwable ignored) { }
                    }
                    return true;
                }
            }
            if (activeCustomRecognizer != null) {
                boolean listening = !customRecognizerFinished
                        && android.os.SystemClock.uptimeMillis() - customRecognizerStartMs <= 60000L;
                if (listening) {
                    // second tap while dictating: toggle off
                    try { activeCustomRecognizer.stopListening(); } catch (Throwable ignored) { }
                    customRecognizerFinished = true;
                    if (activity != null) {
                        try { activity.finish(); } catch (Throwable ignored) { }
                    }
                    return true;
                }
                // Finished/stale recognizer: SpeechRecognizer instances are
                // not reliably reusable after a session ends (startListening
                // on a reused instance fails with ERROR_CLIENT), so tear it
                // down and start a fresh one after a short gap that lets
                // the old service connection fully close.
                destroyCustomRecognizer();
                final Activity act = activity;
                final Context appCtx = ctx;
                mainHandler().postDelayed(new Runnable() {
                    @Override public void run() {
                        beginCustomListening(act, appCtx);
                    }
                }, 300L);
                return true;
            }
            return beginCustomListening(activity, ctx);
        } catch (Throwable t) {
            Log.w(TAG, "tryStartCustom failed", t);
            destroyCustomRecognizer();
            return false;
        }
    }

    private static boolean beginCustomListening(final Activity activity, Context ctx) {
        try {
            SpeechRecognizer recognizer = SpeechRecognizer.createSpeechRecognizer(ctx,
                    new ComponentName(ctx.getPackageName(), GigaAmRecognitionService.class.getName()));
            activeCustomRecognizer = recognizer;
            activeCustomActivityRef = new WeakReference<>(activity);
            customRecognizerFinished = false;
            customRecognizerStartMs = android.os.SystemClock.uptimeMillis();
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) { Log.i(TAG, "custom recognizer ready"); }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onError(int error) {
                    Log.i(TAG, "custom recognizer error " + error);
                    customRecognizerFinished = true;
                    finishCustom();
                }
                @Override public void onResults(Bundle results) {
                    if (results != null) {
                        java.util.ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (list != null && !list.isEmpty()) {
                            String text = list.get(0);
                            if (text != null && !text.isEmpty()) {
                                commitTextDirect(text);
                            }
                        }
                    }
                    customRecognizerFinished = true;
                    finishCustom();
                }
                @Override public void onPartialResults(Bundle partialResults) { }
                @Override public void onEvent(int eventType, Bundle params) { }
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            String kbLang = detectActiveKeyboardLanguage(ctx);
            String extraLang;
            if (GigaAmVoiceConfig.isUkrainianSelected(ctx)
                    || (GigaAmVoiceConfig.isAutoUkByLayout(ctx) && "uk".equals(kbLang))) {
                extraLang = "uk-UA";
            } else if ("en".equals(kbLang)) {
                extraLang = "en-US";
            } else {
                extraLang = java.util.Locale.getDefault().toString();
            }
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, extraLang);
            recognizer.startListening(intent);
            Log.i(TAG, "tryStartCustom: listening via GigaAmRecognitionService engine=" + GigaAmVoiceConfig.getEngine(ctx));
            if (activity != null) {
                // Delay finishing the transparent helper a few hundred ms:
                // finishing synchronously right after startListening()
                // sometimes cancels the SpeechRecognizer session before
                // the service connection comes up. The recognizer uses the
                // application context, so it survives the activity anyway;
                // onResults/onError finish the activity immediately.
                mainHandler().postDelayed(new Runnable() {
                    @Override public void run() {
                        try { activity.finish(); } catch (Throwable ignored) { }
                    }
                }, 400L);
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "beginCustomListening failed", t);
            finishCustom();
            return false;
        }
    }

    private static void finishCustom() {
        destroyCustomRecognizer();
        finishCustomActivity();
    }

    private static void finishCustomActivity() {
        WeakReference<Activity> ref = activeCustomActivityRef;
        activeCustomActivityRef = new WeakReference<>(null);
        Activity a = ref != null ? ref.get() : null;
        if (a != null) {
            try { a.finish(); } catch (Throwable ignored) { }
        }
    }

    private static void destroyCustomRecognizer() {
        SpeechRecognizer r = activeCustomRecognizer;
        activeCustomRecognizer = null;
        customRecognizerFinished = true;
        if (r != null) {
            try { r.destroy(); } catch (Throwable ignored) { }
        }
    }
}
