package app.morphe.extension.swiftkey.mods.input;

import android.graphics.Insets;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;
import java.lang.ref.WeakReference;

/**
 * Guards horizontal spacebar swipes against accidental diagonal upward drags and
 * applies a configurable horizontal travel threshold before SwiftKey sees the drag.
 *
 * <p>Anchored strictly to {@code KeyboardFrame}'s bottom row (excluding toolbar, candidate strip,
 * and system navigation bar) so Flow swipes starting on the bottom letter row (ZXCV) are never
 * intercepted. When an upward drag on the spacebar is locked out, a synthetic {@code ACTION_CANCEL}
 * is dispatched immediately so SwiftKey's long-press timer never fires.</p>
 */
@SuppressWarnings("unused")
public final class SpacebarSwipeGuard {
    private static final float SPACEBAR_LEFT_RATIO = 0.28f;
    private static final float SPACEBAR_RIGHT_RATIO = 0.68f;
    private static final float SPACEBAR_MAX_HEIGHT_DP = 54f;
    private static final float SPACEBAR_MAX_HEIGHT_RATIO = 0.19f;
    private static final float FALLBACK_MAX_HEIGHT_DP = 48f;
    private static final float FALLBACK_MAX_HEIGHT_RATIO = 0.15f;
    private static final float SLOP_DP = 10f;

    private static boolean trackingSpacebar;
    private static int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private static float downX;
    private static float downY;
    private static float spaceWidth;
    private static boolean verticalLocked;
    private static boolean cancelDispatched;
    private static boolean angleHorizontalLocked;
    private static boolean horizontalUnlocked;
    private static final int[] locBuf = new int[2];
    private static int[] cachedFrameIds;
    private static WeakReference<View> cachedInputAreaRef = new WeakReference<>(null);
    private static WeakReference<View> cachedKeyFrameRef = new WeakReference<>(null);
    private static int cachedDecorHash;

    private SpacebarSwipeGuard() {
    }

    static boolean isPointInSpacebar(
            float relX, float relY, int width, float kbdBottom, float density, boolean fromKeyFrame) {
        if (width <= 0 || kbdBottom <= 0f) return false;
        float d = Math.max(0.5f, density);
        float maxH = fromKeyFrame
                ? Math.min(SPACEBAR_MAX_HEIGHT_DP * d, kbdBottom * SPACEBAR_MAX_HEIGHT_RATIO)
                : Math.min(FALLBACK_MAX_HEIGHT_DP * d, kbdBottom * FALLBACK_MAX_HEIGHT_RATIO);
        float spaceTop = Math.max(0f, kbdBottom - maxH);
        boolean inBottom = relY >= spaceTop && relY <= kbdBottom;
        boolean inCenter = relX >= width * SPACEBAR_LEFT_RATIO && relX <= width * SPACEBAR_RIGHT_RATIO;
        return inBottom && inCenter;
    }

    /**
     * Returns {@code true} when the motion event should be filtered out before SwiftKey
     * processes it (e.g. diagonal upward drag with angle-lock enabled, or horizontal drag
     * below the configured spacebar swipe threshold).
     */
    public static boolean shouldFilterTouch(InputMethodService ims, Window win, MotionEvent ev) {
        if (ev == null || win == null) return false;

        boolean angleLock = ModSettings.spaceSwipeAngleLock();
        int thresholdPct = ModSettings.spaceSwipeThresholdPercent();
        if (!angleLock && thresholdPct == ModSettings.SPACE_SWIPE_THRESHOLD_DEFAULT) {
            if (trackingSpacebar) reset();
            return false;
        }

        int action = ev.getActionMasked();
        float density = ims != null ? ims.getResources().getDisplayMetrics().density : 2.75f;

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                reset();
                View decor = win.getDecorView();
                if (decor == null) return false;
                int dHash = System.identityHashCode(decor);
                View inputArea = (dHash == cachedDecorHash) ? cachedInputAreaRef.get() : null;
                if (inputArea == null || !inputArea.isAttachedToWindow()) {
                    inputArea = decor.findViewById(android.R.id.inputArea);
                    if (inputArea == null) inputArea = decor;
                    cachedDecorHash = dHash;
                    cachedInputAreaRef = new WeakReference<>(inputArea);
                    cachedKeyFrameRef = new WeakReference<>(null);
                }

                View keyFrame = cachedKeyFrameRef.get();
                if (keyFrame == null || !keyFrame.isAttachedToWindow()
                        || keyFrame.getVisibility() != View.VISIBLE
                        || keyFrame.getWidth() <= 0 || keyFrame.getHeight() <= 0) {
                    keyFrame = findKeyboardFrame(ims, inputArea);
                    cachedKeyFrameRef = new WeakReference<>(keyFrame);
                }
                View target = keyFrame != null ? keyFrame : inputArea;
                int w = target.getWidth();
                int h = target.getHeight();
                if (w <= 0 || h <= 0) return false;

                target.getLocationOnScreen(locBuf);
                float relX = ev.getRawX() - locBuf[0];
                float relY = ev.getRawY() - locBuf[1];
                int bottomInset = keyFrame != null
                        ? keyFrame.getPaddingBottom()
                        : resolveBottomInset(inputArea);
                float kbdBottom = Math.max(0f, h - bottomInset);

                if (isPointInSpacebar(relX, relY, w, kbdBottom, density, keyFrame != null)) {
                    trackingSpacebar = true;
                    activePointerId = ev.getPointerId(0);
                    downX = ev.getRawX();
                    downY = ev.getRawY();
                    spaceWidth = Math.max(1f, w * (SPACEBAR_RIGHT_RATIO - SPACEBAR_LEFT_RATIO));
                }
                return false;
            }

            case MotionEvent.ACTION_POINTER_DOWN: {
                // Multi-touch fast typing (e.g. thumb lifting off spacebar while other thumb hits a letter):
                // never stall subsequent pointers unless pointer 0 was already cancelled.
                if (trackingSpacebar && !verticalLocked) {
                    reset();
                }
                return false;
            }

            case MotionEvent.ACTION_MOVE: {
                if (!trackingSpacebar) return false;
                if (verticalLocked) {
                    return true;
                }
                int pointerIndex = ev.findPointerIndex(activePointerId);
                if (pointerIndex < 0) {
                    reset();
                    return false;
                }

                float dx = ev.getRawX() - downX;
                float dy = ev.getRawY() - downY;
                float absDx = Math.abs(dx);
                float absDy = Math.abs(dy);
                float slopPx = SLOP_DP * density;

                if (angleLock) {
                    if (!angleHorizontalLocked && (absDx > slopPx || absDy > slopPx)) {
                        if (dy < 0f && absDy > absDx) {
                            verticalLocked = true;
                            dispatchCancelOnce(win, ev);
                            return true;
                        } else if (absDx >= absDy) {
                            angleHorizontalLocked = true;
                        } else {
                            // Downward drag (e.g. TextEditOverlay): stop tracking spacebar swipe cleanly.
                            reset();
                            return false;
                        }
                    }
                }

                if (thresholdPct != ModSettings.SPACE_SWIPE_THRESHOLD_DEFAULT && !horizontalUnlocked) {
                    float requiredDx = spaceWidth * (thresholdPct / 100f);
                    if (absDx >= requiredDx) {
                        horizontalUnlocked = true;
                    } else if (absDx > slopPx) {
                        return true;
                    }
                }
                return false;
            }

            case MotionEvent.ACTION_POINTER_UP: {
                if (trackingSpacebar && ev.getPointerId(ev.getActionIndex()) == activePointerId) {
                    boolean swallow = verticalLocked && cancelDispatched;
                    reset();
                    return swallow;
                }
                return false;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean swallow = trackingSpacebar && verticalLocked && cancelDispatched
                        && action == MotionEvent.ACTION_UP;
                if (trackingSpacebar) reset();
                return swallow;
            }

            default:
                return false;
        }
    }

    private static void dispatchCancelOnce(Window win, MotionEvent source) {
        if (cancelDispatched || win == null || source == null) return;
        cancelDispatched = true;
        MotionEvent cancel = MotionEvent.obtain(source);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        try {
            win.superDispatchTouchEvent(cancel);
        } catch (Throwable ignored) {
        } finally {
            cancel.recycle();
        }
    }

    private static View findKeyboardFrame(InputMethodService ims, View inputArea) {
        if (ims == null || inputArea == null) return null;
        int[] ids = cachedFrameIds;
        if (ids == null) {
            String pkg = ims.getPackageName();
            String[] candidates = {"keyboard_frame", "keyboard_frame_keyboard_view", "keyboard_frame_flow_view"};
            ids = new int[candidates.length];
            for (int i = 0; i < candidates.length; i++) {
                try {
                    ids[i] = ims.getResources().getIdentifier(candidates[i], "id", pkg);
                } catch (Throwable ignored) {
                }
            }
            cachedFrameIds = ids;
        }
        for (int id : ids) {
            if (id != 0) {
                View v = inputArea.findViewById(id);
                if (v != null && v.getVisibility() == View.VISIBLE && v.getHeight() > 0 && v.getWidth() > 0) {
                    return v;
                }
            }
        }
        return null;
    }

    private static int resolveBottomInset(View view) {
        int inset = view.getPaddingBottom();
        try {
            WindowInsets wi = view.getRootWindowInsets();
            if (wi != null) {
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets nav = wi.getInsets(WindowInsets.Type.navigationBars());
                    inset = Math.max(inset, nav.bottom);
                } else {
                    inset = Math.max(inset, wi.getStableInsetBottom());
                }
            }
        } catch (Throwable ignored) {
        }
        return inset;
    }

    static void resetForTest() {
        reset();
    }

    private static void reset() {
        trackingSpacebar = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        verticalLocked = false;
        cancelDispatched = false;
        angleHorizontalLocked = false;
        horizontalUnlocked = false;
    }
}
