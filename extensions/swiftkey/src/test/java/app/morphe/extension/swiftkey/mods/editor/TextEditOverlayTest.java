package app.morphe.extension.swiftkey.mods.editor;

import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class TextEditOverlayTest {

    private static void fillRect(int[] px, int w, int h,
                                 int x0, int y0, int x1, int y1, int color) {
        for (int y = Math.max(0, y0); y < Math.min(h, y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(w, x1); x++) {
                px[y * w + x] = color;
            }
        }
    }

    @Test
    public void samplesSurfaceKeyNavAndAccentFromGlossyBlueKeyboard() {
        int w = 96, h = 48;
        int bg = Color.rgb(12, 26, 42);
        int key = Color.rgb(24, 52, 78);
        int nav = Color.rgb(18, 38, 60);
        int enter = Color.rgb(32, 130, 220);

        int[] px = new int[w * h];
        Arrays.fill(px, bg);
        // Central letter keys
        fillRect(px, w, h, 16, 10, 80, 34, key);
        // Left function keys (Shift / 123)
        fillRect(px, w, h, 2, 26, 14, 45, nav);
        // Bottom-right Enter/Go accent key
        fillRect(px, w, h, 82, 36, 94, 46, enter);

        TextEditOverlay.SampledColors c = TextEditOverlay.samplePaletteFromPixels(px, w, h);
        assertNotNull(c);
        assertEquals(bg, c.surface);
        assertEquals(key, c.keyFill);
        assertEquals(nav, c.navFill);
        assertNotNull(c.accentCandidate);
        assertEquals(enter, c.accentCandidate.intValue());
    }

    @Test
    public void returnsNullForTransparentSnapshot() {
        int[] px = new int[96 * 48];
        assertNull(TextEditOverlay.samplePaletteFromPixels(px, 96, 48));
    }

    @Test
    public void omitsAccentWhenEnterKeyIsNeutralGray() {
        int w = 96, h = 48;
        int bg = Color.rgb(0, 0, 0);
        int key = Color.rgb(28, 28, 30);
        int nav = Color.rgb(20, 20, 22);

        int[] px = new int[w * h];
        Arrays.fill(px, bg);
        fillRect(px, w, h, 16, 10, 80, 34, key);
        fillRect(px, w, h, 2, 26, 14, 45, nav);
        fillRect(px, w, h, 82, 36, 94, 46, nav);

        TextEditOverlay.SampledColors c = TextEditOverlay.samplePaletteFromPixels(px, w, h);
        assertNotNull(c);
        assertEquals(bg, c.surface);
        assertEquals(key, c.keyFill);
        assertEquals(nav, c.navFill);
        assertNull(c.accentCandidate);
    }

    @Test
    public void extractsPurpleAccentFromToolbarChromeOnDarkTheme() {
        int w = 96, h = 48;
        int bg = Color.rgb(16, 16, 18);
        int key = Color.rgb(26, 26, 28);
        int purple = Color.rgb(118, 102, 168);

        int[] kbPx = new int[w * h];
        Arrays.fill(kbPx, bg);
        fillRect(kbPx, w, h, 16, 10, 80, 34, key);

        int[] chromePx = new int[w * 24];
        Arrays.fill(chromePx, bg);
        // Simulate purple toolbar icons & candidate text
        fillRect(chromePx, w, 24, 10, 6, 30, 12, purple);

        TextEditOverlay.SampledColors c =
                TextEditOverlay.samplePaletteFromPixels(kbPx, w, h, chromePx, w, 24);
        assertNotNull(c);
        assertEquals(bg, c.surface);
        assertEquals(key, c.keyFill);
        assertNotNull(c.accentCandidate);
        assertEquals(purple, c.accentCandidate.intValue());
    }
}
