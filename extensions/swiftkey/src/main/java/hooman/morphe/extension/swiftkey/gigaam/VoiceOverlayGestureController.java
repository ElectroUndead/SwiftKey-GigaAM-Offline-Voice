package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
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

import app.morphe.extension.swiftkey.I18n;

/**
 * Eyes-free swipe, tap, and long-press gesture recognizer for {@link GigaAmVoiceOverlay}.
 *
 * <p>Supports two user-selectable area modes:
 * <ol>
 *   <li><b>Center + from Done button ({@link VoiceOverlayLayout#GEST_AREA_CENTER}):</b>
 *       {@link GestureStageFrame} handles gestures across the central waveform/status canvas, while
 *       {@link #attachDoneButtonSwipeLeft} lets the user swipe left directly from the Done button
 *       near the right edge (strictly horizontal; upward/downward brushes on Done never trigger).</li>
 *   <li><b>Custom rectangle ({@link VoiceOverlayLayout#GEST_AREA_RECT}):</b>
 *       {@link CustomGestureRectOverlay} constrains gestures strictly inside a user-placed
 *       rectangle (draggable & resizable live in Preview, with optional visible border) while
 *       letting touches outside pass through untouched.</li>
 * </ol>
 */
final class VoiceOverlayGestureController {
    static final int DIR_NONE = 0;
    static final int DIR_LEFT = 1;
    static final int DIR_RIGHT = 2;
    static final int DIR_UP = 3;
    static final int DIR_DOWN = 4;
    static final int DIR_TAP = 5;
    static final int DIR_LONG_PRESS = 6;

    static final float EDGE_GUARD_DP = 16f;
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

    private static TextView createFeedbackPill(Context ctx, float d) {
        TextView tv = new TextView(ctx);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP,
                VoiceOverlayEditor.clampedTextDp(ctx, 12, 1.15f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        int ph = Math.round(14f * d);
        int pv = Math.round(7f * d);
        tv.setPadding(ph, pv, ph, pv);
        tv.setElevation(4f * d);
        tv.setVisibility(View.GONE);
        tv.setClickable(false);
        tv.setFocusable(false);
        return tv;
    }

    private static void stylePill(TextView pillTv, VoiceOverlayEditor.Palette pal, float d, String actionId) {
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

    /**
     * Enables horizontal swipe-left directly starting on the Done button (or near the right edge
     * of the bottom bar) in {@link VoiceOverlayLayout#GEST_AREA_CENTER} mode.
     *
     * <p>Normal taps pass straight through to the button's click handler. Vertical swipes up/down
     * starting on the Done button are strictly ignored so reaching upward never misfires.</p>
     */
    static void attachDoneButtonSwipeLeft(
            View doneButton,
            VoiceOverlayLayout layout,
            float density,
            GestureStageFrame feedbackStage,
            BusyCheck busyCheck,
            Listener listener) {
        if (doneButton == null || layout == null || listener == null) return;
        if (!layout.gesturesEnabled || layout.isCustomGestureRectMode()) return;
        if (!VoiceOverlayLayout.isActiveGestureAction(layout.gestureSwipeLeft)) return;

        final float d = Math.max(0.5f, density);
        final float touchSlop = Math.max(10f * d, ViewConfiguration.get(doneButton.getContext()).getScaledTouchSlop());
        final float armThresh = SWIPE_THRESHOLD_DP * d;
        final float cancelThresh = CANCEL_THRESHOLD_DP * d;

        final float[] downRaw = {0f, 0f};
        final int[] pointerId = {MotionEvent.INVALID_POINTER_ID};
        final boolean[] tracking = {false};
        final boolean[] horizDragging = {false};
        final boolean[] verticalLockedOut = {false};
        final boolean[] armed = {false};

        doneButton.setOnTouchListener((v, ev) -> {
            if (!layout.gesturesEnabled || layout.isCustomGestureRectMode()) return false;
            if (busyCheck != null && busyCheck.isBusy()) return false;
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                pointerId[0] = ev.getPointerId(0);
                downRaw[0] = ev.getRawX();
                downRaw[1] = ev.getRawY();
                tracking[0] = true;
                horizDragging[0] = false;
                verticalLockedOut[0] = false;
                armed[0] = false;
                return false; // Let normal press ripple / click work unless horizontal left drag takes over
            }
            if (act == MotionEvent.ACTION_POINTER_DOWN) {
                tracking[0] = false;
                horizDragging[0] = false;
                armed[0] = false;
                if (feedbackStage != null) feedbackStage.hideExternalPill();
                return false;
            }
            if (act == MotionEvent.ACTION_MOVE && tracking[0]) {
                if (ev.findPointerIndex(pointerId[0]) < 0) {
                    tracking[0] = false;
                    return false;
                }
                float dx = ev.getRawX() - downRaw[0];
                float dy = ev.getRawY() - downRaw[1];
                if (verticalLockedOut[0]) return false;

                if (!horizDragging[0]) {
                    if (Math.abs(dy) >= touchSlop && Math.abs(dy) > Math.abs(dx)) {
                        // Ignore upward/downward motion on Done button completely
                        verticalLockedOut[0] = true;
                        v.setPressed(false);
                        return false;
                    }
                    if (dx <= -touchSlop && Math.abs(dx) >= Math.abs(dy) * DIRECTION_RATIO) {
                        horizDragging[0] = true;
                        v.setPressed(false);
                        if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                    } else {
                        return false;
                    }
                }
                // Strictly horizontal left-only arming with pull-back cancel
                float thresh = armed[0] ? cancelThresh : armThresh;
                boolean nowArmed = (dx <= -thresh) && (Math.abs(dx) >= Math.abs(dy) * DIRECTION_RATIO);
                if (nowArmed && !armed[0]) {
                    armed[0] = true;
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (feedbackStage != null) {
                        feedbackStage.showExternalPill(DIR_LEFT, layout.gestureSwipeLeft);
                    }
                } else if (!nowArmed && armed[0]) {
                    armed[0] = false;
                    if (feedbackStage != null) feedbackStage.hideExternalPill();
                }
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                boolean wasHoriz = horizDragging[0];
                boolean wasArmed = armed[0];
                tracking[0] = false;
                horizDragging[0] = false;
                verticalLockedOut[0] = false;
                armed[0] = false;
                pointerId[0] = MotionEvent.INVALID_POINTER_ID;
                if (feedbackStage != null) feedbackStage.hideExternalPill();
                if (wasHoriz) {
                    v.setPressed(false);
                    if (act == MotionEvent.ACTION_UP && wasArmed) {
                        String leftAct = resolveActionForDirection(layout, DIR_LEFT);
                        if (VoiceOverlayLayout.isActiveGestureAction(leftAct)) {
                            listener.onGestureAction(DIR_LEFT, leftAct);
                        }
                    }
                    return true; // Consume so Done button's OnClickListener does NOT double-fire
                }
                return false;
            }
            return false;
        });
    }

    /**
     * FrameLayout hosting the central recording stage and a live gesture-feedback pill.
     * Active in {@link VoiceOverlayLayout#GEST_AREA_CENTER} mode; passes touches straight through
     * when gestures are disabled or {@link VoiceOverlayLayout#GEST_AREA_RECT} mode is active.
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
            this.pillTv = createFeedbackPill(ctx, this.d);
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

        void showExternalPill(int dir, String actionId) {
            showArmedPill(dir, actionId);
        }

        void hideExternalPill() {
            hidePillImmediate();
        }

        private boolean isStageGestureActive() {
            return layout.gesturesEnabled && !layout.isCustomGestureRectMode() && listener != null;
        }

        private boolean isBlockedNow(MotionEvent ev) {
            if (!isStageGestureActive()) return true;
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
            if (!isStageGestureActive()) return false;
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (isBlockedNow(ev)) return false;
                if (isNearScreenEdge(ev.getRawX(), currentScreenWidthPx(), edgeGuardPx)) {
                    return false;
                }
                return true;
            }
            return tracking;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!isStageGestureActive()) {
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
                if (ev.findPointerIndex(activePointerId) < 0) {
                    cancelActiveGesture();
                    return true;
                }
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
                if (ev.getPointerId(ev.getActionIndex()) == activePointerId) {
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
            stylePill(pillTv, pal, d, actionId);
            int w = getWidth();
            if (w > 0) {
                pillTv.setMaxWidth(Math.max(Math.round(120f * d), w - Math.round(16f * d)));
            }
            pillTv.setText(formatPillLabel(dir, actionId));
            pillTv.bringToFront();
            pillTv.setVisibility(View.VISIBLE);
            pillTv.setAlpha(0.96f);
        }

        private void flashPill(int dir, String actionId) {
            showArmedPill(dir, actionId);
            pillTv.setTranslationX(0f);
            pillTv.setTranslationY(0f);
            handler.postDelayed(hidePillRunnable, 420L);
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

    /**
     * Rectangular custom gesture zone container wrapping the voice overlay card when
     * {@link VoiceOverlayLayout#GEST_AREA_RECT} is selected.
     *
     * <p>Touches outside the configured rectangle pass straight through to child views. When
     * {@link VoiceOverlayLayout#gestureTap} is {@link VoiceOverlayLayout#GEST_NONE}, taps inside
     * the rectangle also pass straight through to underlying buttons/widgets, while drags beyond
     * {@code touchSlop} intercept cleanly (cancelling the child press) to fire swipe gestures.
     * In Preview edit mode ({@code editBoundsMode}), dragging inside moves the rectangle and
     * dragging its bottom-right corner handle resizes it.</p>
     */
    static final class CustomGestureRectOverlay extends FrameLayout {
        private final VoiceOverlayLayout layout;
        private final VoiceOverlayEditor.Palette pal;
        private final float d;
        private final float touchSlop;
        private final float cancelThresholdPx;
        private final Listener listener;
        private final BusyCheck busyCheck;
        private final Runnable onRectEdited;
        private final long mountUptimeMs;
        private final TextView pillTv;
        private final Handler handler = new Handler(Looper.getMainLooper());

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handleFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF drawRect = new RectF();

        private View topExclusionView = null;
        private boolean editBoundsMode;
        private int editDragKind = 0; // 0=none, 1=move, 2=resize-br
        private long editDownEventTime = Long.MIN_VALUE;
        private float editStartX = 0f;
        private float editStartY = 0f;
        private float startL, startT, startR, startB;

        private boolean intercepted = false;
        private boolean tracking = false;
        private boolean dragging = false;
        private boolean longPressFired = false;
        private boolean multiTouchAborted = false;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;
        private float downRawX = 0f;
        private float downRawY = 0f;
        private long downEventTime = Long.MIN_VALUE;
        private long lastFiredEventTime = Long.MIN_VALUE;
        private int armedDir = DIR_NONE;
        private String armedAction = VoiceOverlayLayout.GEST_NONE;

        private final Runnable longPressRunnable = this::fireLongPress;
        private final Runnable hidePillRunnable = this::hidePillImmediate;

        CustomGestureRectOverlay(
                Context ctx,
                VoiceOverlayLayout layout,
                VoiceOverlayEditor.Palette pal,
                float density,
                boolean editBoundsMode,
                Listener listener,
                BusyCheck busyCheck,
                Runnable onRectEdited,
                long mountUptimeMs) {
            super(ctx);
            this.layout = layout;
            this.pal = pal;
            this.d = Math.max(0.5f, density);
            this.editBoundsMode = editBoundsMode;
            this.touchSlop = Math.max(10f * this.d, ViewConfiguration.get(ctx).getScaledTouchSlop());
            this.cancelThresholdPx = CANCEL_THRESHOLD_DP * this.d;
            this.listener = listener;
            this.busyCheck = busyCheck;
            this.onRectEdited = onRectEdited;
            this.mountUptimeMs = mountUptimeMs;
            this.pillTv = createFeedbackPill(ctx, this.d);

            setWillNotDraw(false);
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            handleFillPaint.setStyle(Paint.Style.FILL);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextSize(11f * this.d);

            LayoutParams lp = new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER;
            addView(pillTv, lp);
        }

        void setTopExclusionView(View view) {
            this.topExclusionView = view;
        }

        void setEditBoundsMode(boolean editing) {
            this.editBoundsMode = editing;
            cancelActiveGesture();
            editDragKind = 0;
            invalidate();
        }

        boolean isEditBoundsMode() {
            return editBoundsMode;
        }

        boolean isTrackingLongPress() {
            return tracking && !dragging && !multiTouchAborted
                    && VoiceOverlayLayout.isActiveGestureAction(
                            resolveActionForDirection(layout, DIR_LONG_PRESS));
        }

        private int getTopExclusionPx() {
            View v = topExclusionView;
            if (v == null || v.getVisibility() != View.VISIBLE) return 0;
            int bottom = v.getBottom();
            if (bottom <= 0) return Math.round(42f * d);
            int y = bottom;
            View cur = v;
            while (cur.getParent() instanceof View && cur.getParent() != this) {
                cur = (View) cur.getParent();
                y += cur.getTop();
            }
            return y;
        }

        private boolean hasAnySwipeAction() {
            return VoiceOverlayLayout.isActiveGestureAction(resolveActionForDirection(layout, DIR_LEFT))
                    || VoiceOverlayLayout.isActiveGestureAction(resolveActionForDirection(layout, DIR_RIGHT))
                    || VoiceOverlayLayout.isActiveGestureAction(resolveActionForDirection(layout, DIR_UP))
                    || VoiceOverlayLayout.isActiveGestureAction(resolveActionForDirection(layout, DIR_DOWN));
        }

        private void computeRectPx(RectF out) {
            int w = getWidth();
            int h = getHeight();
            layout.clampGestureRect();
            out.set(layout.gestureRectLeft * w,
                    layout.gestureRectTop * h,
                    layout.gestureRectRight * w,
                    layout.gestureRectBottom * h);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            int count = getChildCount();
            long drawingTime = getDrawingTime();
            for (int i = 0; i < count; i++) {
                View child = getChildAt(i);
                if (child != pillTv && child.getVisibility() == View.VISIBLE) {
                    drawChild(canvas, child, drawingTime);
                }
            }
            drawGestureRectOverlay(canvas);
            if (pillTv.getVisibility() == View.VISIBLE) {
                drawChild(canvas, pillTv, drawingTime);
            }
        }

        private void drawGestureRectOverlay(Canvas canvas) {
            if (!layout.isCustomGestureRectMode()) return;
            if (!editBoundsMode && !layout.gestureRectShowBorder) return;
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            computeRectPx(drawRect);
            float rad = 14f * d;
            int fillAlpha = editBoundsMode ? 48 : 22;
            int strokeAlpha = editBoundsMode ? 225 : 115;
            fillPaint.setColor(VoiceOverlayIndicator.withAlpha(pal.accent, fillAlpha));
            strokePaint.setColor(VoiceOverlayIndicator.withAlpha(pal.accent, strokeAlpha));
            strokePaint.setStrokeWidth((editBoundsMode ? 2f : 1.2f) * d);

            canvas.drawRoundRect(drawRect, rad, rad, fillPaint);
            canvas.drawRoundRect(drawRect, rad, rad, strokePaint);

            if (editBoundsMode) {
                // Corner resize grip at bottom-right
                float gripR = 9f * d;
                float cx = drawRect.right - 2f * d;
                float cy = drawRect.bottom - 2f * d;
                handleFillPaint.setColor(pal.accent);
                canvas.drawCircle(cx, cy, gripR, handleFillPaint);

                textPaint.setColor(pal.fg);
                String lbl = I18n.tr("Зона жестов · тяни", "Gesture zone · drag", "Zona · arrastra");
                float tx = drawRect.centerX();
                float ty = drawRect.centerY() - ((textPaint.descent() + textPaint.ascent()) / 2f);
                canvas.drawText(lbl, tx, ty, textPaint);
            }
        }

        private boolean beginEditDown(MotionEvent ev, int w, int h) {
            float x = ev.getX();
            float y = ev.getY();
            computeRectPx(drawRect);
            float cornerHit = 26f * d;
            boolean onCorner = Math.hypot(x - drawRect.right, y - drawRect.bottom) <= cornerHit;
            boolean inside = drawRect.contains(x, y);
            if (!onCorner && !inside) {
                editDragKind = 0;
                return false;
            }
            editDragKind = onCorner ? 2 : 1;
            editDownEventTime = ev.getEventTime();
            editStartX = x;
            editStartY = y;
            startL = layout.gestureRectLeft;
            startT = layout.gestureRectTop;
            startR = layout.gestureRectRight;
            startB = layout.gestureRectBottom;
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            return true;
        }

        private boolean tryBeginGestureTracking(MotionEvent ev, int w, int h) {
            if (listener == null) return false;
            if (busyCheck != null && busyCheck.isBusy()) {
                resetState();
                return false;
            }
            if (mountUptimeMs > 0L && ev.getDownTime() >= mountUptimeMs
                    && (ev.getDownTime() - mountUptimeMs) < MOUNT_GRACE_MS) {
                resetState();
                return false;
            }
            float nx = ev.getX() / Math.max(1f, (float) w);
            float ny = ev.getY() / Math.max(1f, (float) h);
            if (!layout.isPointInGestureRect(nx, ny)) {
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

        private void updateDragState(float dx, float dy, int w) {
            int rectW = Math.round((layout.gestureRectRight - layout.gestureRectLeft) * w);
            float armThresh = effectiveSwipeThresholdPx(rectW, d);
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
            } else if (armedDir != DIR_NONE) {
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                hidePillImmediate();
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (!layout.isCustomGestureRectMode()) return false;
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return false;
            int act = ev.getActionMasked();
            int topExcl = getTopExclusionPx();

            if (editBoundsMode) {
                if (act == MotionEvent.ACTION_DOWN) {
                    if (topExcl > 0 && ev.getY() < topExcl) {
                        editDragKind = 0;
                        return false;
                    }
                    return beginEditDown(ev, w, h);
                }
                return editDragKind != 0;
            }

            if (listener == null) return false;
            if (act == MotionEvent.ACTION_DOWN) {
                if (topExcl > 0 && ev.getY() < topExcl) {
                    resetState();
                    return false;
                }
                if (!tryBeginGestureTracking(ev, w, h)) {
                    return false;
                }
                boolean hasTap = VoiceOverlayLayout.isActiveGestureAction(
                        resolveActionForDirection(layout, DIR_TAP));
                if (hasTap) {
                    intercepted = true;
                    return true;
                }
                // Pass-through mode (Tap = Off): let underlying buttons receive taps normally,
                // intercepting only if the user drags past touchSlop into a swipe (or long-press fires).
                intercepted = false;
                return false;
            }
            if (!tracking) return false;

            if (act == MotionEvent.ACTION_POINTER_DOWN) {
                handler.removeCallbacks(longPressRunnable);
                hidePillImmediate();
                multiTouchAborted = true;
                tracking = false;
                dragging = false;
                intercepted = false;
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                return false;
            }
            if (act == MotionEvent.ACTION_MOVE) {
                if (multiTouchAborted) return false;
                if (longPressFired) {
                    intercepted = true;
                    return true;
                }
                if (busyCheck != null && busyCheck.isBusy()) {
                    cancelActiveGesture();
                    return false;
                }
                if (ev.findPointerIndex(activePointerId) < 0) {
                    cancelActiveGesture();
                    return false;
                }
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) >= touchSlop && hasAnySwipeAction()) {
                    dragging = true;
                    intercepted = true;
                    handler.removeCallbacks(longPressRunnable);
                    updateDragState(dx, dy, w);
                    return true;
                }
                return false;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                boolean suppressChildClick = (act == MotionEvent.ACTION_UP && longPressFired);
                handler.removeCallbacks(longPressRunnable);
                if (!suppressChildClick) {
                    hidePillImmediate();
                }
                resetState();
                return suppressChildClick;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!layout.isCustomGestureRectMode()) return false;
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return false;
            if (editBoundsMode) {
                return handleEditTouch(ev, w, h);
            }
            return handleGestureTouch(ev, w, h);
        }

        private boolean handleEditTouch(MotionEvent ev, int w, int h) {
            int act = ev.getActionMasked();
            float x = ev.getX();
            float y = ev.getY();
            if (act == MotionEvent.ACTION_DOWN) {
                if (editDragKind != 0 && editDownEventTime == ev.getEventTime()) {
                    return true;
                }
                return beginEditDown(ev, w, h);
            }
            if (act == MotionEvent.ACTION_MOVE && editDragKind != 0) {
                float dnx = (x - editStartX) / Math.max(1f, (float) w);
                float dny = (y - editStartY) / Math.max(1f, (float) h);
                if (editDragKind == 1) {
                    float rw = startR - startL;
                    float rh = startB - startT;
                    float nl = Math.max(0f, Math.min(1f - rw, startL + dnx));
                    float nt = Math.max(0f, Math.min(1f - rh, startT + dny));
                    layout.gestureRectLeft = nl;
                    layout.gestureRectTop = nt;
                    layout.gestureRectRight = nl + rw;
                    layout.gestureRectBottom = nt + rh;
                } else {
                    float minS = VoiceOverlayLayout.MIN_GESTURE_RECT_SIZE;
                    layout.gestureRectRight = Math.max(startL + minS, Math.min(1f, startR + dnx));
                    layout.gestureRectBottom = Math.max(startT + minS, Math.min(1f, startB + dny));
                }
                layout.clampGestureRect();
                invalidate();
                if (onRectEdited != null) onRectEdited.run();
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                boolean was = editDragKind != 0;
                editDragKind = 0;
                editDownEventTime = Long.MIN_VALUE;
                return was;
            }
            return editDragKind != 0;
        }

        private boolean handleGestureTouch(MotionEvent ev, int w, int h) {
            if (listener == null) return false;
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (tracking && downEventTime == ev.getEventTime()) {
                    intercepted = true;
                    return true;
                }
                if (!tryBeginGestureTracking(ev, w, h)) {
                    return false;
                }
                intercepted = true;
                return true;
            }
            if (act == MotionEvent.ACTION_POINTER_DOWN) {
                handler.removeCallbacks(longPressRunnable);
                hidePillImmediate();
                multiTouchAborted = true;
                tracking = false;
                dragging = false;
                intercepted = false;
                armedDir = DIR_NONE;
                armedAction = VoiceOverlayLayout.GEST_NONE;
                return true;
            }
            if (act == MotionEvent.ACTION_MOVE) {
                if (!tracking || multiTouchAborted || longPressFired) return tracking;
                if (busyCheck != null && busyCheck.isBusy()) {
                    cancelActiveGesture();
                    return true;
                }
                if (ev.findPointerIndex(activePointerId) < 0) {
                    cancelActiveGesture();
                    return true;
                }
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) >= touchSlop) {
                    dragging = true;
                    handler.removeCallbacks(longPressRunnable);
                }
                if (dragging) {
                    updateDragState(dx, dy, w);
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
            return tracking;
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
            showArmedPill(DIR_LONG_PRESS, lpAct);
            handler.postDelayed(hidePillRunnable, 420L);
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

        private void showArmedPill(int dir, String actionId) {
            handler.removeCallbacks(hidePillRunnable);
            stylePill(pillTv, pal, d, actionId);
            int w = getWidth();
            if (w > 0) {
                pillTv.setMaxWidth(Math.max(Math.round(120f * d), w - Math.round(16f * d)));
            }
            pillTv.setText(formatPillLabel(dir, actionId));
            pillTv.bringToFront();
            pillTv.setVisibility(View.VISIBLE);
            pillTv.setAlpha(0.96f);
        }

        private void hidePillImmediate() {
            handler.removeCallbacks(hidePillRunnable);
            pillTv.setVisibility(View.GONE);
        }

        private void cancelActiveGesture() {
            handler.removeCallbacks(longPressRunnable);
            hidePillImmediate();
            resetState();
        }

        private void resetState() {
            intercepted = false;
            tracking = false;
            dragging = false;
            longPressFired = false;
            multiTouchAborted = false;
            activePointerId = MotionEvent.INVALID_POINTER_ID;
            downEventTime = Long.MIN_VALUE;
            armedDir = DIR_NONE;
            armedAction = VoiceOverlayLayout.GEST_NONE;
        }
    }
}
