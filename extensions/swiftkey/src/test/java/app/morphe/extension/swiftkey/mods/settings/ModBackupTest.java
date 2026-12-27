package app.morphe.extension.swiftkey.mods.settings;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class ModBackupTest {
    @Test
    public void archiveWithoutSettingsDoesNotRestorePreferences() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = ModSettings.preferences(context);
        prefs.edit().putString("backup_test", "source").commit();
        byte[] archive = export(context, ModBackup.THEME | ModBackup.LAYOUTS);

        assertFalse(entries(archive).contains("prefs.json"));
        prefs.edit().putString("backup_test", "destination").commit();
        assertEquals(0, ModBackup.restoreBackup(context, archive).prefs);
        assertEquals("destination", prefs.getString("backup_test", ""));
    }

    @Test
    public void settingsOnlyArchiveRestoresPreferences() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = ModSettings.preferences(context);
        prefs.edit().putString("backup_test", "source").commit();
        byte[] archive = export(context, ModBackup.SETTINGS);

        assertEquals(Set.of("manifest.json", "prefs.json"), entries(archive));
        prefs.edit().putString("backup_test", "destination").commit();
        assertTrue(ModBackup.restoreBackup(context, archive).prefs > 0);
        assertEquals("source", prefs.getString("backup_test", ""));
    }

    private static byte[] export(Context context, int sections) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ModBackup.exportBackup(context, out, sections);
        return out.toByteArray();
    }

    private static Set<String> entries(byte[] data) throws Exception {
        Set<String> names = new HashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) names.add(entry.getName());
        }
        return names;
    }
}
