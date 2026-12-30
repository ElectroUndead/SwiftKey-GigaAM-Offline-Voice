package app.morphe.extension.swiftkey.mods.tts;

import android.content.SharedPreferences;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class TtsScreenReaderServiceTest {

    private SharedPreferences prefs;

    @Before
    public void setUp() {
        prefs = ModSettings.preferences(RuntimeEnvironment.getApplication());
        ModSettings.resetTtsSettings(prefs);
    }

    @After
    public void tearDown() {
        ModSettings.resetTtsSettings(prefs);
    }

    private static List<TtsScreenReaderService.TextSegment> sampleBrowserSegments() {
        // Models a Chromium/WebView page (e.g. Google AI Overview) with:
        // - URL/search bar (editable) at the top
        // - Paragraph 1 split across inline normal + bold + normal segments
        // - Paragraph 2 after a vertical gap
        // - Heading
        // - Paragraph 3
        // - Bottom search input ("Задайте вопрос", editable)
        return Arrays.asList(
                new TtsScreenReaderService.TextSegment("Ирина короткие интере", 120, 80, 900, 140, true, false),
                new TtsScreenReaderService.TextSegment("По вашим запросам самыми известными являются", 40, 320, 1020, 420, false, false),
                new TtsScreenReaderService.TextSegment("Ирина Кудряшова", 40, 425, 520, 470, false, false),
                new TtsScreenReaderService.TextSegment("и её короткие семейные рассказы о жизни.", 525, 425, 1020, 520, false, false),
                new TtsScreenReaderService.TextSegment("Если вас интересуют новые рассказы, уточните пожалуйста.", 40, 590, 1020, 740, false, false),
                new TtsScreenReaderService.TextSegment("Популярные рассказы Ирины Кудряшовой", 40, 810, 1020, 910, false, true),
                new TtsScreenReaderService.TextSegment("Автор сама озвучивает свои истории, которые выходят на её каналах.", 40, 940, 1020, 1080, false, false),
                new TtsScreenReaderService.TextSegment("Задайте вопрос", 120, 1200, 850, 1280, true, false)
        );
    }

    @Test
    public void groupsInlineWebViewSegmentsAndExpandsShortPrefixToFullParagraph() {
        List<TtsScreenReaderService.ScreenBlock> blocks =
                TtsScreenReaderService.groupSegmentsIntoBlocks(sampleBrowserSegments(), 3.0f);

        // Expect 5 logical blocks: top search input, P1 (joined 3 inline segments), P2, Heading, P3, bottom input = 6
        assertEquals(6, blocks.size());
        assertTrue(blocks.get(1).text.contains("По вашим запросам"));
        assertTrue(blocks.get(1).text.contains("Ирина Кудряшова"));
        assertTrue(blocks.get(1).text.contains("семейные рассказы"));

        // Selecting just "По ва" expands to the entire Paragraph 1 (stopping before Paragraph 2)
        String expanded = TtsScreenReaderService.expandSelectionFromBlocks(
                blocks, "По ва", ModSettings.TTS_EXPAND_PARAGRAPH, true);
        assertEquals(
                "По вашим запросам самыми известными являются Ирина Кудряшова и её короткие семейные рассказы о жизни.",
                expanded);
    }

    @Test
    public void expandsShortPrefixToFullVisibleScreenWithoutBleedingIntoBottomSearchInput() {
        List<TtsScreenReaderService.ScreenBlock> blocks =
                TtsScreenReaderService.groupSegmentsIntoBlocks(sampleBrowserSegments(), 3.0f);

        String expanded = TtsScreenReaderService.expandSelectionFromBlocks(
                blocks, "По ва", ModSettings.TTS_EXPAND_SCREEN, true);
        assertTrue(expanded.startsWith("По вашим запросам самыми известными являются"));
        assertTrue(expanded.contains("Если вас интересуют новые рассказы"));
        assertTrue(expanded.contains("Популярные рассказы Ирины Кудряшовой"));
        assertTrue(expanded.contains("Автор сама озвучивает свои истории"));
        assertFalse("Editable bottom input must not be appended to read-only article",
                expanded.contains("Задайте вопрос"));
        assertFalse("Editable top URL bar must not be matched or appended",
                expanded.contains("Ирина короткие интере"));
    }

    @Test
    public void exactModeAndSingleCharSelectionsDoNotExpand() {
        List<TtsScreenReaderService.ScreenBlock> blocks =
                TtsScreenReaderService.groupSegmentsIntoBlocks(sampleBrowserSegments(), 3.0f);

        assertNull(TtsScreenReaderService.expandSelectionFromBlocks(
                blocks, "По ва", ModSettings.TTS_EXPAND_EXACT, true));
        assertNull("Single stray character should not jump to random match",
                TtsScreenReaderService.expandSelectionFromBlocks(
                        blocks, "П", ModSettings.TTS_EXPAND_PARAGRAPH, true));
    }

    @Test
    public void prefersNonEditableArticleOverEditableSearchBarOnWebpages() {
        List<TtsScreenReaderService.ScreenBlock> blocks =
                TtsScreenReaderService.groupSegmentsIntoBlocks(sampleBrowserSegments(), 3.0f);

        // "Ирина" appears in BOTH the editable URL bar at top AND inside Paragraph 1.
        // With preferReadOnly=true, it must match Paragraph 1, not the URL bar!
        String expanded = TtsScreenReaderService.expandSelectionFromBlocks(
                blocks, "Ирина", ModSettings.TTS_EXPAND_PARAGRAPH, true);
        assertEquals("Ирина Кудряшова и её короткие семейные рассказы о жизни.", expanded);
    }

    @Test
    public void multilineTextViewStopsAtNewlineInParagraphModeAndReadsAllInScreenMode() {
        List<TtsScreenReaderService.ScreenBlock> blocks = Arrays.asList(
                new TtsScreenReaderService.ScreenBlock(
                        "Первая строка сообщения в Telegram.\nВторая строка сообщения.\nТретья строка.",
                        false, false, 100, 400));

        assertEquals("Первая строка сообщения в Telegram.",
                TtsScreenReaderService.expandSelectionFromBlocks(
                        blocks, "Первая", ModSettings.TTS_EXPAND_PARAGRAPH, true));

        assertEquals("Первая строка сообщения в Telegram.\nВторая строка сообщения.\nТретья строка.",
                TtsScreenReaderService.expandSelectionFromBlocks(
                        blocks, "Первая", ModSettings.TTS_EXPAND_SCREEN, true));
    }

    @Test
    public void expandSelectionInFieldHandlesAllModesAndModSettingsPersists() {
        assertEquals(ModSettings.TTS_EXPAND_PARAGRAPH, ModSettings.ttsSelectionExpand());
        prefs.edit().putString(ModSettings.TTS_SELECTION_EXPAND, ModSettings.TTS_EXPAND_SCREEN).apply();
        assertEquals(ModSettings.TTS_EXPAND_SCREEN, ModSettings.ttsSelectionExpand());

        assertEquals("По ва",
                TtsBridge.expandSelectionInField("По ва", "шим запросам\nВторая строка", ModSettings.TTS_EXPAND_EXACT));
        assertEquals("По вашим запросам",
                TtsBridge.expandSelectionInField("По ва", "шим запросам\nВторая строка", ModSettings.TTS_EXPAND_PARAGRAPH));
        assertEquals("По вашим запросам\nВторая строка",
                TtsBridge.expandSelectionInField("По ва", "шим запросам\nВторая строка", ModSettings.TTS_EXPAND_SCREEN));
    }
}
