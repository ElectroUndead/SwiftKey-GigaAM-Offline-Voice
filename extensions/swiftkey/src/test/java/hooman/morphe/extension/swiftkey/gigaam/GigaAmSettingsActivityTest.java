package hooman.morphe.extension.swiftkey.gigaam;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;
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
}
