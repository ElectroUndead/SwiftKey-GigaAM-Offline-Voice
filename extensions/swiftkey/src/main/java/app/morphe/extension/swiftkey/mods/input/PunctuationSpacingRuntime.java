package app.morphe.extension.swiftkey.mods.input;

import android.util.Log;

import app.morphe.extension.swiftkey.mods.settings.ModJournal;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/**
 * Runtime hook for Fluency's {@code Punctuator.addRules(InputStream)} inside
 * {@code AddDefaultPunctuationRulesFluencyTask}.
 *
 * <p>Rewrites the {@code "-"} (hyphen) and {@code "—"/"–"} (em/en dash) rules in
 * {@code punctuation_default.json} according to {@link ModSettings#hyphenSpacingMode()},
 * and supports instant live reloading when the user switches the mode in Mod Settings.
 */
@SuppressWarnings("unused")
public final class PunctuationSpacingRuntime {
    private static final String TAG = "SwiftKeyPunctSpacing";

    /** Stock SwiftKey behavior: glue after a letter ("как-то"), add trailing space after a space ("слово - "). */
    public static final int MODE_SMART = 0;
    /** Always surround "-" with spaces ("слово - слово"), avoiding duplicates after space/line start. */
    public static final int MODE_SPACES = 1;
    /** Always glue "-" to the preceding word via BACKSPACE ("как-то"), stripping auto-space after Flow. */
    public static final int MODE_STICKY = 2;

    private static final Object LOCK = new Object();
    /**
     * Strong reference to the active Fluency Punctuator wrapper: {@code Session.getPunctuator()}
     * allocates a fresh thin wrapper per call, so a WeakReference gets GC'd right after
     * {@code AddDefaultPunctuationRulesFluencyTask} returns. Replaced whenever Fluency reloads.
     */
    private static Object cachedPunctuator;
    private static String cachedBaseJson;
    private static volatile int lastAppliedMode = -1;

    private PunctuationSpacingRuntime() {
    }

    /** Flipped to true by PunctuationSpacingPatch when the bytecode hook is present. */
    public static boolean isPatchEnabled() {
        return false;
    }

    /** Clamps any stored preference value to a known hyphen spacing mode. */
    public static int sanitizeMode(int mode) {
        if (mode == MODE_SPACES || mode == MODE_STICKY) return mode;
        return MODE_SMART;
    }

    public static String modeLabel(int mode) {
        switch (sanitizeMode(mode)) {
            case MODE_SPACES: return "spaces (-)";
            case MODE_STICKY: return "sticky (a-b)";
            default: return "smart (stock)";
        }
    }

    /**
     * Bytecode hook invoked immediately before {@code Punctuator.addRules(InputStream)}.
     * Reads the original stream, caches the raw JSON + Punctuator reference for live reloads,
     * and returns a transformed UTF-8 stream matching the active hyphen spacing mode.
     */
    public static InputStream interceptRulesStream(Object punctuator, InputStream original) {
        if (original == null) return null;
        try {
            String raw = readAllUtf8(original);
            if (raw == null || raw.isEmpty()) {
                return new ByteArrayInputStream(new byte[0]);
            }
            int mode = sanitizeMode(ModSettings.hyphenSpacingMode());
            synchronized (LOCK) {
                if (punctuator != null) {
                    cachedPunctuator = punctuator;
                }
                cachedBaseJson = raw;
                lastAppliedMode = mode;
            }
            String transformed = transformJson(raw, mode);
            if (ModSettings.debug()) {
                Log.d(TAG, "Loaded punctuation rules with hyphen mode=" + modeLabel(mode));
            }
            return new ByteArrayInputStream(transformed.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.e(TAG, "Failed to intercept punctuation rules stream", t);
            return original;
        }
    }

    /**
     * Re-applies the current hyphen spacing mode to the active Fluency {@code Punctuator}
     * without requiring a keyboard restart.
     */
    public static boolean reloadLiveRules() {
        final Object punctuator;
        final String baseJson;
        final int mode = sanitizeMode(ModSettings.hyphenSpacingMode());
        synchronized (LOCK) {
            punctuator = cachedPunctuator;
            baseJson = cachedBaseJson;
            if (punctuator == null || baseJson == null) {
                return false;
            }
            if (lastAppliedMode == mode) {
                return true;
            }
        }
        try {
            String transformed = transformJson(baseJson, mode);
            byte[] bytes = transformed.getBytes(StandardCharsets.UTF_8);
            synchronized (LOCK) {
                invokeResetAndAdd(punctuator, bytes);
                lastAppliedMode = mode;
            }
            ModJournal.record(ModJournal.Event.HYPHEN_SPACING, modeLabel(mode));
            if (ModSettings.debug()) {
                Log.d(TAG, "Live-reloaded punctuation rules: mode=" + modeLabel(mode));
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to live-reload punctuation rules", t);
            return false;
        }
    }

    private static void invokeResetAndAdd(Object punctuator, byte[] utf8Json) throws Exception {
        Class<?> targetClass = findPunctuatorInterface(punctuator.getClass());
        Method addMethod = targetClass.getMethod("addRules", InputStream.class);
        // Prefer removing only the "default" ruleset so language-specific overrides (e.g. French)
        // stay intact; fall back to full resetRules() if removeRulesWithID is unavailable or throws.
        boolean replacedInPlace = false;
        try {
            Method removeMethod = targetClass.getMethod("removeRulesWithID", String.class);
            removeMethod.invoke(punctuator, "default");
            addMethod.invoke(punctuator, new ByteArrayInputStream(utf8Json));
            replacedInPlace = true;
        } catch (Throwable ignored) {
        }
        if (!replacedInPlace) {
            Method resetMethod = targetClass.getMethod("resetRules");
            resetMethod.invoke(punctuator);
            addMethod.invoke(punctuator, new ByteArrayInputStream(utf8Json));
        }
    }

    private static Class<?> findPunctuatorInterface(Class<?> cls) {
        for (Class<?> iface : cls.getInterfaces()) {
            if ("com.microsoft.fluency.Punctuator".equals(iface.getName())) {
                return iface;
            }
        }
        return cls;
    }

    /**
     * Transforms {@code punctuation_default.json} (whether stock, previously patched, or
     * from {@code extra-symbols.zip}) so that:
     * <ul>
     *   <li>{@code "-"} follows the requested {@code mode} ({@link #MODE_SMART}, {@link #MODE_SPACES},
     *       or {@link #MODE_STICKY});</li>
     *   <li>{@code "—"} (em dash) and {@code "–"} (en dash) always receive spaces on both sides
     *       without doubling after existing spaces or line starts.</li>
     * </ul>
     */
    public static String transformJson(String rawJson, int mode) {
        if (rawJson == null || rawJson.isEmpty()) return rawJson;
        int safeMode = sanitizeMode(mode);
        try {
            JSONObject root = new JSONObject(rawJson);

            // 1. Update charRules inside punctuationRules
            JSONArray punctRules = root.optJSONArray("punctuationRules");
            if (punctRules != null) {
                for (int i = 0; i < punctRules.length(); i++) {
                    JSONObject section = punctRules.optJSONObject(i);
                    if (section == null || !section.has("charRules")) continue;
                    JSONArray charRules = section.optJSONArray("charRules");
                    if (charRules == null) continue;

                    JSONArray cleaned = stripCharsFromCharRules(charRules, "-", "—", "–");
                    JSONArray rebuilt = new JSONArray();
                    rebuilt.put(buildDashCharRule());
                    rebuilt.put(buildHyphenCharRule(safeMode));
                    for (int j = 0; j < cleaned.length(); j++) {
                        rebuilt.put(cleaned.get(j));
                    }
                    section.put("charRules", rebuilt);
                    break;
                }
            }

            // 2. Update spacingRules for "-", "—", and "–"
            JSONArray spacingRules = root.optJSONArray("spacingRules");
            if (spacingRules != null) {
                String hyphenSpace = (safeMode == MODE_SPACES) ? " " : "";
                JSONArray cleanedSpacing = stripSpacingRulesFor(spacingRules, "-", "—", "–");
                JSONArray rebuiltSpacing = new JSONArray();
                addSpacingPair(rebuiltSpacing, "—", " ");
                addSpacingPair(rebuiltSpacing, "–", " ");
                addSpacingPair(rebuiltSpacing, "-", hyphenSpace);
                for (int j = 0; j < cleanedSpacing.length(); j++) {
                    rebuiltSpacing.put(cleanedSpacing.get(j));
                }
                root.put("spacingRules", rebuiltSpacing);
            }

            return root.toString();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to transform punctuation JSON, keeping original", t);
            return rawJson;
        }
    }

    private static JSONArray stripCharsFromCharRules(JSONArray charRules, String... charsToRemove)
            throws JSONException {
        JSONArray result = new JSONArray();
        for (int i = 0; i < charRules.length(); i++) {
            Object item = charRules.get(i);
            if (!(item instanceof JSONObject)) {
                result.put(item);
                continue;
            }
            JSONObject wrapper = (JSONObject) item;
            JSONObject charRule = wrapper.optJSONObject("CharRule");
            if (charRule == null) {
                result.put(wrapper);
                continue;
            }
            JSONArray ids = charRule.optJSONArray("id");
            if (ids == null) {
                result.put(wrapper);
                continue;
            }
            JSONArray keptIds = new JSONArray();
            for (int j = 0; j < ids.length(); j++) {
                String id = ids.optString(j, null);
                if (id != null && !matchesAny(id, charsToRemove)) {
                    keptIds.put(id);
                }
            }
            if (keptIds.length() > 0) {
                charRule.put("id", keptIds);
                result.put(wrapper);
            }
        }
        return result;
    }

    private static JSONObject buildHyphenCharRule(int mode) throws JSONException {
        JSONObject charRule = new JSONObject();
        charRule.put("id", new JSONArray().put("-"));

        if (mode == MODE_SPACES) {
            charRule.put("actions", new JSONArray()
                    .put("INS_PREDICTION")
                    .put("INS_LANG_SPECIFIC_SPACE")
                    .put("INS_FOCUS")
                    .put("INS_LANG_SPECIFIC_SPACE"));
            charRule.put("contextRules", buildNoDoubleSpaceContextRules());
        } else if (mode == MODE_STICKY) {
            charRule.put("actions", new JSONArray()
                    .put("BACKSPACE")
                    .put("INS_FOCUS"));
        } else {
            // MODE_SMART (SwiftKey stock): no spaces after a letter ("как-то"),
            // auto trailing space when preceded by a space ("слово - ").
            charRule.put("actions", new JSONArray());
            JSONObject ctxRule = new JSONObject();
            ctxRule.put("id", new JSONArray().put(" $"));
            ctxRule.put("actions", new JSONArray()
                    .put("INS_FOCUS")
                    .put("INS_LANG_SPECIFIC_SPACE"));
            charRule.put("contextRules", new JSONArray()
                    .put(new JSONObject().put("ContextRule", ctxRule)));
        }
        return new JSONObject().put("CharRule", charRule);
    }

    private static JSONObject buildDashCharRule() throws JSONException {
        JSONObject charRule = new JSONObject();
        charRule.put("id", new JSONArray().put("—").put("–"));
        charRule.put("actions", new JSONArray()
                .put("INS_PREDICTION")
                .put("INS_LANG_SPECIFIC_SPACE")
                .put("INS_FOCUS")
                .put("INS_LANG_SPECIFIC_SPACE"));
        charRule.put("contextRules", buildNoDoubleSpaceContextRules());
        return new JSONObject().put("CharRule", charRule);
    }

    private static JSONArray buildNoDoubleSpaceContextRules() throws JSONException {
        JSONObject ctxRule = new JSONObject();
        ctxRule.put("id", new JSONArray()
                .put(" $")
                .put("\u200B$")
                .put("^$")
                .put("\n$"));
        ctxRule.put("actions", new JSONArray()
                .put("INS_FOCUS")
                .put("INS_LANG_SPECIFIC_SPACE"));
        return new JSONArray().put(new JSONObject().put("ContextRule", ctxRule));
    }

    private static JSONArray stripSpacingRulesFor(JSONArray spacingRules, String... terms)
            throws JSONException {
        JSONArray result = new JSONArray();
        for (int i = 0; i < spacingRules.length(); i++) {
            JSONObject rule = spacingRules.optJSONObject(i);
            if (rule == null) continue;
            String t1 = rule.optString("term1", "");
            String t2 = rule.optString("term2", "");
            if (matchesAny(t1, terms) || matchesAny(t2, terms)) continue;
            result.put(rule);
        }
        return result;
    }

    private static void addSpacingPair(JSONArray target, String term, String space)
            throws JSONException {
        target.put(new JSONObject()
                .put("term1", "")
                .put("term2", term)
                .put("space", space));
        target.put(new JSONObject()
                .put("term1", term)
                .put("term2", "")
                .put("space", space));
    }

    private static boolean matchesAny(String value, String... candidates) {
        for (String c : candidates) {
            if (c.equals(value)) return true;
        }
        return false;
    }

    private static String readAllUtf8(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        try {
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) bos.write(buf, 0, n);
            }
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Test-only helper to clear cached Punctuator/JSON state between Robolectric tests. */
    static void resetForTests() {
        synchronized (LOCK) {
            cachedPunctuator = null;
            cachedBaseJson = null;
            lastAppliedMode = -1;
        }
    }
}
