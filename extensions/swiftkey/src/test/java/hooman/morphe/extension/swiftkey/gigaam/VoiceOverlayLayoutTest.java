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
        assertEquals(3, l.bottomRow.size());

        // Fill bottomRow to max and confirm overflow is rejected
        while (l.bottomRow.size() < VoiceOverlayLayout.MAX_BOTTOM_ROW) {
            assertTrue(l.addAction(false, VoiceOverlayLayout.ACT_SPACE));
        }
        assertFalse(l.addAction(false, VoiceOverlayLayout.ACT_SETTINGS));
    }

    @Test
    public void allPresetsIncludeVisibleNewlineAction() {
        for (String preset : VoiceOverlayLayout.ALL_PRESETS) {
            VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(preset);
            boolean hasVisibleNewline = (l.showToolsRow && l.toolsRow.contains(VoiceOverlayLayout.ACT_NEWLINE))
                    || (l.showBottomRow && l.bottomRow.contains(VoiceOverlayLayout.ACT_NEWLINE));
            assertTrue("Preset " + preset + " must include a visible ACT_NEWLINE button", hasVisibleNewline);
        }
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
            assertTrue("Style tab must include Button style selector in " + style,
                    findTextViewContaining(body, "Вид кнопок") != null
                            || findTextViewContaining(body, "Button style") != null);

            List<VoiceOverlayEditor.ColorSwatchView> swatches = new ArrayList<>();
            collectViewsOfType(scroll, VoiceOverlayEditor.ColorSwatchView.class, swatches);
            assertEquals("All accent swatches must render in " + style,
                    VoiceOverlayLayout.ALL_ACCENTS.length, swatches.size());
            int maxScrollY = Math.max(0, body.getMeasuredHeight() - scroll.getHeight());
            for (VoiceOverlayEditor.ColorSwatchView sw : swatches) {
                assertEquals("Swatch must stay square in " + style, sw.getWidth(), sw.getHeight());
                assertTrue("Swatch size >= 32dp in " + style, sw.getHeight() >= Math.round(32f * d));
                int bottomInBody = relativeBottom(sw, body);
                assertTrue("Swatch bottom (" + bottomInBody + ") must stay inside body ("
                                + body.getMeasuredHeight() + ") in " + style,
                        bottomInBody <= body.getMeasuredHeight());
                assertTrue("Swatch bottom (" + bottomInBody + ") must be reachable via scroll ("
                                + (scroll.getHeight() + maxScrollY) + ") in " + style,
                        bottomInBody - maxScrollY <= scroll.getHeight());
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
    public void liveCardHeightRespectsStandardCeilingAndExpandsInTallMode() {
        float d = context.getResources().getDisplayMetrics().density;
        int bottomInset = Math.round(18f * d);
        int kfBodyH = Math.round(168f * d) + bottomInset;
        int touchCeilingH = Math.round(220f * d) + bottomInset;

        VoiceOverlayLayout compact = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        compact.setHeightModePreset(VoiceOverlayLayout.HEIGHT_COMPACT);
        VoiceOverlayLayout standard = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        VoiceOverlayLayout tall = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        tall.setHeightModePreset(VoiceOverlayLayout.HEIGHT_TALL);

        int compactH = GigaAmVoiceOverlay.computeLiveCardHeightForBounds(kfBodyH, touchCeilingH, bottomInset, d, compact, false);
        int standardH = GigaAmVoiceOverlay.computeLiveCardHeightForBounds(kfBodyH, touchCeilingH, bottomInset, d, standard, false);
        int tallH = GigaAmVoiceOverlay.computeLiveCardHeightForBounds(kfBodyH, touchCeilingH, bottomInset, d, tall, false);

        assertTrue("Compact (" + compactH + ") must stay <= Standard (" + standardH + ")", compactH <= standardH);
        assertEquals("Standard must match keyboard_frame ceiling", kfBodyH, standardH);
        assertTrue("Tall (" + tallH + ") must genuinely expand above Standard (" + standardH + ")", tallH > standardH);
        assertTrue("Tall (" + tallH + ") must never exceed touchable IME ceiling (" + touchCeilingH + ")", tallH <= touchCeilingH);

        // Single-bound overload still respects keyboardBodyH cap
        int cappedStandard = GigaAmVoiceOverlay.computeLiveCardHeightForBounds(kfBodyH, bottomInset, d, standard, false);
        assertTrue(cappedStandard <= kfBodyH);
    }

    @Test
    public void verticalMetricsNeverOverlapButtonsWithVoiceIndicatorEvenOnCompactVivoHeights() {
        float d = 2.8125f; // Vivo 450dpi
        int bottomInset = Math.round(18f * d);
        int[] usableDps = {145, 160, 175, 200, 230, 270};
        String[] surfaces = {
                VoiceOverlayLayout.STYLE_CARD,
                VoiceOverlayLayout.STYLE_GLASS,
                VoiceOverlayLayout.STYLE_CAPSULE
        };
        for (int usableDp : usableDps) {
            int cardH = Math.round(usableDp * d) + bottomInset;
            for (String surf : surfaces) {
                for (String ind : VoiceOverlayLayout.ALL_INDICATORS) {
                    for (boolean pickerOpen : new boolean[]{false, true}) {
                        VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
                        l.surfaceStyle = surf;
                        l.indicatorStyle = ind;
                        GigaAmVoiceOverlay.VerticalMetrics vm = GigaAmVoiceOverlay.computeVerticalMetrics(
                                cardH, bottomInset, d, l, true, true, pickerOpen, false);

                        int outerPx = bottomInset + (VoiceOverlayLayout.STYLE_CAPSULE.equals(surf) ? Math.round(9f * d) : 0);
                        int pickerPx = pickerOpen ? Math.round(34f * d) : 0;
                        int availPx = Math.max(Math.round(76f * d), cardH - outerPx - pickerPx);
                        String ctxLabel = "usable=" + usableDp + "dp surf=" + surf + " ind=" + ind + " picker=" + pickerOpen;
                        assertTrue("Content (" + vm.totalContentPx() + "px) must fit inside avail (" + availPx + "px) for " + ctxLabel,
                                vm.totalContentPx() <= availPx + Math.round(3f * d));
                        assertTrue("Indicator must remain clearly visible (>=22dp) for " + ctxLabel,
                                vm.indicatorPx >= Math.round(22f * d));
                        assertTrue("Tools row must remain tappable (>=22dp) for " + ctxLabel,
                                vm.toolsBtnPx >= Math.round(22f * d));
                        assertTrue("Bottom row must remain tappable (>=24dp) for " + ctxLabel,
                                vm.bottomBtnPx >= Math.round(24f * d));
                    }
                }
            }
        }
    }

    @Test
    public void fitTextSizeShrinksForWideSerifFontsAndPunctuationWeightLeavesRoomForLongLabels() {
        // Simulate a wide serif font where "Авто·голос" (10 chars) is 0.78 * sizePx per char
        GigaAmVoiceOverlay.WidthMeasurer wideSerif = sizePx -> 10f * 0.78f * sizePx;
        float fitted = GigaAmVoiceOverlay.computeFitTextSizePx(210f, 18f, 36f, wideSerif);
        assertTrue("Fitted size must fit within 210px (got width " + wideSerif.measure(fitted) + ")",
                wideSerif.measure(fitted) <= 210.5f);
        assertTrue("Fitted size should shrink below max 36px for wide font", fitted < 30f);
        assertTrue("Fitted size should stay well above min 18px", fitted > 25f);

        // Short text stays at max size without unnecessary shrinking
        float shortFitted = GigaAmVoiceOverlay.computeFitTextSizePx(210f, 18f, 36f, sizePx -> 3f * 0.6f * sizePx);
        assertEquals(36f, shortFitted, 0.01f);

        // Punctuation button ". , ? !" gets compact weight so "Авто·голос" gets wider slot
        float punctW = GigaAmVoiceOverlay.computeActionButtonWeight(VoiceOverlayLayout.ACT_PUNCT, ". , ? !", false, true);
        float langW = GigaAmVoiceOverlay.computeActionButtonWeight(VoiceOverlayLayout.ACT_MULTI_LANG, "Авто·голос", false, true);
        assertTrue("Punctuation weight (" + punctW + ") must be smaller than language button (" + langW + ")",
                punctW < langW - 0.35f);
    }

    @Test
    public void inlineLangPickerSupportAndTwoRowPickerMetricsFitWithoutOverlap() {
        assertTrue(GigaAmVoiceOverlay.supportsInlineLangPicker(GigaAmVoiceConfig.ENGINE_TINYASR));
        assertTrue(GigaAmVoiceOverlay.supportsInlineLangPicker(GigaAmVoiceConfig.ENGINE_MULTILINGUAL));
        assertFalse(GigaAmVoiceOverlay.supportsInlineLangPicker(GigaAmVoiceConfig.ENGINE_GIGAAM));
        assertFalse(GigaAmVoiceOverlay.supportsInlineLangPicker(GigaAmVoiceConfig.ENGINE_GROQ));
        assertFalse(GigaAmVoiceOverlay.supportsInlineLangPicker(null));

        float d = 3.0f;
        int bottomInset = Math.round(24f * d);
        for (int usableDp : new int[]{180, 220, 260, 320}) {
            int cardH = Math.round(usableDp * d) + bottomInset;
            VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
            GigaAmVoiceOverlay.VerticalMetrics vm2 = GigaAmVoiceOverlay.computeVerticalMetrics(
                    cardH, bottomInset, d, l, 0, true, true, 2, false);
            int availPx = Math.max(Math.round(76f * d), cardH - bottomInset - Math.round(72f * d));
            assertTrue("2-row picker content (" + vm2.totalContentPx() + "px) must fit avail (" + availPx + "px) at " + usableDp + "dp",
                    vm2.totalContentPx() <= availPx + Math.round(3f * d));
            assertTrue("Bottom row must stay tappable at " + usableDp + "dp", vm2.bottomBtnPx >= Math.round(22f * d));
        }
    }

    @Test
    public void continuousFlexSlidersAndV1JsonMigrationWorkCleanly() {
        // Legacy v1 JSON without heightPercent/widthPercent/bottomMarginDp migrates cleanly
        VoiceOverlayLayout v1 = VoiceOverlayLayout.fromJson(
                "{\"v\":1,\"preset\":\"one_hand\",\"height\":\"tall\",\"panelSide\":\"left\",\"indicator\":\"minimal\"}");
        assertEquals(120, v1.heightPercent);
        assertEquals(VoiceOverlayLayout.DEFAULT_ONE_HAND_WIDTH_PERCENT, v1.widthPercent);
        assertEquals(0, v1.bottomMarginDp);
        assertTrue(v1.isOneHandActive());

        // Continuous setters clamp & sync modes
        v1.setHeightPercentClamped(135);
        assertEquals(135, v1.heightPercent);
        assertEquals(VoiceOverlayLayout.HEIGHT_TALL, v1.heightMode);

        v1.setWidthPercentClamped(84);
        assertEquals(84, v1.widthPercent);
        assertEquals(VoiceOverlayLayout.SIDE_LEFT, v1.panelSide);

        v1.setWidthPercentClamped(98);
        assertEquals(100, v1.widthPercent);
        assertEquals(VoiceOverlayLayout.SIDE_FULL, v1.panelSide);

        v1.setBottomMarginClamped(20);
        assertEquals(20, v1.bottomMarginDp);

        VoiceOverlayLayout rt = VoiceOverlayLayout.fromJson(v1.toJson());
        assertEquals(135, rt.heightPercent);
        assertEquals(100, rt.widthPercent);
        assertEquals(20, rt.bottomMarginDp);

        // Editor Blocks & Size tab renders sliders and indicator size chips for all styles
        View editor = VoiceOverlayEditor.build(context, rt, 0, 1, null);
        List<android.widget.SeekBar> bars = new ArrayList<>();
        collectViewsOfType(editor, android.widget.SeekBar.class, bars);
        assertEquals("Blocks & size tab must render Width, Height and Bottom offset sliders", 3, bars.size());
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    public void blocksTabHeightSliderThumbIsNeverClippedAboveFooter() {
        float d = context.getResources().getDisplayMetrics().density;
        int widthPx = Math.round(360f * d);
        int bottomInsetPx = Math.round(18f * d);
        int[] heightsDp = {265, 287};
        String[] styles = {
                VoiceOverlayLayout.STYLE_CARD,
                VoiceOverlayLayout.STYLE_GLASS,
                VoiceOverlayLayout.STYLE_CAPSULE
        };
        for (int hDp : heightsDp) {
            int heightPx = Math.round(hDp * d);
            for (String style : styles) {
                VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
                l.surfaceStyle = style;
                l.setHeightPercentClamped(124);
                View editor = VoiceOverlayEditor.build(context, l, bottomInsetPx, 1, null);
                editor.measure(
                        View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY));
                editor.layout(0, 0, widthPx, heightPx);

                ScrollView scroll = findFirstViewOfType(editor, ScrollView.class);
                assertTrue("ScrollView must exist", scroll != null);
                List<android.widget.SeekBar> bars = new ArrayList<>();
                collectViewsOfType(scroll, android.widget.SeekBar.class, bars);
                assertEquals(3, bars.size());
                int usableScrollBottom = scroll.getHeight() - scroll.getPaddingBottom();
                int widthSliderBottom = relativeBottom(bars.get(0), scroll);
                int heightSliderBottom = relativeBottom(bars.get(1), scroll);
                assertTrue("Width slider (" + widthSliderBottom + ") must fit above footer ("
                                + usableScrollBottom + ") in " + style + " @" + hDp + "dp",
                        widthSliderBottom <= usableScrollBottom);
                assertTrue("Height slider (" + heightSliderBottom + ") must fit completely unclipped above footer ("
                                + usableScrollBottom + ") in " + style + " @" + hDp + "dp",
                        heightSliderBottom <= usableScrollBottom);

                // Ensure the "Bottom offset" label below Height presets is never sliced in half at the fold
                TextView bottomOffsetTv = findTextViewContaining(scroll, "Bottom offset");
                if (bottomOffsetTv == null) bottomOffsetTv = findTextViewContaining(scroll, "Отступ снизу");
                assertTrue("Bottom offset header must exist", bottomOffsetTv != null);
                int boTop = relativeBottom(bottomOffsetTv, scroll) - bottomOffsetTv.getHeight();
                int boBot = relativeBottom(bottomOffsetTv, scroll);
                boolean halfSliced = boTop < usableScrollBottom && boBot > usableScrollBottom;
                assertFalse("Bottom offset header (" + boTop + ".." + boBot + ") must not be sliced across fold "
                                + usableScrollBottom + " in " + style + " @" + hDp + "dp",
                        halfSliced);
            }
        }
    }

    @Test
    public void proportionalActionWeightsGiveLongLabelsMoreRoomThanAiButton() {
        float wCopy = GigaAmVoiceOverlay.computeActionButtonWeight(
                VoiceOverlayLayout.ACT_COPY, "Копировать", false, true);
        float wSelect = GigaAmVoiceOverlay.computeActionButtonWeight(
                VoiceOverlayLayout.ACT_SELECT, "Выделить", false, true);
        float wClear = GigaAmVoiceOverlay.computeActionButtonWeight(
                VoiceOverlayLayout.ACT_CLEAR, "Стереть", false, true);
        float wAi = GigaAmVoiceOverlay.computeActionButtonWeight(
                VoiceOverlayLayout.ACT_AI, "AI", true, true);
        assertTrue("Copy (" + wCopy + ") must get notably more width than AI (" + wAi + ")",
                wCopy > wAi + 0.35f);
        assertTrue("Select (" + wSelect + ") must get more width than AI (" + wAi + ")",
                wSelect > wAi + 0.20f);
        assertTrue("Clear (" + wClear + ") must get more width than AI (" + wAi + ")",
                wClear > wAi + 0.15f);
    }

    @Test
    public void boundedCenterLayoutPreventsClippingEvenWhenSqueezedByModelPicker() {
        float d = 2.8125f;
        GigaAmVoiceOverlay.BoundedCenterLayout center = new GigaAmVoiceOverlay.BoundedCenterLayout(context, d);
        TextView st = new TextView(context);
        st.setText("Говорите…");
        android.widget.LinearLayout.LayoutParams slp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(18f * d));
        slp.bottomMargin = Math.round(3f * d);
        center.addView(st, slp);

        VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        VoiceOverlayIndicator.LiveIndicatorView ind = new VoiceOverlayIndicator.LiveIndicatorView(
                context, VoiceOverlayLayout.IND_CAPSULE, VoiceOverlayEditor.Palette.of(true, l), true, false, false);
        center.addView(ind, new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(50f * d)));

        int wPx = Math.round(340f * d);
        int tightPx = Math.round(36f * d);
        center.measure(
                View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(tightPx, View.MeasureSpec.EXACTLY));
        center.layout(0, 0, wPx, tightPx);

        assertTrue("Indicator bottom (" + ind.getBottom() + ") must stay <= center height (" + tightPx + ")",
                ind.getBottom() <= tightPx);
        assertTrue("Indicator top (" + ind.getTop() + ") must stay >= 0", ind.getTop() >= 0);
        assertTrue("Indicator must stay clearly visible (>= 28dp)",
                ind.getHeight() >= Math.round(28f * d));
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

    @Test
    public void floatingAndSwiftKeyOneHandAnchorsTrackRealFrameBounds() {
        float d = 3.0f;
        int areaW = Math.round(360f * d);
        int areaH = Math.round(640f * d);
        int nav3Btn = Math.round(48f * d);

        // 1. Floating (undocked) SwiftKey hovering 120dp above the bottom
        int floatW = Math.round(300f * d);
        int floatH = Math.round(220f * d);
        int floatLeft = Math.round(30f * d);
        int floatTop = areaH - Math.round(120f * d) - floatH;
        GigaAmVoiceOverlay.KeyboardAnchorBounds fl = GigaAmVoiceOverlay.computeAnchorFromFrames(
                areaW, areaH, nav3Btn, floatLeft, floatTop, floatW, floatH, floatLeft, floatW, floatH, d);
        assertTrue("Floating keyboard must be detected", fl.isFloating);
        assertFalse(fl.isSwiftKeyOneHand);
        assertEquals(floatLeft, fl.leftInArea);
        assertEquals(floatW, fl.width);
        assertEquals(floatH, fl.bodyHeight);
        assertEquals(Math.round(120f * d), fl.floatBottomGap);

        // 2. SwiftKey's own one-handed mode docked to the right (left rail 56dp, keys 304dp)
        int dockedH = Math.round(250f * d);
        int dockedTop = areaH - dockedH;
        int skOneHandLeft = Math.round(56f * d);
        int skOneHandW = areaW - skOneHandLeft;
        GigaAmVoiceOverlay.KeyboardAnchorBounds oh = GigaAmVoiceOverlay.computeAnchorFromFrames(
                areaW, areaH, nav3Btn, 0, dockedTop, areaW, dockedH, skOneHandLeft, skOneHandW, dockedH, d);
        assertFalse(oh.isFloating);
        assertTrue("SwiftKey one-handed mode must be detected", oh.isSwiftKeyOneHand);
        assertEquals(skOneHandLeft, oh.leftInArea);
        assertEquals(skOneHandW, oh.width);
        assertEquals(dockedH, oh.bodyHeight);

        // 3. Standard docked full-width keyboard
        GigaAmVoiceOverlay.KeyboardAnchorBounds std = GigaAmVoiceOverlay.computeAnchorFromFrames(
                areaW, areaH, nav3Btn, 0, dockedTop, areaW, dockedH, 0, areaW, dockedH, d);
        assertFalse(std.isFloating);
        assertFalse(std.isSwiftKeyOneHand);
        assertEquals(0, std.leftInArea);
        assertEquals(areaW, std.width);
        assertEquals(dockedH, std.bodyHeight);

        // 4. Docked full-width keyboard with Android 14-16 globe/hide chin bar (~30dp below keyboard_frame)
        int navGest = Math.round(18f * d);
        int chinGap = navGest + Math.round(28f * d); // 46dp total gap below keyboard_frame
        int chinKfH = Math.round(223f * d);
        int chinKfTop = areaH - chinKfH - chinGap;
        GigaAmVoiceOverlay.KeyboardAnchorBounds chinDocked = GigaAmVoiceOverlay.computeAnchorFromFrames(
                areaW, areaH, navGest, 0, chinKfTop, areaW, chinKfH, 0, areaW, chinKfH + chinGap, d);
        assertFalse("Docked full-width keyboard with gesture chin must NOT be classified as floating",
                chinDocked.isFloating);
        assertFalse(chinDocked.isSwiftKeyOneHand);
        assertEquals(areaW, chinDocked.width);
        assertEquals(chinKfH + chinGap, chinDocked.bodyHeight);

        // 4. Floating VoiceOverlayEditor uses rounded 4-corner card and fixed-dp Preview button (no wrap-content autosize clip)
        VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        View floatingEditor = VoiceOverlayEditor.build(context, l, 0, 0, false, true, null);
        TextView previewBtn = findTextViewContaining(floatingEditor, "Просмотр");
        if (previewBtn == null) previewBtn = findTextViewContaining(floatingEditor, "Preview");
        assertTrue("Preview button must exist in floating editor", previewBtn != null);
        assertEquals("WRAP_CONTENT preview button must not use uniform autosize",
                TextView.AUTO_SIZE_TEXT_TYPE_NONE, previewBtn.getAutoSizeTextType());
        View card = ((ViewGroup) floatingEditor).getChildAt(0);
        assertTrue("Floating editor card must have GradientDrawable background",
                card.getBackground() instanceof android.graphics.drawable.GradientDrawable);
        float[] radii = ((android.graphics.drawable.GradientDrawable) card.getBackground()).getCornerRadii();
        assertTrue("Floating editor must use uniform 4-corner radius (not flat bottom)",
                radii == null || (radii.length == 8 && radii[4] > 0f && radii[6] > 0f));
    }

    @Test
    public void editorHeightNeverExceedsInputAreaInLandscapeAndRendersCompactly() {
        float d = context.getResources().getDisplayMetrics().density;
        int landscapeAreaH = Math.round(180f * d);
        int landscapeBodyH = Math.round(150f * d);
        int navInset = Math.round(0f * d);

        int editorH = GigaAmVoiceOverlay.computeEditorHeightForBounds(
                landscapeAreaH, landscapeAreaH, landscapeBodyH, navInset, d);
        assertTrue("Editor height (" + editorH + ") must NEVER exceed inputArea (" + landscapeAreaH + ")",
                editorH <= landscapeAreaH);
        assertTrue("Editor height must stay >= body height", editorH >= landscapeBodyH);

        // Render compact landscape editor at 1.5x fontScale without clipping footer
        context.getResources().getConfiguration().fontScale = 1.5f;
        try {
            VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_EDITOR);
            View editor = VoiceOverlayEditor.build(context, l, navInset, 0, true, null);
            int wPx = Math.round(720f * d);
            editor.measure(
                    View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(editorH, View.MeasureSpec.EXACTLY));
            editor.layout(0, 0, wPx, editorH);
            assertEquals(editorH, editor.getHeight());
            Bitmap bmp = Bitmap.createBitmap(wPx, editorH, Bitmap.Config.ARGB_8888);
            editor.draw(new Canvas(bmp));
            bmp.recycle();
        } finally {
            context.getResources().getConfiguration().fontScale = 1.0f;
        }
    }

    @Test
    public void bottomMarginClampsInLandscapeNeverPushesOverPredictionsAndAvoidsDoubleInset() {
        float d = 3.0f;
        int nav3Btn = Math.round(48f * d);
        int landscapeBodyH = Math.round(160f * d);
        int ceilingH = Math.round(220f * d);

        VoiceOverlayLayout l = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        l.setBottomMarginClamped(36);
        int effLandscape = GigaAmVoiceOverlay.computeEffectiveBottomMarginDp(landscapeBodyH, 0, d, l, false);
        assertTrue("Landscape effective margin (" + effLandscape + "dp) must clamp <= 18dp", effLandscape <= 18);

        int cardH = GigaAmVoiceOverlay.computeLiveCardHeightForBounds(landscapeBodyH, ceilingH, 0, d, l, false);
        assertTrue("Standard 100% height (" + cardH + ") must NOT climb above keyboardBodyH (" + landscapeBodyH + ")",
                cardH <= landscapeBodyH);

        // Lifted STYLE_CARD with 3-button nav bar puts bottomInset into margin once, not also into card paddingBottom
        android.widget.FrameLayout wrapper = new android.widget.FrameLayout(context);
        android.widget.LinearLayout card = new android.widget.LinearLayout(context);
        wrapper.addView(card);
        VoiceOverlayEditor.applySurface(wrapper, card,
                VoiceOverlayEditor.Palette.of(true, l), l, d, nav3Btn, false, false, 20);
        android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) card.getLayoutParams();
        assertEquals(nav3Btn + Math.round(20f * d), lp.bottomMargin);
        assertTrue("Card paddingBottom (" + card.getPaddingBottom() + ") must not double-count nav inset (" + nav3Btn + ")",
                card.getPaddingBottom() < nav3Btn);
    }

    @Test
    public void denseOneHandLabelsCompactCleanlyAndAutoSizeUsesDipFloor() {
        String tightCopy = GigaAmVoiceOverlay.resolveActionButtonLabel(
                context, VoiceOverlayLayout.ACT_COPY, true, true, false);
        String ultraSelect = GigaAmVoiceOverlay.resolveActionButtonLabel(
                context, VoiceOverlayLayout.ACT_SELECT, true, true, true);
        String ultraCancel = GigaAmVoiceOverlay.resolveActionButtonLabel(
                context, VoiceOverlayLayout.ACT_CANCEL, false, true, true);
        assertTrue("Tight copy label must stay compact: " + tightCopy, tightCopy.length() <= 6);
        assertTrue("Ultra-tight select label must stay compact: " + ultraSelect, ultraSelect.length() <= 6);
        assertTrue("Ultra-tight cancel label must stay compact: " + ultraCancel, ultraCancel.length() <= 6);

        float d = context.getResources().getDisplayMetrics().density;
        context.getResources().getConfiguration().fontScale = 1.5f;
        try {
            TextView tv = new TextView(context);
            GigaAmVoiceOverlay.applyActionButtonAutoSize(tv, 11f, Math.round(30f * d), d);
            assertEquals(TextView.AUTO_SIZE_TEXT_TYPE_UNIFORM, tv.getAutoSizeTextType());
            assertEquals("AutoSize min must stay in DIP (unaffected by 1.5x fontScale)",
                    Math.round(6f * d), tv.getAutoSizeMinTextSize());
        } finally {
            context.getResources().getConfiguration().fontScale = 1.0f;
        }
    }

    @Test
    public void buttonLabelStyleAndMatchKeyboardHeightRoundTripAndIconsAreDistinct() {
        VoiceOverlayLayout def = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        assertEquals(VoiceOverlayLayout.BTN_STYLE_AUTO, def.buttonLabelStyle);
        assertFalse(def.matchKeyboardHeight);

        def.buttonLabelStyle = VoiceOverlayLayout.BTN_STYLE_ICONS;
        def.matchKeyboardHeight = true;
        VoiceOverlayLayout copy = def.copy();
        assertEquals(VoiceOverlayLayout.BTN_STYLE_ICONS, copy.buttonLabelStyle);
        assertTrue(copy.matchKeyboardHeight);

        VoiceOverlayLayout restored = VoiceOverlayLayout.fromJson(def.toJson());
        assertEquals(VoiceOverlayLayout.BTN_STYLE_ICONS, restored.buttonLabelStyle);
        assertTrue(restored.matchKeyboardHeight);

        VoiceOverlayLayout bad = VoiceOverlayLayout.fromJson("{\"btnStyle\":\"emoji_only\",\"matchKbdH\":true}");
        assertEquals(VoiceOverlayLayout.BTN_STYLE_AUTO, bad.buttonLabelStyle);
        assertTrue(bad.matchKeyboardHeight);

        // Changing height slider manually disables matchKeyboardHeight
        restored.setHeightPercentClamped(90);
        assertFalse(restored.matchKeyboardHeight);

        // Match keyboard height fills ceiling flush with keyboard top
        restored.matchKeyboardHeight = true;
        int bodyH = 720;
        int fullKbdH = 850;
        assertEquals(fullKbdH, GigaAmVoiceOverlay.computeLiveCardHeightForBounds(
                bodyH, fullKbdH, 54, 3.0f, restored, false));

        // Distinct icons for Clear (eraser) vs Clear All (trash) vs Settings (gear)
        assertEquals(VoiceOverlayIcons.ICON_ERASER, VoiceOverlayIcons.actionButtonIcon(VoiceOverlayLayout.ACT_CLEAR));
        assertEquals(VoiceOverlayIcons.ICON_TRASH, VoiceOverlayIcons.actionButtonIcon(VoiceOverlayLayout.ACT_CLEAR_ALL));
        assertEquals(VoiceOverlayIcons.ICON_GEAR, VoiceOverlayIcons.actionButtonIcon(VoiceOverlayLayout.ACT_SETTINGS));
        assertEquals(VoiceOverlayIcons.ICON_COPY, VoiceOverlayIcons.actionButtonIcon(VoiceOverlayLayout.ACT_COPY));
        assertEquals(VoiceOverlayIcons.ICON_PASTE, VoiceOverlayIcons.actionButtonIcon(VoiceOverlayLayout.ACT_PASTE));
        assertEquals(VoiceOverlayIcons.ICON_SELECT_ALL, VoiceOverlayIcons.actionButtonIcon(VoiceOverlayLayout.ACT_SELECT));
        assertEquals(VoiceOverlayIcons.ICON_GLOBE, VoiceOverlayIcons.actionButtonIcon(VoiceOverlayLayout.ACT_MULTI_LANG));

        // shouldUseActionIcon behavior across Auto / Text / Icons
        VoiceOverlayLayout autoLayout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        assertFalse(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_CLEAR, false, 4, false));
        assertTrue(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_CLEAR, true, 5, false));
        assertTrue(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_COPY, true, 6, true));

        autoLayout.buttonLabelStyle = VoiceOverlayLayout.BTN_STYLE_TEXT;
        assertFalse(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_CLEAR, true, 6, true));
        assertFalse(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_SETTINGS, true, 6, true));
        assertTrue(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_NEWLINE, false, 3, false));

        autoLayout.buttonLabelStyle = VoiceOverlayLayout.BTN_STYLE_ICONS;
        assertTrue(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_CLEAR, false, 3, false));
        assertTrue(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_DONE, false, 3, false));
        assertTrue(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_CANCEL, false, 3, false));
        assertTrue(GigaAmVoiceOverlay.shouldUseActionIcon(autoLayout, VoiceOverlayLayout.ACT_MULTI_LANG, false, 3, false));
    }

    @Test
    public void tinyAsrDetectedLangBadgeAndPanelHintPersistenceWorkCleanly() {
        GigaAmVoiceConfig.setEngine(context, GigaAmVoiceConfig.ENGINE_TINYASR);
        GigaAmVoiceConfig.setTinyAsrLang(context, GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE);
        GigaAmVoiceOverlay.setDetectedTinyAsrLang("");
        String before = GigaAmVoiceOverlay.formatEngineLabel(context);
        assertTrue("Expected TinyASR auto label without lang suffix: " + before,
                before.startsWith("TinyASR · ") && !before.contains("(RU)"));

        GigaAmVoiceOverlay.setDetectedTinyAsrLang("uk");
        String withUk = GigaAmVoiceOverlay.formatEngineLabel(context);
        assertTrue("Expected detected UK badge: " + withUk, withUk.endsWith("(UK)"));

        GigaAmVoiceOverlay.setDetectedTinyAsrLang("ru");
        String withRu = GigaAmVoiceOverlay.formatEngineLabel(context);
        assertTrue("Expected detected RU badge: " + withRu, withRu.endsWith("(RU)"));

        GigaAmVoiceOverlay.setDetectedTinyAsrLang("");
        assertFalse(GigaAmVoiceConfig.isPanelHintSeen(context));
        GigaAmVoiceConfig.setPanelHintSeen(context, true);
        assertTrue(GigaAmVoiceConfig.isPanelHintSeen(context));
        GigaAmVoiceConfig.setPanelHintSeen(context, false);
        assertFalse(GigaAmVoiceConfig.isPanelHintSeen(context));
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    public void editorKeepsShellMountedInPlaceAndPreservesScrollPositionAcrossEdits() {
        float d = context.getResources().getDisplayMetrics().density;
        int wPx = Math.round(360f * d);
        int hPx = Math.round(287f * d);

        VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        View editor = VoiceOverlayEditor.build(context, layout, Math.round(18f * d), 1, null);
        editor.measure(
                View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY));
        editor.layout(0, 0, wPx, hPx);

        ScrollView scrollBefore = findFirstViewOfType(editor, ScrollView.class);
        TextView previewBefore = findTextViewContaining(editor, "Просмотр");
        if (previewBefore == null) previewBefore = findTextViewContaining(editor, "Preview");
        TextView saveBefore = findTextViewContaining(editor, "Сохранить");
        if (saveBefore == null) saveBefore = findTextViewContaining(editor, "Save");
        assertTrue(scrollBefore != null && previewBefore != null && saveBefore != null);

        // Scroll Blocks tab down and toggle "Match keyboard" -> shell & scrollY must stay identical
        int targetScrollY = 120;
        scrollBefore.scrollTo(0, targetScrollY);
        assertEquals(targetScrollY, scrollBefore.getScrollY());

        TextView matchChip = findTextViewContaining(editor, "По высоте клав.");
        if (matchChip == null) matchChip = findTextViewContaining(editor, "Match keyboard");
        assertTrue("Match keyboard chip must exist in Blocks tab", matchChip != null);
        matchChip.performClick();

        ScrollView scrollAfter = findFirstViewOfType(editor, ScrollView.class);
        TextView previewAfter = findTextViewContaining(editor, "Просмотр");
        if (previewAfter == null) previewAfter = findTextViewContaining(editor, "Preview");
        TextView saveAfter = findTextViewContaining(editor, "Сохранить");
        if (saveAfter == null) saveAfter = findTextViewContaining(editor, "Save");

        assertTrue("ScrollView instance must stay mounted in-place", scrollBefore == scrollAfter);
        assertTrue("Header Preview button must stay mounted in-place", previewBefore == previewAfter);
        assertTrue("Footer Save button must stay mounted in-place", saveBefore == saveAfter);
        assertEquals("Scroll position must remain pinned immediately after toggle", targetScrollY, scrollAfter.getScrollY());

        View topFade = editor.findViewWithTag("editor_top_fade");
        assertTrue("Top scroll fade view must exist in editor", topFade != null);
        assertEquals("Top fade must be visible when scrolled down", View.VISIBLE, topFade.getVisibility());

        TextView resetBtn = findTextViewContaining(editor, "Сброс");
        if (resetBtn == null) resetBtn = findTextViewContaining(editor, "Reset");
        assertTrue("Reset button must exist", resetBtn != null);
        resetBtn.performClick();
        assertEquals("Top fade must hide after reset scrolls to top", View.INVISIBLE, topFade.getVisibility());
    }

    @Test
    public void previewDimsSheetBackdropAndRealDpWidthAutoModeMatchGboardBeta11() {
        // 1. Exact dimensions in preview status (with and without bottom offset)
        VoiceOverlayLayout full = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        String fullStatus = GigaAmVoiceOverlay.formatPreviewStatus(full, 0);
        assertTrue("Full preview status must include 100%x100%: " + fullStatus,
                fullStatus.contains("100%\u00d7100%") && !fullStatus.contains("dp"));

        VoiceOverlayLayout oneHand = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND);
        oneHand.setWidthPercentClamped(78);
        oneHand.setHeightPercentClamped(115);
        oneHand.setBottomMarginClamped(24);
        String oneHandStatus = GigaAmVoiceOverlay.formatPreviewStatus(oneHand, 24);
        assertTrue("One-hand preview status must include exact dims + offset: " + oneHandStatus,
                oneHandStatus.contains("78%\u00d7115% +24dp"));

        // 2. Narrow threshold uses real card width in dp (landscape one-hand stays text in Auto)
        assertTrue("Portrait one-hand 281dp is narrow", GigaAmVoiceOverlay.isNarrowCardWidthDp(281f));
        assertTrue("Compact 320dp phone is narrow", GigaAmVoiceOverlay.isNarrowCardWidthDp(320f));
        assertFalse("Portrait full-width 360dp is not narrow", GigaAmVoiceOverlay.isNarrowCardWidthDp(360f));
        assertFalse("Landscape one-hand 608dp is not narrow", GigaAmVoiceOverlay.isNarrowCardWidthDp(608f));

        // 3. Narrowed card with zero bottom offset gets solid sheet backdrop; lifted/floating/full stay transparent
        float d = context.getResources().getDisplayMetrics().density;
        android.widget.FrameLayout wNarrow = new android.widget.FrameLayout(context);
        android.widget.LinearLayout cNarrow = new android.widget.LinearLayout(context);
        wNarrow.addView(cNarrow);
        VoiceOverlayLayout narrowZero = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_ONE_HAND);
        narrowZero.setBottomMarginClamped(0);
        VoiceOverlayEditor.applySurface(wNarrow, cNarrow,
                VoiceOverlayEditor.Palette.of(true, narrowZero), narrowZero, d, Math.round(18 * d), false, false, 0);
        assertTrue("Narrowed zero-offset card must draw solid sheet backdrop",
                wNarrow.getBackground() instanceof android.graphics.drawable.GradientDrawable);

        android.widget.FrameLayout wLifted = new android.widget.FrameLayout(context);
        android.widget.LinearLayout cLifted = new android.widget.LinearLayout(context);
        wLifted.addView(cLifted);
        VoiceOverlayEditor.applySurface(wLifted, cLifted,
                VoiceOverlayEditor.Palette.of(true, narrowZero), narrowZero, d, Math.round(18 * d), false, false, 20);
        assertTrue("Lifted card must keep transparent wrapper",
                wLifted.getBackground() instanceof android.graphics.drawable.ColorDrawable
                        && ((android.graphics.drawable.ColorDrawable) wLifted.getBackground()).getColor()
                        == android.graphics.Color.TRANSPARENT);
    }

    @Test
    public void voiceOverlayGesturesSerializeRoundTripAndDefaultSafely() {
        // Legacy JSON without gesture fields must hydrate with intuitive safe defaults (swipe-up OFF, zone invisible)
        VoiceOverlayLayout legacy = VoiceOverlayLayout.fromJson("{\"v\":2,\"preset\":\"minimal\"}");
        assertTrue(legacy.gesturesEnabled);
        assertEquals(VoiceOverlayLayout.GEST_AREA_CENTER, legacy.gestureAreaMode);
        assertFalse(legacy.gestureRectShowBorder);
        assertEquals(VoiceOverlayLayout.ACT_DONE, legacy.gestureSwipeLeft);
        assertEquals(VoiceOverlayLayout.ACT_BACKSPACE_WORD, legacy.gestureSwipeRight);
        assertEquals(VoiceOverlayLayout.GEST_NONE, legacy.gestureSwipeUp);
        assertEquals(VoiceOverlayLayout.ACT_CANCEL, legacy.gestureSwipeDown);
        assertEquals(VoiceOverlayLayout.GEST_PAUSE, legacy.gestureTap);
        assertEquals(VoiceOverlayLayout.GEST_NONE, legacy.gestureLongPress);

        // Custom gesture mapping + custom rectangle round-trips cleanly
        VoiceOverlayLayout custom = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        custom.gesturesEnabled = false;
        custom.gestureAreaMode = VoiceOverlayLayout.GEST_AREA_RECT;
        custom.gestureRectShowBorder = true;
        custom.gestureRectLeft = 0.25f;
        custom.gestureRectTop = 0.30f;
        custom.gestureRectRight = 0.85f;
        custom.gestureRectBottom = 0.90f;
        custom.gestureSwipeLeft = VoiceOverlayLayout.ACT_SEND;
        custom.gestureSwipeRight = VoiceOverlayLayout.ACT_MULTI_LANG;
        custom.gestureSwipeUp = VoiceOverlayLayout.GEST_TTS_SPEAK;
        custom.gestureSwipeDown = VoiceOverlayLayout.ACT_CLEAR;
        custom.gestureTap = VoiceOverlayLayout.ACT_DONE;
        custom.gestureLongPress = VoiceOverlayLayout.GEST_SWITCH_ENGINE;

        VoiceOverlayLayout rt = VoiceOverlayLayout.fromJson(custom.toJson());
        assertFalse(rt.gesturesEnabled);
        assertEquals(VoiceOverlayLayout.GEST_AREA_RECT, rt.gestureAreaMode);
        assertTrue(rt.gestureRectShowBorder);
        assertEquals(0.25f, rt.gestureRectLeft, 0.005f);
        assertEquals(0.30f, rt.gestureRectTop, 0.005f);
        assertEquals(0.85f, rt.gestureRectRight, 0.005f);
        assertEquals(0.90f, rt.gestureRectBottom, 0.005f);
        assertEquals(VoiceOverlayLayout.ACT_SEND, rt.gestureSwipeLeft);
        assertEquals(VoiceOverlayLayout.ACT_MULTI_LANG, rt.gestureSwipeRight);
        assertEquals(VoiceOverlayLayout.GEST_TTS_SPEAK, rt.gestureSwipeUp);
        assertEquals(VoiceOverlayLayout.ACT_CLEAR, rt.gestureSwipeDown);
        assertEquals(VoiceOverlayLayout.ACT_DONE, rt.gestureTap);
        assertEquals(VoiceOverlayLayout.GEST_SWITCH_ENGINE, rt.gestureLongPress);
    }

    @Test
    public void gestureControllerClassifiesSwipesAndGuardsScreenEdges() {
        float thresh = 100f;
        assertEquals(VoiceOverlayGestureController.DIR_LEFT,
                VoiceOverlayGestureController.classifySwipe(-120f, 15f, thresh));
        assertEquals(VoiceOverlayGestureController.DIR_RIGHT,
                VoiceOverlayGestureController.classifySwipe(130f, -20f, thresh));
        assertEquals(VoiceOverlayGestureController.DIR_UP,
                VoiceOverlayGestureController.classifySwipe(10f, -125f, thresh));
        assertEquals(VoiceOverlayGestureController.DIR_DOWN,
                VoiceOverlayGestureController.classifySwipe(-12f, 125f, thresh));
        // Below threshold -> none
        assertEquals(VoiceOverlayGestureController.DIR_NONE,
                VoiceOverlayGestureController.classifySwipe(-60f, 0f, thresh));
        // Ambiguous diagonal -> none
        assertEquals(VoiceOverlayGestureController.DIR_NONE,
                VoiceOverlayGestureController.classifySwipe(110f, 105f, thresh));

        // Screen edge back-gesture guard
        assertTrue(VoiceOverlayGestureController.isNearScreenEdge(10f, 1080, 72f));
        assertTrue(VoiceOverlayGestureController.isNearScreenEdge(1060f, 1080, 72f));
        assertFalse(VoiceOverlayGestureController.isNearScreenEdge(540f, 1080, 72f));
    }

    @Test
    public void gestureStageFrameFiresSwipeLeftAndCancelsOnPullBack() {
        VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(true, layout);
        float d = context.getResources().getDisplayMetrics().density;
        final String[] fired = {null};
        VoiceOverlayGestureController.GestureStageFrame stage =
                new VoiceOverlayGestureController.GestureStageFrame(
                        context, layout, pal, d, (dir, act) -> fired[0] = dir + ":" + act);
        stage.mountFeedbackPill();

        // 1. Swipe left past threshold from center -> fires ACT_DONE
        long t = 1000L;
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 200f - 80f * d, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 200f - 80f * d, 100f, 0));
        assertEquals(VoiceOverlayGestureController.DIR_LEFT + ":" + VoiceOverlayLayout.ACT_DONE, fired[0]);

        // 2. Drag past threshold then pull back to start -> cancels cleanly
        fired[0] = null;
        t = 2000L;
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 200f - 80f * d, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_MOVE, 200f - 5f * d, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, 200f - 5f * d, 100f, 0));
        assertEquals(null, fired[0]);

        // 3. Clean tap in center -> fires default GEST_PAUSE
        t = 3000L;
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 30, android.view.MotionEvent.ACTION_UP, 200f, 100f, 0));
        assertEquals(VoiceOverlayGestureController.DIR_TAP + ":" + VoiceOverlayLayout.GEST_PAUSE, fired[0]);
    }

    @Test
    public void editorGesturesTabRendersSlotsAndReassignsAction() {
        VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        final VoiceOverlayLayout[] saved = {null};
        View editor = VoiceOverlayEditor.build(context, layout, 0, 3, new VoiceOverlayEditor.Callbacks() {
            @Override public void onSave(VoiceOverlayLayout l) { saved[0] = l; }
            @Override public void onCancel() {}
            @Override public void onPreviewRequested(VoiceOverlayLayout l, Runnable back) {}
            @Override public void onLiveChromeChanged(VoiceOverlayLayout l) {}
        });
        assertTrue("Gestures tab toggle must render",
                findTextViewContaining(editor, "Panel gestures: On") != null
                        || findTextViewContaining(editor, "Жесты на панели: Вкл") != null);
        TextView leftSlot = findTextViewContaining(editor, "Swipe left");
        if (leftSlot == null) leftSlot = findTextViewContaining(editor, "Свайп влево");
        assertTrue("Swipe left slot must render", leftSlot != null);
        ((View) leftSlot.getParent()).performClick();

        TextView ttsOpt = findTextViewContaining(editor, "Read aloud (TTS)");
        if (ttsOpt == null) ttsOpt = findTextViewContaining(editor, "Озвучить (TTS)");
        assertTrue("Inline action picker must expose TTS option", ttsOpt != null);
        ttsOpt.performClick();

        TextView saveBtn = findTextViewContaining(editor, "Save");
        if (saveBtn == null) saveBtn = findTextViewContaining(editor, "Сохранить");
        saveBtn.performClick();
        assertEquals(VoiceOverlayLayout.GEST_TTS_SPEAK, saved[0].gestureSwipeLeft);
    }

    @Test
    public void gestureStageFrameGuardsAgainstEdgeCases() {
        VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(true, layout);
        float d = context.getResources().getDisplayMetrics().density;
        final List<String> fired = new ArrayList<>();
        final boolean[] busy = {false};
        final long mountTime = 5000L;

        VoiceOverlayGestureController.GestureStageFrame stage =
                new VoiceOverlayGestureController.GestureStageFrame(
                        context, layout, pal, d,
                        (dir, act) -> fired.add(dir + ":" + act),
                        () -> busy[0],
                        mountTime);
        stage.mountFeedbackPill();

        // 1. Mount grace (< 220ms after mount): lingering thumb swipe from opening panel must NOT fire
        long t = mountTime + 80L;
        assertFalse(stage.onInterceptTouchEvent(
                android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0)));
        assertFalse(stage.onTouchEvent(
                android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0)));
        assertTrue(fired.isEmpty());

        // 2. Intercepts ACTION_DOWN directly after grace so clickable waveform child cannot swallow taps
        t = mountTime + 400L;
        assertTrue(stage.onInterceptTouchEvent(
                android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0)));

        // 3. Multi-touch (2nd finger / palm) mid-swipe aborts gesture cleanly
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 200f - 70f * d, 100f, 0));
        // Second pointer down
        android.view.MotionEvent.PointerProperties[] props = {
                new android.view.MotionEvent.PointerProperties(),
                new android.view.MotionEvent.PointerProperties()
        };
        props[0].id = 0; props[1].id = 1;
        android.view.MotionEvent.PointerCoords[] coords = {
                new android.view.MotionEvent.PointerCoords(),
                new android.view.MotionEvent.PointerCoords()
        };
        coords[0].x = 200f - 70f * d; coords[0].y = 100f;
        coords[1].x = 300f; coords[1].y = 120f;
        stage.onTouchEvent(android.view.MotionEvent.obtain(
                t, t + 30, android.view.MotionEvent.ACTION_POINTER_DOWN | (1 << android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 200f - 70f * d, 100f, 0));
        assertTrue("Multi-touch must abort gesture", fired.isEmpty());

        // 4. Resting thumb held >= 460ms (with long-press disabled) must NOT misfire Tap on release
        t = mountTime + 1000L;
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 650L, android.view.MotionEvent.ACTION_UP, 200f, 100f, 0));
        assertTrue("Resting thumb must not trigger tap", fired.isEmpty());

        // 5. Resize-handle busy lock blocks gestures
        busy[0] = true;
        t = mountTime + 2000L;
        assertFalse(stage.onTouchEvent(
                android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0)));
        busy[0] = false;

        // 6. Mid-swipe direction reversal (Left -> Down) fires ONLY final armed direction (Down -> CANCEL)
        t = mountTime + 2500L;
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, 200f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 200f - 70f * d, 200f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_MOVE, 200f, 200f + 75f * d, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, 200f, 200f + 75f * d, 0));
        assertEquals(1, fired.size());
        assertEquals(VoiceOverlayGestureController.DIR_DOWN + ":" + VoiceOverlayLayout.ACT_CANCEL, fired.get(0));

        // 7. Cooldown (< 260ms) blocks immediate double-fire
        long tBounce = t + 100L;
        stage.onTouchEvent(android.view.MotionEvent.obtain(tBounce, tBounce, android.view.MotionEvent.ACTION_DOWN, 200f, 200f, 0));
        stage.onTouchEvent(android.view.MotionEvent.obtain(tBounce, tBounce + 30L, android.view.MotionEvent.ACTION_UP, 200f, 200f, 0));
        assertEquals("Bounce within cooldown must be ignored", 1, fired.size());

        // 8. Adaptive threshold shrinks cleanly on narrow one-hand panels
        float narrowThresh = VoiceOverlayGestureController.effectiveSwipeThresholdPx(Math.round(120f * d), d);
        float wideThresh = VoiceOverlayGestureController.effectiveSwipeThresholdPx(Math.round(360f * d), d);
        assertTrue(narrowThresh < wideThresh);
        assertTrue(narrowThresh >= VoiceOverlayGestureController.MIN_ADAPTIVE_THRESHOLD_DP * d - 0.1f);
    }

    @Test
    public void doneButtonSwipeLeftFiresHorizontallyAndIgnoresSwipeUp() {
        VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        float d = context.getResources().getDisplayMetrics().density;
        final List<String> fired = new ArrayList<>();
        TextView doneBtn = new TextView(context);
        VoiceOverlayGestureController.attachDoneButtonSwipeLeft(
                doneBtn, layout, d, null, () -> false, (dir, act) -> fired.add(dir + ":" + act));

        // 1. Swipe UP from Done button must NEVER fire or consume
        long t = 1000L;
        doneBtn.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 900f, 500f, 0));
        doneBtn.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 900f, 500f - 80f * d, 0));
        doneBtn.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 900f, 500f - 80f * d, 0));
        assertTrue("Swipe up on Done must be ignored", fired.isEmpty());

        // 2. Swipe LEFT from Done button fires ACT_DONE
        t = 2000L;
        doneBtn.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 900f, 500f, 0));
        doneBtn.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 900f - 70f * d, 500f, 0));
        doneBtn.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 900f - 70f * d, 500f, 0));
        assertEquals(1, fired.size());
        assertEquals(VoiceOverlayGestureController.DIR_LEFT + ":" + VoiceOverlayLayout.ACT_DONE, fired.get(0));
    }

    @Test
    public void customGestureRectPassesOutsideTouchesAndSupportsMoveResize() {
        VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        layout.gestureAreaMode = VoiceOverlayLayout.GEST_AREA_RECT;
        layout.gestureRectLeft = 0.50f;
        layout.gestureRectTop = 0.25f;
        layout.gestureRectRight = 0.95f;
        layout.gestureRectBottom = 0.95f;
        VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(true, layout);
        float d = context.getResources().getDisplayMetrics().density;
        final List<String> fired = new ArrayList<>();

        VoiceOverlayGestureController.CustomGestureRectOverlay ov =
                new VoiceOverlayGestureController.CustomGestureRectOverlay(
                        context, layout, pal, d, false,
                        (dir, act) -> fired.add(dir + ":" + act),
                        () -> false, null, 0L);
        ov.layout(0, 0, 400, 400);

        // 1. Touch OUTSIDE rectangle (x=50 -> nx=0.125 < 0.50) must pass through untouched
        long t = 1000L;
        assertFalse(ov.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 50f, 200f, 0)));
        assertTrue(fired.isEmpty());

        // 2. Swipe LEFT INSIDE rectangle (x=320 -> nx=0.80) fires ACT_DONE
        t = 2000L;
        assertTrue(ov.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 320f, 200f, 0)));
        ov.onTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 320f - 80f * d, 200f, 0));
        ov.onTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 320f - 80f * d, 200f, 0));
        assertEquals(1, fired.size());
        assertEquals(VoiceOverlayGestureController.DIR_LEFT + ":" + VoiceOverlayLayout.ACT_DONE, fired.get(0));

        // 3. Edit-bounds mode moves rectangle cleanly when dragged inside
        ov.setEditBoundsMode(true);
        float oldLeft = layout.gestureRectLeft;
        t = 3000L;
        assertTrue(ov.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 300f, 200f, 0)));
        ov.onTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 220f, 200f, 0));
        ov.onTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 220f, 200f, 0));
        assertTrue("Dragging left in edit mode must decrease gestureRectLeft", layout.gestureRectLeft < oldLeft - 0.1f);
    }

    @Test
    public void customGestureRectPassesTapsThroughWhenTapDisabledAndInterceptsSwipes() {
        VoiceOverlayLayout layout = VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        layout.gestureAreaMode = VoiceOverlayLayout.GEST_AREA_RECT;
        layout.gestureTap = VoiceOverlayLayout.GEST_NONE;
        layout.gestureSwipeLeft = VoiceOverlayLayout.ACT_DONE;
        layout.gestureRectLeft = 0.20f;
        layout.gestureRectTop = 0.20f;
        layout.gestureRectRight = 0.95f;
        layout.gestureRectBottom = 0.95f;
        VoiceOverlayEditor.Palette pal = VoiceOverlayEditor.Palette.of(true, layout);
        float d = context.getResources().getDisplayMetrics().density;
        final List<String> fired = new ArrayList<>();
        final int[] childClicks = {0};
        final int[] topBarClicks = {0};
        final boolean[] pickerOpen = {false};

        android.app.Activity act = org.robolectric.Robolectric.buildActivity(android.app.Activity.class)
                .create().start().resume().visible().get();
        final List<Integer> childTouchActions = new ArrayList<>();

        VoiceOverlayGestureController.CustomGestureRectOverlay ov =
                new VoiceOverlayGestureController.CustomGestureRectOverlay(
                        act, layout, pal, d, false,
                        (dir, a) -> fired.add(dir + ":" + a),
                        () -> pickerOpen[0], null, 0L);

        android.widget.FrameLayout content = new android.widget.FrameLayout(act);
        TextView topBarBtn = new TextView(act);
        topBarBtn.setClickable(true);
        topBarBtn.setOnClickListener(v -> topBarClicks[0]++);
        content.addView(topBarBtn, new android.widget.FrameLayout.LayoutParams(400, 60));

        TextView underlyingBtn = new TextView(act);
        underlyingBtn.setClickable(true);
        underlyingBtn.setOnClickListener(v -> childClicks[0]++);
        underlyingBtn.setOnTouchListener((v, ev) -> {
            childTouchActions.add(ev.getActionMasked());
            return false;
        });
        android.widget.FrameLayout.LayoutParams btnLp = new android.widget.FrameLayout.LayoutParams(240, 240);
        btnLp.leftMargin = 100;
        btnLp.topMargin = 100;
        content.addView(underlyingBtn, btnLp);

        ov.addView(content, 0, new android.widget.FrameLayout.LayoutParams(400, 400));
        ov.setTopExclusionView(topBarBtn);
        act.setContentView(ov, new android.widget.FrameLayout.LayoutParams(400, 400));

        ov.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        ov.layout(0, 0, 400, 400);

        // 1. Short tap on underlying button inside rect passes through when gestureTap == GEST_NONE
        long t = 1000L;
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 220f, 220f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 220f, 220f, 0));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("Tap inside rect must click underlying button when Tap=Off", 1, childClicks[0]);
        assertTrue("No gesture should fire on pass-through tap", fired.isEmpty());

        // 2. Swipe left starting right on top of the underlying button cancels button click and fires swipe
        childTouchActions.clear();
        t = 2000L;
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 280f, 220f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 15, android.view.MotionEvent.ACTION_MOVE, 280f - 80f * d, 220f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 35, android.view.MotionEvent.ACTION_UP, 280f - 80f * d, 220f, 0));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue("Underlying button must receive ACTION_CANCEL on swipe intercept",
                childTouchActions.contains(android.view.MotionEvent.ACTION_CANCEL));
        assertEquals("Swipe over button must NOT trigger button click", 1, childClicks[0]);
        assertEquals(1, fired.size());
        assertEquals(VoiceOverlayGestureController.DIR_LEFT + ":" + VoiceOverlayLayout.ACT_DONE, fired.get(0));

        // 3. When picker/handle is busy, even a swipe yields completely to underlying views
        pickerOpen[0] = true;
        t = 3000L;
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 280f, 220f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 15, android.view.MotionEvent.ACTION_MOVE, 280f - 80f * d, 220f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 35, android.view.MotionEvent.ACTION_UP, 280f - 80f * d, 220f, 0));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("Busy picker must suppress gesture firing", 1, fired.size());
        assertEquals("Busy picker must yield touch cleanly to underlying view", 2, childClicks[0]);
        pickerOpen[0] = false;

        // 4. Even when gestureTap is active, tapping a clickable button inside the rect must still
        // click the button (not hijack it into pause/resume), while tapping empty non-clickable space
        // inside the rect fires DIR_TAP.
        int clicksBeforeStep4 = childClicks[0];
        layout.gestureTap = VoiceOverlayLayout.GEST_PAUSE;
        t = 4000L;
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 220f, 220f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 220f, 220f, 0));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("Tap on clickable button inside rect must still click child", clicksBeforeStep4 + 1, childClicks[0]);
        assertEquals("Tap on clickable button must not fire DIR_TAP", 1, fired.size());

        // 4b. Tapping empty non-clickable space inside the rect (x=90, y=220 -> nx=0.225 in [0.20, 0.95], left of button)
        // bubbles to CustomGestureRectOverlay.onTouchEvent and fires DIR_TAP.
        t = 4500L;
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 90f, 220f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 90f, 220f, 0));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(2, fired.size());
        assertEquals(VoiceOverlayGestureController.DIR_TAP + ":" + VoiceOverlayLayout.GEST_PAUSE, fired.get(1));

        // 5. In edit-bounds mode, tapping topExclusionView (Preview bar) still clicks topBar even if rect reaches top
        layout.gestureRectTop = 0.0f;
        ov.setEditBoundsMode(true);
        t = 5000L;
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 120f, 30f, 0));
        ov.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 30, android.view.MotionEvent.ACTION_UP, 120f, 30f, 0));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("Preview top bar must remain clickable in edit-bounds mode", 1, topBarClicks[0]);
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
