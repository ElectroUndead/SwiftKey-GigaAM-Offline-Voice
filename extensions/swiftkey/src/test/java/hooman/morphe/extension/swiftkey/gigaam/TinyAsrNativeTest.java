package hooman.morphe.extension.swiftkey.gigaam;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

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
    public void pickSupportedLangMatchesExactBaseAndFallback() {
        assertEquals("ru", TinyAsrNative.pickSupportedLang("en,ru,uk", "ru"));
        assertEquals("uk", TinyAsrNative.pickSupportedLang("en,ru,uk", "uk-UA"));
        assertEquals("en", TinyAsrNative.pickSupportedLang("en,ru,uk", "fr"));
        assertEquals("uz-Latn", TinyAsrNative.pickSupportedLang("uz-Latn,uz-Cyrl", "uz"));
    }
}
