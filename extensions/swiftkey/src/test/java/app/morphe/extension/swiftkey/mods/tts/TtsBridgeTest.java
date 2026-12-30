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
        for (int i = 0; i < 5000; i++) sb.append('a');
        String sanitized = TtsBridge.sanitizeText(sb.toString());
        assertEquals(4000, sanitized.length());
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

        assertEquals(TtsBridge.ENGINE_AUTO, TtsBridge.normalizeEngineMode("unknown"));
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
}
