package app.morphe.extension.swiftkey.mods.layout;

import android.content.Context;

import app.morphe.extension.swiftkey.CustomLayoutsRuntime;
import app.morphe.extension.swiftkey.mods.theme.ThemeStudioEngine;
import app.morphe.extension.swiftkey.mods.theme.ThemeStudioRuntime;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class BoundLayoutManualOverrideTest {

    private static final class FakeNativeThemeManager implements ThemeStudioRuntime.NativeThemePreview {
        @Override
        public void patch_previewTheme(String id) {}

        @Override
        public void patch_selectTheme(String id) {}
    }

    @Test
    public void manualSelectionSurvivesSwitchToBoundLayoutThemeAndResetsOnQuickStart() {
        Context context = RuntimeEnvironment.getApplication();
        ThemeStudioRuntime.resetAllThemes(context);
        CustomLayoutsRuntime.resetManualCards();

        // 1. Fresh state: no manual override.
        assertFalse(CustomLayoutsRuntime.isManualYielded(true, "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));

        // 2. Selecting a RU layout manually while no bound preset is active yields future bindings for RU only.
        CustomLayoutsRuntime.markManualLayoutSelection("keyboard_layout_custom_ru_kirhe_ruen_arr");
        assertTrue(CustomLayoutsRuntime.isManualYielded(true, "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));

        // 3. Switching native theme from another theme to tufi_grey_fioled (bound to kirhe_tufi_arr)
        // must NOT erase the user's manual layout choice.
        FakeNativeThemeManager manager = new FakeNativeThemeManager();
        ThemeStudioRuntime.rememberNativeTheme(manager, "light_dark_theme");

        ThemeStudioRuntime.selectTheme(context, "tufi_grey_fioled");
        ThemeStudioEngine.ThemeConfig cfg = ThemeStudioRuntime.loadConfig(context);
        cfg.enabled = true;
        cfg.boundLayoutPreset = "kirhe_tufi_arr";
        assertTrue("saveConfig failed: studioDir=" + ThemeStudioRuntime.getStudioDir(context),
                ThemeStudioRuntime.saveConfig(context, cfg));

        ThemeStudioRuntime.rememberNativeTheme(manager, "tufi_grey_fioled");
        assertEquals("kirhe_tufi_arr", ThemeStudioRuntime.getActiveBoundLayoutPreset());
        assertTrue("Switching to a bound-layout theme must preserve manual RU layout override",
                CustomLayoutsRuntime.isManualYielded(true, "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));

        // 4. Explicitly applying the Tufi quick-start preset intentionally resets manual overrides.
        assertTrue(ThemeStudioRuntime.applyQuickStartPreset(context, "tufi_grey_fioled", "kirhe_tufi_arr", false, 100));
        assertFalse(CustomLayoutsRuntime.isManualYielded(true, "kirhe_tufi_arr"));
    }

    @Test
    public void formFactorSuffixesDoNotYieldThemeBoundLayout() {
        CustomLayoutsRuntime.resetManualCards();

        // Portrait full mode records base layout without form-factor suffix.
        assertFalse(CustomLayoutsRuntime.hasSwitchedAwayFromBoundBase(
                false, "keyboard_layout_standard_qwerty", "kirhe_tufi_arr"));
        // Switching to One-Hand / Float / Thumb (_compact) or hardware keyboard (_pc) must NOT yield!
        assertFalse(CustomLayoutsRuntime.hasSwitchedAwayFromBoundBase(
                false, "keyboard_layout_standard_qwerty_compact", "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.hasSwitchedAwayFromBoundBase(
                false, "keyboard_layout_standard_qwerty_pc", "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));

        // Same for Russian full <-> compact <-> pc.
        assertFalse(CustomLayoutsRuntime.hasSwitchedAwayFromBoundBase(
                true, "keyboard_layout_standard_russian_win_compact", "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.hasSwitchedAwayFromBoundBase(
                true, "keyboard_layout_standard_russian_win", "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.hasSwitchedAwayFromBoundBase(
                true, "keyboard_layout_standard_russian_win_pc", "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.isManualYielded(true, "kirhe_tufi_arr"));

        // Genuine manual switch to a different Russian base layout DOES still yield.
        assertTrue(CustomLayoutsRuntime.hasSwitchedAwayFromBoundBase(
                true, "keyboard_layout_custom_ru_kirhe_ruen_arr", "kirhe_tufi_arr"));
        assertTrue(CustomLayoutsRuntime.isManualYielded(true, "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));
    }

    @Test
    public void foreignQwertyLayoutDoesNotMarkEnglishManualOverride() {
        CustomLayoutsRuntime.resetManualCards();

        CustomLayoutsRuntime.markManualLayoutSelection("keyboard_layout_standard_qwerty_spanish");
        CustomLayoutsRuntime.markManualLayoutSelection("keyboard_layout_standard_qwerty_apostrophe");
        CustomLayoutsRuntime.markManualLayoutSelection("keyboard_layout_standard_qwerty_turkish_compact");
        assertFalse("Foreign QWERTY variants must not mark English manual override",
                CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));

        CustomLayoutsRuntime.markManualLayoutSelection("keyboard_layout_standard_qwerty_compact");
        assertTrue("English QWERTY manual selection must mark English manual override",
                CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));
    }

    @Test
    public void activateLayoutForLanguagePersistsLocalePrefAndYieldsBoundPreset() {
        Context context = RuntimeEnvironment.getApplication();
        CustomLayoutsRuntime.resetManualCards();
        android.content.SharedPreferences prefs = context.getSharedPreferences(
                context.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        prefs.edit()
                .putString("list_enabled_locales", "en_US,ru_RU")
                .putString("en_US_layout", "qwerty")
                .putString("ru_RU_layout", "russian")
                .commit();

        assertTrue(CustomLayoutsRuntime.activateLayoutForLanguage(
                context, "keyboard_layout_custom_en_srow_arr"));
        assertEquals("custom_en_srow_arr", prefs.getString("en_US_layout", null));
        assertEquals("russian", prefs.getString("ru_RU_layout", null));
        assertTrue(CustomLayoutsRuntime.isLayoutActiveForLanguage(
                context, "keyboard_layout_custom_en_srow_arr"));
        assertFalse(CustomLayoutsRuntime.isLayoutActiveForLanguage(
                context, "keyboard_layout_standard_qwerty"));
        assertTrue(CustomLayoutsRuntime.isManualYielded(false, "kirhe_tufi_arr"));
        assertFalse(CustomLayoutsRuntime.isManualYielded(true, "kirhe_tufi_arr"));

        // Non-letter symbol layout must not alter RU/EN language layout prefs.
        assertFalse(CustomLayoutsRuntime.activateLayoutForLanguage(
                context, "keyboard_layout_symbols"));
    }

    @Test
    public void pairedActivationUpdatesRuAndEnWithoutTouchingOtherLanguages() {
        Context context = RuntimeEnvironment.getApplication();
        CustomLayoutsRuntime.resetManualCards();
        android.content.SharedPreferences prefs = context.getSharedPreferences(
                context.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        prefs.edit().clear()
                .putString("list_enabled_locales", "ru_RU,en_US,uk_UA,uz_UZ")
                .putString("ru_RU_layout", "russian")
                .putString("en_US_layout", "qwerty")
                .putString("uk_UA_layout", "ukrainian")
                .putString("uz_UZ_layout", "qwerty_apostrophe")
                .commit();

        assertEquals("keyboard_layout_custom_en_kirhe_arr",
                CustomLayoutsRuntime.pairedEntryFor("keyboard_layout_custom_ru_kirhe_arr"));
        assertTrue(CustomLayoutsRuntime.isExactPair("keyboard_layout_custom_ru_kirhe_arr"));
        assertEquals("keyboard_layout_custom_en_qwerty_arr",
                CustomLayoutsRuntime.pairedEntryFor("keyboard_layout_custom_ru_4row_arr"));
        assertFalse(CustomLayoutsRuntime.isExactPair("keyboard_layout_custom_ru_4row_arr"));

        assertTrue(CustomLayoutsRuntime.activateLayoutPair(
                context,
                "keyboard_layout_custom_ru_kirhe_arr",
                CustomLayoutsRuntime.pairedEntryFor("keyboard_layout_custom_ru_kirhe_arr")));

        assertEquals("custom_ru_kirhe_arr", prefs.getString("ru_RU_layout", null));
        assertEquals("custom_en_kirhe_arr", prefs.getString("en_US_layout", null));
        assertEquals("ukrainian", prefs.getString("uk_UA_layout", null));
        assertEquals("qwerty_apostrophe", prefs.getString("uz_UZ_layout", null));
        assertEquals(java.util.Arrays.asList("UK", "UZ"),
                CustomLayoutsRuntime.enabledOtherLocaleCodes(context));
    }

    @Test
    public void disabledLanguageIsNeverActivatedOrMarkedActive() {
        Context context = RuntimeEnvironment.getApplication();
        CustomLayoutsRuntime.resetManualCards();
        android.content.SharedPreferences prefs = context.getSharedPreferences(
                context.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        // Russian is NOT enabled, even though a stale ru_RU_layout pref exists.
        prefs.edit().clear()
                .putString("list_enabled_locales", "en_US,uk_UA")
                .putString("en_US_layout", "qwerty")
                .putString("uk_UA_layout", "ukrainian")
                .putString("ru_RU_layout", "custom_ru_kirhe_arr")
                .commit();

        assertFalse(CustomLayoutsRuntime.isLanguageEnabled(context, true));
        assertTrue(CustomLayoutsRuntime.isLanguageEnabled(context, false));
        assertFalse(CustomLayoutsRuntime.isLayoutActiveForLanguage(
                context, "keyboard_layout_custom_ru_kirhe_arr"));
        assertFalse(CustomLayoutsRuntime.activateLayoutForLanguage(
                context, "keyboard_layout_custom_ru_srow_arr"));
        // Stale ru pref and uk_UA pref remain untouched.
        assertEquals("custom_ru_kirhe_arr", prefs.getString("ru_RU_layout", null));
        assertEquals("ukrainian", prefs.getString("uk_UA_layout", null));
    }

    @Test
    public void primaryVisibleRowIndicesFiltersHiddenNumpadAndArrowRows() {
        SwiftKeyLayoutCodec.Key dummyKey = new SwiftKeyLayoutCodec.Key(
                new byte[34], "", new byte[2], "", "1", "", 10.0, (byte) 0, null, new byte[32]);
        java.util.List<SwiftKeyLayoutCodec.Key> oneKey = java.util.Collections.singletonList(dummyKey);

        // Simulate keyboard_layout_symbols.json: 4 right-hand rows (res=0), 4 left-hand rows (res=1), 2 arrow rows (flags=1)
        java.util.List<SwiftKeyLayoutCodec.Row> symRows = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) symRows.add(new SwiftKeyLayoutCodec.Row(0, (byte) 0, 1.0, oneKey));
        for (int i = 0; i < 4; i++) symRows.add(new SwiftKeyLayoutCodec.Row(0, (byte) 1, 1.0, oneKey));
        symRows.add(new SwiftKeyLayoutCodec.Row(1, (byte) 0, 0.75, oneKey));
        symRows.add(new SwiftKeyLayoutCodec.Row(1, (byte) 1, 0.75, oneKey));
        SwiftKeyLayoutCodec.Layout symLayout = new SwiftKeyLayoutCodec.Layout(new byte[32], symRows, new byte[0]);
        assertEquals(java.util.Arrays.asList(0, 1, 2, 3),
                SwiftKeyLayoutCodec.primaryVisibleRowIndices(symLayout));

        // Simulate srow/4row letter layout: num row (flags=3) + 4 main rows (flags=0) + 2 bottom variants (flags>3)
        java.util.List<SwiftKeyLayoutCodec.Row> srowRows = new java.util.ArrayList<>();
        srowRows.add(new SwiftKeyLayoutCodec.Row(3, (byte) 0, 0.85, oneKey));
        for (int i = 0; i < 4; i++) srowRows.add(new SwiftKeyLayoutCodec.Row(0, (byte) 0, 1.0, oneKey));
        srowRows.add(new SwiftKeyLayoutCodec.Row(720896, (byte) 0, 1.0, oneKey));
        srowRows.add(new SwiftKeyLayoutCodec.Row(131072, (byte) 0, 1.0, oneKey));
        SwiftKeyLayoutCodec.Layout srowLayout = new SwiftKeyLayoutCodec.Layout(new byte[32], srowRows, new byte[0]);
        assertEquals(java.util.Arrays.asList(0, 1, 2, 3, 4, 5),
                SwiftKeyLayoutCodec.primaryVisibleRowIndices(srowLayout));
    }

    static final class FakeLayoutTemplate {
        String key;
        int titleResId;
        java.util.List<java.util.Locale> defaultLocales;

        FakeLayoutTemplate(String key, int titleResId, java.util.List<java.util.Locale> defaultLocales) {
            this.key = key;
            this.titleResId = titleResId;
            this.defaultLocales = defaultLocales;
        }
    }

    @Test
    public void extendLayoutsClearsCachedDefaultLocaleListOnCustomClones() throws Exception {
        FakeLayoutTemplate tpl = new FakeLayoutTemplate(
                "qwerty", 42, java.util.Collections.singletonList(java.util.Locale.forLanguageTag("en")));
        FakeLayoutTemplate clone = new FakeLayoutTemplate(null, 0, null);
        java.util.List<java.lang.reflect.Field> fields = new java.util.ArrayList<>();
        java.lang.reflect.Field keyField = null;
        for (java.lang.reflect.Field f : FakeLayoutTemplate.class.getDeclaredFields()) {
            f.setAccessible(true);
            fields.add(f);
            if ("key".equals(f.getName())) keyField = f;
        }
        java.lang.reflect.Method copyMethod = CustomLayoutsRuntime.class.getDeclaredMethod(
                "copyTemplateFields", Object.class, Object.class, java.util.List.class,
                java.lang.reflect.Field.class, String.class);
        copyMethod.setAccessible(true);
        copyMethod.invoke(null, tpl, clone, fields, keyField, "custom_en_srow_arr");

        assertEquals("custom_en_srow_arr", clone.key);
        assertEquals(42, clone.titleResId);
        assertEquals(1, tpl.defaultLocales.size());
        assertTrue("Expected non-null empty defaultLocales on clone",
                clone.defaultLocales != null && clone.defaultLocales.isEmpty());
    }

    @Test
    public void spacebarArrowsPresetTransformsAnyLanguageWithoutTouchingLetters() throws Exception {
        byte[] spacePrefix = new byte[34];
        spacePrefix[1] = 0x0f; // KEY_TYPE_SPACEBAR
        SwiftKeyLayoutCodec.Key k1 = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", "і", "", 25.0, (byte) 0, null, new byte[32]);
        SwiftKeyLayoutCodec.Key k2 = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", "ї", "", 25.0, (byte) 0, null, new byte[32]);
        SwiftKeyLayoutCodec.Key k3 = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", "є", "", 25.0, (byte) 0, null, new byte[32]);
        SwiftKeyLayoutCodec.Key k4 = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", "ґ", "", 25.0, (byte) 0, null, new byte[32]);
        SwiftKeyLayoutCodec.Row letterRow = new SwiftKeyLayoutCodec.Row(
                0, (byte) 0, 1.0, new java.util.ArrayList<>(java.util.Arrays.asList(k1, k2, k3, k4)));

        SwiftKeyLayoutCodec.Key sym = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", "123", "", 13.0, (byte) 1, null, new byte[32]);
        SwiftKeyLayoutCodec.Key comma = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", ",", "", 12.0, (byte) 1, null, new byte[32]);
        SwiftKeyLayoutCodec.Key space = new SwiftKeyLayoutCodec.Key(spacePrefix, "", new byte[2], "", "", "", 50.0, (byte) 1, null, new byte[32]);
        SwiftKeyLayoutCodec.Key dot = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", ".", "", 12.0, (byte) 1, null, new byte[32]);
        SwiftKeyLayoutCodec.Key enter = new SwiftKeyLayoutCodec.Key(new byte[34], "", new byte[2], "", "icon_IMEGoKey", "", 13.0, (byte) 1, null, new byte[32]);
        SwiftKeyLayoutCodec.Row bottomRow = new SwiftKeyLayoutCodec.Row(
                720896, (byte) 0, 1.0, new java.util.ArrayList<>(java.util.Arrays.asList(sym, comma, space, dot, enter)));

        SwiftKeyLayoutCodec.Layout layout = new SwiftKeyLayoutCodec.Layout(
                new byte[32],
                new java.util.ArrayList<>(java.util.Arrays.asList(letterRow, bottomRow)),
                new byte[0]);

        assertFalse(LayoutPresets.hasSpacebarArrows(layout));
        LayoutPresets.ApplyResult added = LayoutPresets.apply(layout, LayoutPresets.Preset.ARROWS_SPACEBAR);
        assertEquals(2, added.modifiedKeys);
        assertEquals(1, added.modifiedRows);
        assertTrue(LayoutPresets.hasSpacebarArrows(layout));

        // Round-trip through zlib binary codec to verify wire validity.
        SwiftKeyLayoutCodec.Layout decoded = SwiftKeyLayoutCodec.parseZlib(SwiftKeyLayoutCodec.serializeZlib(layout));
        assertTrue(LayoutPresets.hasSpacebarArrows(decoded));
        assertEquals("і", decoded.rows.get(0).keys.get(0).label);
        assertEquals("ї", decoded.rows.get(0).keys.get(1).label);
        assertEquals("є", decoded.rows.get(0).keys.get(2).label);
        assertEquals("ґ", decoded.rows.get(0).keys.get(3).label);

        SwiftKeyLayoutCodec.Row decBottom = decoded.rows.get(1);
        assertEquals(7, decBottom.keys.size());
        assertEquals("icon_leftArrow", decBottom.keys.get(2).label);
        assertEquals(0x000a0000, decBottom.keys.get(2).keyType());
        assertTrue(decBottom.keys.get(3).isSpacebar());
        assertEquals("icon_rightArrow", decBottom.keys.get(4).label);
        assertEquals(0x000a0000, decBottom.keys.get(4).keyType());
        assertEquals(100.0, decBottom.totalSpan(), 0.25);

        // Removing arrows restores exact 5 keys and 100.0% row span.
        LayoutPresets.ApplyResult removed = LayoutPresets.removeSpacebarArrows(decoded);
        assertEquals(2, removed.modifiedKeys);
        assertFalse(LayoutPresets.hasSpacebarArrows(decoded));
        assertEquals(5, decoded.rows.get(1).keys.size());
        assertEquals(100.0, decoded.rows.get(1).totalSpan(), 0.25);
    }

    @Test
    public void displayNameForEntryPrettifiesForeignStockLayouts() {
        assertEquals("Ukrainian", CustomLayoutsRuntime.displayNameForEntry("keyboard_layout_standard_ukrainian"));
        assertEquals("QWERTY Apostrophe", CustomLayoutsRuntime.displayNameForEntry("keyboard_layout_standard_qwerty_apostrophe"));
        assertEquals("QWERTZ", CustomLayoutsRuntime.displayNameForEntry("keyboard_layout_standard_qwertz"));
        assertEquals("Russian compact (stock)", CustomLayoutsRuntime.displayNameForEntry("keyboard_layout_standard_russian_limited"));
    }
}
