// Adapted from gusruben/swiftkey-mods, GPL-3.0. See THIRD_PARTY_NOTICES.md.
package app.morphe.extension.swiftkey.mods.visual;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Draws a rainbow ring that starts on the edge of a pressed key and grows outwards
 * while it thins away.
 * <p>
 * High-FPS architecture:
 * <ul>
 *   <li>Full-opacity rings render in the shared under-key layer ({@link KeysCafeEffects}) behind
 *       the keys — keycaps occlude the rings pixel-perfectly with ZERO {@code clipOutPath} masks
 *       and ZERO full-keyboard 45-key re-measurement scans on Shift or layout switches.</li>
 *   <li>When over-keys glow is enabled ({@code rippleOverKeysAlpha > 0}) and Liquid Glass is off,
 *       a lightweight {@link RippleTopView} hosted on {@code KeyboardFrame.getOverlay()} draws
 *       the faint translucent pass with ZERO {@code clipPath} masks and its own HWUI RenderNode.</li>
 *   <li>On Android 13+ (API 33+), an AGSL {@link RuntimeShader} draws the analytic SDF rounded-rect
 *       rainbow ring in a single {@code canvas.drawRect} — zero {@code Path} tessellation and zero
 *       per-frame native {@code SweepGradient} rebuilds. Android 8–12 falls back to fast
 *       {@code canvas.drawRoundRect} (or {@code Path} for asymmetric corners).</li>
 *   <li>Zero per-tap heap allocations via a pre-allocated {@link RippleSlot} pool.</li>
 * </ul>
 * Everything runs on the UI thread.
 */
@SuppressWarnings("unused")
public final class KeyPressRipple {
    /**
     * Added to the keyboard view class (and so every key layout view) by the patch.
     * Keys are the app's own objects, passed through untyped.
     */
    public interface KeyboardView {
        /** Every key of the layout, in the order the view draws them. */
        List<?> patch_getRippleKeys();

        /** The key's drawable for the current theme (cached by the app). */
        Drawable patch_getRippleKeyDrawable(Object key);

        /** The key's area, normalised to the keyboard view (0 to 1). */
        RectF patch_getRippleKeyArea(Object key);

        /** The key's area minus the theme's background inset, normalised. */
        RectF patch_getRippleKeyBackground(Object key);
    }

    private static final String TAG = "KeyPressRipple";

    /** Patched to return true by KeyPressRipplePatch when the Morphe patch is enabled. */
    public static boolean isPatchEnabled() {
        return false;
    }

    // The main keyboard view is a direct child of this. The long-press popup is not, so it gets no ripples.
    private static final String KEYBOARD_FRAME_CLASS = "com.touchtype.keyboard.view.frames.KeyboardFrame";

    private static final float DENSITY = Resources.getSystem().getDisplayMetrics().density;

    private static final long DURATION_MS = 350L;
    private static final float GROW_PX = 10f * DENSITY;
    private static final float START_STROKE_PX = 3f * DENSITY;
    private static final float FALLBACK_RADIUS_PX = 6f * DENSITY;

    // Time for the rainbow to turn once around the key. Tied to the clock so all rings turn together.
    private static final long SPIN_MS = 1400L;
    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final int MAX_RIPPLES = 12;

    // A closed hue wheel for the fallback SweepGradient (first and last colour match, so there is no seam).
    private static final int[] RAINBOW = new int[7];

    static {
        float[] hsv = {0f, 0.7f, 1f};
        for (int i = 0; i < RAINBOW.length; i++) {
            hsv[0] = (i * 60f) % 360f;
            RAINBOW[i] = Color.HSVToColor(hsv);
        }
    }

    // Analytic SDF rounded-rect rainbow ring shader (Android 13+ hardware accelerated).
    private static final String RING_AGSL = ""
            + "uniform float2 center;\n"
            + "uniform float2 halfSize;\n"
            + "uniform float radius;\n"
            + "uniform float halfStroke;\n"
            + "uniform float spinRad;\n"
            + "uniform float alpha;\n"
            + "float sdRoundBox(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "half3 hueToRgb(float h) {\n"
            + "  float3 k = abs(fract(float3(h) + float3(0.0, 0.6666667, 0.3333333)) * 6.0 - 3.0);\n"
            + "  float3 rgb = clamp(k - 1.0, 0.0, 1.0);\n"
            + "  return half3(mix(float3(1.0), rgb, 0.7));\n"
            + "}\n"
            + "half4 main(float2 fragCoord) {\n"
            + "  float2 p = fragCoord - center;\n"
            + "  float d = abs(sdRoundBox(p, halfSize, radius)) - halfStroke;\n"
            + "  float cov = 1.0 - smoothstep(-0.65, 0.65, d);\n"
            + "  if (cov <= 0.0) return half4(0.0);\n"
            + "  float ang = atan(p.y, p.x) - spinRad;\n"
            + "  float hue = fract(ang * 0.15915494);\n"
            + "  half a = half(cov * alpha);\n"
            + "  return half4(hueToRgb(hue) * a, a);\n"
            + "}\n";

    private static volatile boolean agslBroken = false;
    private static RuntimeShader agslRingShader;
    private static final Paint agslPaint = new Paint();

    // Fallback painter for Android 8-12 or asymmetric-corner keys.
    private static final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final SweepGradient fallbackShader = new SweepGradient(0f, 0f, RAINBOW, null);
    private static final Matrix fallbackMatrix = new Matrix();
    private static final Path fallbackPath = new Path();
    private static final RectF scratchRingRect = new RectF();
    private static final float[] scratchRingRadii = new float[8];

    static {
        fallbackPaint.setStyle(Paint.Style.STROKE);
    }

    // Set by onResolveKey when the event is a new pointer going down, read by onKeyResolved.
    private static boolean pendingDown;
    private static long pendingTime;
    private static int pendingPointerId;

    // The main keyboard can resolve a pointer more than once per event; ripple only once.
    private static long lastRippleTime = -1L;
    private static int lastRipplePointerId = -1;

    private static WeakReference<ViewGroup> frameRef = new WeakReference<>(null);
    private static WeakReference<RippleTopView> topViewRef = new WeakReference<>(null);

    private static final int MEASURE_NONE = 0;
    private static final int MEASURE_HIDDEN = 1;
    // Visible, measured from where the key last drew.
    private static final int MEASURE_DRAWN = 2;
    // Visible, measured from the layout because the key's current drawable hasn't drawn yet.
    private static final int MEASURE_LAYOUT = 3;

    // Zero-allocation scratch buffers for single-key measurement (UI thread only).
    private static final RectF scratchKeyRect = new RectF();
    private static final float[] scratchKeyRadii = new float[8];
    private static final RectF scratchAreaPx = new RectF();
    private static final RectF scratchLayoutBg = new RectF();

    // Fixed pre-allocated slot pool (zero per-tap object allocations).
    private static final class RippleSlot {
        boolean active;
        float left, top, right, bottom;
        float centerX, centerY;
        final float[] radii = new float[8];
        boolean uniformRadii;
        long start;

        void set(RectF rect, float[] r, long startMs) {
            this.active = true;
            this.left = rect.left;
            this.top = rect.top;
            this.right = rect.right;
            this.bottom = rect.bottom;
            this.centerX = rect.centerX();
            this.centerY = rect.centerY();
            System.arraycopy(r, 0, this.radii, 0, 8);
            float r0 = r[0];
            this.uniformRadii = Math.abs(r[1] - r0) < 0.25f
                    && Math.abs(r[2] - r0) < 0.25f && Math.abs(r[3] - r0) < 0.25f
                    && Math.abs(r[4] - r0) < 0.25f && Math.abs(r[5] - r0) < 0.25f
                    && Math.abs(r[6] - r0) < 0.25f && Math.abs(r[7] - r0) < 0.25f;
            this.start = startMs;
        }
    }

    private static final RippleSlot[] SLOTS = new RippleSlot[MAX_RIPPLES];
    private static int activeCount = 0;

    static {
        for (int i = 0; i < MAX_RIPPLES; i++) {
            SLOTS[i] = new RippleSlot();
        }
    }

    /**
     * Injected at the start of the key-for-pointer method. Runs for every pointer of every
     * touch event, so it only checks the action.
     *
     * @param event        The MotionEvent being handled.
     * @param pointerIndex Index of the pointer whose key is being resolved.
     */
    public static void onResolveKey(Object event, int pointerIndex) {
        pendingDown = false;
        if (!(event instanceof MotionEvent)) return;

        MotionEvent motionEvent = (MotionEvent) event;
        int action = motionEvent.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_POINTER_DOWN) return;
        if (pointerIndex != motionEvent.getActionIndex()) return;

        pendingDown = true;
        pendingTime = motionEvent.getEventTime();
        pendingPointerId = motionEvent.getPointerId(pointerIndex);
    }

    /**
     * Injected before every return of the key-for-pointer method.
     *
     * @param view The keyboard view the key belongs to.
     * @param key  The resolved key, or null when the pointer is not on a key.
     */
    public static void onKeyResolved(View view, Object key) {
        boolean ripple = ModSettings.keyRipple();
        boolean glass = GlassPress.wanted();
        if (!ripple && !glass) return;
        if (!pendingDown) return;
        pendingDown = false;
        if (key == null) return;
        if (pendingTime == lastRippleTime && pendingPointerId == lastRipplePointerId) return;

        try {
            ViewParent parent = view != null ? view.getParent() : null;
            if (parent == null || !KEYBOARD_FRAME_CLASS.equals(parent.getClass().getName())) return;
            if (!(view instanceof KeyboardView)) return;

            int width = view.getWidth();
            int height = view.getHeight();
            ViewGroup frame = (ViewGroup) parent;
            if (width <= 0 || height <= 0 || frame.getWidth() <= 0 || frame.getHeight() <= 0) return;

            float originX = view.getX();
            float originY = view.getY();
            if (view instanceof ViewGroup && ((ViewGroup) view).getChildCount() > 0) {
                originX += view.getPaddingLeft();
                originY += view.getPaddingTop();
            }

            // Single measurement shared by both GlassPress and KeyPressRipple.
            int source = measureKey((KeyboardView) view, key, width, height, originX, originY,
                    scratchKeyRect, scratchKeyRadii);
            if (source == MEASURE_NONE) return;

            if (glass && source != MEASURE_HIDDEN) {
                GlassPress.start(frame, scratchKeyRect, scratchKeyRadii);
            }
            if (ripple) {
                enqueueRipple(frame, scratchKeyRect, scratchKeyRadii);
            }
            lastRippleTime = pendingTime;
            lastRipplePointerId = pendingPointerId;
        } catch (Throwable t) {
            Log.e(TAG, "Could not start the key press ripple", t);
        }
    }

    /**
     * A ripple for a touch SwiftKey never sees (two-thumb mode routes letter keys to Nintype).
     * Respects the Key press ripple switch.
     */
    public static void rippleKey(View view, Object key) {
        if (!ModSettings.keyRipple() || key == null || view == null) return;
        try {
            ViewParent parent = view.getParent();
            if (parent == null || !KEYBOARD_FRAME_CLASS.equals(parent.getClass().getName())) return;
            if (!(view instanceof KeyboardView)) return;

            int width = view.getWidth();
            int height = view.getHeight();
            ViewGroup frame = (ViewGroup) parent;
            if (width <= 0 || height <= 0 || frame.getWidth() <= 0 || frame.getHeight() <= 0) return;

            float originX = view.getX();
            float originY = view.getY();
            if (view instanceof ViewGroup && ((ViewGroup) view).getChildCount() > 0) {
                originX += view.getPaddingLeft();
                originY += view.getPaddingTop();
            }

            int source = measureKey((KeyboardView) view, key, width, height, originX, originY,
                    scratchKeyRect, scratchKeyRadii);
            if (source == MEASURE_NONE) return;
            enqueueRipple(frame, scratchKeyRect, scratchKeyRadii);
        } catch (Throwable t) {
            Log.e(TAG, "Could not start the key press ripple", t);
        }
    }

    private static void enqueueRipple(ViewGroup frame, RectF rect, float[] radii) {
        long now = SystemClock.uptimeMillis();
        // Find a free slot or recycle the oldest active slot (zero allocations).
        RippleSlot target = null;
        long oldestStart = Long.MAX_VALUE;
        for (int i = 0; i < MAX_RIPPLES; i++) {
            RippleSlot s = SLOTS[i];
            if (!s.active || (now - s.start) >= DURATION_MS) {
                if (s.active) {
                    s.active = false;
                    activeCount = Math.max(0, activeCount - 1);
                }
                target = s;
                break;
            }
            if (s.start < oldestStart) {
                oldestStart = s.start;
                target = s;
            }
        }
        if (target == null) return;
        if (!target.active) activeCount++;
        target.set(rect, radii, now);

        // 1. Schedule under-key full-opacity pass inside the shared underlay view.
        KeysCafeEffects.scheduleRippleUnderlay(frame);

        // 2. Schedule faint over-key glow pass ONLY when over-keys opacity > 0 and Liquid Glass is off.
        if (needsTopPass()) {
            RippleTopView topView = ensureTopView(frame);
            if (topView != null) topView.scheduleFrame();
        } else {
            detachTopViewIfPresent();
        }
    }

    static boolean hasActiveRipples() {
        return activeCount > 0 && ModSettings.keyRipple();
    }

    private static boolean needsTopPass() {
        return ModSettings.rippleOverKeysAlpha() > 0 && !KeyDrawHook.liquidGlassActive();
    }

    /**
     * Draws active full-opacity rings inside {@link KeysCafeEffects}'s shared underlay view
     * (strictly underneath the keys — zero {@code clipOutPath} masks).
     *
     * @return {@code true} if any ripples remain active and need another VSYNC frame.
     */
    static boolean drawUnderlay(Canvas canvas, long now) {
        if (activeCount <= 0 || !ModSettings.keyRipple()) {
            clearSlots();
            return false;
        }
        boolean topPass = needsTopPass();
        float overRatio = topPass ? (ModSettings.rippleOverKeysAlpha() / 255f) : 0f;
        return drawAllRings(canvas, now, false, overRatio);
    }

    private static void clearSlots() {
        for (int i = 0; i < MAX_RIPPLES; i++) {
            SLOTS[i].active = false;
        }
        activeCount = 0;
    }

    private static boolean drawAllRings(Canvas canvas, long now, boolean isTopPass, float overRatio) {
        float spinDeg = (now % SPIN_MS) * 360f / SPIN_MS;
        float spinRad = (now % SPIN_MS) * TWO_PI / SPIN_MS;
        int remaining = 0;

        for (int i = 0; i < MAX_RIPPLES; i++) {
            RippleSlot s = SLOTS[i];
            if (!s.active) continue;
            float progress = (now - s.start) / (float) DURATION_MS;
            if (progress >= 1f) {
                s.active = false;
                continue;
            }
            if (progress < 0f) progress = 0f;
            remaining++;
            drawSingleRing(canvas, s, progress, spinDeg, spinRad, isTopPass, overRatio);
        }
        activeCount = remaining;
        return remaining > 0;
    }

    private static void drawSingleRing(
            Canvas canvas, RippleSlot s, float progress, float spinDeg, float spinRad,
            boolean isTopPass, float overRatio) {
        float inverse = 1f - progress;
        float eased = 1f - inverse * inverse * inverse; // Ease-out cubic.

        float stroke = START_STROKE_PX * inverse;
        if (stroke < 0.5f) return;

        float baseAlpha = Math.min(1f, stroke);
        float alpha;
        if (isTopPass) {
            alpha = baseAlpha * overRatio;
        } else if (overRatio > 0f) {
            // Exact Porter-Duff SRC_OVER compensation so underlay + over-keys pass in gaps
            // composites to exact baseAlpha: over + under * (1 - over) == baseAlpha.
            float over = baseAlpha * overRatio;
            alpha = over >= 0.999f ? 1f : (baseAlpha - over) / (1f - over);
        } else {
            alpha = baseAlpha;
        }
        if (alpha <= 0.004f) return;

        float offset = GROW_PX * eased + stroke * 0.5f;
        scratchRingRect.set(s.left - offset, s.top - offset, s.right + offset, s.bottom + offset);

        // Fast path (Android 13+ hardware accelerated, uniform corner radius):
        // Single AGSL RuntimeShader drawRect — zero Path, zero SweepGradient rebuilds.
        if (s.uniformRadii && Build.VERSION.SDK_INT >= 33 && !agslBroken && canvas.isHardwareAccelerated()) {
            if (drawRingAgsl(canvas, s, offset, stroke, spinRad, alpha)) {
                return;
            }
        }

        // Fallback (Android 8-12 or asymmetric corners): drawRoundRect fast-path or Path.
        fallbackMatrix.setRotate(spinDeg);
        fallbackMatrix.postTranslate(s.centerX, s.centerY);
        fallbackShader.setLocalMatrix(fallbackMatrix);
        fallbackPaint.setShader(fallbackShader);
        fallbackPaint.setStrokeWidth(stroke);
        fallbackPaint.setAlpha(Math.max(0, Math.min(255, Math.round(alpha * 255f))));

        if (s.uniformRadii) {
            float r = s.radii[0] + offset;
            canvas.drawRoundRect(scratchRingRect, r, r, fallbackPaint);
        } else {
            for (int j = 0; j < 8; j++) scratchRingRadii[j] = s.radii[j] + offset;
            fallbackPath.reset();
            fallbackPath.addRoundRect(scratchRingRect, scratchRingRadii, Path.Direction.CW);
            canvas.drawPath(fallbackPath, fallbackPaint);
        }
    }

    private static boolean drawRingAgsl(
            Canvas canvas, RippleSlot s, float offset, float stroke, float spinRad, float alpha) {
        try {
            if (agslRingShader == null) {
                agslRingShader = new RuntimeShader(RING_AGSL);
            }
            float hw = scratchRingRect.width() * 0.5f;
            float hh = scratchRingRect.height() * 0.5f;
            float r = Math.min(s.radii[0] + offset, Math.min(hw, hh));
            float halfStroke = stroke * 0.5f;

            agslRingShader.setFloatUniform("center", s.centerX, s.centerY);
            agslRingShader.setFloatUniform("halfSize", hw, hh);
            agslRingShader.setFloatUniform("radius", r);
            agslRingShader.setFloatUniform("halfStroke", halfStroke);
            agslRingShader.setFloatUniform("spinRad", spinRad);
            agslRingShader.setFloatUniform("alpha", alpha);

            float pad = halfStroke + 1.5f;
            agslPaint.setShader(agslRingShader);
            canvas.drawRect(
                    scratchRingRect.left - pad,
                    scratchRingRect.top - pad,
                    scratchRingRect.right + pad,
                    scratchRingRect.bottom + pad,
                    agslPaint);
            agslPaint.setShader(null);
            return true;
        } catch (Throwable t) {
            agslBroken = true;
            agslPaint.setShader(null);
            Log.e(TAG, "AGSL KeyPressRipple shader failed; falling back to Canvas", t);
            return false;
        }
    }

    /**
     * Finds the key's visible background, in KeyboardFrame coordinates, and its corner radii.
     * Zero heap allocations — writes directly into {@code outRect} and {@code outRadii}.
     *
     * @return {@link #MEASURE_NONE} if the key has no usable size, else whether its background is visible.
     */
    private static int measureKey(KeyboardView keyboard, Object key, int width, int height,
                                  float originX, float originY, RectF outRect, float[] outRadii) {
        RectF area = keyboard.patch_getRippleKeyArea(key);
        if (area == null) return MEASURE_NONE;

        scratchAreaPx.set(originX + area.left * width, originY + area.top * height,
                originX + area.right * width, originY + area.bottom * height);
        if (scratchAreaPx.width() < 1f || scratchAreaPx.height() < 1f) return MEASURE_NONE;

        RectF layoutBackground = null;
        RectF background = keyboard.patch_getRippleKeyBackground(key);
        if (background != null) {
            scratchLayoutBg.set(originX + background.left * width, originY + background.top * height,
                    originX + background.right * width, originY + background.bottom * height);
            layoutBackground = scratchLayoutBg;
        }

        Drawable drawable = keyboard.patch_getRippleKeyDrawable(key);
        int flags = KeyDrawHook.visibleBackground(drawable, scratchAreaPx, layoutBackground, FALLBACK_RADIUS_PX,
                outRect, outRadii);
        if (outRect.width() < 1f || outRect.height() < 1f) return MEASURE_NONE;
        if ((flags & KeyDrawHook.VISIBLE) == 0) return MEASURE_HIDDEN;
        return (flags & KeyDrawHook.FROM_DRAW) != 0 ? MEASURE_DRAWN : MEASURE_LAYOUT;
    }

    private static RippleTopView ensureTopView(ViewGroup frame) {
        RippleTopView topView = topViewRef.get();
        ViewGroup prevFrame = frameRef.get();
        if (topView == null || prevFrame != frame || topView.getParent() == null) {
            if (topView != null && prevFrame != null) {
                try {
                    prevFrame.getOverlay().remove(topView);
                } catch (Throwable ignored) {}
            }
            topView = new RippleTopView(frame.getContext());
            topView.setClickable(false);
            topView.setFocusable(false);
            topView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.getOverlay().add(topView);
            topViewRef = new WeakReference<>(topView);
            frameRef = new WeakReference<>(frame);
        }
        int fw = frame.getWidth();
        int fh = frame.getHeight();
        if (fw > 0 && fh > 0 && (topView.getWidth() != fw || topView.getHeight() != fh)) {
            topView.measure(
                    View.MeasureSpec.makeMeasureSpec(fw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(fh, View.MeasureSpec.EXACTLY));
            topView.layout(0, 0, fw, fh);
        }
        return topView;
    }

    private static void detachTopViewIfPresent() {
        RippleTopView topView = topViewRef.get();
        ViewGroup prevFrame = frameRef.get();
        if (topView != null) {
            topView.stop();
            if (prevFrame != null) {
                try {
                    prevFrame.getOverlay().remove(topView);
                } catch (Throwable ignored) {}
            }
            topViewRef.clear();
            frameRef.clear();
        }
    }

    /**
     * Lightweight View hosted on {@code KeyboardFrame.getOverlay()} solely for the optional
     * faint over-keys glow pass (zero {@code clipPath} masks, independent HWUI RenderNode).
     */
    private static final class RippleTopView extends View {
        private boolean frameScheduled;
        private final Runnable frameTick = new Runnable() {
            @Override
            public void run() {
                frameScheduled = false;
                invalidate();
            }
        };

        RippleTopView(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        void scheduleFrame() {
            if (!frameScheduled) {
                frameScheduled = true;
                postOnAnimation(frameTick);
            }
        }

        void stop() {
            removeCallbacks(frameTick);
            frameScheduled = false;
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (activeCount <= 0 || !ModSettings.keyRipple() || !needsTopPass()) {
                return;
            }
            long now = SystemClock.uptimeMillis();
            float overRatio = ModSettings.rippleOverKeysAlpha() / 255f;
            if (drawAllRings(canvas, now, true, overRatio)) {
                scheduleFrame();
            }
        }
    }
}
