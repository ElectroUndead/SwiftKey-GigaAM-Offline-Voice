// Adapted from gusruben/swiftkey-mods, GPL-3.0. See THIRD_PARTY_NOTICES.md.
package app.morphe.extension.swiftkey.mods.visual;

import android.content.res.Resources;
import android.os.SystemClock;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

@SuppressWarnings("unused")
public final class RainbowTrailPatch {
    // Trail length for one full trip around the hue wheel.
    private static final float DP_PER_CYCLE = 320f;

    // Time for the colours to cycle once at a fixed spot on the trail.
    private static final long MS_PER_CYCLE = 2400L;
    private static final float INV_MS_PER_CYCLE = 1f / MS_PER_CYCLE;

    private static final float PX_PER_CYCLE =
            DP_PER_CYCLE * Resources.getSystem().getDisplayMetrics().density;
    private static final float INV_PX_PER_CYCLE = 1f / Math.max(1f, PX_PER_CYCLE);

    private static final int LUT_SIZE = 360;
    private static final int[] HUE_LUT = buildHueLut();

    private static float pointDistance;

    private static int[] buildHueLut() {
        int[] lut = new int[LUT_SIZE];
        final float s = 0.85f;
        final float v = 1.0f;
        final float c = v * s;
        final float m = v - c;
        for (int i = 0; i < LUT_SIZE; i++) {
            float h = i / 60f;
            float x = c * (1f - Math.abs((h % 2f) - 1f));
            float r, g, b;
            if (h < 1f) {
                r = c; g = x; b = 0f;
            } else if (h < 2f) {
                r = x; g = c; b = 0f;
            } else if (h < 3f) {
                r = 0f; g = c; b = x;
            } else if (h < 4f) {
                r = 0f; g = x; b = c;
            } else if (h < 5f) {
                r = x; g = 0f; b = c;
            } else {
                r = c; g = 0f; b = x;
            }
            int ri = Math.round((r + m) * 255f) & 0xFF;
            int gi = Math.round((g + m) * 255f) & 0xFF;
            int bi = Math.round((b + m) * 255f) & 0xFF;
            lut[i] = (ri << 16) | (gi << 8) | bi;
        }
        return lut;
    }

    /** Patched to return true by RainbowSwipeTrailPatch when the Morphe patch is enabled. */
    public static boolean isPatchEnabled() {
        return false;
    }

    /**
     * Injected at the start of each trail draw call.
     *
     * @param distance Path length in px from the start of the stroke to the point being drawn.
     */
    public static void setPointDistance(float distance) {
        pointDistance = distance;
    }

    /**
     * Injected before every Paint.setColor in the trail draw calls.
     * Keeps the alpha (the trail's fade-out) and replaces the colour with a hue
     * picked by position along the stroke, shifted over time so the bands flow
     * from the finger towards the tail. Uses a precomputed RGB LUT to avoid per-segment JNI HSV calls.
     */
    public static int getTrailColor(int originalColor) {
        if (!ModSettings.rainbowTrail()) return originalColor;

        float time = (SystemClock.uptimeMillis() % MS_PER_CYCLE) * INV_MS_PER_CYCLE;
        float cycle = (pointDistance * INV_PX_PER_CYCLE + time) % 1f;
        if (cycle < 0f) cycle += 1f;

        int idx = (int) (cycle * LUT_SIZE);
        if (idx >= LUT_SIZE) idx = 0;
        return (originalColor & 0xFF000000) | HUE_LUT[idx];
    }
}
