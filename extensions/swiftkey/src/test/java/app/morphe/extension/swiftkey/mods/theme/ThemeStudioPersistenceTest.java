package app.morphe.extension.swiftkey.mods.theme;

import android.content.Context;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ThemeStudioPersistenceTest {

    private static final class FakeNativeThemeManager implements ThemeStudioRuntime.NativeThemePreview {
        final List<String> previewed = new ArrayList<>();
        final List<String> selected = new ArrayList<>();

        @Override
        public void patch_previewTheme(String id) {
            previewed.add(id);
            ThemeStudioRuntime.rememberNativeTheme(this, id);
        }

        @Override
        public void patch_selectTheme(String id) {
            selected.add(id);
            ThemeStudioRuntime.rememberNativeTheme(this, id);
        }
    }

    @Test
    public void galleryThemeEditsSurviveSaveAndReopenWithNativeThemeActive() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ThemeStudioRuntime.resetAllThemes(context);
        File root = ThemeStudioRuntime.getStudioDir(context);

        FakeNativeThemeManager manager = new FakeNativeThemeManager();
        ThemeStudioRuntime.rememberNativeTheme(manager, "light_dark_theme");

        String styleJson = "{\"palette\":{\"main_text\":-1},\"name\":\"Custom Gallery Theme\"}";
        ThemeGallery gallery = new ThemeGallery(root);
        gallery.add("Custom Gallery Theme", styleJson, Collections.emptyMap(), null, null);
        ThemeStudioRuntime.reloadFromDisk(context);

        // Opening Theme Studio must keep the active gallery theme instead of switching to light_dark_theme.
        ThemeStudioRuntime.selectActiveThemeOnOpen(context);
        ThemeStudioEngine.ThemeConfig cfg = ThemeStudioRuntime.loadConfig(context);
        cfg.enabled = true;
        cfg.fontScalePercent = 114;
        cfg.labelSizes.put("6", 120);
        cfg.labelOffsetsY.put("6", -7);
        cfg.boundLayoutPreset = "kirhe_tufi_arr";
        assertTrue(ThemeStudioRuntime.saveConfig(context, cfg));

        assertEquals(1.20f, ThemeStudioRuntime.labelScale("6"), 0.001f);
        assertEquals(-0.07f, ThemeStudioRuntime.labelOffsetY("6"), 0.001f);
        assertEquals("kirhe_tufi_arr", ThemeStudioRuntime.getActiveBoundLayoutPreset());

        // Reloading from disk and reopening Theme Studio must preserve every saved value.
        ThemeStudioRuntime.reloadFromDisk(context);
        ThemeStudioRuntime.selectActiveThemeOnOpen(context);
        ThemeStudioEngine.ThemeConfig reloaded = ThemeStudioRuntime.loadConfig(context);
        assertTrue(reloaded.enabled);
        assertEquals(114, reloaded.fontScalePercent);
        assertEquals(1.20f, reloaded.labelScale("6"), 0.001f);
        assertEquals(-7, reloaded.labelOffsetY("6"));
        assertEquals("kirhe_tufi_arr", reloaded.boundLayoutPreset);
        assertEquals(1.20f, ThemeStudioRuntime.labelScale("6"), 0.001f);
        assertEquals("kirhe_tufi_arr", ThemeStudioRuntime.getActiveBoundLayoutPreset());
    }

    @Test
    public void builtInThemePreviewCommitPersistsSelectionAndEdits() {
        Context context = RuntimeEnvironment.getApplication();
        ThemeStudioRuntime.resetAllThemes(context);

        FakeNativeThemeManager manager = new FakeNativeThemeManager();
        ThemeStudioRuntime.rememberNativeTheme(manager, "light_dark_theme");

        ThemeStudioRuntime.ThemeSlot slot = new ThemeStudioRuntime.ThemeSlot(
                "tufi_grey_fioled", "Tufi Grey Fioled", "tufi_grey_fioled", false, false);
        ThemeStudioRuntime.selectTheme(context, slot.id);
        ThemeStudioRuntime.tryOnTheme(slot);

        ThemeStudioEngine.ThemeConfig cfg = ThemeStudioRuntime.loadConfig(context);
        cfg.enabled = true;
        cfg.labelSizes.put("6", 120);
        cfg.labelOffsetsY.put("6", -7);
        cfg.boundLayoutPreset = "kirhe_tufi_arr";

        ThemeStudioRuntime.commitThemePreview();
        assertTrue(ThemeStudioRuntime.saveConfig(context, cfg));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertTrue("Expected commitThemePreview to persist selection via patch_selectTheme",
                manager.selected.contains("tufi_grey_fioled"));
        assertEquals(1.20f, ThemeStudioRuntime.labelScale("6"), 0.001f);
        assertEquals(-0.07f, ThemeStudioRuntime.labelOffsetY("6"), 0.001f);
        assertEquals("kirhe_tufi_arr", ThemeStudioRuntime.getActiveBoundLayoutPreset());
    }

    @Test
    public void selectingBuiltInThemeLeavesGallerySoSavesGoToBuiltInProfile() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ThemeStudioRuntime.resetAllThemes(context);
        File root = ThemeStudioRuntime.getStudioDir(context);

        String styleJson = "{\"palette\":{},\"name\":\"Gallery One\"}";
        ThemeGallery gallery = new ThemeGallery(root);
        gallery.add("Gallery One", styleJson, Collections.emptyMap(), null, null);
        String gid = gallery.active();
        ThemeStudioRuntime.reloadFromDisk(context);

        ThemeStudioRuntime.selectTheme(context, "tufi_grey_fioled");
        assertFalse(ThemeStudioRuntime.hasCustomStyle(context));

        ThemeStudioEngine.ThemeConfig cfg = ThemeStudioRuntime.loadConfig(context);
        cfg.enabled = true;
        cfg.labelSizes.put("1", 124);
        assertTrue(ThemeStudioRuntime.saveConfig(context, cfg));

        // Verify built-in theme profile has the edit, and gallery slot was not overwritten with it.
        assertTrue(ThemeStudioRuntime.hasThemeOverride(context, "tufi_grey_fioled"));
        File galleryCfg = new File(gallery.dir(gid), "gallery-config.json");
        ThemeStudioEngine.ThemeConfig savedGallery = ThemeStudioEngine.configFromJson(
                ThemeStudioRuntime.readTextFile(galleryCfg));
        assertEquals(1.0f, savedGallery.labelScale("1"), 0.001f);
    }

    @Test
    public void perKeyHintOverridesPersistAndApplyToRuntime() {
        Context context = RuntimeEnvironment.getApplication();
        ThemeStudioRuntime.resetAllThemes(context);

        ThemeStudioRuntime.selectTheme(context, "tufi_grey_fioled");
        ThemeStudioEngine.ThemeConfig cfg = ThemeStudioRuntime.loadConfig(context);
        cfg.enabled = true;
        cfg.hintSizes.put("1", 160);
        cfg.hintOffsetsX.put("1", -6);
        cfg.hintOffsetsY.put("1", 8);
        assertTrue(ThemeStudioRuntime.saveConfig(context, cfg));

        assertTrue(ThemeStudioRuntime.hasLabelOverrides());
        assertEquals(1.60f, ThemeStudioRuntime.hintScale("1"), 0.001f);
        assertEquals(-0.06f, ThemeStudioRuntime.hintOffsetX("1"), 0.001f);
        assertEquals(0.08f, ThemeStudioRuntime.hintOffsetY("1"), 0.001f);
        assertEquals(1.0f, ThemeStudioRuntime.hintScale("2"), 0.001f);

        ThemeStudioRuntime.reloadFromDisk(context);
        ThemeStudioEngine.ThemeConfig reloaded = ThemeStudioRuntime.loadConfig(context);
        assertEquals(1.60f, reloaded.hintScale("1"), 0.001f);
        assertEquals(-6, reloaded.hintOffsetX("1"));
        assertEquals(8, reloaded.hintOffsetY("1"));

        reloaded.resetSecondary();
        assertTrue(reloaded.hintSizes.isEmpty());
        assertTrue(reloaded.hintOffsetsX.isEmpty());
        assertTrue(reloaded.hintOffsetsY.isEmpty());
    }

    @Test
    public void seamlessPreservesNinePatchTexturesUnlessForceFlatEnabled() throws Exception {
        String raw = "{"
                + "\"palette\":{\"dark_background_color\":-14671840},"
                + "\"assets\":{\"tufi_key\":{\"resolutions\":{\"xhdpi\":\"key.9.png\"},\"fallback_color\":{\"color\":\"dark_background_color\"}}},"
                + "\"primary_layout\":{\"keyboard_keys\":{\"base\":{\"background\":{\"unpressed\":{\"asset\":\"tufi_key\"}}}}}"
                + "}";
        ThemeStudioEngine.ThemeConfig cfg = new ThemeStudioEngine.ThemeConfig();
        cfg.enabled = true;
        cfg.seamless = ThemeStudioEngine.ON;
        cfg.forceFlatColors = false;

        String out = ThemeStudioEngine.applyTweaks(raw, cfg);
        assertTrue("Expected textured .9.png key asset to be preserved under seamless",
                out.contains("\"tufi_key\""));
        assertTrue("Expected seamless flag to be written on base key",
                out.contains("\"seamless\":true"));
    }

    @Test
    public void effectOnlyQuickStartPresetPreservesActiveThemeAndBoundLayout() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ThemeStudioRuntime.resetAllThemes(context);
        File root = ThemeStudioRuntime.getStudioDir(context);

        String styleJson = "{\"palette\":{\"main_text\":-1},\"name\":\"User Gallery Theme\"}";
        ThemeGallery gallery = new ThemeGallery(root);
        gallery.add("User Gallery Theme", styleJson, Collections.emptyMap(), null, null);
        ThemeStudioRuntime.reloadFromDisk(context);

        ThemeStudioRuntime.selectActiveThemeOnOpen(context);
        ThemeStudioEngine.ThemeConfig cfg = ThemeStudioRuntime.loadConfig(context);
        cfg.enabled = true;
        cfg.boundLayoutPreset = "kirhe_tufi_arr";
        assertTrue(ThemeStudioRuntime.saveConfig(context, cfg));

        // Applying an effect-only preset (Liquid Glass / Full FX / Minimal) must keep theme and layout.
        assertTrue(ThemeStudioRuntime.applyQuickStartPreset(context, null, null, true));
        assertTrue(ThemeStudioRuntime.hasCustomStyle(context));
        assertEquals("kirhe_tufi_arr", ThemeStudioRuntime.getActiveBoundLayoutPreset());
        assertTrue(ThemeStudioRuntime.loadConfig(context).autoContrastTopAndSpace);

        // Seamless border color persists and exposes to runtime only when seamless is ON.
        ThemeStudioEngine.ThemeConfig sc = ThemeStudioRuntime.loadConfig(context);
        sc.seamless = ThemeStudioEngine.ON;
        sc.seamlessBorderColor = 0x88A855F7;
        assertTrue(ThemeStudioRuntime.saveConfig(context, sc));
        assertEquals(Integer.valueOf(0x88A855F7), ThemeStudioRuntime.seamlessBorderColor());
    }
}
