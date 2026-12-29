package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public final class VoiceOverlayLayoutTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        VoiceOverlayLayout.reset(context);
    }

    @Test
    public void defaultLayoutMatchesStandardPreset() {
        VoiceOverlayLayout def = VoiceOverlayLayout.load(context);
        assertEquals(VoiceOverlayLayout.PRESET_STANDARD, def.presetId);
        assertEquals(VoiceOverlayLayout.HEIGHT_STANDARD, def.heightMode);
        assertEquals(VoiceOverlayLayout.STYLE_CARD, def.surfaceStyle);
        assertEquals(VoiceOverlayLayout.ACCENT_RED, def.accentColor);
        assertEquals(VoiceOverlayLayout.ALIGN_CENTER, def.pauseAlign);
        assertEquals(VoiceOverlayLayout.PAUSE_M, def.pauseSize);
        assertEquals(VoiceOverlayLayout.SIDE_FULL, def.panelSide);
        assertTrue(def.showTopBar);
        assertTrue(def.showToolsRow);
        assertTrue(def.showBottomRow);
        assertEquals(
                Arrays.asList(
                        VoiceOverlayLayout.ACT_SELECT,
                        VoiceOverlayLayout.ACT_COPY,
                        VoiceOverlayLayout.ACT_CLEAR,
                        VoiceOverlayLayout.ACT_AI,
                        VoiceOverlayLayout.ACT_NEWLINE),
                def.toolsRow);
        assertEquals(
                Arrays.asList(
                        VoiceOverlayLayout.ACT_CANCEL,
                        VoiceOverlayLayout.ACT_BACKSPACE_WORD,
                        VoiceOverlayLayout.ACT_DONE),
                def.bottomRow);
    }

    @Test
    public void jsonRoundTripPreservesCustomizationsAndClampsInvalidEntries() {
        VoiceOverlayLayout custom = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND);
        custom.heightMode = VoiceOverlayLayout.HEIGHT_TALL;
        custom.surfaceStyle = VoiceOverlayLayout.STYLE_GLASS;
        custom.accentColor = VoiceOverlayLayout.ACCENT_VIOLET;
        custom.pauseAlign = VoiceOverlayLayout.ALIGN_LEFT;
        custom.pauseSize = VoiceOverlayLayout.PAUSE_L;
        custom.showTimer = false;
        custom.showModePill = false;
        custom.addAction(true, VoiceOverlayLayout.ACT_SEND);
        custom.moveAction(true, 0, 1);

        String json = custom.toJson();
        VoiceOverlayLayout restored = VoiceOverlayLayout.fromJson(json);

        assertEquals(VoiceOverlayLayout.PRESET_CUSTOM, restored.presetId);
        assertEquals(VoiceOverlayLayout.HEIGHT_TALL, restored.heightMode);
        assertEquals(VoiceOverlayLayout.STYLE_GLASS, restored.surfaceStyle);
        assertEquals(VoiceOverlayLayout.ACCENT_VIOLET, restored.accentColor);
        assertEquals(VoiceOverlayLayout.ALIGN_LEFT, restored.pauseAlign);
        assertEquals(VoiceOverlayLayout.PAUSE_L, restored.pauseSize);
        assertEquals(VoiceOverlayLayout.SIDE_RIGHT, restored.panelSide);
        assertFalse(restored.showTimer);
        assertFalse(restored.showModePill);
        assertEquals(custom.toolsRow, restored.toolsRow);
        assertEquals(custom.bottomRow, restored.bottomRow);
    }

    @Test
    public void malformedJsonFallsBackCleanlyToStandard() {
        VoiceOverlayLayout fromGarbage = VoiceOverlayLayout.fromJson("{broken json!!!");
        assertEquals(VoiceOverlayLayout.PRESET_STANDARD, fromGarbage.presetId);
        assertEquals(5, fromGarbage.toolsRow.size());

        VoiceOverlayLayout fromUnknownValues = VoiceOverlayLayout.fromJson(
                "{\"preset\":\"weird\",\"height\":\"mega\",\"style\":\"neon\",\"accent\":\"pink\","
                        + "\"pauseAlign\":\"up\",\"pauseSize\":\"xxl\","
                        + "\"toolsRow\":[\"paste\",\"bogus_action\",\"send\",\"copy\",\"clear\",\"ai\",\"done\",\"extra\"],"
                        + "\"bottomRow\":[\"done\",\"invalid\"]}");
        assertEquals(VoiceOverlayLayout.PRESET_STANDARD, fromUnknownValues.presetId);
        assertEquals(VoiceOverlayLayout.HEIGHT_STANDARD, fromUnknownValues.heightMode);
        assertEquals(VoiceOverlayLayout.STYLE_CARD, fromUnknownValues.surfaceStyle);
        assertEquals(VoiceOverlayLayout.ACCENT_RED, fromUnknownValues.accentColor);
        assertEquals(VoiceOverlayLayout.ALIGN_CENTER, fromUnknownValues.pauseAlign);
        assertEquals(VoiceOverlayLayout.PAUSE_M, fromUnknownValues.pauseSize);
        assertEquals(VoiceOverlayLayout.MAX_TOOLS_ROW, fromUnknownValues.toolsRow.size());
        assertFalse(fromUnknownValues.toolsRow.contains("bogus_action"));
        assertEquals(Arrays.asList(VoiceOverlayLayout.ACT_DONE), fromUnknownValues.bottomRow);
    }

    @Test
    public void rowMutationsEnforceBoundsAndMarkCustom() {
        VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_MINIMAL);
        assertEquals(VoiceOverlayLayout.PRESET_MINIMAL, l.presetId);
        assertFalse(l.showToolsRow);

        assertTrue(l.addAction(true, VoiceOverlayLayout.ACT_PUNCT));
        assertTrue(l.showToolsRow);
        assertEquals(VoiceOverlayLayout.PRESET_CUSTOM, l.presetId);

        assertTrue(l.replaceAction(false, 0, VoiceOverlayLayout.ACT_SEND));
        assertEquals(VoiceOverlayLayout.ACT_SEND, l.bottomRow.get(0));

        assertTrue(l.moveAction(false, 0, 1));
        assertEquals(VoiceOverlayLayout.ACT_SEND, l.bottomRow.get(1));

        assertTrue(l.removeAction(false, 1));
        assertEquals(2, l.bottomRow.size());

        // Fill bottomRow to max and confirm overflow is rejected
        while (l.bottomRow.size() < VoiceOverlayLayout.MAX_BOTTOM_ROW) {
            assertTrue(l.addAction(false, VoiceOverlayLayout.ACT_SPACE));
        }
        assertFalse(l.addAction(false, VoiceOverlayLayout.ACT_SETTINGS));
    }

    @Test
    public void saveAndLoadPersistsToSharedPreferences() {
        VoiceOverlayLayout custom = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_EDITOR);
        custom.surfaceStyle = VoiceOverlayLayout.STYLE_CAPSULE;
        custom.accentColor = VoiceOverlayLayout.ACCENT_EMERALD;
        custom.replaceAction(true, 0, VoiceOverlayLayout.ACT_MULTI_LANG);
        VoiceOverlayLayout.save(context, custom);

        VoiceOverlayLayout restored = VoiceOverlayLayout.load(context);
        assertEquals(VoiceOverlayLayout.STYLE_CAPSULE, restored.surfaceStyle);
        assertEquals(VoiceOverlayLayout.ACCENT_EMERALD, restored.accentColor);
        assertEquals(VoiceOverlayLayout.ACT_MULTI_LANG, restored.toolsRow.get(0));
    }

    @Test
    public void cardIsOpaqueAndGlassUsesFrostedMatteButtons() {
        VoiceOverlayLayout card = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        VoiceOverlayEditor.Palette cardDark = VoiceOverlayEditor.Palette.of(true, card);
        VoiceOverlayEditor.Palette cardLight = VoiceOverlayEditor.Palette.of(false, card);
        assertEquals(0xFF, (cardDark.bg >>> 24) & 0xFF);
        assertEquals(0xFF, (cardLight.bg >>> 24) & 0xFF);

        VoiceOverlayLayout glass = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND);
        VoiceOverlayEditor.Palette glassDark = VoiceOverlayEditor.Palette.of(true, glass);
        VoiceOverlayEditor.Palette glassLight = VoiceOverlayEditor.Palette.of(false, glass);
        assertTrue(glassDark.glass);
        assertTrue(((glassDark.card >>> 24) & 0xFF) >= 0xC0);
        assertTrue(((glassLight.card >>> 24) & 0xFF) >= 0xE0);
    }

    @Test
    public void actionLabelsAvoidRawUnicodeIconHacksAndMapToVectors() {
        for (String act : VoiceOverlayLayout.ALL_ACTIONS) {
            String full = VoiceOverlayLayout.getActionLabel(act);
            String sh = VoiceOverlayLayout.getActionShortLabel(act);
            assertFalse("No colored sparkle emoji in " + act, full.contains("✨") || sh.contains("✨"));
            assertFalse("No tiny unicode enter in " + act, full.contains("↵") || sh.contains("↵"));
            assertFalse("No tiny unicode backspace in " + act, full.contains("⌫") || sh.contains("⌫"));
        }
        assertEquals(VoiceOverlayIcons.ICON_ENTER, VoiceOverlayIcons.iconForAction(VoiceOverlayLayout.ACT_NEWLINE));
        assertEquals(VoiceOverlayIcons.ICON_BACKSPACE, VoiceOverlayIcons.iconForAction(VoiceOverlayLayout.ACT_BACKSPACE_WORD));
        assertEquals(VoiceOverlayIcons.ICON_SPARKLE, VoiceOverlayIcons.iconForAction(VoiceOverlayLayout.ACT_AI));
        assertEquals(VoiceOverlayIcons.ICON_SEND, VoiceOverlayIcons.iconForAction(VoiceOverlayLayout.ACT_SEND));
        assertEquals(VoiceOverlayIcons.ICON_UNDO, VoiceOverlayIcons.iconForAction(VoiceOverlayLayout.ACT_UNDO));
        assertEquals(VoiceOverlayIcons.ICON_GEAR, VoiceOverlayIcons.iconForAction(VoiceOverlayLayout.ACT_SETTINGS));
        assertEquals(VoiceOverlayIcons.ICON_TRASH, VoiceOverlayIcons.iconForAction(VoiceOverlayLayout.ACT_CLEAR_ALL));
    }

    @Test
    public void preAndroid12GlassUsesOpaqueMatteFallbackAndRendersEditorWithoutRenderEffect() {
        int originalSdk = Build.VERSION.SDK_INT;
        try {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 29);

            VoiceOverlayLayout glass = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND);
            VoiceOverlayEditor.Palette darkPal = VoiceOverlayEditor.Palette.of(true, glass);
            VoiceOverlayEditor.Palette lightPal = VoiceOverlayEditor.Palette.of(false, glass);

            assertFalse("API 29 must disable RenderEffect blur", darkPal.hasBlur);
            assertFalse("API 29 must disable RenderEffect blur (light)", lightPal.hasBlur);
            assertTrue("Dark matte bgTop alpha >= 0xF0", ((darkPal.bgTop >>> 24) & 0xFF) >= 0xF0);
            assertTrue("Dark matte bgBottom alpha >= 0xF8", ((darkPal.bgBottom >>> 24) & 0xFF) >= 0xF8);
            assertTrue("Dark matte card alpha >= 0xEE", ((darkPal.card >>> 24) & 0xFF) >= 0xEE);
            assertTrue("Light matte bgTop alpha >= 0xF4", ((lightPal.bgTop >>> 24) & 0xFF) >= 0xF4);
            assertTrue("Light matte card alpha >= 0xFA", ((lightPal.card >>> 24) & 0xFF) >= 0xFA);

            // Build, measure, layout, and draw the full editor View tree on simulated API 29
            View editor = VoiceOverlayEditor.build(context, glass, 0, null);
            int wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY);
            int hSpec = View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY);
            editor.measure(wSpec, hSpec);
            editor.layout(0, 0, 1080, 900);
            Bitmap bmp = Bitmap.createBitmap(1080, 900, Bitmap.Config.ARGB_8888);
            editor.draw(new Canvas(bmp));
            assertEquals(1080, editor.getWidth());
            assertEquals(900, editor.getHeight());
            bmp.recycle();
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", originalSdk);
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    public void styleTabColorSwatchesFitCompletelyWithoutClippingInAllSurfaceStyles() {
        float d = context.getResources().getDisplayMetrics().density;
        int widthPx = Math.round(360f * d);
        int bottomInsetPx = Math.round(18f * d);
        // Exact touchable SwiftKey keyboard height on 1080x2344 (269dp usable + 18dp nav inset = 287dp)
        int heightPx = Math.round(287f * d);

        String[] styles = {
                VoiceOverlayLayout.STYLE_CARD,
                VoiceOverlayLayout.STYLE_GLASS,
                VoiceOverlayLayout.STYLE_CAPSULE
        };
        for (String style : styles) {
            VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
            layout.surfaceStyle = style;
            View editor = VoiceOverlayEditor.build(context, layout, bottomInsetPx, null);

            // Switch to the 3rd tab ("Style & presets")
            TextView styleTab = findTextViewContaining(editor, "Style");
            if (styleTab == null) styleTab = findTextViewContaining(editor, "Стиль");
            assertTrue("Style tab must exist for " + style, styleTab != null);
            styleTab.performClick();

            int wSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY);
            int hSpec = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY);
            editor.measure(wSpec, hSpec);
            editor.layout(0, 0, widthPx, heightPx);

            ScrollView scroll = findFirstViewOfType(editor, ScrollView.class);
            assertTrue("ScrollView must exist for " + style, scroll != null);
            View body = scroll.getChildAt(0);
            assertTrue("Style tab body (" + body.getMeasuredHeight() + "px) must fit inside ScrollView ("
                            + scroll.getMeasuredHeight() + "px) without clipping in " + style,
                    body.getMeasuredHeight() <= scroll.getMeasuredHeight());

            List<VoiceOverlayEditor.ColorSwatchView> swatches = new ArrayList<>();
            collectViewsOfType(scroll, VoiceOverlayEditor.ColorSwatchView.class, swatches);
            assertEquals("All accent swatches must render in " + style,
                    VoiceOverlayLayout.ALL_ACCENTS.length, swatches.size());
            for (VoiceOverlayEditor.ColorSwatchView sw : swatches) {
                assertEquals("Swatch must stay square in " + style, sw.getWidth(), sw.getHeight());
                assertTrue("Swatch size >= 32dp in " + style, sw.getHeight() >= Math.round(32f * d));
                int bottomInScroll = relativeBottom(sw, scroll);
                assertTrue("Swatch bottom (" + bottomInScroll + ") must stay inside ScrollView ("
                                + scroll.getHeight() + ") in " + style,
                        bottomInScroll <= scroll.getHeight());
            }

            Bitmap bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
            editor.draw(new Canvas(bmp));
            bmp.recycle();
        }
    }

    @Test
    public void oneHandPresetAnchorsRightAndWrapperNeverDrawsScrimShadow() {
        VoiceOverlayLayout oneHand = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND);
        assertEquals(VoiceOverlayLayout.SIDE_RIGHT, oneHand.panelSide);
        assertEquals(VoiceOverlayLayout.ALIGN_RIGHT, oneHand.pauseAlign);

        String[] styles = {
                VoiceOverlayLayout.STYLE_CARD,
                VoiceOverlayLayout.STYLE_GLASS,
                VoiceOverlayLayout.STYLE_CAPSULE
        };
        String[] heights = {
                VoiceOverlayLayout.HEIGHT_COMPACT,
                VoiceOverlayLayout.HEIGHT_STANDARD,
                VoiceOverlayLayout.HEIGHT_TALL
        };
        float d = context.getResources().getDisplayMetrics().density;
        for (String style : styles) {
            for (String h : heights) {
                VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
                l.surfaceStyle = style;
                l.heightMode = h;
                android.widget.FrameLayout wrapper = new android.widget.FrameLayout(context);
                android.widget.LinearLayout card = new android.widget.LinearLayout(context);
                wrapper.addView(card);
                VoiceOverlayEditor.applySurface(wrapper, card,
                        VoiceOverlayEditor.Palette.of(true, l), l, d, Math.round(18 * d), false);
                android.graphics.drawable.ColorDrawable bg =
                        (android.graphics.drawable.ColorDrawable) wrapper.getBackground();
                assertEquals("Wrapper must stay transparent (no dark scrim shadow) for " + style + "/" + h,
                        android.graphics.Color.TRANSPARENT, bg.getColor());
            }
        }
    }

    @Test
    public void liveCardHeightNeverExceedsKeyboardFrameCeiling() {
        float d = context.getResources().getDisplayMetrics().density;
        int bottomInset = Math.round(18f * d);
        int kfBodyH = Math.round(252f * d) + bottomInset;
        for (String h : new String[]{
                VoiceOverlayLayout.HEIGHT_COMPACT,
                VoiceOverlayLayout.HEIGHT_STANDARD,
                VoiceOverlayLayout.HEIGHT_TALL}) {
            VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
            l.heightMode = h;
            int liveH = GigaAmVoiceOverlay.computeLiveCardHeightForBounds(kfBodyH, bottomInset, d, l, false);
            int previewH = GigaAmVoiceOverlay.computeLiveCardHeightForBounds(kfBodyH, bottomInset, d, l, true);
            assertTrue("Live height must never exceed keyboard_frame top in " + h, liveH <= kfBodyH);
            assertTrue("Preview height must never exceed keyboard_frame top in " + h, previewH <= kfBodyH);
        }
    }

    @Test
    public void recordingIndicatorsSerializeMeasureAndDrawCleanlyInOneHandBounds() {
        VoiceOverlayLayout def = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        assertEquals(VoiceOverlayLayout.IND_CAPSULE, def.indicatorStyle);
        assertEquals(VoiceOverlayLayout.IND_CAPSULE,
                VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND).indicatorStyle);
        assertEquals(VoiceOverlayLayout.IND_MINIMAL,
                VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_EDITOR).indicatorStyle);
        assertEquals(VoiceOverlayLayout.IND_AURORA,
                VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_MINIMAL).indicatorStyle);

        float d = context.getResources().getDisplayMetrics().density;
        int narrowW = Math.round(280f * d);
        int tightH = Math.round(44f * d);

        for (String ind : VoiceOverlayLayout.ALL_INDICATORS) {
            VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND);
            l.indicatorStyle = ind;
            VoiceOverlayLayout rt = VoiceOverlayLayout.fromJson(l.toJson());
            assertEquals("Indicator style round-trip for " + ind, ind, rt.indicatorStyle);

            if (!VoiceOverlayLayout.IND_BUTTON.equals(ind)) {
                VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(true, l);
                VoiceOverlayIndicator.LiveIndicatorView v = new VoiceOverlayIndicator.LiveIndicatorView(
                        context, ind, pal, true, false, true);
                v.measure(
                        View.MeasureSpec.makeMeasureSpec(narrowW, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(tightH, View.MeasureSpec.AT_MOST));
                assertTrue("Indicator height must stay within bounds for " + ind,
                        v.getMeasuredHeight() <= tightH);
                v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
                Bitmap bmp = Bitmap.createBitmap(v.getMeasuredWidth(), v.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                v.draw(c);
                v.setPaused(true);
                v.pushLevel(0.6f);
                v.draw(c);
                bmp.recycle();
            }
        }

        VoiceOverlayIndicator.AuroraEdgeView aurora =
                new VoiceOverlayIndicator.AuroraEdgeView(context, 0xFF10B981, true, true);
        aurora.measure(
                View.MeasureSpec.makeMeasureSpec(narrowW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.round(26f * d), View.MeasureSpec.EXACTLY));
        aurora.layout(0, 0, aurora.getMeasuredWidth(), aurora.getMeasuredHeight());
        Bitmap ab = Bitmap.createBitmap(aurora.getMeasuredWidth(), aurora.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        aurora.draw(new Canvas(ab));
        aurora.setPaused(true);
        aurora.draw(new Canvas(ab));
        ab.recycle();
    }

    private static TextView findTextViewContaining(View root, String needle) {
        if (root instanceof TextView) {
            CharSequence t = ((TextView) root).getText();
            if (t != null && t.toString().contains(needle)) return (TextView) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                TextView found = findTextViewContaining(vg.getChildAt(i), needle);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static <T extends View> T findFirstViewOfType(View root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                T found = findFirstViewOfType(vg.getChildAt(i), type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static <T extends View> void collectViewsOfType(View root, Class<T> type, List<T> out) {
        if (type.isInstance(root)) out.add(type.cast(root));
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectViewsOfType(vg.getChildAt(i), type, out);
            }
        }
    }

    private static int relativeBottom(View child, View ancestor) {
        int y = child.getBottom();
        View cur = child;
        while (cur.getParent() instanceof View && cur.getParent() != ancestor) {
            cur = (View) cur.getParent();
            y += cur.getTop();
        }
        return y;
    }
}
