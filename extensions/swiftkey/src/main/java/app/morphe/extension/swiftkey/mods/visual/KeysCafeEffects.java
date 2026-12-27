package app.morphe.extension.swiftkey.mods.visual;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Keys Cafe inspired pass-through touch & swipe effects for SwiftKey.
 * <ul>
 *   <li>{@link #EFFECT_NEON_GLOW} renders on an {@link UnderKeyBackgroundDrawable} attached to
 *       the keyboard container's background — strictly UNDERNEATH the key grid so light blooms
 *       through key gaps and translucent Liquid Glass keycaps without fogging key labels.</li>
 *   <li>Particle/stroke effects ({@link #EFFECT_SPARKS}, {@link #EFFECT_RIPPLE},
 *       {@link #EFFECT_BUBBLES}, {@link #EFFECT_COMET}) draw on {@code android.R.id.inputArea}'s
 *       {@link android.view.ViewGroupOverlay} so touches always pass cleanly into SwiftKey.</li>
 * </ul>
 */
@SuppressWarnings("unused")
public final class KeysCafeEffects {
    public static final String EFFECT_SPARKS = "SPARKS";
    public static final String EFFECT_RIPPLE = "RIPPLE";
    public static final String EFFECT_BUBBLES = "BUBBLES";
    public static final String EFFECT_COMET = "COMET";
    public static final String EFFECT_NEON_GLOW = "NEON_GLOW";
    public static final String EFFECT_WATERCOLOR_WAVE = "WATERCOLOR_WAVE";
    public static final String EFFECT_COLOR_SWEEP = "COLOR_SWEEP";

    public static final String PALETTE_NEON = "NEON";
    public static final String PALETTE_PASTEL = "PASTEL";
    public static final String PALETTE_TUFI = "TUFI";
    public static final String PALETTE_MONOCHROME = "MONOCHROME";
    public static final String PALETTE_MATERIAL = "MATERIAL";

    private static float density() {
        Resources res = Resources.getSystem();
        return (res != null && res.getDisplayMetrics() != null) ? res.getDisplayMetrics().density : 1f;
    }
    private static final int MAX_BURSTS = 18;
    private static final int MAX_UNDER_BURSTS = 24;
    private static final int MAX_TRAIL_POINTS = 28;
    private static final long TRAIL_LIFE_MS = 320L;
    private static final long TAP_TINT_HOLD_MS = 520L;
    private static final int[] PALETTE = {
            0xFF22D3EE, 0xFF34D399, 0xFF2DD4BF, 0xFFA78BFA, 0xFFF472B6, 0xFF38BDF8, 0xFFFB7185
    };
    private static final int[] PASTEL_COLORS = {
            0xFF93C5FD, 0xFFA7F3D0, 0xFFC4B5FD, 0xFFFBCFE8, 0xFFFDE68A, 0xFFBAE6FD
    };
    private static final int[] TUFI_COLORS = {
            0xFFA855F7, 0xFF8B5CF6, 0xFFC084FC, 0xFF6366F1, 0xFFE879F9, 0xFF7C3AED
    };
    private static final int[] MONO_COLORS = {
            0xFFFFFFFF, 0xFFE2E8F0, 0xFFCBD5E1, 0xFFF8FAFC
    };

    private static int pickPaletteColor(android.content.Context ctx, int step) {
        String p = ModSettings.keysCafePalette();
        if (PALETTE_PASTEL.equals(p)) return PASTEL_COLORS[step % PASTEL_COLORS.length];
        if (PALETTE_TUFI.equals(p)) return TUFI_COLORS[step % TUFI_COLORS.length];
        if (PALETTE_MONOCHROME.equals(p)) return MONO_COLORS[step % MONO_COLORS.length];
        if (PALETTE_MATERIAL.equals(p) && ctx != null && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                int[] ids = {
                        android.R.color.system_accent1_300,
                        android.R.color.system_accent2_300,
                        android.R.color.system_accent3_300,
                        android.R.color.system_accent1_200
                };
                return ctx.getColor(ids[step % ids.length]);
            } catch (Throwable ignored) {}
        }
        return PALETTE[step % PALETTE.length];
    }

    private static boolean isUnderKeyEffect(String effect) {
        return EFFECT_NEON_GLOW.equals(effect)
                || EFFECT_WATERCOLOR_WAVE.equals(effect)
                || EFFECT_COLOR_SWEEP.equals(effect);
    }

    private static final Random RNG = new Random();
    private static WeakReference<ViewGroup> hostRef = new WeakReference<>(null);
    private static WeakReference<EffectsDrawable> drawableRef = new WeakReference<>(null);
    private static WeakReference<View> underHostRef = new WeakReference<>(null);
    private static WeakReference<UnderKeyBackgroundDrawable> underDrawableRef = new WeakReference<>(null);
    private static int colorStep = 0;
    private static volatile int lastTapColor = PALETTE[0];
    private static volatile long lastTapTimeMs = 0L;

    private KeysCafeEffects() {}

    /** Patched to return true by KeysCafeEffectsPatch when the Morphe patch is enabled. */
    public static boolean isPatchEnabled() {
        return false;
    }

    /** Most recent Keys Cafe burst color (used by Liquid Glass v2 to tint the pressed keycap). */
    public static int lastTapColor() {
        return lastTapColor;
    }

    /** 0..1 fade factor for the most recent tap tint, or 0 when expired/disabled. */
    public static float lastTapStrength(long nowMs) {
        if (!isPatchEnabled() || !ModSettings.keysCafeEnabled()) return 0f;
        long age = nowMs - lastTapTimeMs;
        if (age < 0L || age >= TAP_TINT_HOLD_MS) return 0f;
        float t = age / (float) TAP_TINT_HOLD_MS;
        return (1f - t) * (1f - t);
    }

    /** Strictly pass-through touch observer hooked via GigaAmVoiceHook's window callback. */
    public static void handleWindowTouch(InputMethodService ims, Window win, MotionEvent ev) {
        if (ims == null || win == null || ev == null) return;
        if (!isPatchEnabled() || !ModSettings.keysCafeEnabled()) return;

        int action = ev.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN
                && action != MotionEvent.ACTION_POINTER_DOWN
                && action != MotionEvent.ACTION_MOVE) {
            return;
        }

        ViewGroup inputArea = win.getDecorView().findViewById(android.R.id.inputArea);
        if (inputArea == null || inputArea.getWidth() <= 0 || inputArea.getHeight() <= 0) return;

        int idx = (action == MotionEvent.ACTION_POINTER_DOWN) ? ev.getActionIndex() : 0;
        float rawX = ev.getRawX(idx);
        float rawY = ev.getRawY(idx);

        int[] inputLoc = new int[2];
        inputArea.getLocationOnScreen(inputLoc);
        float x = rawX - inputLoc[0];
        float y = rawY - inputLoc[1];
        if (x < 0 || y < 0 || x > inputArea.getWidth() || y > inputArea.getHeight()) return;

        String effect = ModSettings.keysCafeEffect();
        long now = SystemClock.uptimeMillis();
        boolean isDown = (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN);

        if (isDown) {
            lastTapColor = pickPaletteColor(ims, colorStep++);
            lastTapTimeMs = now;
        }

        if (isUnderKeyEffect(effect)) {
            if (!isDown) return;
            View host = findKeyboardHost(inputArea);
            UnderKeyBackgroundDrawable under = ensureUnderKeyBackground(host);
            if (under != null) {
                int[] hostLoc = new int[2];
                host.getLocationOnScreen(hostLoc);
                float lx = rawX - hostLoc[0];
                float ly = rawY - hostLoc[1];
                under.addGlow(lx, ly, now, effect, lastTapColor);
            }
            if (!ModSettings.liquidGlassEnabled()) {
                EffectsDrawable d = ensureOverlay(inputArea);
                if (d != null) {
                    d.addBurst(x, y, now, effect, lastTapColor);
                }
            }
            return;
        }

        EffectsDrawable d = ensureOverlay(inputArea);
        if (d == null) return;
        if (isDown) {
            d.addBurst(x, y, now, effect, lastTapColor);
        } else if (action == MotionEvent.ACTION_MOVE && EFFECT_COMET.equals(effect)) {
            d.addTrailPoint(x, y, now, pickPaletteColor(ims, colorStep++));
        }
    }

    /**
     * Locates the keyboard body container inside {@code inputArea} so under-key glow renders
     * beneath the key grid rather than on top of key legends.
     */
    private static View findKeyboardHost(ViewGroup inputArea) {
        View found = findByClassName(inputArea, "KeyboardFrame", 0);
        if (found != null && found.getWidth() > 0 && found.getHeight() > 0) {
            return found;
        }
        for (int i = 0; i < inputArea.getChildCount(); i++) {
            View child = inputArea.getChildAt(i);
            if (child != null && child.getVisibility() == View.VISIBLE
                    && child.getWidth() > 0 && child.getHeight() > 0) {
                return child;
            }
        }
        return inputArea;
    }

    private static View findByClassName(View v, String simpleNamePart, int depth) {
        if (v == null || depth > 6) return null;
        if (v.getClass().getName().contains(simpleNamePart)) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View hit = findByClassName(vg.getChildAt(i), simpleNamePart, depth + 1);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private static UnderKeyBackgroundDrawable ensureUnderKeyBackground(View host) {
        if (host == null) return null;
        Drawable current = host.getBackground();
        if (current instanceof UnderKeyBackgroundDrawable) {
            UnderKeyBackgroundDrawable existing = (UnderKeyBackgroundDrawable) current;
            underHostRef = new WeakReference<>(host);
            underDrawableRef = new WeakReference<>(existing);
            return existing;
        }
        View prevHost = underHostRef.get();
        UnderKeyBackgroundDrawable prev = underDrawableRef.get();
        if (prevHost != null && prevHost != host && prev != null && prevHost.getBackground() == prev) {
            try {
                prevHost.setBackground(prev.getDelegate());
            } catch (Throwable ignored) {}
        }
        Drawable base = current != null ? current : new ColorDrawable(Color.TRANSPARENT);
        UnderKeyBackgroundDrawable wrapped = new UnderKeyBackgroundDrawable(base, host, current == null);
        host.setBackground(wrapped);
        underHostRef = new WeakReference<>(host);
        underDrawableRef = new WeakReference<>(wrapped);
        return wrapped;
    }

    private static EffectsDrawable ensureOverlay(ViewGroup inputArea) {
        ViewGroup prevHost = hostRef.get();
        EffectsDrawable prev = drawableRef.get();
        if (prevHost == inputArea && prev != null) {
            prev.setBounds(0, 0, inputArea.getWidth(), inputArea.getHeight());
            return prev;
        }
        if (prevHost != null && prev != null) {
            try {
                prevHost.getOverlay().remove(prev);
            } catch (Throwable ignored) {}
        }
        EffectsDrawable d = new EffectsDrawable(inputArea);
        d.setBounds(0, 0, inputArea.getWidth(), inputArea.getHeight());
        inputArea.getOverlay().add(d);
        hostRef = new WeakReference<>(inputArea);
        drawableRef = new WeakReference<>(d);
        return d;
    }

    private static final class Burst {
        final float x;
        final float y;
        final long startMs;
        final long durationMs;
        final int color;
        final String effect;
        final float[] angles;
        final float[] speeds;

        Burst(float x, float y, long startMs, String effect, int color) {
            this.x = x;
            this.y = y;
            this.startMs = startMs;
            this.effect = effect != null ? effect : EFFECT_SPARKS;
            this.color = color;
            float d = density();
            if (EFFECT_BUBBLES.equals(this.effect)) {
                this.durationMs = 560L;
                this.angles = new float[5];
                this.speeds = new float[5];
                for (int i = 0; i < 5; i++) {
                    angles[i] = (RNG.nextFloat() - 0.5f) * 32f * d;
                    speeds[i] = (34f + RNG.nextFloat() * 44f) * d;
                }
            } else if (EFFECT_SPARKS.equals(this.effect)) {
                this.durationMs = 380L;
                this.angles = new float[8];
                this.speeds = new float[8];
                for (int i = 0; i < 8; i++) {
                    angles[i] = (float) (i * (Math.PI * 2.0 / 8.0) + (RNG.nextFloat() - 0.5f) * 0.4f);
                    speeds[i] = (26f + RNG.nextFloat() * 34f) * d;
                }
            } else {
                this.durationMs = EFFECT_WATERCOLOR_WAVE.equals(this.effect) ? 780L
                        : (EFFECT_NEON_GLOW.equals(this.effect) || EFFECT_COLOR_SWEEP.equals(this.effect)) ? 700L : 340L;
                this.angles = null;
                this.speeds = null;
            }
        }
    }

    private static final class TrailPoint {
        final float x;
        final float y;
        final long timeMs;
        final int color;

        TrailPoint(float x, float y, long timeMs, int color) {
            this.x = x;
            this.y = y;
            this.timeMs = timeMs;
            this.color = color;
        }
    }

    private static int clampAlpha(float a) {
        return Math.max(0, Math.min(255, Math.round(a)));
    }

    private static void drawGlowBurst(Canvas canvas, Paint paint, Burst b, float ease, float fade) {
        int rgb = b.color & 0x00FFFFFF;
        float d = density();
        if (EFFECT_WATERCOLOR_WAVE.equals(b.effect)) {
            // Expanding watercolor ring + soft inner wash across 6-8 keys.
            float outerR = (42f + 125f * ease) * d;
            int ringAlpha = clampAlpha(fade * 195f);
            int centerAlpha = clampAlpha(fade * 75f);
            paint.setShader(new RadialGradient(b.x, b.y, outerR,
                    new int[]{(centerAlpha << 24) | rgb, (ringAlpha << 24) | rgb, rgb},
                    new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(b.x, b.y, outerR, paint);
        } else if (EFFECT_COLOR_SWEEP.equals(b.effect)) {
            // Wide horizontal luminous sweep traveling along the tapped row.
            float sweepRx = (68f + 190f * ease) * d;
            float sweepRy = (32f + 36f * ease) * d;
            int cCenter = (clampAlpha(fade * 205f) << 24) | rgb;
            int cMid = (clampAlpha(fade * 105f) << 24) | rgb;
            int save = canvas.save();
            canvas.translate(b.x, b.y);
            canvas.scale(sweepRx / Math.max(1f, sweepRy), 1f);
            paint.setShader(new RadialGradient(0f, 0f, sweepRy,
                    new int[]{cCenter, cMid, rgb},
                    new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(0f, 0f, sweepRy, paint);
            canvas.restoreToCount(save);
        } else {
            // NEON_GLOW: rich multi-layered radial bloom.
            float outerR = (58f + 78f * ease) * d;
            float innerR = (24f + 34f * ease) * d;
            int outerCenter = (clampAlpha(fade * 165f) << 24) | rgb;
            int midStop = (clampAlpha(fade * 80f) << 24) | rgb;
            int innerCenter = (clampAlpha(fade * 215f) << 24) | rgb;

            paint.setShader(new RadialGradient(b.x, b.y, outerR,
                    new int[]{outerCenter, midStop, rgb},
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(b.x, b.y, outerR, paint);

            paint.setShader(new RadialGradient(b.x, b.y, innerR,
                    innerCenter, rgb, Shader.TileMode.CLAMP));
            canvas.drawCircle(b.x, b.y, innerR, paint);
        }
    }

    /**
     * Background wrapper drawing soft, vivid Keys Cafe radial blooms strictly UNDERNEATH the
     * keyboard's keycaps so light radiates through gaps and translucent Liquid Glass keys.
     */
    private static final class UnderKeyBackgroundDrawable extends DrawableWrapper {
        private static final PorterDuffXfermode SCREEN_XFER = new PorterDuffXfermode(PorterDuff.Mode.SCREEN);
        private final WeakReference<View> hostViewRef;
        private final boolean wasNull;
        private final List<Burst> glows = new ArrayList<>();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        UnderKeyBackgroundDrawable(Drawable delegate, View host, boolean wasNull) {
            super(delegate);
            this.hostViewRef = new WeakReference<>(host);
            this.wasNull = wasNull;
        }

        Drawable getDelegate() {
            return wasNull ? null : getDrawable();
        }

        void addGlow(float x, float y, long now, String effect, int color) {
            if (glows.size() >= MAX_UNDER_BURSTS) {
                glows.remove(0);
            }
            glows.add(new Burst(x, y, now, effect, color));
            scheduleFrame();
        }

        private void scheduleFrame() {
            View host = hostViewRef.get();
            if (host != null) {
                host.postInvalidateOnAnimation();
            } else {
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            super.draw(canvas);
            if (glows.isEmpty()) return;

            long now = SystemClock.uptimeMillis();
            float intensity = ModSettings.keysCafeIntensity();
            boolean active = false;
            paint.setXfermode(SCREEN_XFER);
            for (int i = glows.size() - 1; i >= 0; i--) {
                Burst b = glows.get(i);
                float t = (now - b.startMs) / (float) b.durationMs;
                if (t >= 1f) {
                    glows.remove(i);
                    continue;
                }
                if (t < 0f) t = 0f;
                float ease = 1f - (1f - t) * (1f - t);
                float fade = (1f - t) * (1f - t * 0.45f) * intensity;
                drawGlowBurst(canvas, paint, b, ease, fade);
                active = true;
            }
            paint.setShader(null);
            paint.setXfermode(null);
            if (active) {
                scheduleFrame();
            }
        }
    }

    private static final class EffectsDrawable extends Drawable {
        private static final PorterDuffXfermode SCREEN_XFER = new PorterDuffXfermode(PorterDuff.Mode.SCREEN);
        private final WeakReference<ViewGroup> hostRef;
        private final List<Burst> bursts = new ArrayList<>();
        private final List<TrailPoint> trail = new ArrayList<>();
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        EffectsDrawable(ViewGroup host) {
            this.hostRef = new WeakReference<>(host);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            fillPaint.setStyle(Paint.Style.FILL);
        }

        void addBurst(float x, float y, long now, String effect, int color) {
            if (EFFECT_COMET.equals(effect)) {
                addTrailPoint(x, y, now, color);
                return;
            }
            if (bursts.size() >= MAX_BURSTS) {
                bursts.remove(0);
            }
            bursts.add(new Burst(x, y, now, effect, color));
            scheduleFrame();
        }

        void addTrailPoint(float x, float y, long now, int color) {
            if (trail.size() >= MAX_TRAIL_POINTS) {
                trail.remove(0);
            }
            trail.add(new TrailPoint(x, y, now, color));
            scheduleFrame();
        }

        private void scheduleFrame() {
            ViewGroup host = hostRef.get();
            if (host != null) {
                host.postInvalidateOnAnimation();
            } else {
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            long now = SystemClock.uptimeMillis();
            float intensity = ModSettings.keysCafeIntensity();
            float d = density();
            boolean active = false;

            // 1. Draw bursts
            for (int i = bursts.size() - 1; i >= 0; i--) {
                Burst b = bursts.get(i);
                float t = (now - b.startMs) / (float) b.durationMs;
                if (t >= 1f) {
                    bursts.remove(i);
                    continue;
                }
                if (t < 0f) t = 0f;
                float ease = 1f - (1f - t) * (1f - t);
                int alpha = clampAlpha((1f - t) * 220f * intensity);
                int rgb = b.color & 0x00FFFFFF;

                if (isUnderKeyEffect(b.effect)) {
                    float fade = (1f - t) * (1f - t * 0.45f) * intensity * 0.78f;
                    fillPaint.setXfermode(SCREEN_XFER);
                    drawGlowBurst(canvas, fillPaint, b, ease, fade);
                    fillPaint.setShader(null);
                    fillPaint.setXfermode(null);
                } else if (EFFECT_SPARKS.equals(b.effect) && b.angles != null) {
                    fillPaint.setShader(null);
                    fillPaint.setXfermode(null);
                    fillPaint.setColor((alpha << 24) | rgb);
                    for (int p = 0; p < b.angles.length; p++) {
                        float dist = ease * b.speeds[p];
                        float px = b.x + (float) Math.cos(b.angles[p]) * dist;
                        float py = b.y + (float) Math.sin(b.angles[p]) * dist + t * t * 14f * d;
                        float r = (3.4f - 2.0f * t) * d;
                        canvas.drawCircle(px, py, Math.max(1f, r), fillPaint);
                    }
                } else if (EFFECT_BUBBLES.equals(b.effect) && b.angles != null) {
                    strokePaint.setColor((alpha << 24) | rgb);
                    strokePaint.setStrokeWidth(1.8f * d);
                    for (int p = 0; p < b.angles.length; p++) {
                        float px = b.x + b.angles[p] * ease;
                        float py = b.y - b.speeds[p] * ease;
                        float r = (3.5f + 5.5f * ease) * d;
                        canvas.drawCircle(px, py, r, strokePaint);
                    }
                } else {
                    // RIPPLE
                    float r = (8f + 36f * ease) * d;
                    strokePaint.setColor((alpha << 24) | rgb);
                    strokePaint.setStrokeWidth((3.2f - 2.2f * t) * d);
                    canvas.drawCircle(b.x, b.y, r, strokePaint);
                }
                active = true;
            }

            // 2. Draw comet trail
            for (int i = trail.size() - 1; i >= 0; i--) {
                if (now - trail.get(i).timeMs >= TRAIL_LIFE_MS) {
                    trail.remove(i);
                }
            }
            if (trail.size() >= 2) {
                active = true;
                for (int i = 1; i < trail.size(); i++) {
                    TrailPoint a = trail.get(i - 1);
                    TrailPoint b = trail.get(i);
                    float life = 1f - (now - b.timeMs) / (float) TRAIL_LIFE_MS;
                    if (life <= 0f) continue;
                    int alpha = clampAlpha(life * 220f * intensity);
                    strokePaint.setColor((alpha << 24) | (b.color & 0x00FFFFFF));
                    strokePaint.setStrokeWidth((1.5f + 6.5f * life) * d);
                    canvas.drawLine(a.x, a.y, b.x, b.y, strokePaint);
                }
            }

            if (active) {
                scheduleFrame();
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
