package app.morphe.extension.swiftkey.mods.tts;

import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class TtsBridgeTest {

    @Test
    public void pickBestTextFollowsSelectionThenFieldThenClipboardPriority() {
        assertEquals("selected", TtsBridge.pickBestText("  selected  ", "field", "clip"));
        assertEquals("field", TtsBridge.pickBestText("   ", " field ", "clip"));
        assertEquals("clip", TtsBridge.pickBestText(null, "", " clip "));
        assertNull(TtsBridge.pickBestText(" ", null, "   "));
    }

    @Test
    public void sanitizeTextTruncatesVeryLongInput() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 25000; i++) sb.append('a');
        String sanitized = TtsBridge.sanitizeText(sb.toString());
        assertEquals(20000, sanitized.length());
    }

    @Test
    public void splitIntoChunksBreaksOnSentencesWithoutDroppingText() {
        String text = "Первое предложение здесь. Второе предложение чуть длиннее! Третье предложение в конце?";
        java.util.List<String> chunks = TtsBridge.splitIntoChunks(text, 64);
        assertTrue(chunks.size() >= 2);
        String rejoined = String.join(" ", chunks);
        assertTrue(rejoined.contains("Первое предложение"));
        assertTrue(rejoined.contains("Третье предложение в конце?"));
    }

    @Test
    public void passwordInputTypesAreBlockedFromSpeech() {
        assertTrue(TtsBridge.isPasswordInputType(
                android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
        assertTrue(TtsBridge.isPasswordInputType(
                android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD));
        assertTrue(TtsBridge.isPasswordInputType(
                android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD));
        assertFalse(TtsBridge.isPasswordInputType(
                android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_NORMAL));
    }

    @Test
    public void smartTextCleanerStripsUrlsMarkdownAndEmojisWhileKeepingStress() {
        String raw = "### Привет! **Смотри** [статью](https://example.com/a) и https://t.me/test 🔥✅ сло+во `code`";
        String cleaned = TtsTextCleaner.cleanForSpeech(raw);
        assertFalse(cleaned.contains("https://"));
        assertFalse(cleaned.contains("**"));
        assertFalse(cleaned.contains("🔥"));
        assertTrue(cleaned.contains("Привет!"));
        assertTrue(cleaned.contains("статью"));
        assertTrue(cleaned.contains("сло+во"));
        assertTrue(cleaned.contains("code"));

        assertEquals("https://example.com", TtsTextCleaner.cleanForSpeech("https://example.com"));
    }

    @Test
    public void wavHeaderParserExtractsPcmMetadata() {
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(60).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bb.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(52).put(new byte[]{'W', 'A', 'V', 'E'});
        bb.put(new byte[]{'f', 'm', 't', ' '}).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(24000)
                .putInt(48000).putShort((short) 2).putShort((short) 16);
        bb.put(new byte[]{'d', 'a', 't', 'a'}).putInt(16);
        TtsAudioExporter.WavHeader hdr = TtsAudioExporter.parseWavHeader(bb.array());
        assertTrue(hdr != null);
        assertEquals(24000, hdr.sampleRate);
        assertEquals(1, hdr.channels);
        assertEquals(16, hdr.bitsPerSample);
        assertEquals(44, hdr.dataOffset);
        assertEquals(16, hdr.dataSize);
    }

    @Test
    public void miniPlayerCyclesSpeedsAndFormatsLabels() {
        assertEquals(125, TtsMiniPlayer.nextSpeedPercent(100));
        assertEquals(150, TtsMiniPlayer.nextSpeedPercent(125));
        assertEquals(200, TtsMiniPlayer.nextSpeedPercent(150));
        assertEquals(75, TtsMiniPlayer.nextSpeedPercent(200));
        assertEquals(100, TtsMiniPlayer.nextSpeedPercent(75));
        assertEquals("1.0×", TtsMiniPlayer.formatSpeedLabel(100));
        assertEquals("1.25×", TtsMiniPlayer.formatSpeedLabel(125));
        assertEquals("1.5×", TtsMiniPlayer.formatSpeedLabel(150));

        // Floating speed sheet clamping & SeekBar mapping (50%..200%, 5% step)
        assertEquals(50, TtsSpeedSheet.clampPercent(10));
        assertEquals(200, TtsSpeedSheet.clampPercent(300));
        assertEquals(125, TtsSpeedSheet.clampPercent(124));
        assertEquals(10, TtsSpeedSheet.percentToProgress(100));
        assertEquals(100, TtsSpeedSheet.progressToPercent(10));
        assertEquals(135, TtsSpeedSheet.progressToPercent(TtsSpeedSheet.percentToProgress(135)));
    }

    @Test
    public void extractWordFromContextFindsSelectionOrWordAroundCursor() {
        assertEquals("замок", TtsBridge.extractWordFromContext("  замок, стоящий на горе ", "", ""));
        assertEquals("привет", TtsBridge.extractWordFromContext(null, "Всем при", "вет друзья"));
        assertEquals("по-русски", TtsBridge.extractWordFromContext("", "Говорю по-", "русски!"));
        assertEquals("", TtsBridge.extractWordFromContext(null, "abc ", " def"));
    }

    @Test
    public void resolveTargetEnginePackageHonorsModeAndInstallState() {
        assertEquals(TtsBridge.MYTTS_PACKAGE,
                TtsBridge.resolveTargetEnginePackage(TtsBridge.ENGINE_AUTO, true));
        assertNull(TtsBridge.resolveTargetEnginePackage(TtsBridge.ENGINE_AUTO, false));

        assertEquals(TtsBridge.MYTTS_PACKAGE,
                TtsBridge.resolveTargetEnginePackage(TtsBridge.ENGINE_MYTTS, true));
        assertNull(TtsBridge.resolveTargetEnginePackage(TtsBridge.ENGINE_MYTTS, false));

        assertNull(TtsBridge.resolveTargetEnginePackage(TtsBridge.ENGINE_SYSTEM, true));
        assertNull(TtsBridge.resolveTargetEnginePackage(TtsBridge.ENGINE_SYSTEM, false));

        assertEquals("com.google.android.tts",
                TtsBridge.resolveTargetEnginePackage("com.google.android.tts", true));
        assertEquals(TtsBridge.ENGINE_AUTO, TtsBridge.normalizeEngineMode("unknown"));
    }

    @Test
    public void formatVoiceDisplayNameAndSortingPreferLanguageThenOfflineThenQuality() {
        String formatted = TtsBridge.formatVoiceDisplayName("ru-ru-x-dfc-local", new java.util.Locale("ru", "RU"), true);
        assertTrue(formatted.contains("DFC"));

        java.util.List<TtsBridge.VoiceEntry> list = new java.util.ArrayList<>();
        list.add(new TtsBridge.VoiceEntry("en-online", "English · A", "en-US", "en", false, 400));
        list.add(new TtsBridge.VoiceEntry("ru-online", "Russian · B", "ru-RU", "ru", false, 500));
        list.add(new TtsBridge.VoiceEntry("ru-offline-low", "Russian · C", "ru-RU", "ru", true, 300));
        list.add(new TtsBridge.VoiceEntry("ru-offline-hi", "Russian · D", "ru-RU", "ru", true, 500));

        TtsBridge.sortVoiceEntries(list, "ru");
        assertEquals("ru-offline-hi", list.get(0).name);
        assertEquals("ru-offline-low", list.get(1).name);
        assertEquals("ru-online", list.get(2).name);
        assertEquals("en-online", list.get(3).name);
    }

    @Test
    public void myTtsIntentsHaveExpectedActionPackageFlagsAndWordExtra() {
        Intent pick = TtsBridge.buildPickVoiceIntent();
        assertEquals(TtsBridge.ACTION_PICK_VOICE, pick.getAction());
        assertEquals(TtsBridge.MYTTS_PACKAGE, pick.getPackage());
        assertTrue((pick.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);

        Intent stressWithWord = TtsBridge.buildAddStressIntent("  замок  ");
        assertEquals(TtsBridge.ACTION_ADD_STRESS, stressWithWord.getAction());
        assertEquals(TtsBridge.MYTTS_PACKAGE, stressWithWord.getPackage());
        assertEquals("замок", stressWithWord.getStringExtra(TtsBridge.EXTRA_WORD));
        assertTrue((stressWithWord.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);

        Intent stressEmpty = TtsBridge.buildAddStressIntent("   ");
        assertFalse(stressEmpty.hasExtra(TtsBridge.EXTRA_WORD));
    }

    @Test
    public void processTextAndShareIntentsExtractPlainAndSpannableText() {
        Intent processPlain = new Intent(Intent.ACTION_PROCESS_TEXT);
        processPlain.putExtra(Intent.EXTRA_PROCESS_TEXT, "  Привет из браузера  ");
        assertEquals("Привет из браузера", TtsProcessTextActivity.extractIntentText(processPlain));

        Intent processSpannable = new Intent(Intent.ACTION_PROCESS_TEXT);
        processSpannable.putExtra(Intent.EXTRA_PROCESS_TEXT, new android.text.SpannableString("  Выделенный абзац "));
        assertEquals("Выделенный абзац", TtsProcessTextActivity.extractIntentText(processSpannable));

        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.putExtra(Intent.EXTRA_TEXT, "  Пост из Telegram канала  ");
        assertEquals("Пост из Telegram канала", TtsProcessTextActivity.extractIntentText(shareIntent));

        Intent blankIntent = new Intent(Intent.ACTION_PROCESS_TEXT);
        blankIntent.putExtra(Intent.EXTRA_PROCESS_TEXT, "   ");
        assertNull(TtsProcessTextActivity.extractIntentText(blankIntent));
        assertNull(TtsProcessTextActivity.extractIntentText(null));
    }

    @Test
    public void notificationTitleFormatsEngineAndMultiChunkProgress() {
        String single = TtsNotificationHelper.buildTitle("MyTTS", 1, 1);
        assertTrue(single.contains("MyTTS"));
        assertFalse(single.contains("(1/1)"));

        String multi = TtsNotificationHelper.buildTitle("MyTTS", 2, 5);
        assertTrue(multi.contains("MyTTS"));
        assertTrue(multi.contains("(2/5)"));
    }
}
