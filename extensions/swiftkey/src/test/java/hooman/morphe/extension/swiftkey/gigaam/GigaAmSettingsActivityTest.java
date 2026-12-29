package hooman.morphe.extension.swiftkey.gigaam;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public final class GigaAmSettingsActivityTest {

    @Test
    public void opensOfflineTabByDefaultAndExpandsActiveOfflineEngineOnly() {
        GigaAmVoiceConfig.setEngine(RuntimeEnvironment.getApplication(), GigaAmVoiceConfig.ENGINE_TINYASR);
        GigaAmSettingsActivity act = Robolectric.buildActivity(GigaAmSettingsActivity.class).setup().get();

        LinearLayout offlinePanel = ReflectionHelpers.getField(act, "offlinePanel");
        LinearLayout cloudPanel = ReflectionHelpers.getField(act, "cloudPanel");
        LinearLayout systemPanel = ReflectionHelpers.getField(act, "systemPanel");
        assertEquals(View.VISIBLE, offlinePanel.getVisibility());
        assertEquals(View.GONE, cloudPanel.getVisibility());
        assertEquals(View.GONE, systemPanel.getVisibility());

        // Only TinyASR details drawer should be expanded
        java.util.Map<String, Object> cards = ReflectionHelpers.getField(act, "offlineCards");
        for (java.util.Map.Entry<String, Object> e : cards.entrySet()) {
            LinearLayout details = ReflectionHelpers.getField(e.getValue(), "details");
            int expected = GigaAmVoiceConfig.ENGINE_TINYASR.equals(e.getKey()) ? View.VISIBLE : View.GONE;
            assertEquals("Expanded state mismatch for " + e.getKey(), expected, details.getVisibility());
        }
    }

    @Test
    public void opensCloudTabWhenCloudEngineSelected() {
        GigaAmVoiceConfig.setEngine(RuntimeEnvironment.getApplication(), GigaAmVoiceConfig.ENGINE_DEEPGRAM);
        GigaAmSettingsActivity act = Robolectric.buildActivity(GigaAmSettingsActivity.class).setup().get();

        LinearLayout offlinePanel = ReflectionHelpers.getField(act, "offlinePanel");
        LinearLayout cloudPanel = ReflectionHelpers.getField(act, "cloudPanel");
        assertEquals(View.GONE, offlinePanel.getVisibility());
        assertEquals(View.VISIBLE, cloudPanel.getVisibility());
    }

    @Test
    public void silenceAutoStopSectionHidesOutsideStreamingMode() {
        GigaAmVoiceConfig.setDictationMode(RuntimeEnvironment.getApplication(), GigaAmVoiceConfig.MODE_STREAMING);
        GigaAmSettingsActivity act = Robolectric.buildActivity(GigaAmSettingsActivity.class).setup().get();

        LinearLayout silenceSection = ReflectionHelpers.getField(act, "silenceSection");
        assertEquals(View.VISIBLE, silenceSection.getVisibility());

        TextView segOnStopBtn = ReflectionHelpers.getField(act, "segOnStopBtn");
        segOnStopBtn.performClick();
        assertEquals(View.GONE, silenceSection.getVisibility());
        assertEquals(GigaAmVoiceConfig.MODE_ON_STOP, GigaAmVoiceConfig.getDictationMode(act));

        TextView segStreamBtn = ReflectionHelpers.getField(act, "segStreamBtn");
        segStreamBtn.performClick();
        assertEquals(View.VISIBLE, silenceSection.getVisibility());
        assertEquals(GigaAmVoiceConfig.MODE_STREAMING, GigaAmVoiceConfig.getDictationMode(act));
    }

    @Test
    public void overlayDetailsHideWhenBuiltInPanelDisabled() {
        GigaAmVoiceConfig.setVoiceOverlayEnabled(RuntimeEnvironment.getApplication(), false);
        GigaAmSettingsActivity act = Robolectric.buildActivity(GigaAmSettingsActivity.class).setup().get();

        LinearLayout overlayDetailsBox = ReflectionHelpers.getField(act, "overlayDetailsBox");
        assertEquals(View.GONE, overlayDetailsBox.getVisibility());
    }

    @Test
    public void tabClassificationCoversAllEngines() {
        assertEquals(GigaAmSettingsActivity.TAB_OFFLINE, GigaAmSettingsActivity.tabForEngine(GigaAmVoiceConfig.ENGINE_GIGAAM));
        assertEquals(GigaAmSettingsActivity.TAB_OFFLINE, GigaAmSettingsActivity.tabForEngine(GigaAmVoiceConfig.ENGINE_TINYASR));
        assertEquals(GigaAmSettingsActivity.TAB_OFFLINE, GigaAmSettingsActivity.tabForEngine(GigaAmVoiceConfig.ENGINE_MULTILINGUAL));
        assertEquals(GigaAmSettingsActivity.TAB_CLOUD, GigaAmSettingsActivity.tabForEngine(GigaAmVoiceConfig.ENGINE_GROQ));
        assertEquals(GigaAmSettingsActivity.TAB_SYSTEM, GigaAmSettingsActivity.tabForEngine(GigaAmVoiceConfig.ENGINE_SYSTEM));
        assertNotNull(GigaAmSettingsActivity.punctuationStatus(8));
        assertTrue(GigaAmSettingsActivity.punctuationStatus(1).contains("RU/EN"));
    }

    @Test
    public void material3ButtonsAreSymmetricalAndCopyIsUpdated() {
        GigaAmSettingsActivity act = Robolectric.buildActivity(GigaAmSettingsActivity.class).setup().get();

        // Dictation mode label replaced "После стопа" -> "После записи" / "After recording"
        TextView segOnStopBtn = ReflectionHelpers.getField(act, "segOnStopBtn");
        String modeLabel = segOnStopBtn.getText().toString();
        assertFalse("Old wording must be gone", modeLabel.contains("После стопа") || modeLabel.contains("After stop"));
        assertTrue("Expected updated recording wording, got: " + modeLabel,
                modeLabel.contains("После записи") || modeLabel.contains("After recording") || modeLabel.contains("Al terminar"));

        // Action buttons share uniform Material 3 44dp height and 50/50 paired weight
        Button btnDownloadTiny = ReflectionHelpers.getField(act, "btnDownloadTinyAsr");
        Button btnDeleteTiny = ReflectionHelpers.getField(act, "btnDeleteTinyAsr");
        Button btnCloudKeys = ReflectionHelpers.getField(act, "btnCloudKeys");
        Button btnSelectSystem = ReflectionHelpers.getField(act, "btnSelectSystem");

        LinearLayout.LayoutParams dlLp = (LinearLayout.LayoutParams) btnDownloadTiny.getLayoutParams();
        LinearLayout.LayoutParams delLp = (LinearLayout.LayoutParams) btnDeleteTiny.getLayoutParams();
        LinearLayout.LayoutParams cloudLp = (LinearLayout.LayoutParams) btnCloudKeys.getLayoutParams();
        LinearLayout.LayoutParams sysLp = (LinearLayout.LayoutParams) btnSelectSystem.getLayoutParams();

        assertEquals(dlLp.height, delLp.height);
        assertEquals(dlLp.height, cloudLp.height);
        assertEquals(dlLp.height, sysLp.height);
        assertEquals(1f, dlLp.weight, 0.001f);
        assertEquals(1f, delLp.weight, 0.001f);

        // Filler filter subtitle includes sensitivity warning
        List<String> allTexts = new ArrayList<>();
        collectTexts(act.getWindow().getDecorView(), allTexts);
        boolean foundSensitivityWarning = false;
        for (String t : allTexts) {
            if (t.contains("чувствительность") || t.contains("sensitivity") || t.contains("sensibilidad")) {
                foundSensitivityWarning = true;
                break;
            }
        }
        assertTrue("Sensitivity warning must be visible under silence hallucination filter", foundSensitivityWarning);
    }

    @Test
    public void quickStartCardVisibleWhenNoOfflineModelsInstalled() {
        GigaAmSettingsActivity act = Robolectric.buildActivity(GigaAmSettingsActivity.class).setup().get();
        LinearLayout quickStartCard = ReflectionHelpers.getField(act, "quickStartCard");
        Button btnQuickStartTiny = ReflectionHelpers.getField(act, "btnQuickStartTiny");
        Button btnQuickStartGiga = ReflectionHelpers.getField(act, "btnQuickStartGiga");
        assertNotNull(quickStartCard);
        assertNotNull(btnQuickStartTiny);
        assertNotNull(btnQuickStartGiga);
        assertEquals(View.VISIBLE, quickStartCard.getVisibility());
        assertTrue(btnQuickStartTiny.getText().toString().contains("TinyASR"));
        assertTrue(btnQuickStartGiga.getText().toString().contains("GigaAM"));
    }

    private static void collectTexts(View v, List<String> out) {
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null) out.add(cs.toString());
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectTexts(vg.getChildAt(i), out);
            }
        }
    }
}
