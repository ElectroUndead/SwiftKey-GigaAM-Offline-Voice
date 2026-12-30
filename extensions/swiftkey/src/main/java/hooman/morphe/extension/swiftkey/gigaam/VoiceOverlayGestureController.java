package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
 * <p>Protections built in:
 * <ul>
 *   <li>Ignores touches starting within {@link #EDGE_GUARD_DP} of the left/right screen edges so
 *       Android system back-navigation gestures never conflict.</li>
 *   <li>Requires {@link #SWIPE_THRESHOLD_DP} travel and {@link #DIRECTION_RATIO} cardinal dominance
 *       before arming a swipe; dragging back below {@link #CANCEL_THRESHOLD_DP} disarms and
 *       cancels safely on release.</li>
 *   <li>Renders a floating Material 3 feedback pill centered over the stage while armed without
 *       triggering relayout.</li>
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
    static final float SWIPE_THRESHOLD_DP = 44f;
    static final float CANCEL_THRESHOLD_DP = 26f;
    static final float DIRECTION_RATIO = 1.35f;
    static final long LONG_PRESS_MS = 460L;

    interface Listener {
        void onGestureAction(int direction, String actionId);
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
     * Intercepts swipes past touch slop cleanly so touches starting anywhere in the center
     * (including over the waveform/status text) work seamlessly.
     */
    static final class GestureStageFrame extends FrameLayout {
        private final VoiceOverlayLayout layout;
        private final VoiceOverlayEditor.Palette pal;
        private final float d;
        private final float touchSlop;
        private final float swipeThresholdPx;
        private final float cancelThresholdPx;
        private final float edgeGuardPx;
        private final int screenWidthPx;
        private final Listener listener;
        private final TextView pillTv;
        private final Handler handler = new Handler(Looper.getMainLooper());

        private boolean tracking = false;
        private boolean dragging = false;
        private boolean longPressFired = false;
        private float downX = 0f;
        private float downY = 0f;
        private int armedDir = DIR_NONE;
        private String armedAction = VoiceOverlayLayout.GEST_NONE;

        private final Runnable longPressRunnable = this::fireLongPress;

        private void fireLongPress() {
            if (!tracking || dragging || longPressFired) return;
            String lpAct = resolveActionForDirection(layout, DIR_LONG_PRESS);
            if (!VoiceOverlayLayout.isActiveGestureAction(lpAct)) return;
            longPressFired = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            flashPill(DIR_LONG_PRESS, lpAct);
            if (listener != null) {
                listener.onGestureAction(DIR_LONG_PRESS, lpAct);
            }
        }

        private final Runnable hidePillRunnable = this::hidePillImmediate;

        GestureStageFrame(
                Context ctx,
                VoiceOverlayLayout layout,
                VoiceOverlayEditor.Palette pal,
                float density,
                Listener listener) {
            super(ctx);
            this.layout = layout;
            this.pal = pal;
            this.d = Math.max(0.5f, density);
            int sysSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            this.touchSlop = Math.max(10f * this.d, sysSlop);
            this.swipeThresholdPx = SWIPE_THRESHOLD_DP * this.d;
            this.cancelThresholdPx = CANCEL_THRESHOLD_DP * this.d;
            this.edgeGuardPx = EDGE_GUARD_DP * this.d;
            this.screenWidthPx = ctx.getResources().getDisplayMetrics().widthPixels;
            this.listener = listener;

            this.pillTv = new TextView(ctx);
            this.pillTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            this.pillTv.setTypeface(Typeface.DEFAULT_BOLD);
            this.pillTv.setSingleLine(true);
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
            addView(pillTv, lp);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (!layout.gesturesEnabled || listener == null) {
                return false;
            }
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (isNearScreenEdge(ev.getRawX(), screenWidthPx, edgeGuardPx)) {
                    tracking = false;
                    return false;
                }
                downX = ev.getRawX();
                downY = ev.getRawY();
                tracking = true;
                dragging = false;
                longPressFired = false;
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                scheduleLongPressIfEnabled();
                return false;
            }
            if (act == MotionEvent.ACTION_MOVE && tracking) {
                float dx = ev.getRawX() - downX;
                float dy = ev.getRawY() - downY;
                if (Math.hypot(dx, dy) >= touchSlop) {
                    dragging = true;
                    handler.removeCallbacks(longPressRunnable);
                    return true;
                }
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(longPressRunnable);
                if (longPressFired) {
                    tracking = false;
                    longPressFired = false;
                    return true;
                }
                tracking = false;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!layout.gesturesEnabled || listener == null) {
                return super.onTouchEvent(ev);
            }
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (isNearScreenEdge(ev.getRawX(), screenWidthPx, edgeGuardPx)) {
                    tracking = false;
                    return false;
                }
                downX = ev.getRawX();
                downY = ev.getRawY();
                tracking = true;
                dragging = false;
                longPressFired = false;
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                scheduleLongPressIfEnabled();
                return true;
            }
            if (act == MotionEvent.ACTION_MOVE && tracking) {
                if (longPressFired) return true;
                float dx = ev.getRawX() - downX;
                float dy = ev.getRawY() - downY;
                if (!dragging && Math.hypot(dx, dy) >= touchSlop) {
                    dragging = true;
                    handler.removeCallbacks(longPressRunnable);
                }
                if (dragging) {
                    updateDragState(dx, dy);
                }
                return true;
            }
            if (act == MotionEvent.ACTION_UP) {
                handler.removeCallbacks(longPressRunnable);
                if (tracking && !longPressFired) {
                    if (dragging) {
                        int firedDir = armedDir;
                        String firedAct = armedAction;
                        hidePillImmediate();
                        resetState();
                        if (firedDir != DIR_NONE && VoiceOverlayLayout.isActiveGestureAction(firedAct)) {
                            listener.onGestureAction(firedDir, firedAct);
                        }
                    } else {
                        resetState();
                        String tapAct = resolveActionForDirection(layout, DIR_TAP);
                        if (VoiceOverlayLayout.isActiveGestureAction(tapAct)) {
                            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                            listener.onGestureAction(DIR_TAP, tapAct);
                        }
                    }
                } else {
                    resetState();
                }
                return true;
            }
            if (act == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(longPressRunnable);
                hidePillImmediate();
                resetState();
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

        private void scheduleLongPressIfEnabled() {
            handler.removeCallbacks(longPressRunnable);
            if (VoiceOverlayLayout.isActiveGestureAction(resolveActionForDirection(layout, DIR_LONG_PRESS))) {
                handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
            }
        }

        private void updateDragState(float dx, float dy) {
            float thresh = armedDir != DIR_NONE ? cancelThresholdPx : swipeThresholdPx;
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

        private void resetState() {
            tracking = false;
            dragging = false;
            longPressFired = false;
            armedDir = DIR_NONE;
            armedAction = VoiceOverlayLayout.GEST_NONE;
        }
    }
}
