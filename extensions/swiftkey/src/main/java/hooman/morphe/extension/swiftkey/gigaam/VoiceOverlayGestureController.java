package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Eyes-free swipe, tap, and long-press gesture recognizer for the central waveform/status stage
 * of {@link GigaAmVoiceOverlay}.
 *
 * <p>Hardened against real-world IME edge cases:
 * <ul>
 *   <li><b>Screen-edge guard ({@link #EDGE_GUARD_DP}):</b> ignores touches starting near left/right
 *       screen edges (queried dynamically for rotation/split-screen) so Android Back-swipe never clashes.</li>
 *   <li><b>Mount grace ({@link #MOUNT_GRACE_MS}):</b> ignores touches starting immediately after panel
 *       open (lingering thumb motion from spacebar swipe-up or mic tap).</li>
 *   <li><b>Multi-touch & palm rejection:</b> tracks {@code activePointerId} and aborts immediately
 *       on {@link MotionEvent#ACTION_POINTER_DOWN} so a second finger or palm never causes a fake jump.</li>
 *   <li><b>Pull-back cancel:</b> arming requires {@link #SWIPE_THRESHOLD_DP} (clamped for narrow
 *       one-hand/floating cards) and {@link #DIRECTION_RATIO} cardinal dominance; dragging back below
 *       {@link #CANCEL_THRESHOLD_DP} disarms and cancels safely.</li>
 *   <li><b>Resting-thumb guard:</b> holding a finger stationary past {@link #LONG_PRESS_MS} without
 *       a long-press action configured does NOT misfire Tap on release.</li>
 *   <li><b>Cooldown ({@link #COOLDOWN_MS}):</b> prevents double-fire on bouncy digitizers.</li>
 *   <li><b>Resize-handle lock:</b> defers whenever the user is dragging top/side resize handles.</li>
 * </ul>
 */
final class VoiceOverlayGestureController {
    static final int DIR_NONE = 0;
    static final int DIR_LEFT = 1;
    static final int DIR_RIGHT = 2;
    static final int DIR_UP = 3;
    static final int DIR_DOWN = 4;
    static final int DIR_TAP = 5;
    static final int DIR_LONG_PRESS = 6;

    static final float EDGE_GUARD_DP = 24f;
    static final float SWIPE_THRESHOLD_DP = 40f;
    static final float MIN_ADAPTIVE_THRESHOLD_DP = 28f;
    static final float CANCEL_THRESHOLD_DP = 22f;
    static final float DIRECTION_RATIO = 1.35f;
    static final long LONG_PRESS_MS = 460L;
    static final long MOUNT_GRACE_MS = 220L;
    static final long COOLDOWN_MS = 260L;

    interface Listener {
        void onGestureAction(int direction, String actionId);
    }

    interface BusyCheck {
        boolean isBusy();
    }

    private VoiceOverlayGestureController() {}

    /**
     * Classifies a drag vector into one of the four cardinal swipe directions, or {@link #DIR_NONE}
     * if travel is below {@code thresholdPx} or too diagonal.
     */
    static int classifySwipe(float dx, float dy, float thresholdPx) {
        float ax = Math.abs(dx);
        float ay = Math.abs(dy);
        if (ax < thresholdPx && ay < thresholdPx) return DIR_NONE;
        if (ax >= ay * DIRECTION_RATIO && ax >= thresholdPx) {
            return dx < 0f ? DIR_LEFT : DIR_RIGHT;
        }
        if (ay >= ax * DIRECTION_RATIO && ay >= thresholdPx) {
            return dy < 0f ? DIR_UP : DIR_DOWN;
        }
        return DIR_NONE;
    }

    /** True when the touch starts inside the left or right Android edge-back guard zone. */
    static boolean isNearScreenEdge(float rawX, int screenWidthPx, float edgeGuardPx) {
        if (screenWidthPx <= 0 || edgeGuardPx <= 0f) return false;
        return rawX < edgeGuardPx || rawX > (screenWidthPx - edgeGuardPx);
    }

    /** Computes an adaptive swipe threshold that stays comfortable on narrow one-hand/floating cards. */
    static float effectiveSwipeThresholdPx(int stageWidthPx, float density) {
        float d = Math.max(0.5f, density);
        float base = SWIPE_THRESHOLD_DP * d;
        if (stageWidthPx <= 0) return base;
        float minPx = MIN_ADAPTIVE_THRESHOLD_DP * d;
        return Math.max(minPx, Math.min(base, stageWidthPx * 0.26f));
    }

    static String resolveActionForDirection(VoiceOverlayLayout layout, int dir) {
        if (layout == null || !layout.gesturesEnabled) return VoiceOverlayLayout.GEST_NONE;
        switch (dir) {
            case DIR_LEFT: return layout.gestureSwipeLeft;
            case DIR_RIGHT: return layout.gestureSwipeRight;
            case DIR_UP: return layout.gestureSwipeUp;
            case DIR_DOWN: return layout.gestureSwipeDown;
            case DIR_TAP: return layout.gestureTap;
            case DIR_LONG_PRESS: return layout.gestureLongPress;
            default: return VoiceOverlayLayout.GEST_NONE;
        }
    }

    static String directionArrow(int dir) {
        switch (dir) {
            case DIR_LEFT: return "←";
            case DIR_RIGHT: return "→";
            case DIR_UP: return "↑";
            case DIR_DOWN: return "↓";
            case DIR_LONG_PRESS: return "◉";
            case DIR_TAP: return "●";
            default: return "";
        }
    }

    static String formatPillLabel(int dir, String actionId) {
        String arrow = directionArrow(dir);
        String name = VoiceOverlayLayout.getGestureActionLabel(actionId);
        return arrow.isEmpty() ? name : (arrow + "  " + name);
    }

    /**
     * FrameLayout hosting the central recording stage and a live gesture-feedback pill.
     * Claims touches directly when gestures are enabled so clickable indicator children never
     * swallow taps or swipes.
     */
    static final class GestureStageFrame extends FrameLayout {
        private final VoiceOverlayLayout layout;
        private final VoiceOverlayEditor.Palette pal;
        private final float d;
        private final float touchSlop;
        private final float cancelThresholdPx;
        private final float edgeGuardPx;
        private final Listener listener;
        private final BusyCheck busyCheck;
        private final TextView pillTv;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final long mountUptimeMs;

        private boolean tracking = false;
        private boolean dragging = false;
        private boolean longPressFired = false;
        private boolean multiTouchAborted = false;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;
        private float downRawX = 0f;
        private float downRawY = 0f;
        private long downEventTime = 0L;
        private long lastFiredEventTime = Long.MIN_VALUE;
        private int armedDir = DIR_NONE;
        private String armedAction = VoiceOverlayLayout.GEST_NONE;

        private final Runnable longPressRunnable = this::fireLongPress;
        private final Runnable hidePillRunnable = this::hidePillImmediate;

        GestureStageFrame(
                Context ctx,
                VoiceOverlayLayout layout,
                VoiceOverlayEditor.Palette pal,
                float density,
                Listener listener) {
            this(ctx, layout, pal, density, listener, null, SystemClock.uptimeMillis());
        }

        GestureStageFrame(
                Context ctx,
                VoiceOverlayLayout layout,
                VoiceOverlayEditor.Palette pal,
                float density,
                Listener listener,
                BusyCheck busyCheck,
                long mountUptimeMs) {
            super(ctx);
            this.layout = layout;
            this.pal = pal;
            this.d = Math.max(0.5f, density);
            int sysSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            this.touchSlop = Math.max(10f * this.d, sysSlop);
            this.cancelThresholdPx = CANCEL_THRESHOLD_DP * this.d;
            this.edgeGuardPx = EDGE_GUARD_DP * this.d;
            this.listener = listener;
            this.busyCheck = busyCheck;
            this.mountUptimeMs = mountUptimeMs;

            this.pillTv = new TextView(ctx);
            this.pillTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP,
                    VoiceOverlayEditor.clampedTextDp(ctx, 12, 1.15f));
            this.pillTv.setTypeface(Typeface.DEFAULT_BOLD);
            this.pillTv.setSingleLine(true);
            this.pillTv.setMaxLines(1);
            this.pillTv.setEllipsize(TextUtils.TruncateAt.END);
            this.pillTv.setGravity(Gravity.CENTER);
            int ph = Math.round(14f * this.d);
            int pv = Math.round(7f * this.d);
            this.pillTv.setPadding(ph, pv, ph, pv);
            this.pillTv.setElevation(4f * this.d);
            this.pillTv.setVisibility(View.GONE);
            this.pillTv.setClickable(false);
            this.pillTv.setFocusable(false);
        }

        void mountFeedbackPill() {
            if (pillTv.getParent() != null) {
                ((ViewGroup) pillTv.getParent()).removeView(pillTv);
            }
            LayoutParams lp = new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER;
            int hMargin = Math.round(8f * d);
            lp.leftMargin = hMargin;
            lp.rightMargin = hMargin;
            addView(pillTv, lp);
        }

        private boolean isBlockedNow(MotionEvent ev) {
            if (!layout.gesturesEnabled || listener == null) return true;
            if (busyCheck != null && busyCheck.isBusy()) return true;
            if (mountUptimeMs > 0L && ev.getDownTime() >= mountUptimeMs
                    && (ev.getDownTime() - mountUptimeMs) < MOUNT_GRACE_MS) {
                return true;
            }
            return false;
        }

        private int currentScreenWidthPx() {
            try {
                return getResources().getDisplayMetrics().widthPixels;
            } catch (Throwable ignored) {
                return 0;
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (!layout.gesturesEnabled || listener == null) {
                return false;
            }
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (isBlockedNow(ev)) return false;
                if (isNearScreenEdge(ev.getRawX(), currentScreenWidthPx(), edgeGuardPx)) {
                    return false;
                }
                // Intercept directly on ACTION_DOWN so clickable indicator children cannot eat ACTION_UP.
                return true;
            }
            return tracking;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!layout.gesturesEnabled || listener == null) {
                return super.onTouchEvent(ev);
            }
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (isBlockedNow(ev) || isNearScreenEdge(ev.getRawX(), currentScreenWidthPx(), edgeGuardPx)) {
                    resetState();
                    return false;
                }
                activePointerId = ev.getPointerId(0);
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                downEventTime = ev.getEventTime();
                tracking = true;
                dragging = false;
                longPressFired = false;
                multiTouchAborted = false;
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                scheduleLongPressIfEnabled();
                return true;
            }
            if (act == MotionEvent.ACTION_POINTER_DOWN) {
                // Second finger or palm touch: abort immediately to prevent fake jumps/actions.
                handler.removeCallbacks(longPressRunnable);
                hidePillImmediate();
                multiTouchAborted = true;
                tracking = false;
                dragging = false;
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                return true;
            }
            if (act == MotionEvent.ACTION_MOVE) {
                if (!tracking || multiTouchAborted || longPressFired) return true;
                if (busyCheck != null && busyCheck.isBusy()) {
                    cancelActiveGesture();
                    return true;
                }
                int ptrIdx = ev.findPointerIndex(activePointerId);
                if (ptrIdx < 0) {
                    cancelActiveGesture();
                    return true;
                }
                // Use primary pointer coordinates (exact for single-finger stream since multi-touch aborts)
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) >= touchSlop) {
                    dragging = true;
                    handler.removeCallbacks(longPressRunnable);
                }
                if (dragging) {
                    updateDragState(dx, dy);
                }
                return true;
            }
            if (act == MotionEvent.ACTION_POINTER_UP) {
                int upId = ev.getPointerId(ev.getActionIndex());
                if (upId == activePointerId) {
                    cancelActiveGesture();
                }
                return true;
            }
            if (act == MotionEvent.ACTION_UP) {
                handler.removeCallbacks(longPressRunnable);
                long nowEvt = ev.getEventTime();
                if (tracking && !multiTouchAborted && !longPressFired) {
                    if (dragging) {
                        int firedDir = armedDir;
                        String firedAct = armedAction;
                        hidePillImmediate();
                        resetState();
                        if (firedDir != DIR_NONE && VoiceOverlayLayout.isActiveGestureAction(firedAct)) {
                            fireWithCooldown(firedDir, firedAct, nowEvt);
                        }
                    } else {
                        long heldMs = Math.max(0L, nowEvt - downEventTime);
                        resetState();
                        // Guard against resting thumb: only trigger Tap if released before LONG_PRESS_MS.
                        if (heldMs < LONG_PRESS_MS) {
                            String tapAct = resolveActionForDirection(layout, DIR_TAP);
                            if (VoiceOverlayLayout.isActiveGestureAction(tapAct)) {
                                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                fireWithCooldown(DIR_TAP, tapAct, nowEvt);
                            }
                        }
                    }
                } else {
                    hidePillImmediate();
                    resetState();
                }
                return true;
            }
            if (act == MotionEvent.ACTION_CANCEL) {
                cancelActiveGesture();
                return true;
            }
            return super.onTouchEvent(ev);
        }

        @Override
        protected void onDetachedFromWindow() {
            handler.removeCallbacks(longPressRunnable);
            handler.removeCallbacks(hidePillRunnable);
            super.onDetachedFromWindow();
        }

        private void fireLongPress() {
            if (!tracking || dragging || multiTouchAborted || longPressFired) return;
            if (busyCheck != null && busyCheck.isBusy()) return;
            String lpAct = resolveActionForDirection(layout, DIR_LONG_PRESS);
            if (!VoiceOverlayLayout.isActiveGestureAction(lpAct)) return;
            longPressFired = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            flashPill(DIR_LONG_PRESS, lpAct);
            fireWithCooldown(DIR_LONG_PRESS, lpAct, SystemClock.uptimeMillis());
        }

        private void fireWithCooldown(int dir, String actionId, long eventTime) {
            if (lastFiredEventTime != Long.MIN_VALUE
                    && eventTime >= lastFiredEventTime
                    && (eventTime - lastFiredEventTime) < COOLDOWN_MS) {
                return;
            }
            lastFiredEventTime = eventTime;
            if (listener != null) {
                listener.onGestureAction(dir, actionId);
            }
        }

        private void scheduleLongPressIfEnabled() {
            handler.removeCallbacks(longPressRunnable);
            if (VoiceOverlayLayout.isActiveGestureAction(resolveActionForDirection(layout, DIR_LONG_PRESS))) {
                handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
            }
        }

        private void updateDragState(float dx, float dy) {
            float armThresh = effectiveSwipeThresholdPx(getWidth(), d);
            float cancelThresh = Math.min(cancelThresholdPx, armThresh * 0.62f);
            float thresh = armedDir != DIR_NONE ? cancelThresh : armThresh;
            int dir = classifySwipe(dx, dy, thresh);
            String action = resolveActionForDirection(layout, dir);
            if (dir != DIR_NONE && VoiceOverlayLayout.isActiveGestureAction(action)) {
                if (dir != armedDir) {
                    armedDir = dir;
                    armedAction = action;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    showArmedPill(dir, action);
                }
                // Subtle magnetic follow along drag axis (max 10dp)
                float maxShift = 10f * d;
                float shiftX = (dir == DIR_LEFT || dir == DIR_RIGHT)
                        ? Math.max(-maxShift, Math.min(maxShift, dx * 0.14f)) : 0f;
                float shiftY = (dir == DIR_UP || dir == DIR_DOWN)
                        ? Math.max(-maxShift, Math.min(maxShift, dy * 0.14f)) : 0f;
                pillTv.setTranslationX(shiftX);
                pillTv.setTranslationY(shiftY);
            } else if (armedDir != DIR_NONE) {
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                hidePillImmediate();
            }
        }

        private void showArmedPill(int dir, String actionId) {
            handler.removeCallbacks(hidePillRunnable);
            stylePillForAction(actionId);
            int w = getWidth();
            if (w > 0) {
                pillTv.setMaxWidth(Math.max(Math.round(120f * d), w - Math.round(16f * d)));
            }
            pillTv.setText(formatPillLabel(dir, actionId));
            pillTv.bringToFront();
            pillTv.setVisibility(View.VISIBLE);
            pillTv.setAlpha(0.96f);
            pillTv.setScaleX(1f);
            pillTv.setScaleY(1f);
        }

        private void flashPill(int dir, String actionId) {
            showArmedPill(dir, actionId);
            pillTv.setTranslationX(0f);
            pillTv.setTranslationY(0f);
            handler.postDelayed(hidePillRunnable, 420L);
        }

        private void stylePillForAction(String actionId) {
            int bg;
            int fg;
            int stroke;
            if (VoiceOverlayLayout.ACT_DONE.equals(actionId) || VoiceOverlayLayout.ACT_SEND.equals(actionId)) {
                bg = pal.done;
                fg = pal.doneFg;
                stroke = pal.done;
            } else if (VoiceOverlayLayout.ACT_CANCEL.equals(actionId)
                    || VoiceOverlayLayout.ACT_CLEAR.equals(actionId)
                    || VoiceOverlayLayout.ACT_CLEAR_ALL.equals(actionId)) {
                bg = pal.accent;
                fg = pal.accentFg;
                stroke = pal.accent;
            } else {
                bg = pal.card;
                fg = pal.fg;
                stroke = pal.accent;
            }
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(bg);
            gd.setCornerRadius(16f * d);
            gd.setStroke(Math.max(1, Math.round(1.2f * d)), stroke);
            pillTv.setBackground(gd);
            pillTv.setTextColor(fg);
        }

        private void hidePillImmediate() {
            handler.removeCallbacks(hidePillRunnable);
            pillTv.setVisibility(View.GONE);
            pillTv.setTranslationX(0f);
            pillTv.setTranslationY(0f);
        }

        private void cancelActiveGesture() {
            handler.removeCallbacks(longPressRunnable);
            hidePillImmediate();
            resetState();
        }

        private void resetState() {
            tracking = false;
            dragging = false;
            longPressFired = false;
            multiTouchAborted = false;
            activePointerId = MotionEvent.INVALID_POINTER_ID;
            armedDir = DIR_NONE;
            armedAction = VoiceOverlayLayout.GEST_NONE;
        }
    }
}
