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

    @Test
    public void clipboardOnlyArchiveRestoresClipboard() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        java.io.File clipFile = new java.io.File(context.getFilesDir(), "sk_clipboard.json");
        String sample = "[{\"text\":\"hello\",\"isPinned\":true},{\"text\":\"world\",\"isPinned\":false}]";
        java.nio.file.Files.writeString(clipFile.toPath(), sample);
        byte[] archive = export(context, ModBackup.CLIPBOARD);

        assertEquals(Set.of("manifest.json", "sk_clipboard.json"), entries(archive));
        java.nio.file.Files.writeString(clipFile.toPath(), "[]");
        ModBackup.Summary summary = ModBackup.restoreBackup(context, archive);
        assertEquals(2, summary.clipboard);
        assertEquals(sample, java.nio.file.Files.readString(clipFile.toPath()));
    }

    @Test
    public void clipboardBackupPacksImagesAndRewritesPackageUris() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String currentPkg = context.getPackageName();
        java.io.File clipFile = new java.io.File(context.getFilesDir(), "sk_clipboard.json");
        java.io.File imgDir = new java.io.File(context.getFilesDir(), "clipboard_images");
        imgDir.mkdirs();
        java.io.File img1 = new java.io.File(imgDir, "clip_1.png");
        byte[] pngBytes = new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4};
        java.nio.file.Files.write(img1.toPath(), pngBytes);

        String betaJson = "[{\"uri\":\"content://com.touchtype.swiftkey.beta.fileprovider/clipboard_images/clip_1.png\"},"
                + "{\"uri\":\"content:\\/\\/com.touchtype.swiftkey.beta.fileprovider\\/clipboard_images\\/clip_2.jpg\"},"
                + "{\"path\":\"/data/user/0/com.touchtype.swiftkey.beta/files/clipboard_images/clip_1.png\"}]";
        java.nio.file.Files.writeString(clipFile.toPath(), betaJson);

        byte[] archive = export(context, ModBackup.CLIPBOARD);
        assertTrue(entries(archive).contains("clipboard_images/clip_1.png"));

        assertTrue(img1.delete());
        java.nio.file.Files.writeString(clipFile.toPath(), "[]");

        ModBackup.Summary summary = ModBackup.restoreBackup(context, archive);
        assertEquals(3, summary.clipboard);
        assertEquals(1, summary.clipboardImages);
        assertTrue(img1.isFile());
        assertEquals(pngBytes.length, java.nio.file.Files.readAllBytes(img1.toPath()).length);

        String restoredJson = java.nio.file.Files.readString(clipFile.toPath());
        assertTrue(restoredJson.contains("content://" + currentPkg + ".fileprovider/clipboard_images/clip_1.png"));
        assertTrue(restoredJson.contains("content:\\/\\/" + currentPkg + ".fileprovider\\/clipboard_images\\/clip_2.jpg"));
        assertTrue(restoredJson.contains("/data/user/0/" + currentPkg + "/files/clipboard_images/clip_1.png"));
        assertFalse(restoredJson.contains("com.touchtype.swiftkey.beta"));
    }

    @Test
    public void voicePrefsIncludingMultilingualLangRoundTripInBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.setMultilingualLang(context, "uz");
        SharedPreferences voiceSp = context.getSharedPreferences(
                hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.PREFS_NAME, Context.MODE_PRIVATE);
        voiceSp.edit().putString(hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.KEY_DEEPGRAM_API_KEY, "secret-key").commit();

        byte[] archive = export(context, ModBackup.SETTINGS);
        assertTrue(entries(archive).contains("voice_prefs.json"));

        hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.setMultilingualLang(context, "auto");
        voiceSp.edit().remove(hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.KEY_DEEPGRAM_API_KEY).commit();

        ModBackup.restoreBackup(context, archive);
        assertEquals("uz", hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.getMultilingualLang(context));
        assertEquals("uz", hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.getMultilingualNativeLangOrNull(context));
        assertEquals("", voiceSp.getString(hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceConfig.KEY_DEEPGRAM_API_KEY, ""));
    }

    @Test
    public void toolbarPrefsRoundTripInBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences tb = context.getSharedPreferences(
                app.morphe.extension.swiftkey.ToolbarHooks.PREFS, Context.MODE_PRIVATE);
        tb.edit()
                .putBoolean("enabled", true)
                .putInt("max_icons", 6)
                .putString("order", "clipboard,voice,settings")
                .commit();

        byte[] archive = export(context, ModBackup.SETTINGS);
        assertTrue(entries(archive).contains("toolbar_prefs.json"));

        tb.edit().clear().commit();
        assertFalse(tb.getBoolean("enabled", false));

        ModBackup.restoreBackup(context, archive);
        assertTrue(tb.getBoolean("enabled", false));
        assertEquals(6, tb.getInt("max_icons", 0));
        assertEquals("clipboard,voice,settings", tb.getString("order", ""));
    }

    @Test
    public void voiceOverlayLayoutRoundTripsInBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout custom =
                hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.forPreset(
                        hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.PRESET_ONE_HAND);
        custom.surfaceStyle = hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.STYLE_CAPSULE;
        custom.accentColor = hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.ACCENT_VIOLET;
        custom.replaceAction(true, 0, hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.ACT_MULTI_LANG);
        hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.save(context, custom);

        byte[] archive = export(context, ModBackup.SETTINGS);
        assertTrue(entries(archive).contains("voice_prefs.json"));

        hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.reset(context);
        assertEquals(
                hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.PRESET_STANDARD,
                hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.load(context).presetId);

        ModBackup.restoreBackup(context, archive);

        hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout restored =
                hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.load(context);
        assertEquals(hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.STYLE_CAPSULE, restored.surfaceStyle);
        assertEquals(hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.ACCENT_VIOLET, restored.accentColor);
        assertEquals(hooman.morphe.extension.swiftkey.gigaam.VoiceOverlayLayout.ACT_MULTI_LANG, restored.toolsRow.get(0));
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
