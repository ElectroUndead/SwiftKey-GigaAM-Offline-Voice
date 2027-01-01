package app.morphe.extension.swiftkey.mods.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class PunctuationSpacingRuntimeTest {

    private static final String STOCK_JSON = "{\n"
            + "  \"version\": 2,\n"
            + "  \"lang\": \"default\",\n"
            + "  \"punctuationRules\": [\n"
            + "    {\"contextRules\": [{\"ContextRule\": {\"id\": [\"(?i)\\\\b(www|http|ftp)$\"], \"actions\": [\"INS_FOCUS\", \"DUMB_MODE\"]}}]},\n"
            + "    {\"charRules\": [\n"
            + "      {\"CharRule\": {\"id\": [\"-\"], \"actions\": [], \"contextRules\": [{\"ContextRule\": {\"id\": [\" $\"], \"actions\": [\"INS_FOCUS\", \"INS_LANG_SPECIFIC_SPACE\"]}}]}},\n"
            + "      {\"CharRule\": {\"id\": [\".\", \",\"], \"actions\": [\"BACKSPACE\", \"INS_PREDICTION\", \"INS_FOCUS\", \"INS_LANG_SPECIFIC_SPACE\"]}}\n"
            + "    ]}\n"
            + "  ],\n"
            + "  \"spacingRules\": [\n"
            + "    {\"term1\": \"\", \"term2\": \"-\", \"space\": \"\"},\n"
            + "    {\"term1\": \"-\", \"term2\": \"\", \"space\": \"\"},\n"
            + "    {\"term1\": \"\", \"term2\": \".\", \"space\": \"\"}\n"
            + "  ]\n"
            + "}";

    private static final String EXTRA_SYMBOLS_JSON = "{\n"
            + "  \"version\": 2,\n"
            + "  \"lang\": \"default\",\n"
            + "  \"punctuationRules\": [\n"
            + "    {\"charRules\": [\n"
            + "      {\"CharRule\": {\"id\": [\"_\", \"-\", \"’\"], \"actions\": [\"BACKSPACE\", \"INS_FOCUS\"]}}\n"
            + "    ]}\n"
            + "  ],\n"
            + "  \"spacingRules\": [\n"
            + "    {\"term1\": \"\", \"term2\": \"-\", \"space\": \"\"},\n"
            + "    {\"term1\": \"-\", \"term2\": \"\", \"space\": \"\"}\n"
            + "  ]\n"
            + "}";

    @After
    public void tearDown() {
        PunctuationSpacingRuntime.resetForTests();
    }

    @Test
    public void smartModePreservesStockHyphenAndAddsDashSpaces() throws Exception {
        String out = PunctuationSpacingRuntime.transformJson(STOCK_JSON, PunctuationSpacingRuntime.MODE_SMART);
        JSONObject hyphenRule = findCharRule(out, "-");
        assertNotNull(hyphenRule);
        assertEquals(0, hyphenRule.getJSONArray("actions").length());
        JSONArray ctxRules = hyphenRule.getJSONArray("contextRules");
        assertEquals(1, ctxRules.length());
        JSONObject ctx = ctxRules.getJSONObject(0).getJSONObject("ContextRule");
        assertEquals(" $", ctx.getJSONArray("id").getString(0));
        assertEquals("INS_FOCUS", ctx.getJSONArray("actions").getString(0));
        assertEquals("INS_LANG_SPECIFIC_SPACE", ctx.getJSONArray("actions").getString(1));

        assertDashRulePresent(out);
        assertEquals("", findSpacing(out, "", "-"));
        assertEquals("", findSpacing(out, "-", ""));
        assertEquals(" ", findSpacing(out, "", "—"));
        assertEquals(" ", findSpacing(out, "—", ""));
        assertEquals(" ", findSpacing(out, "", "–"));
        assertEquals(" ", findSpacing(out, "–", ""));
    }

    @Test
    public void spacesModeSurroundsHyphenWithSpacesWithoutDoubling() throws Exception {
        String out = PunctuationSpacingRuntime.transformJson(STOCK_JSON, PunctuationSpacingRuntime.MODE_SPACES);
        JSONObject hyphenRule = findCharRule(out, "-");
        assertNotNull(hyphenRule);
        JSONArray actions = hyphenRule.getJSONArray("actions");
        assertEquals(4, actions.length());
        assertEquals("INS_PREDICTION", actions.getString(0));
        assertEquals("INS_LANG_SPECIFIC_SPACE", actions.getString(1));
        assertEquals("INS_FOCUS", actions.getString(2));
        assertEquals("INS_LANG_SPECIFIC_SPACE", actions.getString(3));

        JSONObject ctx = hyphenRule.getJSONArray("contextRules").getJSONObject(0).getJSONObject("ContextRule");
        String ctxIds = ctx.getJSONArray("id").toString();
        assertTrue(ctxIds.contains(" $"));
        assertTrue(ctxIds.contains("^$"));
        assertTrue(ctxIds.contains("\\n$"));

        assertEquals(" ", findSpacing(out, "", "-"));
        assertEquals(" ", findSpacing(out, "-", ""));
        assertDashRulePresent(out);
    }

    @Test
    public void stickyModeGluesHyphenViaBackspace() throws Exception {
        String out = PunctuationSpacingRuntime.transformJson(STOCK_JSON, PunctuationSpacingRuntime.MODE_STICKY);
        JSONObject hyphenRule = findCharRule(out, "-");
        assertNotNull(hyphenRule);
        JSONArray actions = hyphenRule.getJSONArray("actions");
        assertEquals(2, actions.length());
        assertEquals("BACKSPACE", actions.getString(0));
        assertEquals("INS_FOCUS", actions.getString(1));
        assertFalse(hyphenRule.has("contextRules"));

        assertEquals("", findSpacing(out, "", "-"));
        assertEquals("", findSpacing(out, "-", ""));
        assertDashRulePresent(out);
    }

    @Test
    public void extraSymbolsGroupedHyphenIsSplitCleanlyWithoutLosingUnderscore() throws Exception {
        String out = PunctuationSpacingRuntime.transformJson(EXTRA_SYMBOLS_JSON, PunctuationSpacingRuntime.MODE_SPACES);
        JSONObject hyphenRule = findCharRule(out, "-");
        assertNotNull(hyphenRule);
        assertEquals(1, hyphenRule.getJSONArray("id").length());
        assertEquals(4, hyphenRule.getJSONArray("actions").length());

        JSONObject underscoreRule = findCharRule(out, "_");
        assertNotNull("Underscore rule must survive hyphen extraction", underscoreRule);
        String ids = underscoreRule.getJSONArray("id").toString();
        assertTrue(ids.contains("_"));
        assertTrue(ids.contains("’"));
        assertFalse(ids.contains("\"-\""));
    }

    @Test
    public void invalidJsonFallsBackSafely() {
        String broken = "{not valid json";
        assertEquals(broken, PunctuationSpacingRuntime.transformJson(broken, PunctuationSpacingRuntime.MODE_SPACES));
    }

    @Test
    public void interceptCachesPunctuatorAndLiveReloadReappliesRules() throws Exception {
        FakePunctuator fake = new FakePunctuator();
        InputStream in = new ByteArrayInputStream(STOCK_JSON.getBytes(StandardCharsets.UTF_8));
        InputStream intercepted = PunctuationSpacingRuntime.interceptRulesStream(fake, in);
        assertNotNull(intercepted);
        String read = readAll(intercepted);
        assertNotNull(findCharRule(read, "-"));
        assertDashRulePresent(read);

        // Simulate a preference change on ModSettings -> live reload must invoke removeRulesWithID + addRules.
        android.content.Context ctx = org.robolectric.RuntimeEnvironment.getApplication();
        app.morphe.extension.swiftkey.mods.settings.ModSettings.preferences(ctx)
                .edit()
                .putInt(app.morphe.extension.swiftkey.mods.settings.ModSettings.HYPHEN_SPACING_MODE,
                        PunctuationSpacingRuntime.MODE_SPACES)
                .commit();
        assertEquals("default", fake.lastRemovedId);
        assertNotNull(fake.lastJson);
        assertEquals(4, findCharRule(fake.lastJson, "-").getJSONArray("actions").length());

        // Reset preference back to SMART for test isolation
        app.morphe.extension.swiftkey.mods.settings.ModSettings.preferences(ctx)
                .edit()
                .putInt(app.morphe.extension.swiftkey.mods.settings.ModSettings.HYPHEN_SPACING_MODE,
                        PunctuationSpacingRuntime.MODE_SMART)
                .commit();
        assertEquals(0, findCharRule(fake.lastJson, "-").getJSONArray("actions").length());
    }

    public static final class FakePunctuator {
        public int resetCount;
        public String lastRemovedId;
        public String lastJson;

        public void removeRulesWithID(String id) {
            lastRemovedId = id;
        }

        public void resetRules() {
            resetCount++;
        }

        public void addRules(InputStream stream) throws Exception {
            lastJson = readAll(stream);
        }
    }

    private static void assertDashRulePresent(String json) throws Exception {
        JSONObject emDash = findCharRule(json, "—");
        JSONObject enDash = findCharRule(json, "–");
        assertNotNull(emDash);
        assertNotNull(enDash);
        assertEquals(4, emDash.getJSONArray("actions").length());
    }

    private static JSONObject findCharRule(String json, String targetId) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONArray pr = root.getJSONArray("punctuationRules");
        for (int i = 0; i < pr.length(); i++) {
            JSONObject sec = pr.getJSONObject(i);
            if (!sec.has("charRules")) continue;
            JSONArray cr = sec.getJSONArray("charRules");
            for (int j = 0; j < cr.length(); j++) {
                JSONObject rule = cr.getJSONObject(j).optJSONObject("CharRule");
                if (rule == null) continue;
                JSONArray ids = rule.optJSONArray("id");
                if (ids == null) continue;
                for (int k = 0; k < ids.length(); k++) {
                    if (targetId.equals(ids.optString(k))) return rule;
                }
            }
        }
        return null;
    }

    private static String findSpacing(String json, String term1, String term2) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONArray sr = root.getJSONArray("spacingRules");
        for (int i = 0; i < sr.length(); i++) {
            JSONObject r = sr.getJSONObject(i);
            if (term1.equals(r.optString("term1")) && term2.equals(r.optString("term2"))) {
                return r.getString("space");
            }
        }
        return null;
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) >= 0) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
