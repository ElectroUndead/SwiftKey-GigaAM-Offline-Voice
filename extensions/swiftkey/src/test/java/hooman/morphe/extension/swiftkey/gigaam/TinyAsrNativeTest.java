package hooman.morphe.extension.swiftkey.gigaam;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TinyAsrNativeTest {

    @Test
    public void extractBatchTextJoinsChunksAndRespectsJoinFlag() {
        String json = "[["
                + "{\"text\":\"Привет,\",\"start\":0.1,\"end\":0.4},"
                + "{\"text\":\"мир!\",\"start\":0.4,\"end\":0.8}"
                + "],["
                + "{\"text\":\"Как\",\"start\":1.0,\"end\":1.2},"
                + "{\"text\":\"дела?\",\"start\":1.2,\"end\":1.5}"
                + "]]";
        assertEquals("Привет, мир! Как дела?", TinyAsrNative.extractBatchText(json));
        assertEquals("", TinyAsrNative.extractBatchText("[]"));
        assertEquals("", TinyAsrNative.extractBatchText(""));
    }

    @Test
    public void parseSessionEventsHandlesPartialCommitAndEou() {
        String partialJson = "[{\"type\":\"partial\","
                + "\"open\":[{\"text\":\"Привет,\"}],"
                + "\"tail\":[{\"text\":\"как\"},{\"text\":\"дела\"}]}]";
        TinyAsrNative.SessionUpdate u1 = TinyAsrNative.parseSessionEvents(partialJson);
        assertEquals("", u1.committedText);
        assertTrue(u1.hasPartial);
        assertEquals("Привет, как дела", u1.partialText);
        assertFalse(u1.hasEou);

        String commitAndPartial = "["
                + "{\"type\":\"commit\",\"words\":[{\"text\":\"Привет,\"},{\"text\":\"мир!\"}]},"
                + "{\"type\":\"eou\",\"at\":2.1,\"p\":0.92},"
                + "{\"type\":\"partial\",\"open\":[],\"tail\":[{\"text\":\"Как\"}]}"
                + "]";
        TinyAsrNative.SessionUpdate u2 = TinyAsrNative.parseSessionEvents(commitAndPartial);
        assertEquals("Привет, мир!", u2.committedText);
        assertTrue(u2.hasPartial);
        assertEquals("Как", u2.partialText);
        assertTrue(u2.hasEou);

        String commitOnly = "[{\"type\":\"commit\",\"words\":[{\"text\":\"Готово.\"}]}]";
        TinyAsrNative.SessionUpdate u3 = TinyAsrNative.parseSessionEvents(commitOnly);
        assertEquals("Готово.", u3.committedText);
        assertTrue(u3.hasPartial);
        assertEquals("", u3.partialText);

        TinyAsrNative.SessionUpdate empty = TinyAsrNative.parseSessionEvents("invalid");
        assertEquals("", empty.committedText);
        assertFalse(empty.hasPartial);
    }

    @Test
    public void pickSupportedLangMatchesExactBaseAndFallback() {
        assertEquals("ru", TinyAsrNative.pickSupportedLang("en,ru,uk", "ru"));
        assertEquals("uk", TinyAsrNative.pickSupportedLang("en,ru,uk", "uk-UA"));
        assertEquals("en", TinyAsrNative.pickSupportedLang("en,ru,uk", "fr"));
        assertEquals("uz-Latn", TinyAsrNative.pickSupportedLang("uz-Latn,uz-Cyrl", "uz"));
    }

    @Test
    public void parseLidResultAndKeyboardSpacebarMappingWorkCleanly() {
        TinyAsrNative.LidResult r1 = TinyAsrNative.parseLidResult("en:0.9412");
        assertTrue(r1 != null);
        assertEquals("en", r1.lang);
        assertEquals(0.9412f, r1.probability, 0.001f);

        TinyAsrNative.LidResult r2 = TinyAsrNative.parseLidResult("ru");
        assertTrue(r2 != null);
        assertEquals("ru", r2.lang);
        assertEquals(1.0f, r2.probability, 0.001f);

        org.junit.Assert.assertNull(TinyAsrNative.parseLidResult(""));
        org.junit.Assert.assertNull(TinyAsrNative.parseLidResult(null));

        assertEquals("ru", GigaAmVoiceHook.mapKeyboardLabelToIsoLang("Русский"));
        assertEquals("ru", GigaAmVoiceHook.mapKeyboardLabelToIsoLang("Русская (Компактная)"));
        assertEquals("en", GigaAmVoiceHook.mapKeyboardLabelToIsoLang("English (US)"));
        assertEquals("uk", GigaAmVoiceHook.mapKeyboardLabelToIsoLang("Українська"));
        assertEquals("de", GigaAmVoiceHook.mapKeyboardLabelToIsoLang("Deutsch"));
        assertEquals("uz", GigaAmVoiceHook.mapKeyboardLabelToIsoLang("Oʻzbek"));
        org.junit.Assert.assertNull(GigaAmVoiceHook.mapKeyboardLabelToIsoLang("SwiftKey"));
    }

    @Test
    public void shouldAcceptLidResultRejectsLowConfidenceSilenceAndNoise() {
        assertFalse(TinyAsrNative.shouldAcceptLidResult("uk", 0.0441f));
        assertFalse(TinyAsrNative.shouldAcceptLidResult("en", 0.44f));
        assertFalse(TinyAsrNative.shouldAcceptLidResult("", 0.99f));
        assertFalse(TinyAsrNative.shouldAcceptLidResult(null, 0.99f));
        assertTrue(TinyAsrNative.shouldAcceptLidResult("ru", 0.45f));
        assertTrue(TinyAsrNative.shouldAcceptLidResult("ru", 0.7851f));
        // Layout-aware threshold: overriding Russian keyboard to English requires >= 0.72
        assertTrue(TinyAsrNative.shouldAcceptLidResult("ru", 0.50f, "ru"));
        assertFalse(TinyAsrNative.shouldAcceptLidResult("en", 0.55f, "ru"));
        assertFalse(TinyAsrNative.shouldAcceptLidResult("en", 0.71f, "ru"));
        assertTrue(TinyAsrNative.shouldAcceptLidResult("en", 0.72f, "ru"));
        assertTrue(TinyAsrNative.shouldAcceptLidResult("ru", 0.85f, "en"));
    }

    @Test
    public void tinyLidProbeTriggersOnSoftSpeechAndNeverStallsPastDeadline() {
        // High calibrated noiseFloor (e.g. user spoke immediately during calibration) must not block LID trigger
        assertTrue(TinyAsrNative.isLidSpeechEnergy(4.0f, 6.0f));
        assertTrue(TinyAsrNative.isLidSpeechEnergy(2.5f, 1.2f));
        assertFalse(TinyAsrNative.isLidSpeechEnergy(0.5f, 1.0f));

        // Fires immediately once ~0.7s speech buffered
        assertFalse(TinyAsrNative.shouldFlushLidProbe(true, 16000, 500L));
        assertTrue(TinyAsrNative.shouldFlushLidProbe(true, TinyAsrNative.LID_SPEECH_BYTES, 700L));
        // Even if RMS stays below threshold (very quiet mic), hard deadline opens TinyLID instead of hanging
        assertFalse(TinyAsrNative.shouldFlushLidProbe(false, TinyAsrNative.LID_SPEECH_BYTES, 900L));
        assertTrue(TinyAsrNative.shouldFlushLidProbe(
                false, TinyAsrNative.LID_SPEECH_BYTES, TinyAsrNative.LID_MAX_WAIT_MS));
    }
}
