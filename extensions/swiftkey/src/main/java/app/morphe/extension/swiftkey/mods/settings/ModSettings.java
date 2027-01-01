// Adapted from gusruben/swiftkey-mods, GPL-3.0. See THIRD_PARTY_NOTICES.md.
package app.morphe.extension.swiftkey.mods.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

/**
 * Settings for the mod patches, shown on the "Mods" screen ({@link ModsSettingsScreen}).
 * Stored in device-protected storage so the keyboard can read them before the first unlock.
 * Values are cached and refreshed by a change listener, so the keyboard picks up edits live.
 */
@SuppressWarnings("unused")
public final class ModSettings {
    private static final String TAG = "SwiftKeyMods";

    // Shared with CapitalIPatch, which keeps its own copy of the "Capital I" toggle.
    public static final String PREFERENCES_NAME = "revanced_swiftkey";

    public static final String RAINBOW_TRAIL = "revanced_rainbow_trail";
    public static final String KEY_RIPPLE = "revanced_key_ripple";
    /** Percent. */
    public static final String RIPPLE_OVER_KEYS_OPACITY = "revanced_ripple_over_keys_opacity";
    public static final String WATERMARK_HINTS = "revanced_watermark_hints";
    /** Percent. */
    public static final String WATERMARK_OPACITY = "revanced_watermark_opacity";
    /** Percent of the stock hint size. */
    public static final String WATERMARK_SIZE = "revanced_watermark_size";
    /** Percent of the key width, in from the right edge. Temporary tuning knob. */
    public static final String WATERMARK_OFFSET_X = "revanced_watermark_offset_x";
    /** Percent of the key height, down from the top edge. Temporary tuning knob. */
    public static final String WATERMARK_OFFSET_Y = "revanced_watermark_offset_y";
    public static final String CAPITALIZE_I = "revanced_capitalize_i";
    /** Two-finger swipe mode: Nintype's input model on every letter key (toolbar button + Mods). */
    public static final String TWO_THUMB_MODE = "revanced_two_thumb_mode";
    /** 5x6 text editing overlay opened by swiping down on the spacebar. */
    public static final String TEXT_EDIT_PANEL = "revanced_text_edit_panel";
    /** Custom JSON layout for the 5x6 text editing overlay. */
    public static final String TEXT_EDIT_LAYOUT_JSON = "revanced_text_edit_layout_json";
    /** Long-pressing a non-repeatable button without a hold action opens quick cell config. */
    public static final String TEXT_EDIT_LONG_PRESS_CONFIG = "revanced_text_edit_long_press_config";
    /** Preferred TTS engine mode: "auto", "mytts", "system", or an explicit TTS package name. */
    public static final String TTS_ENGINE = "revanced_tts_engine";
    /** Selected TextToSpeech Voice.getName() (empty = engine default). */
    public static final String TTS_VOICE_NAME = "revanced_tts_voice_name";
    /** Speech rate in percent (50..200, default 100 = 1.0x). */
    public static final String TTS_SPEECH_RATE = "revanced_tts_speech_rate";
    /** Speech pitch in percent (50..200, default 100 = 1.0x). */
    public static final String TTS_PITCH = "revanced_tts_pitch";
    /** Strips URLs, Markdown, and emojis before TTS playback. */
    public static final String TTS_SMART_CLEAN = "revanced_tts_smart_clean";
    /** Shows a compact Material 3 mini-player bar over the keyboard during TTS playback. */
    public static final String TTS_MINI_PLAYER = "revanced_tts_mini_player";
    /** How short selections expand when triggering TTS: "exact", "paragraph", or "screen". */
    public static final String TTS_SELECTION_EXPAND = "revanced_tts_selection_expand";
    public static final String TTS_EXPAND_EXACT = "exact";
    public static final String TTS_EXPAND_PARAGRAPH = "paragraph";
    public static final String TTS_EXPAND_SCREEN = "screen";
    /** Selected built-in Sherpa-ONNX offline TTS voice ID (e.g. "ru_irina"). */
    public static final String TTS_BUILTIN_VOICE_ID = "revanced_tts_builtin_voice";
    public static final String TTS_SILERO_SPEAKER_ID = "revanced_tts_silero_speaker";
    /** Keys Cafe style touch/swipe effects overlay. */
    public static final String KEYS_CAFE_ENABLED = "revanced_keys_cafe_enabled";
    public static final String KEYS_CAFE_EFFECT = "revanced_keys_cafe_effect";
    public static final String KEYS_CAFE_PALETTE = "revanced_keys_cafe_palette";
    public static final String KEYS_CAFE_INTENSITY = "revanced_keys_cafe_intensity";
    /** Liquid Glass key surface. */
    public static final String LIQUID_GLASS_ENABLED = "revanced_liquid_glass_enabled";
    public static final String GLASS_STRIP_PILLS = "revanced_liquid_glass_strip_pills";
    public static final String GLASS_LENS = "revanced_liquid_glass_lens";
    public static final String GLASS_JELLY = "revanced_liquid_glass_jelly";
    public static final String GLASS_TILT_LIGHT = "revanced_liquid_glass_tilt_light";
    public static final String GLASS_FROST = "revanced_liquid_glass_frost";
    public static final String GLASS_BACKDROP = "revanced_liquid_glass_backdrop";
    public static final String GLASS_THICKNESS = "revanced_liquid_glass_thickness";
    public static final String GLASS_DEPTH = "revanced_liquid_glass_depth";
    public static final String GLASS_REFRACTION = "revanced_liquid_glass_refraction";
    public static final String GLASS_PRESS_SQUISH = "revanced_liquid_glass_press_squish";
    public static final String GLASS_EDGE = "revanced_liquid_glass_edge";
    public static final String GLASS_TINT = "revanced_liquid_glass_tint";
    public static final String GLASS_DISPERSION = "revanced_liquid_glass_dispersion";
    /** Top bar sizing (percent, 100 = stock). */
    public static final String SHOW_CANDIDATE_STRIP = "revanced_show_candidate_strip";
    public static final String CANDIDATE_STRIP_HEIGHT = "revanced_candidate_strip_height";
    public static final String CANDIDATE_FONT_SIZE = "revanced_candidate_font_size";
    public static final String TOOLBAR_HEIGHT = "revanced_toolbar_height";
    public static final String TOOLBAR_ICON_SIZE = "revanced_toolbar_icon_size";
    /** Spacebar swipe controls. */
    public static final String SPACE_SWIPE_THRESHOLD = "revanced_space_swipe_threshold";
    public static final String SPACE_SWIPE_ANGLE_LOCK = "revanced_space_swipe_angle_lock";
    /** Hyphen (-) spacing mode: 0 = Smart (stock), 1 = Always spaces (" - "), 2 = Sticky ("a-b"). */
    public static final String HYPHEN_SPACING_MODE = "revanced_hyphen_spacing_mode";
    /** Compact One-Handed mode in landscape (hugs flip/expand buttons to keyboard & trims empty side). */
    public static final String COMPACT_ONE_HANDED_LANDSCAPE = "revanced_compact_one_handed_landscape";
    /** Clipboard panel column count: 0 = Auto (stock), 1 = Single column, 2 = 2-column grid, 3 = 3-column grid. */
    public static final String CLIPBOARD_GRID_COLUMNS = "revanced_clipboard_grid_columns";
    /** Shows All / Text / Photos / Pinned + Date filter chips above the clipboard panel. */
    public static final String CLIPBOARD_FILTER_BAR = "revanced_clipboard_filter_bar";
    /** Customizable clipboard item context menu items & search engine. */
    public static final String CLIPBOARD_MENU_PASTE = "revanced_clipboard_menu_paste";
    public static final String CLIPBOARD_MENU_PIN = "revanced_clipboard_menu_pin";
    public static final String CLIPBOARD_MENU_SHARE = "revanced_clipboard_menu_share";
    public static final String CLIPBOARD_MENU_TTS = "revanced_clipboard_menu_tts";
    public static final String CLIPBOARD_MENU_SEARCH = "revanced_clipboard_menu_search";
    public static final String CLIPBOARD_MENU_DELETE = "revanced_clipboard_menu_delete";
    public static final String CLIPBOARD_SEARCH_ENGINE = "revanced_clipboard_search_engine";
    /** Log lines under SwiftKeyMods (they can contain what you type). */
    public static final String DEBUG_LOGGING = "revanced_debug_logging";
    /** Whether the Quick Start onboarding card is collapsed on Mod Settings. */
    public static final String QUICK_START_HIDDEN = "revanced_quick_start_hidden";

    public static final boolean RAINBOW_TRAIL_DEFAULT = true;
    public static final boolean KEY_RIPPLE_DEFAULT = true;
    public static final int RIPPLE_OVER_KEYS_OPACITY_DEFAULT = 55;
    public static final boolean WATERMARK_HINTS_DEFAULT = false;
    public static final int WATERMARK_OPACITY_DEFAULT = 5;
    public static final int WATERMARK_SIZE_DEFAULT = 400;
    public static final int WATERMARK_OFFSET_X_DEFAULT = 0;
    public static final int WATERMARK_OFFSET_Y_DEFAULT = 10;
    public static final boolean CAPITALIZE_I_DEFAULT = true;
    public static final boolean TWO_THUMB_MODE_DEFAULT = false;
    public static final boolean TEXT_EDIT_PANEL_DEFAULT = true;
    public static final String TEXT_EDIT_LAYOUT_JSON_DEFAULT = "";
    public static final boolean TEXT_EDIT_LONG_PRESS_CONFIG_DEFAULT = true;
    public static final String TTS_ENGINE_DEFAULT = "auto";
    public static final String TTS_VOICE_NAME_DEFAULT = "";
    public static final int TTS_SPEECH_RATE_DEFAULT = 100;
    public static final int TTS_PITCH_DEFAULT = 100;
    public static final boolean TTS_SMART_CLEAN_DEFAULT = true;
    public static final boolean TTS_MINI_PLAYER_DEFAULT = true;
    public static final String TTS_SELECTION_EXPAND_DEFAULT = TTS_EXPAND_PARAGRAPH;
    public static final String TTS_BUILTIN_VOICE_ID_DEFAULT = "ru_irina";
    public static final String TTS_SILERO_SPEAKER_ID_DEFAULT = "silero_xenia";
    public static final boolean KEYS_CAFE_ENABLED_DEFAULT = true;
    public static final String KEYS_CAFE_EFFECT_DEFAULT = "NEON_GLOW";
    public static final String KEYS_CAFE_PALETTE_DEFAULT = "NEON";
    public static final int KEYS_CAFE_INTENSITY_DEFAULT = 100;
    public static final boolean LIQUID_GLASS_ENABLED_DEFAULT = false;
    public static final boolean GLASS_STRIP_PILLS_DEFAULT = true;
    public static final boolean GLASS_LENS_DEFAULT = true;
    public static final boolean GLASS_JELLY_DEFAULT = true;
    public static final boolean GLASS_TILT_LIGHT_DEFAULT = false;
    public static final int GLASS_FROST_DEFAULT = 45;
    public static final int GLASS_BACKDROP_DEFAULT = 52;
    public static final int GLASS_THICKNESS_DEFAULT = 58;
    public static final int GLASS_DEPTH_DEFAULT = 52;
    public static final int GLASS_REFRACTION_DEFAULT = 48;
    public static final int GLASS_PRESS_SQUISH_DEFAULT = 60;
    public static final int GLASS_EDGE_DEFAULT = 92;
    public static final int GLASS_TINT_DEFAULT = 78;
    public static final int GLASS_DISPERSION_DEFAULT = 64;
    public static final boolean SHOW_CANDIDATE_STRIP_DEFAULT = true;
    public static final int CANDIDATE_STRIP_HEIGHT_DEFAULT = 100;
    public static final int CANDIDATE_FONT_SIZE_DEFAULT = 100;
    public static final int TOOLBAR_HEIGHT_DEFAULT = 100;
    public static final int TOOLBAR_ICON_SIZE_DEFAULT = 100;
    public static final int SPACE_SWIPE_THRESHOLD_DEFAULT = 25;
    public static final boolean SPACE_SWIPE_ANGLE_LOCK_DEFAULT = false;
    public static final int HYPHEN_SPACING_MODE_DEFAULT =
            app.morphe.extension.swiftkey.mods.input.PunctuationSpacingRuntime.MODE_SMART;
    public static final boolean COMPACT_ONE_HANDED_LANDSCAPE_DEFAULT = true;
    public static final int CLIPBOARD_GRID_COLUMNS_DEFAULT = 0;
    public static final boolean CLIPBOARD_FILTER_BAR_DEFAULT = true;
    public static final boolean CLIPBOARD_MENU_PASTE_DEFAULT = true;
    public static final boolean CLIPBOARD_MENU_PIN_DEFAULT = true;
    public static final boolean CLIPBOARD_MENU_SHARE_DEFAULT = true;
    public static final boolean CLIPBOARD_MENU_TTS_DEFAULT = true;
    public static final boolean CLIPBOARD_MENU_SEARCH_DEFAULT = true;
    public static final boolean CLIPBOARD_MENU_DELETE_DEFAULT = true;
    public static final String CLIPBOARD_SEARCH_ENGINE_DEFAULT = "google";
    public static final boolean DEBUG_LOGGING_DEFAULT = false;

    private static SharedPreferences preferences;
    private static Context appContext;

    // Held statically: SharedPreferences only keeps weak references to its listeners.
    private static final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (changed, key) -> load(changed);

    private static volatile boolean rainbowTrail = RAINBOW_TRAIL_DEFAULT;
    private static volatile boolean keyRipple = KEY_RIPPLE_DEFAULT;
    private static volatile int rippleOverKeysOpacity = RIPPLE_OVER_KEYS_OPACITY_DEFAULT;
    private static volatile boolean watermarkHints = WATERMARK_HINTS_DEFAULT;
    private static volatile int watermarkOpacity = WATERMARK_OPACITY_DEFAULT;
    private static volatile int watermarkSize = WATERMARK_SIZE_DEFAULT;
    private static volatile int watermarkOffsetX = WATERMARK_OFFSET_X_DEFAULT;
    private static volatile int watermarkOffsetY = WATERMARK_OFFSET_Y_DEFAULT;
    public static final String FLOW_HIGH_SENSITIVITY = "flow_high_sensitivity";
    private static volatile boolean flowHighSensitivity;
    private static volatile boolean twoThumbMode = TWO_THUMB_MODE_DEFAULT;
    private static volatile boolean textEditPanel = TEXT_EDIT_PANEL_DEFAULT;
    private static volatile String textEditLayoutJson = TEXT_EDIT_LAYOUT_JSON_DEFAULT;
    private static volatile boolean textEditLongPressConfig = TEXT_EDIT_LONG_PRESS_CONFIG_DEFAULT;
    private static volatile String ttsEngine = TTS_ENGINE_DEFAULT;
    private static volatile String ttsVoiceName = TTS_VOICE_NAME_DEFAULT;
    private static volatile int ttsSpeechRate = TTS_SPEECH_RATE_DEFAULT;
    private static volatile int ttsPitch = TTS_PITCH_DEFAULT;
    private static volatile boolean ttsSmartClean = TTS_SMART_CLEAN_DEFAULT;
    private static volatile boolean ttsMiniPlayer = TTS_MINI_PLAYER_DEFAULT;
    private static volatile String ttsSelectionExpand = TTS_SELECTION_EXPAND_DEFAULT;
    private static volatile String ttsBuiltinVoiceId = TTS_BUILTIN_VOICE_ID_DEFAULT;
    private static volatile String ttsSileroSpeakerId = TTS_SILERO_SPEAKER_ID_DEFAULT;
    private static volatile boolean keysCafeEnabled = KEYS_CAFE_ENABLED_DEFAULT;
    private static volatile String keysCafeEffect = KEYS_CAFE_EFFECT_DEFAULT;
    private static volatile String keysCafePalette = KEYS_CAFE_PALETTE_DEFAULT;
    private static volatile int keysCafeIntensity = KEYS_CAFE_INTENSITY_DEFAULT;
    private static volatile boolean liquidGlassEnabled = LIQUID_GLASS_ENABLED_DEFAULT;
    private static volatile boolean glassStripPills = GLASS_STRIP_PILLS_DEFAULT;
    private static volatile boolean glassLens = GLASS_LENS_DEFAULT;
    private static volatile boolean glassJelly = GLASS_JELLY_DEFAULT;
    private static volatile boolean glassTiltLight = GLASS_TILT_LIGHT_DEFAULT;
    private static volatile int glassFrost = GLASS_FROST_DEFAULT;
    private static volatile int glassBackdrop = GLASS_BACKDROP_DEFAULT;
    private static volatile int glassThickness = GLASS_THICKNESS_DEFAULT;
    private static volatile int glassDepth = GLASS_DEPTH_DEFAULT;
    private static volatile int glassRefraction = GLASS_REFRACTION_DEFAULT;
    private static volatile int glassPressSquish = GLASS_PRESS_SQUISH_DEFAULT;
    private static volatile int glassEdge = GLASS_EDGE_DEFAULT;
    private static volatile int glassTint = GLASS_TINT_DEFAULT;
    private static volatile int glassDispersion = GLASS_DISPERSION_DEFAULT;
    private static volatile boolean showCandidateStrip = SHOW_CANDIDATE_STRIP_DEFAULT;
    private static volatile int candidateStripHeight = CANDIDATE_STRIP_HEIGHT_DEFAULT;
    private static volatile int candidateFontSize = CANDIDATE_FONT_SIZE_DEFAULT;
    private static volatile int toolbarHeight = TOOLBAR_HEIGHT_DEFAULT;
    private static volatile int toolbarIconSize = TOOLBAR_ICON_SIZE_DEFAULT;
    private static volatile int spaceSwipeThreshold = SPACE_SWIPE_THRESHOLD_DEFAULT;
    private static volatile boolean spaceSwipeAngleLock = SPACE_SWIPE_ANGLE_LOCK_DEFAULT;
    private static volatile int hyphenSpacingMode = HYPHEN_SPACING_MODE_DEFAULT;
    private static volatile boolean compactOneHandedLandscape = COMPACT_ONE_HANDED_LANDSCAPE_DEFAULT;
    private static volatile int clipboardGridColumns = CLIPBOARD_GRID_COLUMNS_DEFAULT;
    private static volatile boolean clipboardFilterBar = CLIPBOARD_FILTER_BAR_DEFAULT;
    private static volatile boolean clipboardMenuPaste = CLIPBOARD_MENU_PASTE_DEFAULT;
    private static volatile boolean clipboardMenuPin = CLIPBOARD_MENU_PIN_DEFAULT;
    private static volatile boolean clipboardMenuShare = CLIPBOARD_MENU_SHARE_DEFAULT;
    private static volatile boolean clipboardMenuTts = CLIPBOARD_MENU_TTS_DEFAULT;
    private static volatile boolean clipboardMenuSearch = CLIPBOARD_MENU_SEARCH_DEFAULT;
    private static volatile boolean clipboardMenuDelete = CLIPBOARD_MENU_DELETE_DEFAULT;
    private static volatile String clipboardSearchEngine = CLIPBOARD_SEARCH_ENGINE_DEFAULT;
    private static volatile boolean debugLogging = DEBUG_LOGGING_DEFAULT;

    private ModSettings() {
    }

    /** Injected at the start of KeyboardService.onCreate. */
    public static void init(Context context) {
        try {
            preferences(context);
        } catch (Throwable t) {
            Log.e(TAG, "Mod settings init failed", t);
        }
    }

    public static synchronized SharedPreferences preferences(Context context) {
        if (preferences == null) {
            Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            appContext = app;
            preferences = app.createDeviceProtectedStorageContext()
                    .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            preferences.registerOnSharedPreferenceChangeListener(listener);
            load(preferences);
        }
        return preferences;
    }

    private static void load(SharedPreferences p) {
        boolean previousWatermarkHints = watermarkHints;
        flowHighSensitivity = p.getBoolean(FLOW_HIGH_SENSITIVITY, false);
        rainbowTrail = p.getBoolean(RAINBOW_TRAIL, RAINBOW_TRAIL_DEFAULT);
        keyRipple = p.getBoolean(KEY_RIPPLE, KEY_RIPPLE_DEFAULT);
        rippleOverKeysOpacity = p.getInt(RIPPLE_OVER_KEYS_OPACITY, RIPPLE_OVER_KEYS_OPACITY_DEFAULT);
        watermarkHints = p.getBoolean(WATERMARK_HINTS, WATERMARK_HINTS_DEFAULT);
        watermarkOpacity = p.getInt(WATERMARK_OPACITY, WATERMARK_OPACITY_DEFAULT);
        watermarkSize = p.getInt(WATERMARK_SIZE, WATERMARK_SIZE_DEFAULT);
        watermarkOffsetX = p.getInt(WATERMARK_OFFSET_X, WATERMARK_OFFSET_X_DEFAULT);
        watermarkOffsetY = p.getInt(WATERMARK_OFFSET_Y, WATERMARK_OFFSET_Y_DEFAULT);
        twoThumbMode = p.getBoolean(TWO_THUMB_MODE, TWO_THUMB_MODE_DEFAULT);
        textEditPanel = p.getBoolean(TEXT_EDIT_PANEL, TEXT_EDIT_PANEL_DEFAULT);
        textEditLayoutJson = p.getString(TEXT_EDIT_LAYOUT_JSON, TEXT_EDIT_LAYOUT_JSON_DEFAULT);
        textEditLongPressConfig = p.getBoolean(TEXT_EDIT_LONG_PRESS_CONFIG, TEXT_EDIT_LONG_PRESS_CONFIG_DEFAULT);
        ttsEngine = p.getString(TTS_ENGINE, TTS_ENGINE_DEFAULT);
        ttsVoiceName = p.getString(TTS_VOICE_NAME, TTS_VOICE_NAME_DEFAULT);
        ttsSpeechRate = p.getInt(TTS_SPEECH_RATE, TTS_SPEECH_RATE_DEFAULT);
        ttsPitch = p.getInt(TTS_PITCH, TTS_PITCH_DEFAULT);
        ttsSmartClean = p.getBoolean(TTS_SMART_CLEAN, TTS_SMART_CLEAN_DEFAULT);
        ttsMiniPlayer = p.getBoolean(TTS_MINI_PLAYER, TTS_MINI_PLAYER_DEFAULT);
        ttsSelectionExpand = sanitizeTtsExpand(p.getString(TTS_SELECTION_EXPAND, TTS_SELECTION_EXPAND_DEFAULT));
        ttsBuiltinVoiceId = p.getString(TTS_BUILTIN_VOICE_ID, TTS_BUILTIN_VOICE_ID_DEFAULT);
        ttsSileroSpeakerId = p.getString(TTS_SILERO_SPEAKER_ID, TTS_SILERO_SPEAKER_ID_DEFAULT);
        keysCafeEnabled = p.getBoolean(KEYS_CAFE_ENABLED, KEYS_CAFE_ENABLED_DEFAULT);
        keysCafeEffect = p.getString(KEYS_CAFE_EFFECT, KEYS_CAFE_EFFECT_DEFAULT);
        keysCafePalette = p.getString(KEYS_CAFE_PALETTE, KEYS_CAFE_PALETTE_DEFAULT);
        keysCafeIntensity = p.getInt(KEYS_CAFE_INTENSITY, KEYS_CAFE_INTENSITY_DEFAULT);
        liquidGlassEnabled = p.getBoolean(LIQUID_GLASS_ENABLED, LIQUID_GLASS_ENABLED_DEFAULT);
        glassStripPills = p.getBoolean(GLASS_STRIP_PILLS, GLASS_STRIP_PILLS_DEFAULT);
        glassLens = p.getBoolean(GLASS_LENS, GLASS_LENS_DEFAULT);
        glassJelly = p.getBoolean(GLASS_JELLY, GLASS_JELLY_DEFAULT);
        glassTiltLight = p.getBoolean(GLASS_TILT_LIGHT, GLASS_TILT_LIGHT_DEFAULT);
        glassFrost = p.getInt(GLASS_FROST, GLASS_FROST_DEFAULT);
        glassBackdrop = p.getInt(GLASS_BACKDROP, GLASS_BACKDROP_DEFAULT);
        glassThickness = p.getInt(GLASS_THICKNESS, GLASS_THICKNESS_DEFAULT);
        glassDepth = p.getInt(GLASS_DEPTH, GLASS_DEPTH_DEFAULT);
        glassRefraction = p.getInt(GLASS_REFRACTION, GLASS_REFRACTION_DEFAULT);
        glassPressSquish = p.getInt(GLASS_PRESS_SQUISH, GLASS_PRESS_SQUISH_DEFAULT);
        glassEdge = p.getInt(GLASS_EDGE, GLASS_EDGE_DEFAULT);
        glassTint = p.getInt(GLASS_TINT, GLASS_TINT_DEFAULT);
        glassDispersion = p.getInt(GLASS_DISPERSION, GLASS_DISPERSION_DEFAULT);
        boolean prevShowCand = showCandidateStrip;
        int prevCandH = candidateStripHeight;
        int prevCandF = candidateFontSize;
        int prevTbH = toolbarHeight;
        int prevTbI = toolbarIconSize;
        showCandidateStrip = p.getBoolean(SHOW_CANDIDATE_STRIP, SHOW_CANDIDATE_STRIP_DEFAULT);
        candidateStripHeight = p.getInt(CANDIDATE_STRIP_HEIGHT, CANDIDATE_STRIP_HEIGHT_DEFAULT);
        candidateFontSize = p.getInt(CANDIDATE_FONT_SIZE, CANDIDATE_FONT_SIZE_DEFAULT);
        toolbarHeight = p.getInt(TOOLBAR_HEIGHT, TOOLBAR_HEIGHT_DEFAULT);
        toolbarIconSize = p.getInt(TOOLBAR_ICON_SIZE, TOOLBAR_ICON_SIZE_DEFAULT);
        spaceSwipeThreshold = p.getInt(SPACE_SWIPE_THRESHOLD, SPACE_SWIPE_THRESHOLD_DEFAULT);
        spaceSwipeAngleLock = p.getBoolean(SPACE_SWIPE_ANGLE_LOCK, SPACE_SWIPE_ANGLE_LOCK_DEFAULT);
        compactOneHandedLandscape = p.getBoolean(
                COMPACT_ONE_HANDED_LANDSCAPE, COMPACT_ONE_HANDED_LANDSCAPE_DEFAULT);
        int prevHyphenMode = hyphenSpacingMode;
        hyphenSpacingMode = app.morphe.extension.swiftkey.mods.input.PunctuationSpacingRuntime.sanitizeMode(
                p.getInt(HYPHEN_SPACING_MODE, HYPHEN_SPACING_MODE_DEFAULT));
        if (prevHyphenMode != hyphenSpacingMode) {
            try {
                app.morphe.extension.swiftkey.mods.input.PunctuationSpacingRuntime.reloadLiveRules();
            } catch (Throwable ignored) {
            }
        }
        int rawClipCols = p.getInt(CLIPBOARD_GRID_COLUMNS, CLIPBOARD_GRID_COLUMNS_DEFAULT);
        clipboardGridColumns = Math.max(0, Math.min(3, rawClipCols));
        clipboardFilterBar = p.getBoolean(CLIPBOARD_FILTER_BAR, CLIPBOARD_FILTER_BAR_DEFAULT);
        clipboardMenuPaste = p.getBoolean(CLIPBOARD_MENU_PASTE, CLIPBOARD_MENU_PASTE_DEFAULT);
        clipboardMenuPin = p.getBoolean(CLIPBOARD_MENU_PIN, CLIPBOARD_MENU_PIN_DEFAULT);
        clipboardMenuShare = p.getBoolean(CLIPBOARD_MENU_SHARE, CLIPBOARD_MENU_SHARE_DEFAULT);
        clipboardMenuTts = p.getBoolean(CLIPBOARD_MENU_TTS, CLIPBOARD_MENU_TTS_DEFAULT);
        clipboardMenuSearch = p.getBoolean(CLIPBOARD_MENU_SEARCH, CLIPBOARD_MENU_SEARCH_DEFAULT);
        clipboardMenuDelete = p.getBoolean(CLIPBOARD_MENU_DELETE, CLIPBOARD_MENU_DELETE_DEFAULT);
        String rawSearch = p.getString(CLIPBOARD_SEARCH_ENGINE, CLIPBOARD_SEARCH_ENGINE_DEFAULT);
        clipboardSearchEngine = (rawSearch == null || rawSearch.isEmpty()) ? CLIPBOARD_SEARCH_ENGINE_DEFAULT : rawSearch;
        if (prevShowCand != showCandidateStrip || prevCandH != candidateStripHeight
                || prevCandF != candidateFontSize
                || prevTbH != toolbarHeight || prevTbI != toolbarIconSize) {
            try {
                app.morphe.extension.swiftkey.ToolbarHooks.refreshSizing();
            } catch (Throwable ignored) {
            }
        }
        boolean wasDebugging = debugLogging;
        debugLogging = p.getBoolean(DEBUG_LOGGING, DEBUG_LOGGING_DEFAULT);
        if (wasDebugging != debugLogging) {
            if (debugLogging) ModJournal.record(ModJournal.Event.ENABLED);
            else ModJournal.clear();
        }
        if (previousWatermarkHints != watermarkHints) {
            try {
                app.morphe.extension.swiftkey.CustomLayoutsRuntime.clearLayoutCachesAndReload();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Mods "Debug logging". Every Log.v/d/i/w call in the mods runs only while this is on: they can
     * contain what you type. Log.e (real failures, no text) stays unconditional.
     */
    public static boolean debug() {
        return debugLogging;
    }

    // Cached SwiftKey native boolean prefs (avoiding ~140-180 SharedPreferences + getIdentifier
    // calls per single keyboard draw frame from KeyDrawHook / KeyHintWatermark).
    private static final String SK_PREF_TOP_TEXT = "pref_should_always_show_top_text";
    private static final String SK_PREF_NUMBER_ROW = "pref_keyboard_show_number_row";
    private static final String SK_PREF_ALL_ACCENTS = "pref_keyboard_show_all_accents";
    private static volatile boolean stockPrefsInitialized = false;
    private static volatile boolean cachedStockTopText = false;
    private static volatile boolean cachedStockNumberRow = false;
    private static volatile boolean cachedStockAllAccents = false;
    private static volatile SharedPreferences stockCePrefs;
    private static volatile SharedPreferences stockDePrefs;
    private static final SharedPreferences.OnSharedPreferenceChangeListener stockPrefListener =
            (prefs, key) -> {
                if (key == null
                        || SK_PREF_TOP_TEXT.equals(key)
                        || SK_PREF_NUMBER_ROW.equals(key)
                        || SK_PREF_ALL_ACCENTS.equals(key)) {
                    refreshStockSwiftKeyPrefs(appContext);
                }
            };

    private static Context resolveAppContext(Context hint) {
        Context app = hint != null ? hint.getApplicationContext() : appContext;
        if (app == null) app = appContext;
        if (app == null) {
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                app = (Context) at.getMethod("currentApplication").invoke(null);
            } catch (Throwable ignored) {
            }
        }
        if (app != null && appContext == null) appContext = app;
        return app;
    }

    /** Refreshes cached SwiftKey native switches (safe to call on onStartInputView or pref change). */
    public static void refreshStockSwiftKeyPrefs(Context hint) {
        Context app = resolveAppContext(hint);
        if (app == null) return;
        ensureStockPrefListeners(app);
        cachedStockTopText = readSwiftKeyBoolPrefUncached(app, SK_PREF_TOP_TEXT,
                "pref_should_always_show_top_text_default", false);
        cachedStockNumberRow = readSwiftKeyBoolPrefUncached(app, SK_PREF_NUMBER_ROW,
                "pref_keyboard_show_number_row_default", false);
        cachedStockAllAccents = readSwiftKeyBoolPrefUncached(app, SK_PREF_ALL_ACCENTS,
                "pref_keyboard_show_all_accents_default", false);
        stockPrefsInitialized = true;
    }

    private static synchronized void ensureStockPrefListeners(Context app) {
        if (stockCePrefs == null) {
            try {
                SharedPreferences p = android.preference.PreferenceManager.getDefaultSharedPreferences(app);
                if (p != null) {
                    p.registerOnSharedPreferenceChangeListener(stockPrefListener);
                    stockCePrefs = p;
                }
            } catch (Throwable ignored) {
            }
        }
        if (stockDePrefs == null) {
            try {
                Context de = app.createDeviceProtectedStorageContext();
                SharedPreferences d = android.preference.PreferenceManager.getDefaultSharedPreferences(de);
                if (d != null) {
                    d.registerOnSharedPreferenceChangeListener(stockPrefListener);
                    stockDePrefs = d;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean readSwiftKeyBoolPrefUncached(
            Context app, String key, String defaultResName, boolean fallback) {
        if (app == null) return fallback;
        try {
            SharedPreferences p = stockCePrefs != null
                    ? stockCePrefs : android.preference.PreferenceManager.getDefaultSharedPreferences(app);
            if (p != null && p.contains(key)) return p.getBoolean(key, fallback);
        } catch (Throwable ignored) {
        }
        try {
            SharedPreferences d = stockDePrefs;
            if (d == null) {
                Context de = app.createDeviceProtectedStorageContext();
                d = android.preference.PreferenceManager.getDefaultSharedPreferences(de);
            }
            if (d != null && d.contains(key)) return d.getBoolean(key, fallback);
        } catch (Throwable ignored) {
        }
        if (defaultResName != null && !defaultResName.isEmpty()) {
            try {
                int id = app.getResources().getIdentifier(defaultResName, "bool", app.getPackageName());
                if (id != 0) return app.getResources().getBoolean(id);
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }

    /**
     * Reads one of SwiftKey's own boolean preferences (CE first, then DE, then optional bool
     * resource default) so mod features treat SwiftKey's native switches as the single master.
     */
    public static boolean readSwiftKeyBoolPref(String key, String defaultResName, boolean fallback) {
        Context app = resolveAppContext(null);
        return readSwiftKeyBoolPrefUncached(app, key, defaultResName, fallback);
    }

    /**
     * SwiftKey's own "Long-press symbols" switch: the master control for every key hint.
     * When it is off, neither corner hints nor hint watermarks are drawn.
     */
    public static boolean stockTopTextEnabled() {
        if (!stockPrefsInitialized) refreshStockSwiftKeyPrefs(null);
        return cachedStockTopText;
    }

    /**
     * SwiftKey's own "Number row" switch: the master control for the top digit row
     * on both stock and custom layouts.
     */
    public static boolean stockNumberRowEnabled() {
        if (!stockPrefsInitialized) refreshStockSwiftKeyPrefs(null);
        return cachedStockNumberRow;
    }

    /**
     * SwiftKey's own "Accented characters" switch (show all diacritics on long press).
     */
    public static boolean stockAllAccentsEnabled() {
        if (!stockPrefsInitialized) refreshStockSwiftKeyPrefs(null);
        return cachedStockAllAccents;
    }

    /** Two-finger swipe mode. Off = SwiftKey's stock touch path. */
    public static boolean twoThumbMode() {
        return twoThumbMode;
    }

    /** Compact landscape One-Handed mode: hugs flip/expand controls to keyboard & trims empty side. */
    public static boolean compactOneHandedLandscape() {
        return compactOneHandedLandscape;
    }

    /** 5x6 text editing overlay (swipe down on spacebar). */
    public static boolean textEditPanel() {
        return textEditPanel;
    }

    /** Custom JSON layout for the text editing overlay (empty = default layout). */
    public static String textEditLayoutJson() {
        return textEditLayoutJson != null ? textEditLayoutJson : TEXT_EDIT_LAYOUT_JSON_DEFAULT;
    }

    /** Whether long-pressing an unassigned non-repeatable cell opens quick cell configuration. */
    public static boolean textEditLongPressConfig() {
        return textEditLongPressConfig;
    }

    /** Preferred TTS engine mode ("auto", "mytts", "system", or explicit package name). */
    public static String ttsEngine() {
        return ttsEngine != null ? ttsEngine : TTS_ENGINE_DEFAULT;
    }

    /** Selected TTS voice name (empty = engine default). */
    public static String ttsVoiceName() {
        return ttsVoiceName != null ? ttsVoiceName : TTS_VOICE_NAME_DEFAULT;
    }

    /** TTS speech rate in percent (50..200, default 100). */
    public static int ttsSpeechRatePercent() {
        return Math.max(50, Math.min(200, ttsSpeechRate));
    }

    /** TTS speech rate multiplier (0.5..2.0, default 1.0). */
    public static float ttsSpeechRate() {
        return ttsSpeechRatePercent() / 100f;
    }

    /** TTS pitch in percent (50..200, default 100). */
    public static int ttsPitchPercent() {
        return Math.max(50, Math.min(200, ttsPitch));
    }

    /** TTS pitch multiplier (0.5..2.0, default 1.0). */
    public static float ttsPitch() {
        return ttsPitchPercent() / 100f;
    }

    /** Whether URLs, Markdown, and emojis are cleaned before TTS synthesis. */
    public static boolean ttsSmartClean() {
        return ttsSmartClean;
    }

    /** Whether the floating Material 3 mini-player is shown while TTS speaks. */
    public static boolean ttsMiniPlayer() {
        return ttsMiniPlayer;
    }

    /** Selection expansion mode: "exact", "paragraph" (default), or "screen". */
    public static String ttsSelectionExpand() {
        return sanitizeTtsExpand(ttsSelectionExpand);
    }

    /** Selected built-in Sherpa-ONNX offline voice ID (default "ru_irina"). */
    public static String ttsBuiltinVoiceId() {
        return (ttsBuiltinVoiceId != null && !ttsBuiltinVoiceId.isEmpty())
                ? ttsBuiltinVoiceId : TTS_BUILTIN_VOICE_ID_DEFAULT;
    }

    public static String ttsSileroSpeakerId() {
        return (ttsSileroSpeakerId != null && !ttsSileroSpeakerId.isEmpty())
                ? ttsSileroSpeakerId : TTS_SILERO_SPEAKER_ID_DEFAULT;
    }

    private static String sanitizeTtsExpand(String raw) {
        if (TTS_EXPAND_EXACT.equals(raw) || TTS_EXPAND_SCREEN.equals(raw)) return raw;
        return TTS_EXPAND_PARAGRAPH;
    }

    /** Resets TTS voice, rate, pitch, and engine back to defaults. */
    public static void resetTtsSettings(SharedPreferences p) {
        p.edit()
                .putString(TTS_ENGINE, TTS_ENGINE_DEFAULT)
                .putString(TTS_VOICE_NAME, TTS_VOICE_NAME_DEFAULT)
                .putInt(TTS_SPEECH_RATE, TTS_SPEECH_RATE_DEFAULT)
                .putInt(TTS_PITCH, TTS_PITCH_DEFAULT)
                .putBoolean(TTS_SMART_CLEAN, TTS_SMART_CLEAN_DEFAULT)
                .putBoolean(TTS_MINI_PLAYER, TTS_MINI_PLAYER_DEFAULT)
                .putString(TTS_SELECTION_EXPAND, TTS_SELECTION_EXPAND_DEFAULT)
                .putString(TTS_BUILTIN_VOICE_ID, TTS_BUILTIN_VOICE_ID_DEFAULT)
                .apply();
    }

    /** Keys Cafe style touch/swipe effects overlay. */
    public static boolean keysCafeEnabled() {
        return keysCafeEnabled;
    }

    public static String keysCafeEffect() {
        return keysCafeEffect != null ? keysCafeEffect : KEYS_CAFE_EFFECT_DEFAULT;
    }

    public static String keysCafePalette() {
        return keysCafePalette != null ? keysCafePalette : KEYS_CAFE_PALETTE_DEFAULT;
    }

    public static float keysCafeIntensity() {
        return Math.max(0.3f, Math.min(1.5f, keysCafeIntensity / 100f));
    }

    /** Liquid Glass key surface. */
    public static boolean liquidGlassEnabled() {
        return app.morphe.extension.swiftkey.mods.visual.LiquidGlassShader.isPatchEnabled() && liquidGlassEnabled;
    }

    public static boolean glassStripPills() {
        return glassStripPills;
    }

    public static boolean glassLens() { return glassLens; }
    public static boolean glassJelly() { return glassJelly; }
    public static boolean glassTiltLight() { return glassTiltLight; }
    public static float glassFrost() { return glassFrost / 100f; }
    public static float glassBackdrop() { return glassBackdrop / 100f; }
    public static float glassThickness() { return glassThickness / 100f; }
    public static float glassDepth() { return glassDepth / 100f; }
    public static float glassRefraction() { return glassRefraction / 100f; }
    public static float glassPressSquish() { return glassPressSquish / 100f; }
    public static float glassEdge() { return glassEdge / 100f; }
    public static float glassTint() { return glassTint / 100f; }
    public static float glassDispersion() { return glassDispersion / 100f; }

    /** Whether the candidate strip above the keyboard is shown. */
    public static boolean showCandidateStrip() {
        return showCandidateStrip;
    }

    /** Horizontal spacebar swipe threshold in percent of spacebar width (10..60, default 25). */
    public static int spaceSwipeThresholdPercent() {
        return Math.max(10, Math.min(60, spaceSwipeThreshold));
    }

    /** Restricts spacebar swipe angle to ±45° to avoid accidental language switches. */
    public static boolean spaceSwipeAngleLock() {
        return spaceSwipeAngleLock;
    }

    /** 0 = Smart (stock), 1 = Always spaces (" - "), 2 = Sticky ("a-b"). */
    public static int hyphenSpacingMode() {
        return hyphenSpacingMode;
    }

    /** Candidate strip height scale (0.6..1.6, 1.0 = stock). */
    public static float candidateStripHeightScale() {
        return Math.max(0.6f, Math.min(1.6f, candidateStripHeight / 100f));
    }

    /** Candidate font size scale (0.7..1.5, 1.0 = stock). */
    public static float candidateFontSizeScale() {
        return Math.max(0.7f, Math.min(1.5f, candidateFontSize / 100f));
    }

    /** Toolbar height scale (0.6..1.6, 1.0 = stock). */
    public static float toolbarHeightScale() {
        return Math.max(0.6f, Math.min(1.6f, toolbarHeight / 100f));
    }

    /** Toolbar icon size scale (0.6..1.5, 1.0 = stock). */
    public static float toolbarIconSizeScale() {
        return Math.max(0.6f, Math.min(1.5f, toolbarIconSize / 100f));
    }

    /** True when any top bar sizing slider differs from 100%. */
    public static boolean hasTopBarScaling() {
        return candidateStripHeight != CANDIDATE_STRIP_HEIGHT_DEFAULT
                || candidateFontSize != CANDIDATE_FONT_SIZE_DEFAULT
                || toolbarHeight != TOOLBAR_HEIGHT_DEFAULT
                || toolbarIconSize != TOOLBAR_ICON_SIZE_DEFAULT;
    }

    /** Writes every top bar sizing value back to 100%. */
    public static void resetTopBarSizing(SharedPreferences p) {
        p.edit()
                .putBoolean(SHOW_CANDIDATE_STRIP, SHOW_CANDIDATE_STRIP_DEFAULT)
                .putInt(CANDIDATE_STRIP_HEIGHT, CANDIDATE_STRIP_HEIGHT_DEFAULT)
                .putInt(CANDIDATE_FONT_SIZE, CANDIDATE_FONT_SIZE_DEFAULT)
                .putInt(TOOLBAR_HEIGHT, TOOLBAR_HEIGHT_DEFAULT)
                .putInt(TOOLBAR_ICON_SIZE, TOOLBAR_ICON_SIZE_DEFAULT)
                .apply();
    }

    /** Writes every Liquid Glass tuning value back to its default. */
    public static float flowThreshold(float stockThreshold) {
        return flowHighSensitivity ? stockThreshold * 0.7f : stockThreshold;
    }

    public static void resetLiquidGlass(SharedPreferences p) {
        p.edit()
                .putBoolean(GLASS_LENS, GLASS_LENS_DEFAULT)
                .putBoolean(GLASS_JELLY, GLASS_JELLY_DEFAULT)
                .putBoolean(GLASS_TILT_LIGHT, GLASS_TILT_LIGHT_DEFAULT)
                .putInt(GLASS_FROST, GLASS_FROST_DEFAULT)
                .putInt(GLASS_BACKDROP, GLASS_BACKDROP_DEFAULT)
                .putInt(GLASS_THICKNESS, GLASS_THICKNESS_DEFAULT)
                .putInt(GLASS_DEPTH, GLASS_DEPTH_DEFAULT)
                .putInt(GLASS_REFRACTION, GLASS_REFRACTION_DEFAULT)
                .putInt(GLASS_PRESS_SQUISH, GLASS_PRESS_SQUISH_DEFAULT)
                .putInt(GLASS_EDGE, GLASS_EDGE_DEFAULT)
                .putInt(GLASS_TINT, GLASS_TINT_DEFAULT)
                .putInt(GLASS_DISPERSION, GLASS_DISPERSION_DEFAULT)
                .apply();
    }

    public static boolean rainbowTrail() {
        return rainbowTrail;
    }

    public static boolean keyRipple() {
        return keyRipple;
    }

    /** 0 to 255. */
    public static int rippleOverKeysAlpha() {
        return Math.round(rippleOverKeysOpacity * 255f / 100f);
    }

    public static boolean watermarkHints() {
        return watermarkHints;
    }

    /** 0 to 1. */
    public static float watermarkOpacity() {
        return watermarkOpacity / 100f;
    }

    /** Multiple of the stock hint size. */
    public static float watermarkSize() {
        return watermarkSize / 100f;
    }

    /** Fraction of the key width. */
    public static float watermarkOffsetX() {
        return watermarkOffsetX / 100f;
    }

    /** Fraction of the key height. */
    public static float watermarkOffsetY() {
        return watermarkOffsetY / 100f;
    }

    /** 0 = Auto (stock), 1 = single column, 2 = 2-column grid, 3 = 3-column grid. */
    public static int clipboardGridColumns() {
        return clipboardGridColumns;
    }

    /** Whether to show filter chips (All / Text / Photos / Pinned + Date) above the clipboard grid. */
    public static boolean clipboardFilterBar() {
        return clipboardFilterBar;
    }

    public static boolean clipboardMenuPaste() { return clipboardMenuPaste; }
    public static boolean clipboardMenuPin() { return clipboardMenuPin; }
    public static boolean clipboardMenuShare() { return clipboardMenuShare; }
    public static boolean clipboardMenuTts() { return clipboardMenuTts; }
    public static boolean clipboardMenuSearch() { return clipboardMenuSearch; }
    public static boolean clipboardMenuDelete() { return clipboardMenuDelete; }
    public static String clipboardSearchEngine() { return clipboardSearchEngine; }

    /** Bytecode hook for SwiftKey's clipboard_single_column_enabled getter. */
    public static boolean resolveClipboardSingleColumn(boolean stockSingleColumn) {
        int mode = clipboardGridColumns;
        if (mode == 1) return true;
        if (mode == 2 || mode == 3) return false;
        return stockSingleColumn;
    }

    /** Bytecode hook for AutoItemWidthGridRecyclerView item width in clipboard panel. */
    public static float resolveClipboardItemWidth(float stockWidthPx) {
        int mode = clipboardGridColumns;
        return (mode == 2 || mode == 3) ? 1.0f : stockWidthPx;
    }

    /** Bytecode hook for AutoItemWidthGridRecyclerView max span count in clipboard panel. */
    public static int resolveClipboardMaxColumns(int stockMaxColumns) {
        int mode = clipboardGridColumns;
        return (mode == 2 || mode == 3) ? mode : stockMaxColumns;
    }
}
