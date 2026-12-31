package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import app.morphe.extension.swiftkey.I18n;

/**
 * Serializable layout and appearance configuration for {@link GigaAmVoiceOverlay}.
 * Stored as JSON inside {@link GigaAmVoiceConfig#PREFS_NAME} so it persists across sessions
 * and is automatically included in ModBackup's voice_prefs.json export.
 */
public final class VoiceOverlayLayout {
    public static final String PREF_KEY = "voice_overlay_layout_json";

    // Presets
    public static final String PRESET_STANDARD = "standard";
    public static final String PRESET_MINIMAL = "minimal";
    public static final String PRESET_EDITOR = "editor";
    public static final String PRESET_ONE_HAND = "one_hand";
    public static final String PRESET_CUSTOM = "custom";

    // Height modes
    public static final String HEIGHT_COMPACT = "compact";
    public static final String HEIGHT_STANDARD = "standard";
    public static final String HEIGHT_TALL = "tall";

    // Surface styles
    public static final String STYLE_CARD = "card";
    public static final String STYLE_GLASS = "glass";
    public static final String STYLE_CAPSULE = "capsule";

    // Accent colors
    public static final String ACCENT_RED = "red";
    public static final String ACCENT_BLUE = "blue";
    public static final String ACCENT_EMERALD = "emerald";
    public static final String ACCENT_VIOLET = "violet";
    public static final String ACCENT_AMBER = "amber";
    public static final String ACCENT_MONO = "mono";

    // Pause alignment & size
    public static final String ALIGN_LEFT = "left";
    public static final String ALIGN_CENTER = "center";
    public static final String ALIGN_RIGHT = "right";

    public static final String PAUSE_S = "s";
    public static final String PAUSE_M = "m";
    public static final String PAUSE_L = "l";

    // One-handed panel width & horizontal anchoring
    public static final String SIDE_FULL = "full";
    public static final String SIDE_LEFT = "left";
    public static final String SIDE_RIGHT = "right";

    // Continuous size & spacing bounds
    public static final int MIN_HEIGHT_PERCENT = 75;
    public static final int MAX_HEIGHT_PERCENT = 135;
    public static final int MIN_WIDTH_PERCENT = 68;
    public static final int MAX_WIDTH_PERCENT = 100;
    public static final int DEFAULT_ONE_HAND_WIDTH_PERCENT = 78;
    public static final int MIN_BOTTOM_MARGIN_DP = 0;
    public static final int MAX_BOTTOM_MARGIN_DP = 48;

    // Recording indicator style
    public static final String IND_CAPSULE = "capsule";
    public static final String IND_MINIMAL = "minimal";
    public static final String IND_AURORA = "aurora";
    public static final String IND_BUTTON = "button";

    public static final String[] ALL_INDICATORS = {
            IND_CAPSULE, IND_MINIMAL, IND_AURORA, IND_BUTTON
    };

    // Action button label style
    public static final String BTN_STYLE_AUTO = "auto";
    public static final String BTN_STYLE_TEXT = "text";
    public static final String BTN_STYLE_ICONS = "icons";

    public static final String[] ALL_BUTTON_STYLES = {
            BTN_STYLE_AUTO, BTN_STYLE_TEXT, BTN_STYLE_ICONS
    };

    // Action IDs
    public static final String ACT_SELECT = "select";
    public static final String ACT_COPY = "copy";
    public static final String ACT_PASTE = "paste";
    public static final String ACT_CLEAR = "clear";
    public static final String ACT_CLEAR_ALL = "clear_all";
    public static final String ACT_AI = "ai";
    public static final String ACT_NEWLINE = "newline";
    public static final String ACT_SEND = "send";
    public static final String ACT_PUNCT = "punct";
    public static final String ACT_SPACE = "space";
    public static final String ACT_MULTI_LANG = "multi_lang";
    public static final String ACT_UNDO = "undo";
    public static final String ACT_BACKSPACE_WORD = "backspace_word";
    public static final String ACT_ONE_HAND = "one_hand";
    public static final String ACT_CANCEL = "cancel";
    public static final String ACT_DONE = "done";
    public static final String ACT_SETTINGS = "settings";

    // Gesture-only extra actions
    public static final String GEST_NONE = "none";
    public static final String GEST_PAUSE = "pause";
    public static final String GEST_SWITCH_ENGINE = "switch_engine";
    public static final String GEST_TTS_SPEAK = "tts_speak";

    // Gesture area modes
    public static final String GEST_AREA_CENTER = "center";
    public static final String GEST_AREA_RECT = "rect";
    public static final float MIN_GESTURE_RECT_SIZE = 0.18f;

    public static final List<String> ALL_GESTURE_ACTIONS = Collections.unmodifiableList(Arrays.asList(
            GEST_NONE,
            ACT_DONE,
            ACT_SEND,
            GEST_PAUSE,
            ACT_BACKSPACE_WORD,
            ACT_UNDO,
            ACT_CLEAR,
            ACT_CANCEL,
            ACT_MULTI_LANG,
            GEST_SWITCH_ENGINE,
            ACT_AI,
            GEST_TTS_SPEAK
    ));

    private static final Set<String> VALID_GESTURE_ACTIONS = new LinkedHashSet<>(ALL_GESTURE_ACTIONS);

    public static final int MAX_TOOLS_ROW = 6;
    public static final int MAX_BOTTOM_ROW = 5;

    public static final List<String> ALL_ACTIONS = Collections.unmodifiableList(Arrays.asList(
            ACT_SELECT,
            ACT_COPY,
            ACT_PASTE,
            ACT_CLEAR,
            ACT_CLEAR_ALL,
            ACT_AI,
            ACT_NEWLINE,
            ACT_SEND,
            ACT_PUNCT,
            ACT_SPACE,
            ACT_MULTI_LANG,
            ACT_UNDO,
            ACT_BACKSPACE_WORD,
            ACT_ONE_HAND,
            ACT_CANCEL,
            ACT_DONE,
            ACT_SETTINGS
    ));

    private static final Set<String> VALID_ACTIONS = new LinkedHashSet<>(ALL_ACTIONS);

    public static final String[] ALL_PRESETS = {
            PRESET_STANDARD, PRESET_MINIMAL, PRESET_EDITOR, PRESET_ONE_HAND
    };

    public static final String[] ALL_ACCENTS = {
            ACCENT_RED, ACCENT_BLUE, ACCENT_EMERALD, ACCENT_VIOLET, ACCENT_AMBER, ACCENT_MONO
    };

    public String presetId = PRESET_STANDARD;
    public String heightMode = HEIGHT_STANDARD;
    public int heightPercent = 100;
    public String surfaceStyle = STYLE_CARD;
    public String accentColor = ACCENT_RED;
    public String pauseAlign = ALIGN_CENTER;
    public String pauseSize = PAUSE_M;
    public String panelSide = SIDE_FULL;
    public int widthPercent = 100;
    public int bottomMarginDp = 0;
    public String indicatorStyle = IND_CAPSULE;
    public String buttonLabelStyle = BTN_STYLE_AUTO;
    public boolean matchKeyboardHeight = false;

    public boolean showTopBar = true;
    public boolean showModePill = true;
    public boolean showTimer = true;
    public boolean showStatus = true;
    public boolean showWaveform = true;
    public boolean showToolsRow = true;
    public boolean showBottomRow = true;

    public final List<String> toolsRow = new ArrayList<>();
    public final List<String> bottomRow = new ArrayList<>();

    // Eyes-free gestures on the voice overlay
    public boolean gesturesEnabled = true;
    public String gestureAreaMode = GEST_AREA_CENTER;
    public boolean gestureRectShowBorder = false;
    public float gestureRectLeft = 0.48f;
    public float gestureRectTop = 0.24f;
    public float gestureRectRight = 0.98f;
    public float gestureRectBottom = 0.96f;
    public String gestureSwipeLeft = ACT_DONE;
    public String gestureSwipeRight = ACT_BACKSPACE_WORD;
    public String gestureSwipeUp = GEST_NONE;
    public String gestureSwipeDown = ACT_CANCEL;
    public String gestureTap = GEST_PAUSE;
    public String gestureLongPress = GEST_NONE;

    public VoiceOverlayLayout() {
        toolsRow.addAll(Arrays.asList(ACT_SELECT, ACT_COPY, ACT_CLEAR, ACT_AI, ACT_NEWLINE));
        bottomRow.addAll(Arrays.asList(ACT_CANCEL, ACT_BACKSPACE_WORD, ACT_DONE));
    }

    public static VoiceOverlayLayout forPreset(String preset) {
        VoiceOverlayLayout l = new VoiceOverlayLayout();
        if (PRESET_MINIMAL.equals(preset)) {
            l.presetId = PRESET_MINIMAL;
            l.heightMode = HEIGHT_COMPACT;
            l.heightPercent = 85;
            l.surfaceStyle = STYLE_CAPSULE;
            l.accentColor = ACCENT_RED;
            l.pauseAlign = ALIGN_CENTER;
            l.pauseSize = PAUSE_M;
            l.panelSide = SIDE_FULL;
            l.widthPercent = 100;
            l.bottomMarginDp = 0;
            l.indicatorStyle = IND_AURORA;
            l.buttonLabelStyle = BTN_STYLE_AUTO;
            l.matchKeyboardHeight = false;
            l.showTopBar = true;
            l.showModePill = false;
            l.showTimer = true;
            l.showStatus = true;
            l.showWaveform = true;
            l.showToolsRow = false;
            l.showBottomRow = true;
            l.toolsRow.clear();
            l.toolsRow.addAll(Arrays.asList(ACT_PASTE, ACT_CLEAR, ACT_NEWLINE));
            l.bottomRow.clear();
            l.bottomRow.addAll(Arrays.asList(ACT_CANCEL, ACT_BACKSPACE_WORD, ACT_NEWLINE, ACT_DONE));
            return l;
        }
        if (PRESET_EDITOR.equals(preset)) {
            l.presetId = PRESET_EDITOR;
            l.heightMode = HEIGHT_TALL;
            l.heightPercent = 120;
            l.surfaceStyle = STYLE_CARD;
            l.accentColor = ACCENT_BLUE;
            l.pauseAlign = ALIGN_CENTER;
            l.pauseSize = PAUSE_M;
            l.panelSide = SIDE_FULL;
            l.widthPercent = 100;
            l.bottomMarginDp = 0;
            l.indicatorStyle = IND_MINIMAL;
            l.buttonLabelStyle = BTN_STYLE_AUTO;
            l.matchKeyboardHeight = false;
            l.showTopBar = true;
            l.showModePill = true;
            l.showTimer = true;
            l.showStatus = true;
            l.showWaveform = true;
            l.showToolsRow = true;
            l.showBottomRow = true;
            l.toolsRow.clear();
            l.toolsRow.addAll(Arrays.asList(ACT_SELECT, ACT_COPY, ACT_PASTE, ACT_UNDO, ACT_PUNCT, ACT_AI));
            l.bottomRow.clear();
            l.bottomRow.addAll(Arrays.asList(ACT_CLEAR_ALL, ACT_BACKSPACE_WORD, ACT_NEWLINE, ACT_SEND, ACT_DONE));
            return l;
        }
        if (PRESET_ONE_HAND.equals(preset)) {
            l.presetId = PRESET_ONE_HAND;
            l.heightMode = HEIGHT_STANDARD;
            l.heightPercent = 100;
            l.surfaceStyle = STYLE_GLASS;
            l.accentColor = ACCENT_EMERALD;
            l.pauseAlign = ALIGN_RIGHT;
            l.pauseSize = PAUSE_M;
            l.panelSide = SIDE_RIGHT;
            l.widthPercent = DEFAULT_ONE_HAND_WIDTH_PERCENT;
            l.bottomMarginDp = 0;
            l.indicatorStyle = IND_CAPSULE;
            l.buttonLabelStyle = BTN_STYLE_AUTO;
            l.matchKeyboardHeight = false;
            l.showTopBar = true;
            l.showModePill = false;
            l.showTimer = true;
            l.showStatus = true;
            l.showWaveform = true;
            l.showToolsRow = true;
            l.showBottomRow = true;
            l.toolsRow.clear();
            l.toolsRow.addAll(Arrays.asList(ACT_PASTE, ACT_CLEAR, ACT_NEWLINE, ACT_PUNCT, ACT_MULTI_LANG));
            l.bottomRow.clear();
            l.bottomRow.addAll(Arrays.asList(ACT_CANCEL, ACT_BACKSPACE_WORD, ACT_DONE));
            return l;
        }
        l.presetId = PRESET_STANDARD;
        return l;
    }

    public VoiceOverlayLayout copy() {
        VoiceOverlayLayout c = new VoiceOverlayLayout();
        c.presetId = this.presetId;
        c.heightMode = this.heightMode;
        c.heightPercent = this.heightPercent;
        c.surfaceStyle = this.surfaceStyle;
        c.accentColor = this.accentColor;
        c.pauseAlign = this.pauseAlign;
        c.pauseSize = this.pauseSize;
        c.panelSide = this.panelSide;
        c.widthPercent = this.widthPercent;
        c.bottomMarginDp = this.bottomMarginDp;
        c.indicatorStyle = this.indicatorStyle;
        c.buttonLabelStyle = this.buttonLabelStyle;
        c.matchKeyboardHeight = this.matchKeyboardHeight;
        c.showTopBar = this.showTopBar;
        c.showModePill = this.showModePill;
        c.showTimer = this.showTimer;
        c.showStatus = this.showStatus;
        c.showWaveform = this.showWaveform;
        c.showToolsRow = this.showToolsRow;
        c.showBottomRow = this.showBottomRow;
        c.toolsRow.clear();
        c.toolsRow.addAll(this.toolsRow);
        c.bottomRow.clear();
        c.bottomRow.addAll(this.bottomRow);
        c.gesturesEnabled = this.gesturesEnabled;
        c.gestureAreaMode = this.gestureAreaMode;
        c.gestureRectShowBorder = this.gestureRectShowBorder;
        c.gestureRectLeft = this.gestureRectLeft;
        c.gestureRectTop = this.gestureRectTop;
        c.gestureRectRight = this.gestureRectRight;
        c.gestureRectBottom = this.gestureRectBottom;
        c.gestureSwipeLeft = this.gestureSwipeLeft;
        c.gestureSwipeRight = this.gestureSwipeRight;
        c.gestureSwipeUp = this.gestureSwipeUp;
        c.gestureSwipeDown = this.gestureSwipeDown;
        c.gestureTap = this.gestureTap;
        c.gestureLongPress = this.gestureLongPress;
        return c;
    }

    public void markCustom() {
        this.presetId = PRESET_CUSTOM;
    }

    public boolean moveAction(boolean isToolsRow, int index, int delta) {
        List<String> row = isToolsRow ? toolsRow : bottomRow;
        int target = index + delta;
        if (index < 0 || index >= row.size() || target < 0 || target >= row.size()) return false;
        String item = row.remove(index);
        row.add(target, item);
        markCustom();
        return true;
    }

    public boolean removeAction(boolean isToolsRow, int index) {
        List<String> row = isToolsRow ? toolsRow : bottomRow;
        if (index < 0 || index >= row.size()) return false;
        row.remove(index);
        markCustom();
        return true;
    }

    public boolean replaceAction(boolean isToolsRow, int index, String newActionId) {
        if (!isValidAction(newActionId)) return false;
        List<String> row = isToolsRow ? toolsRow : bottomRow;
        if (index < 0 || index >= row.size()) return false;
        row.set(index, newActionId);
        markCustom();
        return true;
    }

    public boolean addAction(boolean isToolsRow, String actionId) {
        if (!isValidAction(actionId)) return false;
        List<String> row = isToolsRow ? toolsRow : bottomRow;
        int max = isToolsRow ? MAX_TOOLS_ROW : MAX_BOTTOM_ROW;
        if (row.size() >= max) return false;
        row.add(actionId);
        if (isToolsRow) showToolsRow = true;
        else showBottomRow = true;
        markCustom();
        return true;
    }

    public static boolean isValidAction(String actionId) {
        return actionId != null && VALID_ACTIONS.contains(actionId);
    }

    public static boolean isValidGestureAction(String actionId) {
        return actionId != null && (VALID_GESTURE_ACTIONS.contains(actionId) || VALID_ACTIONS.contains(actionId));
    }

    public static boolean isActiveGestureAction(String actionId) {
        return isValidGestureAction(actionId) && !GEST_NONE.equals(actionId);
    }

    public static String sanitizeGestureAction(String actionId, String fallback) {
        if (isValidGestureAction(actionId)) return actionId;
        return isValidGestureAction(fallback) ? fallback : GEST_NONE;
    }

    public void resetGesturesToDefault() {
        this.gesturesEnabled = true;
        this.gestureAreaMode = GEST_AREA_CENTER;
        this.gestureRectShowBorder = false;
        resetGestureRectToDefault();
        this.gestureSwipeLeft = ACT_DONE;
        this.gestureSwipeRight = ACT_BACKSPACE_WORD;
        this.gestureSwipeUp = GEST_NONE;
        this.gestureSwipeDown = ACT_CANCEL;
        this.gestureTap = GEST_PAUSE;
        this.gestureLongPress = GEST_NONE;
    }

    public void resetGestureRectToDefault() {
        this.gestureRectLeft = 0.48f;
        this.gestureRectTop = 0.24f;
        this.gestureRectRight = 0.98f;
        this.gestureRectBottom = 0.96f;
    }

    public boolean isCustomGestureRectMode() {
        return gesturesEnabled && GEST_AREA_RECT.equals(gestureAreaMode);
    }

    public void clampGestureRect() {
        float l = clamp01(gestureRectLeft);
        float t = clamp01(gestureRectTop);
        float r = clamp01(gestureRectRight);
        float b = clamp01(gestureRectBottom);
        if (r < l) { float tmp = l; l = r; r = tmp; }
        if (b < t) { float tmp = t; t = b; b = tmp; }
        if (r - l < MIN_GESTURE_RECT_SIZE) {
            if (l + MIN_GESTURE_RECT_SIZE <= 1f) r = l + MIN_GESTURE_RECT_SIZE;
            else { l = Math.max(0f, 1f - MIN_GESTURE_RECT_SIZE); r = 1f; }
        }
        if (b - t < MIN_GESTURE_RECT_SIZE) {
            if (t + MIN_GESTURE_RECT_SIZE <= 1f) b = t + MIN_GESTURE_RECT_SIZE;
            else { t = Math.max(0f, 1f - MIN_GESTURE_RECT_SIZE); b = 1f; }
        }
        gestureRectLeft = l;
        gestureRectTop = t;
        gestureRectRight = r;
        gestureRectBottom = b;
    }

    public boolean isPointInGestureRect(float nx, float ny) {
        return nx >= gestureRectLeft && nx <= gestureRectRight
                && ny >= gestureRectTop && ny <= gestureRectBottom;
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return 0f;
        return Math.max(0f, Math.min(1f, v));
    }

    private static String sanitizeGestureAreaMode(String mode) {
        return GEST_AREA_RECT.equals(mode) ? GEST_AREA_RECT : GEST_AREA_CENTER;
    }

    public int resolveAccentColor(boolean dark) {
        if (ACCENT_BLUE.equals(accentColor)) return 0xFF2563EB;
        if (ACCENT_EMERALD.equals(accentColor)) return 0xFF10B981;
        if (ACCENT_VIOLET.equals(accentColor)) return 0xFF8B5CF6;
        if (ACCENT_AMBER.equals(accentColor)) return 0xFFF59E0B;
        if (ACCENT_MONO.equals(accentColor)) return dark ? 0xFFE2E8F0 : 0xFF1F2937;
        return 0xFFEF4444;
    }

    public int resolveAccentForeground(boolean dark) {
        if (ACCENT_MONO.equals(accentColor)) return dark ? 0xFF111827 : 0xFFFFFFFF;
        if (ACCENT_AMBER.equals(accentColor)) return 0xFF111827;
        return 0xFFFFFFFF;
    }

    public int resolveDoneColor(boolean dark) {
        if (ACCENT_RED.equals(accentColor)) return 0xFF2563EB;
        return resolveAccentColor(dark);
    }

    public int resolveDoneForeground(boolean dark) {
        if (ACCENT_RED.equals(accentColor)) return 0xFFFFFFFF;
        return resolveAccentForeground(dark);
    }

    public int resolvePauseDp(boolean compactMode) {
        if (PAUSE_S.equals(pauseSize)) return compactMode ? 32 : 38;
        if (PAUSE_L.equals(pauseSize)) return compactMode ? 44 : 54;
        return compactMode ? 38 : 46;
    }

    public int resolveIndicatorDp(boolean compactMode) {
        if (IND_BUTTON.equals(indicatorStyle)) {
            return resolvePauseDp(compactMode);
        }
        if (IND_MINIMAL.equals(indicatorStyle)) {
            if (PAUSE_S.equals(pauseSize)) return compactMode ? 30 : 34;
            if (PAUSE_L.equals(pauseSize)) return compactMode ? 38 : 46;
            return compactMode ? 34 : 40;
        }
        if (IND_AURORA.equals(indicatorStyle)) {
            if (PAUSE_S.equals(pauseSize)) return compactMode ? 26 : 30;
            if (PAUSE_L.equals(pauseSize)) return compactMode ? 36 : 44;
            return compactMode ? 30 : 38;
        }
        // IND_CAPSULE
        if (PAUSE_S.equals(pauseSize)) return compactMode ? 32 : 36;
        if (PAUSE_L.equals(pauseSize)) return compactMode ? 42 : 50;
        return compactMode ? 36 : 42;
    }

    public void setHeightModePreset(String mode) {
        this.heightMode = sanitizeHeight(mode);
        this.heightPercent = defaultHeightPercentForMode(this.heightMode);
        this.matchKeyboardHeight = false;
        markCustom();
    }

    public void setHeightPercentClamped(int pct) {
        this.heightPercent = clamp(pct, MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT);
        this.matchKeyboardHeight = false;
        if (this.heightPercent <= 92) {
            this.heightMode = HEIGHT_COMPACT;
        } else if (this.heightPercent >= 112) {
            this.heightMode = HEIGHT_TALL;
        } else {
            this.heightMode = HEIGHT_STANDARD;
        }
        markCustom();
    }

    public void setPanelSideWithWidth(String side) {
        String s = sanitizeSide(side);
        this.panelSide = s;
        if (SIDE_FULL.equals(s)) {
            this.widthPercent = MAX_WIDTH_PERCENT;
        } else if (this.widthPercent >= 96) {
            this.widthPercent = DEFAULT_ONE_HAND_WIDTH_PERCENT;
        }
        markCustom();
    }

    public void setWidthPercentClamped(int pct) {
        int clamped = clamp(pct, MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT);
        this.widthPercent = clamped;
        if (clamped >= 96) {
            this.widthPercent = MAX_WIDTH_PERCENT;
            this.panelSide = SIDE_FULL;
        } else if (SIDE_FULL.equals(this.panelSide)) {
            this.panelSide = SIDE_RIGHT;
        }
        markCustom();
    }

    public void setBottomMarginClamped(int marginDp) {
        this.bottomMarginDp = clamp(marginDp, MIN_BOTTOM_MARGIN_DP, MAX_BOTTOM_MARGIN_DP);
        markCustom();
    }

    public boolean isOneHandActive() {
        return !SIDE_FULL.equals(panelSide) && widthPercent < 96;
    }

    public static int defaultHeightPercentForMode(String mode) {
        if (HEIGHT_COMPACT.equals(mode)) return 85;
        if (HEIGHT_TALL.equals(mode)) return 120;
        return 100;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("v", 2);
            obj.put("preset", presetId);
            obj.put("height", heightMode);
            obj.put("heightPercent", heightPercent);
            obj.put("style", surfaceStyle);
            obj.put("accent", accentColor);
            obj.put("pauseAlign", pauseAlign);
            obj.put("pauseSize", pauseSize);
            obj.put("panelSide", panelSide);
            obj.put("widthPercent", widthPercent);
            obj.put("bottomMarginDp", bottomMarginDp);
            obj.put("indicator", indicatorStyle);
            obj.put("btnStyle", buttonLabelStyle);
            obj.put("matchKbdH", matchKeyboardHeight);
            obj.put("showTopBar", showTopBar);
            obj.put("showModePill", showModePill);
            obj.put("showTimer", showTimer);
            obj.put("showStatus", showStatus);
            obj.put("showWaveform", showWaveform);
            obj.put("showToolsRow", showToolsRow);
            obj.put("showBottomRow", showBottomRow);
            obj.put("toolsRow", new JSONArray(toolsRow));
            obj.put("bottomRow", new JSONArray(bottomRow));
            obj.put("gesturesEnabled", gesturesEnabled);
            obj.put("gestureArea", gestureAreaMode);
            obj.put("gestureRectBorder", gestureRectShowBorder);
            obj.put("gestureRectL", Math.round(gestureRectLeft * 1000f) / 1000.0);
            obj.put("gestureRectT", Math.round(gestureRectTop * 1000f) / 1000.0);
            obj.put("gestureRectR", Math.round(gestureRectRight * 1000f) / 1000.0);
            obj.put("gestureRectB", Math.round(gestureRectBottom * 1000f) / 1000.0);
            obj.put("gestureLeft", gestureSwipeLeft);
            obj.put("gestureRight", gestureSwipeRight);
            obj.put("gestureUp", gestureSwipeUp);
            obj.put("gestureDown", gestureSwipeDown);
            obj.put("gestureTap", gestureTap);
            obj.put("gestureLong", gestureLongPress);
            return obj.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static VoiceOverlayLayout fromJson(String json) {
        VoiceOverlayLayout def = forPreset(PRESET_STANDARD);
        if (json == null || json.trim().isEmpty()) return def;
        try {
            JSONObject obj = new JSONObject(json);
            VoiceOverlayLayout l = new VoiceOverlayLayout();
            l.presetId = sanitizePreset(obj.optString("preset", PRESET_STANDARD));
            l.heightMode = sanitizeHeight(obj.optString("height", HEIGHT_STANDARD));
            if (obj.has("heightPercent")) {
                l.heightPercent = clamp(obj.optInt("heightPercent", defaultHeightPercentForMode(l.heightMode)),
                        MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT);
            } else {
                l.heightPercent = defaultHeightPercentForMode(l.heightMode);
            }
            l.surfaceStyle = sanitizeStyle(obj.optString("style", STYLE_CARD));
            l.accentColor = sanitizeAccent(obj.optString("accent", ACCENT_RED));
            l.pauseAlign = sanitizeAlign(obj.optString("pauseAlign", ALIGN_CENTER));
            l.pauseSize = sanitizePauseSize(obj.optString("pauseSize", PAUSE_M));
            l.panelSide = sanitizeSide(obj.optString("panelSide", SIDE_FULL));
            if (obj.has("widthPercent")) {
                int wp = clamp(obj.optInt("widthPercent", SIDE_FULL.equals(l.panelSide) ? 100 : DEFAULT_ONE_HAND_WIDTH_PERCENT),
                        MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT);
                if (SIDE_FULL.equals(l.panelSide)) {
                    l.widthPercent = MAX_WIDTH_PERCENT;
                } else {
                    l.widthPercent = Math.min(wp, 95);
                }
            } else {
                l.widthPercent = SIDE_FULL.equals(l.panelSide) ? MAX_WIDTH_PERCENT : DEFAULT_ONE_HAND_WIDTH_PERCENT;
            }
            l.bottomMarginDp = clamp(obj.optInt("bottomMarginDp", 0), MIN_BOTTOM_MARGIN_DP, MAX_BOTTOM_MARGIN_DP);
            l.indicatorStyle = sanitizeIndicator(obj.optString("indicator", IND_CAPSULE));
            l.buttonLabelStyle = sanitizeButtonStyle(obj.optString("btnStyle", BTN_STYLE_AUTO));
            l.matchKeyboardHeight = obj.optBoolean("matchKbdH", false);
            l.showTopBar = obj.optBoolean("showTopBar", true);
            l.showModePill = obj.optBoolean("showModePill", true);
            l.showTimer = obj.optBoolean("showTimer", true);
            l.showStatus = obj.optBoolean("showStatus", true);
            l.showWaveform = obj.optBoolean("showWaveform", true);
            l.showToolsRow = obj.optBoolean("showToolsRow", true);
            l.showBottomRow = obj.optBoolean("showBottomRow", true);

            if (obj.has("toolsRow")) {
                l.toolsRow.clear();
                parseActionArray(obj.optJSONArray("toolsRow"), l.toolsRow, MAX_TOOLS_ROW);
            }
            if (obj.has("bottomRow")) {
                l.bottomRow.clear();
                parseActionArray(obj.optJSONArray("bottomRow"), l.bottomRow, MAX_BOTTOM_ROW);
            }
            // Auto-migrate unmodified built-in presets saved by older builds so newline is always present.
            if (PRESET_ONE_HAND.equals(l.presetId)
                    && !l.toolsRow.contains(ACT_NEWLINE) && !l.bottomRow.contains(ACT_NEWLINE)
                    && l.toolsRow.size() < MAX_TOOLS_ROW) {
                int idx = Math.min(2, l.toolsRow.size());
                l.toolsRow.add(idx, ACT_NEWLINE);
            } else if (PRESET_MINIMAL.equals(l.presetId)
                    && !l.bottomRow.contains(ACT_NEWLINE)
                    && l.bottomRow.size() < MAX_BOTTOM_ROW) {
                int doneIdx = l.bottomRow.indexOf(ACT_DONE);
                l.bottomRow.add(doneIdx >= 0 ? doneIdx : l.bottomRow.size(), ACT_NEWLINE);
            }
            l.gesturesEnabled = obj.optBoolean("gesturesEnabled", true);
            l.gestureAreaMode = sanitizeGestureAreaMode(obj.optString("gestureArea", GEST_AREA_CENTER));
            l.gestureRectShowBorder = obj.optBoolean("gestureRectBorder", false);
            l.gestureRectLeft = (float) obj.optDouble("gestureRectL", 0.48);
            l.gestureRectTop = (float) obj.optDouble("gestureRectT", 0.24);
            l.gestureRectRight = (float) obj.optDouble("gestureRectR", 0.98);
            l.gestureRectBottom = (float) obj.optDouble("gestureRectB", 0.96);
            l.clampGestureRect();
            l.gestureSwipeLeft = sanitizeGestureAction(obj.optString("gestureLeft", null), ACT_DONE);
            l.gestureSwipeRight = sanitizeGestureAction(obj.optString("gestureRight", null), ACT_BACKSPACE_WORD);
            l.gestureSwipeUp = sanitizeGestureAction(obj.optString("gestureUp", null), GEST_NONE);
            l.gestureSwipeDown = sanitizeGestureAction(obj.optString("gestureDown", null), ACT_CANCEL);
            l.gestureTap = sanitizeGestureAction(obj.optString("gestureTap", null), GEST_PAUSE);
            l.gestureLongPress = sanitizeGestureAction(obj.optString("gestureLong", null), GEST_NONE);
            return l;
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static void parseActionArray(JSONArray arr, List<String> out, int max) {
        if (arr == null) return;
        for (int i = 0; i < arr.length() && out.size() < max; i++) {
            String act = arr.optString(i, null);
            if (isValidAction(act)) {
                out.add(act);
            }
        }
    }

    public static VoiceOverlayLayout load(Context ctx) {
        if (ctx == null) return forPreset(PRESET_STANDARD);
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(GigaAmVoiceConfig.PREFS_NAME, Context.MODE_PRIVATE);
            String raw = sp.getString(PREF_KEY, null);
            return fromJson(raw);
        } catch (Throwable ignored) {
            return forPreset(PRESET_STANDARD);
        }
    }

    public static void save(Context ctx, VoiceOverlayLayout layout) {
        if (ctx == null || layout == null) return;
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(GigaAmVoiceConfig.PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().putString(PREF_KEY, layout.toJson()).apply();
        } catch (Throwable ignored) {}
    }

    public static void reset(Context ctx) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getApplicationContext()
                    .getSharedPreferences(GigaAmVoiceConfig.PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().remove(PREF_KEY).apply();
        } catch (Throwable ignored) {}
    }

    public static String getPresetLabel(String preset) {
        if (PRESET_MINIMAL.equals(preset)) return I18n.tr("Минимализм", "Minimal", "Minimal");
        if (PRESET_EDITOR.equals(preset)) return I18n.tr("Редактор", "Editor", "Editor");
        if (PRESET_ONE_HAND.equals(preset)) return I18n.tr("Одна рука", "One-hand", "Una mano");
        if (PRESET_CUSTOM.equals(preset)) return I18n.tr("Свой", "Custom", "Propio");
        return I18n.tr("Стандарт", "Standard", "Estándar");
    }

    public static String getHeightLabel(String mode) {
        if (HEIGHT_COMPACT.equals(mode)) return I18n.tr("Компакт", "Compact", "Compacto");
        if (HEIGHT_TALL.equals(mode)) return I18n.tr("Высокая", "Tall", "Alto");
        return I18n.tr("Стандарт", "Standard", "Estándar");
    }

    public static String getStyleLabel(String style) {
        if (STYLE_GLASS.equals(style)) return I18n.tr("Стекло", "Glass", "Cristal");
        if (STYLE_CAPSULE.equals(style)) return I18n.tr("Капсула", "Capsule", "Cápsula");
        return I18n.tr("Карточка", "Card", "Tarjeta");
    }

    public static String getAlignLabel(String align) {
        if (ALIGN_LEFT.equals(align)) return I18n.tr("Слева", "Left", "Izq.");
        if (ALIGN_RIGHT.equals(align)) return I18n.tr("Справа", "Right", "Der.");
        return I18n.tr("Центр", "Center", "Centro");
    }

    public static String getSideLabel(String side) {
        if (SIDE_LEFT.equals(side)) return I18n.tr("Слева", "Left", "Izq.");
        if (SIDE_RIGHT.equals(side)) return I18n.tr("Справа", "Right", "Der.");
        return I18n.tr("На всю", "Full", "Ancho");
    }

    public static String getIndicatorLabel(String ind) {
        if (IND_MINIMAL.equals(ind)) return I18n.tr("Строка", "Minimal", "Barra");
        if (IND_AURORA.equals(ind)) return I18n.tr("Кромка", "Aurora", "Borde");
        if (IND_BUTTON.equals(ind)) return I18n.tr("Кнопка", "Button", "Botón");
        return I18n.tr("Капсула", "Capsule", "Cápsula");
    }

    public static String getButtonStyleLabel(String style) {
        if (BTN_STYLE_TEXT.equals(style)) return I18n.tr("Текст", "Text", "Texto");
        if (BTN_STYLE_ICONS.equals(style)) return I18n.tr("Иконки", "Icons", "Iconos");
        return I18n.tr("Авто", "Auto", "Auto");
    }

    public static String getGestureActionLabel(String actionId) {
        if (GEST_NONE.equals(actionId)) return I18n.tr("Выкл", "Off", "No");
        if (GEST_PAUSE.equals(actionId)) return I18n.tr("Пауза / Продолжить", "Pause / Resume", "Pausar / Seguir");
        if (GEST_SWITCH_ENGINE.equals(actionId)) return I18n.tr("Сменить движок", "Switch engine", "Cambiar motor");
        if (GEST_TTS_SPEAK.equals(actionId)) return I18n.tr("Озвучить (TTS)", "Read aloud (TTS)", "Leer en voz alta");
        if (ACT_SEND.equals(actionId)) return I18n.tr("Готово + Отправить", "Done + Send", "Listo + Enviar");
        if (ACT_BACKSPACE_WORD.equals(actionId)) return I18n.tr("Стереть слово", "Delete word", "Borrar palabra");
        if (ACT_UNDO.equals(actionId)) return I18n.tr("Отменить фразу", "Undo phrase", "Deshacer frase");
        if (ACT_CLEAR.equals(actionId)) return I18n.tr("Стереть диктовку", "Clear dictated", "Borrar dictado");
        if (ACT_CANCEL.equals(actionId)) return I18n.tr("Отмена (закрыть)", "Cancel (close)", "Cancelar (cerrar)");
        if (ACT_MULTI_LANG.equals(actionId)) return I18n.tr("Сменить язык", "Switch language", "Cambiar idioma");
        if (ACT_AI.equals(actionId)) return I18n.tr("Улучшить AI", "AI refine", "Mejorar IA");
        return getActionLabel(actionId);
    }

    public static String getActionLabel(String actionId) {
        if (ACT_SELECT.equals(actionId)) return I18n.tr("Выделить", "Select", "Selec.");
        if (ACT_COPY.equals(actionId)) return I18n.tr("Копировать", "Copy", "Copiar");
        if (ACT_PASTE.equals(actionId)) return I18n.tr("Вставить", "Paste", "Pegar");
        if (ACT_CLEAR.equals(actionId)) return I18n.tr("Стереть", "Clear", "Borrar");
        if (ACT_CLEAR_ALL.equals(actionId)) return I18n.tr("Очистить всё", "Clear all", "Borrar todo");
        if (ACT_AI.equals(actionId)) return "AI";
        if (ACT_NEWLINE.equals(actionId)) return I18n.tr("Перенос", "Newline", "Salto");
        if (ACT_SEND.equals(actionId)) return I18n.tr("Отправить", "Send", "Enviar");
        if (ACT_PUNCT.equals(actionId)) return I18n.tr("Знаки (.,?!)", "Punct. (.,?!)", "Signos");
        if (ACT_SPACE.equals(actionId)) return I18n.tr("Пробел", "Space", "Espacio");
        if (ACT_MULTI_LANG.equals(actionId)) return I18n.tr("Язык Multi", "Multi lang", "Idioma");
        if (ACT_UNDO.equals(actionId)) return I18n.tr("Отмена ввод.", "Undo", "Deshacer");
        if (ACT_BACKSPACE_WORD.equals(actionId)) return I18n.tr("Слово", "Word", "Palabra");
        if (ACT_ONE_HAND.equals(actionId)) return I18n.tr("Одна рука", "One-hand", "Una mano");
        if (ACT_CANCEL.equals(actionId)) return I18n.tr("Отмена", "Cancel", "Cancelar");
        if (ACT_DONE.equals(actionId)) return I18n.tr("Готово", "Done", "Listo");
        if (ACT_SETTINGS.equals(actionId)) return I18n.tr("Настройки", "Settings", "Ajustes");
        return actionId != null ? actionId : "";
    }

    public static String getActionShortLabel(String actionId) {
        if (ACT_SELECT.equals(actionId)) return I18n.tr("Выделить", "Select", "Selec.");
        if (ACT_COPY.equals(actionId)) return I18n.tr("Копир.", "Copy", "Copiar");
        if (ACT_PASTE.equals(actionId)) return I18n.tr("Вставить", "Paste", "Pegar");
        if (ACT_CLEAR.equals(actionId)) return I18n.tr("Стереть", "Clear", "Borrar");
        if (ACT_CLEAR_ALL.equals(actionId)) return I18n.tr("Всё", "All", "Todo");
        if (ACT_AI.equals(actionId)) return "AI";
        if (ACT_NEWLINE.equals(actionId)) return I18n.tr("Перенос", "Enter", "Salto");
        if (ACT_SEND.equals(actionId)) return I18n.tr("Отпр.", "Send", "Env.");
        if (ACT_PUNCT.equals(actionId)) return ". , ? !";
        if (ACT_SPACE.equals(actionId)) return I18n.tr("Пробел", "Space", "Esp.");
        if (ACT_MULTI_LANG.equals(actionId)) return I18n.tr("Язык", "Lang", "Idiom.");
        if (ACT_UNDO.equals(actionId)) return I18n.tr("Назад", "Undo", "Desh.");
        if (ACT_BACKSPACE_WORD.equals(actionId)) return I18n.tr("Слово", "Del", "Borr.");
        if (ACT_ONE_HAND.equals(actionId)) return I18n.tr("1 рука", "1-hand", "1 mano");
        if (ACT_CANCEL.equals(actionId)) return I18n.tr("Отмена", "Cancel", "Canc.");
        if (ACT_DONE.equals(actionId)) return I18n.tr("Готово", "Done", "Listo");
        if (ACT_SETTINGS.equals(actionId)) return I18n.tr("Настр.", "Gear", "Ajus.");
        return actionId != null ? actionId : "";
    }

    /** Ultra-compact labels for dense rows on narrow screens or one-handed mode. */
    public static String getActionCompactLabel(String actionId) {
        if (ACT_SELECT.equals(actionId)) return I18n.tr("Выдел", "Sel", "Sel");
        if (ACT_COPY.equals(actionId)) return I18n.tr("Копир", "Copy", "Cop");
        if (ACT_PASTE.equals(actionId)) return I18n.tr("Встав", "Paste", "Peg");
        if (ACT_CLEAR.equals(actionId)) return I18n.tr("Стер", "Clear", "Borr");
        if (ACT_CLEAR_ALL.equals(actionId)) return I18n.tr("Всё", "All", "Todo");
        if (ACT_CANCEL.equals(actionId)) return I18n.tr("Отмена", "Cancel", "Canc");
        if (ACT_SPACE.equals(actionId)) return I18n.tr("Проб", "Spc", "Esp");
        return getActionShortLabel(actionId);
    }

    private static String sanitizePreset(String p) {
        if (PRESET_MINIMAL.equals(p) || PRESET_EDITOR.equals(p)
                || PRESET_ONE_HAND.equals(p) || PRESET_CUSTOM.equals(p)) {
            return p;
        }
        return PRESET_STANDARD;
    }

    private static String sanitizeHeight(String h) {
        if (HEIGHT_COMPACT.equals(h) || HEIGHT_TALL.equals(h)) return h;
        return HEIGHT_STANDARD;
    }

    private static String sanitizeStyle(String s) {
        if (STYLE_GLASS.equals(s) || STYLE_CAPSULE.equals(s)) return s;
        return STYLE_CARD;
    }

    private static String sanitizeAccent(String a) {
        if (ACCENT_BLUE.equals(a) || ACCENT_EMERALD.equals(a)
                || ACCENT_VIOLET.equals(a) || ACCENT_AMBER.equals(a) || ACCENT_MONO.equals(a)) {
            return a;
        }
        return ACCENT_RED;
    }

    private static String sanitizeAlign(String a) {
        if (ALIGN_LEFT.equals(a) || ALIGN_RIGHT.equals(a)) return a;
        return ALIGN_CENTER;
    }

    private static String sanitizePauseSize(String s) {
        if (PAUSE_S.equals(s) || PAUSE_L.equals(s)) return s;
        return PAUSE_M;
    }

    private static String sanitizeSide(String s) {
        if (SIDE_LEFT.equals(s) || SIDE_RIGHT.equals(s)) return s;
        return SIDE_FULL;
    }

    private static String sanitizeIndicator(String s) {
        if (IND_MINIMAL.equals(s) || IND_AURORA.equals(s) || IND_BUTTON.equals(s)) return s;
        return IND_CAPSULE;
    }

    private static String sanitizeButtonStyle(String s) {
        if (BTN_STYLE_TEXT.equals(s) || BTN_STYLE_ICONS.equals(s)) return s;
        return BTN_STYLE_AUTO;
    }
}
