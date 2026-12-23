package app.morphe.extension.swiftkey.mods.theme;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/**
 * Runtime hook and persistent storage for Theme Studio.
 * <p>
 * {@link #transformStyleJson(String)} is called from SwiftKey's {@code style.json} loader
 * (patched by {@code ThemeStudioPatch}) before JSON parsing, so edits apply to every theme
 * without rebuilding the APK.
 */
@SuppressWarnings("unused")
public final class ThemeStudioRuntime {
    private static final String TAG = "SwiftKeyThemeStudio";
    private static final String DIR_NAME = "theme_studio";
    private static final String CONFIG_FILE = "config.json";
    private static final String CUSTOM_STYLE_FILE = "custom_style.json";
    private static final String CUSTOM_ASSETS_DIR = "custom_assets";
    private static final String LAST_RAW_STYLE_FILE = "last_raw_style.json";
    private static final int MAX_STYLE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_ASSET_BYTES = 4 * 1024 * 1024;

    private static volatile boolean initialized = false;
    private static volatile File studioDir;
    private static volatile ThemeStudioEngine.ThemeConfig cachedConfig = new ThemeStudioEngine.ThemeConfig();
    private static volatile String cachedCustomStyle = null;
    private static volatile float cachedFontScale = 1.0f;
    private static volatile float cachedMainOffsetX = 0.0f;
    private static volatile float cachedMainOffsetY = 0.0f;
    private static volatile float cachedSecondaryFontScale = 1.0f;
    private static volatile float cachedSecondaryOffsetX = 0.0f;
    private static volatile float cachedSecondaryOffsetY = 0.0f;
    private static volatile boolean cachedHideSecondary = false;
    private static volatile String lastThemeName = "";

    private ThemeStudioRuntime() {
    }

    /** Patched to return true by ThemeStudioPatch when the Morphe patch is enabled. */
    public static boolean isPatchEnabled() {
        return false;
    }

    /** Fast zero-allocation getter used by KeyDrawHook when drawing key label layers. */
    public static float fontScale() {
        return cachedFontScale;
    }

    /** Horizontal shift fraction (-0.30..0.30) for main key label layer. */
    public static float mainOffsetX() {
        return cachedMainOffsetX;
    }

    /** Vertical shift fraction (-0.30..0.30) for main key label layer. */
    public static float mainOffsetY() {
        return cachedMainOffsetY;
    }

    /** Scale multiplier (0.50..2.00) for secondary hint label layers. */
    public static float secondaryFontScale() {
        return cachedSecondaryFontScale;
    }

    /** Horizontal shift fraction (-0.30..0.50) for secondary hint label layers. */
    public static float secondaryOffsetX() {
        return cachedSecondaryOffsetX;
    }

    /** Vertical shift fraction (-0.30..0.50) for secondary hint label layers. */
    public static float secondaryOffsetY() {
        return cachedSecondaryOffsetY;
    }

    /** Returns true when any live label scale or offset tweak is active. */
    public static boolean hasLiveLabelTransforms() {
        return cachedFontScale != 1.0f
                || cachedMainOffsetX != 0.0f
                || cachedMainOffsetY != 0.0f
                || cachedSecondaryFontScale != 1.0f
                || cachedSecondaryOffsetX != 0.0f
                || cachedSecondaryOffsetY != 0.0f;
    }

    /** Fast zero-allocation getter for secondary hint visibility. */
    public static boolean hideSecondary() {
        return cachedHideSecondary;
    }

    public static String getLastThemeName() {
        return lastThemeName;
    }

    /**
     * Hooked into SwiftKey's theme loader right after reading {@code style.json} as UTF-8.
     * Always returns a valid JSON string (falls back to {@code rawJson} on any error).
     */
    public static String transformStyleJson(String rawJson) {
        if (rawJson == null || rawJson.isEmpty()) return rawJson;
        try {
            ensureInitialized(null);
            // Save the active theme's original style.json so Studio can preview/export it.
            saveLastRawStyleAsync(rawJson);
            lastThemeName = ThemeStudioEngine.extractThemeName(rawJson, "");

            ThemeStudioEngine.ThemeConfig cfg = cachedConfig;
            String custom = cachedCustomStyle;

            String base = (custom != null && !custom.isEmpty() && cfg.enabled)
                    ? ThemeStudioEngine.mergeStyleJson(rawJson, custom)
                    : rawJson;
            if (!cfg.enabled || !cfg.hasStyleJsonOverrides()) {
                return base;
            }
            String result = ThemeStudioEngine.applyTweaks(base, cfg);
            if (ModSettings.debug()) {
                Log.d(TAG, "Transformed style.json (" + lastThemeName + "), len="
                        + rawJson.length() + " -> " + (result != null ? result.length() : 0));
            }
            return result != null ? result : base;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to transform style.json", t);
            return rawJson;
        }
    }

    public static synchronized void ensureInitialized(Context context) {
        if (initialized && studioDir != null) return;
        Context base = context != null ? context : getCurrentApplication();
        if (base == null) return;
        try {
            Context app = base.getApplicationContext() != null ? base.getApplicationContext() : base;
            Context storage = app.createDeviceProtectedStorageContext();
            File dir = new File(storage.getFilesDir(), DIR_NAME);
            if (!dir.exists()) dir.mkdirs();
            studioDir = dir;
            reloadLocked();
            initialized = true;
        } catch (Throwable t) {
            Log.e(TAG, "Theme Studio init failed", t);
        }
    }

    private static void reloadLocked() {
        if (studioDir == null) return;
        String cfgJson = readTextFile(new File(studioDir, CONFIG_FILE));
        ThemeStudioEngine.ThemeConfig cfg = ThemeStudioEngine.configFromJson(cfgJson);
        cachedConfig = cfg;
        updateFastCaches(cfg);

        String custom = readTextFile(new File(studioDir, CUSTOM_STYLE_FILE));
        if (custom != null && ThemeStudioEngine.isValidStyleJson(custom)) {
            cachedCustomStyle = custom;
        } else {
            cachedCustomStyle = null;
        }
    }

    private static void updateFastCaches(ThemeStudioEngine.ThemeConfig cfg) {
        if (cfg != null && cfg.enabled) {
            cachedFontScale = Math.max(0.7f, Math.min(1.4f, cfg.fontScalePercent / 100f));
            cachedMainOffsetX = Math.max(-0.3f, Math.min(0.3f, cfg.mainOffsetX / 100f));
            cachedMainOffsetY = Math.max(-0.3f, Math.min(0.3f, cfg.mainOffsetY / 100f));
            cachedSecondaryFontScale = Math.max(0.5f, Math.min(2.0f, cfg.secondaryFontScalePercent / 100f));
            cachedSecondaryOffsetX = Math.max(-0.3f, Math.min(0.5f, cfg.secondaryOffsetX / 100f));
            cachedSecondaryOffsetY = Math.max(-0.3f, Math.min(0.5f, cfg.secondaryOffsetY / 100f));
            cachedHideSecondary = cfg.hideSecondary;
        } else {
            cachedFontScale = 1.0f;
            cachedMainOffsetX = 0.0f;
            cachedMainOffsetY = 0.0f;
            cachedSecondaryFontScale = 1.0f;
            cachedSecondaryOffsetX = 0.0f;
            cachedSecondaryOffsetY = 0.0f;
            cachedHideSecondary = false;
        }
    }

    public static synchronized ThemeStudioEngine.ThemeConfig loadConfig(Context context) {
        ensureInitialized(context);
        return cachedConfig.copy();
    }

    public static synchronized boolean saveConfig(Context context, ThemeStudioEngine.ThemeConfig cfg) {
        ensureInitialized(context);
        if (studioDir == null || cfg == null) return false;
        String json = ThemeStudioEngine.configToJson(cfg);
        boolean ok = writeTextFileAtomic(new File(studioDir, CONFIG_FILE), json);
        if (ok) {
            cachedConfig = cfg.copy();
            updateFastCaches(cachedConfig);
            syncWatermarkPrefs(context, cachedConfig);
            Log.i(TAG, "Saved theme config: enabled=" + cfg.enabled
                    + " fontScale=" + cfg.fontScalePercent + "% padOverride=" + cfg.paddingOverride);
        }
        return ok;
    }

    /**
     * Syncs secondary hint offset/hide settings into ModSettings so KeyHintWatermark reflects
     * Theme Studio changes instantaneously on the live keyboard without even reloading the theme.
     */
    private static void syncWatermarkPrefs(Context context, ThemeStudioEngine.ThemeConfig cfg) {
        if (context == null || cfg == null || !cfg.enabled) return;
        try {
            SharedPreferences p = ModSettings.preferences(context);
            SharedPreferences.Editor ed = p.edit();
            ed.putInt(ModSettings.WATERMARK_OFFSET_X, cfg.secondaryOffsetX);
            ed.putInt(ModSettings.WATERMARK_OFFSET_Y, cfg.secondaryOffsetY);
            if (cfg.hideSecondary) {
                ed.putBoolean(ModSettings.WATERMARK_HINTS, false);
            }
            ed.apply();
        } catch (Throwable ignored) {
        }
    }

    public static synchronized boolean hasCustomStyle(Context context) {
        ensureInitialized(context);
        return cachedCustomStyle != null && !cachedCustomStyle.isEmpty();
    }

    public static synchronized String getCustomStyleName(Context context) {
        ensureInitialized(context);
        if (cachedCustomStyle == null) return "";
        return ThemeStudioEngine.extractThemeName(cachedCustomStyle, "Custom theme");
    }

    public static synchronized boolean saveCustomStyle(Context context, String rawStyleJson) {
        ensureInitialized(context);
        if (studioDir == null || !ThemeStudioEngine.isValidStyleJson(rawStyleJson)) {
            return false;
        }
        boolean ok = writeTextFileAtomic(new File(studioDir, CUSTOM_STYLE_FILE), rawStyleJson);
        if (ok) {
            cachedCustomStyle = rawStyleJson;
            lastThemeName = ThemeStudioEngine.extractThemeName(rawStyleJson, lastThemeName);
            Log.i(TAG, "Imported custom style.json (" + rawStyleJson.length() + " chars, name=" + lastThemeName + ")");
        }
        return ok;
    }

    /**
     * Hooked at the start of SwiftKey's theme asset loader ({@code AssetManager.open("themes/<id>/<relPath>")}).
     * If the user imported a {@code .zip} theme containing {@code <relPath>} (e.g. {@code default/xxhdpi/key.9.png}),
     * returns a stream to the extracted override file; otherwise returns {@code null} to fall back to stock.
     */
    public static BufferedInputStream openCustomThemeAsset(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) return null;
        try {
            if (!cachedConfig.enabled || cachedCustomStyle == null) return null;
            String normalized = normalizeRelativeAssetPath(relativePath);
            if (normalized == null) return null;
            // style.json is handled by transformStyleJson() so Studio tweaks apply on top.
            if ("style.json".equalsIgnoreCase(normalized)) return null;
            File dir = studioDir;
            if (dir == null) return null;
            File file = new File(new File(dir, CUSTOM_ASSETS_DIR), normalized);
            if (!file.isFile() || file.length() == 0) return null;
            if (ModSettings.debug()) {
                Log.d(TAG, "Serving custom theme asset: " + normalized + " (" + file.length() + " bytes)");
            }
            return new BufferedInputStream(new FileInputStream(file));
        } catch (Throwable t) {
            Log.e(TAG, "Failed to open custom theme asset: " + relativePath, t);
            return null;
        }
    }

    private static String normalizeRelativeAssetPath(String raw) {
        if (raw == null) return null;
        String s = raw.replace('\\', '/').trim();
        while (s.startsWith("/")) s = s.substring(1);
        if (s.isEmpty() || s.contains("..")) return null;
        return s;
    }

    public static synchronized boolean saveCustomThemeAsset(Context context, String relativePath, byte[] data) {
        ensureInitialized(context);
        if (studioDir == null || data == null || data.length == 0 || data.length > MAX_ASSET_BYTES) {
            return false;
        }
        String normalized = normalizeRelativeAssetPath(relativePath);
        if (normalized == null) return false;
        File assetsRoot = new File(studioDir, CUSTOM_ASSETS_DIR);
        File target = new File(assetsRoot, normalized);
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.flush();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to write custom asset " + normalized, t);
            tmp.delete();
            return false;
        }
        if (target.exists() && !target.delete()) {
            tmp.delete();
            return false;
        }
        return tmp.renameTo(target);
    }

    public static synchronized void clearCustomAssets(Context context) {
        ensureInitialized(context);
        if (studioDir == null) return;
        File assetsRoot = new File(studioDir, CUSTOM_ASSETS_DIR);
        if (assetsRoot.exists()) {
            deleteRecursive(assetsRoot);
        }
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }

    public static synchronized boolean clearCustomStyle(Context context) {
        ensureInitialized(context);
        if (studioDir == null) return false;
        File f = new File(studioDir, CUSTOM_STYLE_FILE);
        boolean ok = !f.exists() || f.delete();
        cachedCustomStyle = null;
        clearCustomAssets(context);
        return ok;
    }

    /**
     * Returns the base style.json (imported custom style if active, otherwise last loaded theme).
     */
    public static synchronized String readBaseStyleJson(Context context) {
        ensureInitialized(context);
        if (cachedCustomStyle != null && !cachedCustomStyle.isEmpty()) {
            return cachedCustomStyle;
        }
        if (studioDir == null) return null;
        return readTextFile(new File(studioDir, LAST_RAW_STYLE_FILE));
    }

    /**
     * Returns the full style.json with current Theme Studio tweaks applied (ready for export).
     */
    public static synchronized String buildExportStyleJson(Context context, ThemeStudioEngine.ThemeConfig cfg) {
        String lastRaw = studioDir != null ? readTextFile(new File(studioDir, LAST_RAW_STYLE_FILE)) : null;
        String base;
        if (cachedCustomStyle != null && !cachedCustomStyle.isEmpty()) {
            base = ThemeStudioEngine.mergeStyleJson(lastRaw != null ? lastRaw : defaultFallbackStyleJson(), cachedCustomStyle);
        } else {
            base = lastRaw != null && !lastRaw.isEmpty() ? lastRaw : defaultFallbackStyleJson();
        }
        ThemeStudioEngine.ThemeConfig effective = cfg != null ? cfg.copy() : cachedConfig.copy();
        effective.enabled = true;
        return ThemeStudioEngine.applyTweaks(base, effective);
    }

    private static void saveLastRawStyleAsync(String rawJson) {
        if (rawJson == null || rawJson.length() > MAX_STYLE_BYTES) return;
        File dir = studioDir;
        if (dir == null) return;
        String currentName = ThemeStudioEngine.extractThemeName(rawJson, "");
        File target = new File(dir, LAST_RAW_STYLE_FILE);
        if (target.exists() && currentName.equals(lastThemeName) && target.length() > 0) {
            return;
        }
        new Thread(() -> writeTextFileAtomic(target, rawJson), "ThemeStudioSaveRaw").start();
    }

    private static String defaultFallbackStyleJson() {
        return "{\n"
                + "  \"name\": \"Theme Studio Export\",\n"
                + "  \"schema_version\": \"0.0.6\",\n"
                + "  \"format\": 5,\n"
                + "  \"version\": 14,\n"
                + "  \"shade\": \"DARK\",\n"
                + "  \"light_dark_theme\": false,\n"
                + "  \"palette\": {\n"
                + "    \"background_color\": -15790321,\n"
                + "    \"dark_background_color\": -15790321,\n"
                + "    \"light_primary_key_background\": -14342875,\n"
                + "    \"dark_primary_key_background\": -14342875,\n"
                + "    \"light_secondary_key_background\": -15132391,\n"
                + "    \"dark_secondary_key_background\": -15132391,\n"
                + "    \"light_primary_keypress\": -12763843,\n"
                + "    \"dark_primary_keypress\": -12763843,\n"
                + "    \"light_secondary_keypress\": -12763843,\n"
                + "    \"dark_secondary_keypress\": -12763843,\n"
                + "    \"main_text\": -1,\n"
                + "    \"dark_main_text\": -1,\n"
                + "    \"light_secondary_characters\": -6381922,\n"
                + "    \"dark_secondary_characters\": -6381922,\n"
                + "    \"accent_color\": -12627531,\n"
                + "    \"dark_accent_color\": -12627531,\n"
                + "    \"light_toolbar_background\": -15790321,\n"
                + "    \"dark_toolbar_background\": -15790321,\n"
                + "    \"light_spacebar_branding\": -8355712,\n"
                + "    \"dark_spacebar_branding\": -8355712\n"
                + "  },\n"
                + "  \"text_styles\": {\n"
                + "    \"Base Key Text\": {\"bold\": false, \"italic\": false, \"light\": false, \"color\": {\"color\": \"main_text\"}},\n"
                + "    \"123 Text\": {\"bold\": false, \"italic\": false, \"light\": false, \"color\": {\"color\": \"main_text\"}},\n"
                + "    \"Secondary Characters\": {\"bold\": false, \"italic\": false, \"light\": false, \"color\": {\"color\": \"light_secondary_characters\"}},\n"
                + "    \"Middle Candidate\": {\"bold\": false, \"italic\": false, \"light\": false, \"color\": {\"color\": \"main_text\"}},\n"
                + "    \"Secondary Candidates\": {\"bold\": false, \"italic\": false, \"light\": false, \"color\": {\"color\": \"light_secondary_characters\"}},\n"
                + "    \"Popup Text\": {\"bold\": false, \"italic\": false, \"light\": false, \"color\": {\"color\": \"main_text\"}},\n"
                + "    \"Spacebar Text\": {\"bold\": false, \"italic\": false, \"light\": false, \"color\": {\"color\": \"light_spacebar_branding\"}}\n"
                + "  },\n"
                + "  \"primary_layout\": {\n"
                + "    \"keyboard_keys\": {\n"
                + "      \"base\": {\"padding\": {\"unpressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}, \"pressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}}, \"seamless\": false, \"top_text_style\": {\"top_content_alignment\": \"RIGHT\"}},\n"
                + "      \"function\": {\"padding\": {\"unpressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}, \"pressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}}},\n"
                + "      \"numbers\": {\"padding\": {\"unpressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}, \"pressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}}},\n"
                + "      \"spacebar\": {\"padding\": {\"unpressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}, \"pressed\": {\"top\": 5, \"bottom\": 5, \"left\": 4, \"right\": 4}}, \"should_brand\": true}\n"
                + "    }\n"
                + "  }\n"
                + "}";
    }

    private static String readTextFile(File file) {
        if (file == null || !file.isFile() || file.length() == 0 || file.length() > MAX_STYLE_BYTES) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read " + file.getName(), t);
            return null;
        }
    }

    private static boolean writeTextFileAtomic(File target, String content) {
        if (target == null || content == null) return false;
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to write " + target.getName(), t);
            tmp.delete();
            return false;
        }
        if (target.exists() && !target.delete()) {
            Log.w(TAG, "Could not replace " + target.getName());
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            return false;
        }
        return true;
    }

    private static Application getCurrentApplication() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method m = at.getMethod("currentApplication");
            return (Application) m.invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }
}
