package app.morphe.extension.swiftkey.mods.editor;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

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

    @Test
    public void frozenTufiDarkGlowingKeycapsKeepHighContrastIconsAndCyanAccent() {
        // Simulates Frozen Tufi: dark navy background + dark translucent keycap with bright cyan edge glow
        // + mid-dark cyan text/accent (#0078B8) that previously caused dark-on-dark unreadable icons.
        Drawable panelBg = new ColorDrawable(Color.rgb(6, 20, 33));
        GradientDrawable glowingKey = new GradientDrawable();
        glowingKey.setColor(0xCC091D2C);
        glowingKey.setStroke(2, 0xFF00E5FF);

        Integer centerRgb = TextEditOverlay.sampleDrawableCenterRgb(panelBg, glowingKey, Color.BLACK);
        assertNotNull(centerRgb);
        assertTrue("Center of dark glowing keycap must remain dark, got " + Integer.toHexString(centerRgb),
                TextEditOverlay.wcagRelativeLuminance(centerRgb) < 0.08);

        // Even if a theme specifies dark charcoal or mid-dark cyan text on dark navy, contrast >= 4.5:1 is guaranteed
        int fgFromDarkText = TextEditOverlay.ensureKeyForegroundContrast(0xFF1B1F2A, centerRgb, 4.5);
        assertTrue("Fallback fg must have >= 4.5:1 contrast",
                TextEditOverlay.wcagContrastRatio(fgFromDarkText, centerRgb) >= 4.5);

        int fgFromMidCyan = TextEditOverlay.ensureKeyForegroundContrast(0xFF0078B8, centerRgb, 4.5);
        assertTrue("Shifted cyan fg must have >= 4.5:1 contrast",
                TextEditOverlay.wcagContrastRatio(fgFromMidCyan, centerRgb) >= 4.5);
        // Should preserve cyan hue (blue & green noticeably stronger than red)
        assertTrue("Shifted cyan should keep cool cyan hue",
                Color.blue(fgFromMidCyan) > Color.red(fgFromMidCyan));
    }

    @Test
    public void mixedThemeWhiteBaseAndDarkNavGetsIndependentPerSlotContrast() {
        // Simulates White Keys / Blue: dark surface, bright white base keys, dark charcoal nav/function keys.
        int surface = Color.rgb(18, 20, 24);
        int whiteBase = Color.rgb(245, 246, 248);
        int darkNav = Color.rgb(38, 42, 52);

        TextEditOverlay.EditorPalette pal = TextEditOverlay.buildPalette(
                null, "test-mixed", null,
                surface, whiteBase, darkNav,
                0xFF111111, 0xFF555555, 0xFF2563EB,
                false, null);

        assertTrue("Base slot contrast must be >= 4.5:1 (got "
                + TextEditOverlay.wcagContrastRatio(pal.textColor, pal.keyFill) + ")",
                TextEditOverlay.wcagContrastRatio(pal.textColor, pal.keyFill) >= 4.5);
        assertTrue("Nav slot contrast must be >= 4.5:1 (got "
                + TextEditOverlay.wcagContrastRatio(pal.navTextColor, pal.navFill) + ")",
                TextEditOverlay.wcagContrastRatio(pal.navTextColor, pal.navFill) >= 4.5);
        assertTrue("Space slot contrast must be >= 4.5:1 (got "
                + TextEditOverlay.wcagContrastRatio(pal.spaceTextColor, pal.spaceFill) + ")",
                TextEditOverlay.wcagContrastRatio(pal.spaceTextColor, pal.spaceFill) >= 4.5);
        assertTrue("Base key on white should stay dark text",
                TextEditOverlay.wcagRelativeLuminance(pal.textColor) < 0.2);
        assertTrue("Nav key on dark should flip to light text",
                TextEditOverlay.wcagRelativeLuminance(pal.navTextColor) > 0.5);
    }

    @Test
    public void argentumTufiLightMetallicPreservesBlackIconsAndReadableRedAccent() {
        int surface = Color.rgb(142, 144, 148);
        int silverBase = Color.rgb(228, 230, 234);
        int grayNav = Color.rgb(154, 156, 160);
        int redAccent = Color.rgb(155, 16, 24);

        TextEditOverlay.EditorPalette pal = TextEditOverlay.buildPalette(
                null, "test-argentum", null,
                surface, silverBase, grayNav,
                0xFF111111, 0xFF555555, redAccent,
                false, null);

        assertTrue(TextEditOverlay.wcagContrastRatio(pal.textColor, pal.keyFill) >= 4.5);
        assertTrue(TextEditOverlay.wcagContrastRatio(pal.navTextColor, pal.navFill) >= 4.5);
        assertTrue("Red accent should stay warm red on light surface",
                Color.red(pal.accentKeyTextColor) > Color.blue(pal.accentKeyTextColor));
    }

    @Test
    public void allBundledThemesPassWcagContrastAcrossAllEditorSlots() throws Exception {
        File themesZip = new File("../../patches/src/main/resources/swiftkey/themes.zip");
        if (!themesZip.isFile()) {
            themesZip = new File("patches/src/main/resources/swiftkey/themes.zip");
        }
        assertTrue("themes.zip must exist for full theme sweep", themesZip.isFile());

        int tested = 0;
        try (ZipFile zf = new ZipFile(themesZip)) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (!e.getName().endsWith("/style.json")) continue;
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                try (InputStream is = zf.getInputStream(e)) {
                    byte[] buf = new byte[4096];
                    int r;
                    while ((r = is.read(buf)) > 0) baos.write(buf, 0, r);
                }
                JSONObject root = new JSONObject(baos.toString(StandardCharsets.UTF_8.name()));
                JSONObject palette = root.optJSONObject("palette");
                int bg = palette != null && palette.opt("background_color") instanceof Number
                        ? (palette.optInt("background_color") | 0xFF000000) : 0xFF181B22;
                int key = palette != null && palette.opt("Key Background") instanceof Number
                        ? (palette.optInt("Key Background") | 0xFF000000) : bg;
                int nav = palette != null && palette.opt("Function Keypress Colour") instanceof Number
                        ? (palette.optInt("Function Keypress Colour") | 0xFF000000) : bg;
                Integer txt = palette != null && palette.opt("main_text") instanceof Number
                        ? (palette.optInt("main_text") | 0xFF000000) : null;
                Integer acc = palette != null && palette.opt("accent_color") instanceof Number
                        ? (palette.optInt("accent_color") | 0xFF000000) : null;

                TextEditOverlay.EditorPalette ep = TextEditOverlay.buildPalette(
                        null, e.getName(), null, bg, key, nav, txt, null, acc, false, null);

                assertTrue(e.getName() + " base contrast < 4.5",
                        TextEditOverlay.wcagContrastRatio(ep.textColor, ep.keyFill) >= 4.5);
                assertTrue(e.getName() + " nav contrast < 4.5",
                        TextEditOverlay.wcagContrastRatio(ep.navTextColor, ep.navFill) >= 4.5);
                assertTrue(e.getName() + " space contrast < 4.5",
                        TextEditOverlay.wcagContrastRatio(ep.spaceTextColor, ep.spaceFill) >= 4.5);
                assertTrue(e.getName() + " hint contrast < 3.0",
                        TextEditOverlay.wcagContrastRatio(ep.hintColor, ep.keyFill) >= 3.0);
                tested++;
            }
        }
        assertTrue("Expected at least 60 bundled themes to be verified, got " + tested, tested >= 60);
    }
}
