package app.morphe.extension.swiftkey.mods.settings;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModUpdaterTest {

    @Test
    public void versionComparisonHandlesBetaAndStable() {
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2-beta.24", "0.8.2-beta.23"));
        assertFalse(ModUpdater.isRemoteNewer("v0.8.2-beta.23", "0.8.2-beta.23"));
        assertFalse(ModUpdater.isRemoteNewer("v0.8.2-beta.22", "0.8.2-beta.23"));
        // Final release is newer than its own beta!
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2", "0.8.2-beta.23"));
        assertFalse(ModUpdater.isRemoteNewer("v0.8.2-beta.23", "0.8.2"));
        assertTrue(ModUpdater.isRemoteNewer("v0.9.0-beta.1", "0.8.2"));
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2", "0.8.1"));
        // Pre-Release stage ordering: beta < Pre-Release < rc < stable
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2-Pre-Release-1", "0.8.2-beta.24"));
        assertFalse(ModUpdater.isRemoteNewer("v0.8.2-Pre-Release-1", "0.8.2-Pre-Release-1"));
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2-Pre-Release-2", "0.8.2-Pre-Release-1"));
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2", "0.8.2-Pre-Release-1"));
        assertFalse(ModUpdater.isRemoteNewer("v0.8.2-beta.24", "0.8.2-Pre-Release-1"));
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2-pre-release.2", "0.8.2-Pre-Release-1"));
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2-pre-release.2", "0.8.2-beta.24"));
        assertTrue(ModUpdater.isRemoteNewer("v0.8.2", "0.8.2-pre-release.2"));
        assertFalse(ModUpdater.isRemoteNewer("v0.8.2-pre-release.2", "0.8.2-pre-release.2"));
    }

    @Test
    public void channelAndCloneDetectionHandlesAllFourPackages() {
        assertTrue(ModUpdater.isBetaBuild("com.touchtype.swiftkey.beta", "0.8.2-beta.23"));
        assertFalse(ModUpdater.isCloneBuild("com.touchtype.swiftkey.beta"));

        assertTrue(ModUpdater.isBetaBuild("com.touchtype.swiftkey.beta.modded", "0.8.2-beta.23"));
        assertTrue(ModUpdater.isCloneBuild("com.touchtype.swiftkey.beta.modded"));

        assertFalse(ModUpdater.isBetaBuild("com.touchtype.swiftkey", "0.8.1"));
        assertFalse(ModUpdater.isCloneBuild("com.touchtype.swiftkey"));

        assertFalse(ModUpdater.isBetaBuild("com.touchtype.swiftkey.modded", "0.8.1"));
        assertTrue(ModUpdater.isCloneBuild("com.touchtype.swiftkey.modded"));
    }

    @Test
    public void extractsVersionAndMatchesStandardOrCloneFromYadiskJson() {
        String sampleJson = "{"
                + "\"_embedded\": {\"items\": ["
                + "{\"type\":\"file\",\"name\":\"READ.docx\",\"size\":28000,\"file\":\"https://cdn/read\"},"
                + "{\"type\":\"file\",\"name\":\"SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-beta.23-arm64-signed.apk\","
                + " \"size\":107673648,\"file\":\"https://cdn/beta23-std\"},"
                + "{\"type\":\"file\",\"name\":\"SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-beta.23-clone-arm64-signed.apk\","
                + " \"size\":107628534,\"file\":\"https://cdn/beta23-clone\"},"
                + "{\"type\":\"file\",\"name\":\"SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-beta.24-arm64-signed.apk\","
                + " \"size\":108000000,\"file\":\"https://cdn/beta24-std\"}"
                + "]}}";

        ModUpdater.ApkCandidate std = ModUpdater.parseLatestYadiskApkJson(sampleJson, false);
        assertNotNull(std);
        assertEquals("v0.8.2-beta.24", std.versionTag);
        assertEquals("https://cdn/beta24-std", std.downloadUrl);
        assertEquals(108000000L, std.size);

        ModUpdater.ApkCandidate clone = ModUpdater.parseLatestYadiskApkJson(sampleJson, true);
        assertNotNull(clone);
        assertEquals("v0.8.2-beta.23", clone.versionTag);
        assertEquals("https://cdn/beta23-clone", clone.downloadUrl);
        assertEquals(107628534L, clone.size);
    }

    @Test
    public void parsesStableApkFilenames() {
        assertEquals("v0.8.1",
                ModUpdater.extractVersionTagFromFilename("SwiftKey-Reborn-9.13.21.4-v0.8.1-arm64-signed.apk"));
        assertEquals("v0.8.1",
                ModUpdater.extractVersionTagFromFilename("SwiftKey-Reborn-9.13.21.4-v0.8.1-clone-arm64-signed.apk"));
        assertEquals("v0.8.2-Pre-Release-1",
                ModUpdater.extractVersionTagFromFilename("SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-Pre-Release-1-arm64-signed.apk"));
        assertEquals("v0.8.2-Pre-Release-1",
                ModUpdater.extractVersionTagFromFilename("SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-Pre-Release-1-clone-arm64-signed.apk"));
        assertEquals("v0.8.2-pre-release.2",
                ModUpdater.extractVersionTagFromFilename("SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-pre-release.2-arm64-signed.apk"));
        assertEquals("v0.8.2-pre-release.2",
                ModUpdater.extractVersionTagFromFilename("SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-pre-release.2-clone-arm64-signed.apk"));
        assertTrue(ModUpdater.isCloneApkFilename("SwiftKey-Reborn-Beta-9.13.22.5-v0.8.2-pre-release.2-clone-arm64-signed.apk"));
        assertNull(ModUpdater.extractVersionTagFromFilename("READ.docx"));
    }

    @Test
    public void parsesGitHubReleasesByChannel() {
        String ghJson = "["
                + "{\"tag_name\":\"v0.8.2-beta.24\",\"prerelease\":true,\"draft\":false,"
                + " \"html_url\":\"https://github.com/x/releases/tag/v0.8.2-beta.24\",\"body\":\"Beta notes\"},"
                + "{\"tag_name\":\"v0.8.1\",\"prerelease\":false,\"draft\":false,"
                + " \"html_url\":\"https://github.com/x/releases/tag/v0.8.1\",\"body\":\"Stable notes\"}"
                + "]";

        ModUpdater.GitHubRelease beta = ModUpdater.parseLatestGitHubReleaseJson(ghJson, true);
        assertNotNull(beta);
        assertEquals("v0.8.2-beta.24", beta.tagName);
        assertEquals("Beta notes", beta.body);

        ModUpdater.GitHubRelease stable = ModUpdater.parseLatestGitHubReleaseJson(ghJson, false);
        assertNotNull(stable);
        assertEquals("v0.8.1", stable.tagName);
        assertEquals("Stable notes", stable.body);
    }

    @Test
    public void sortsGitHubReleasesByPublishDateNotApiOrder() {
        String ghJson = "["
                + "{\"tag_name\":\"v0.8.2-beta.24\",\"prerelease\":true,\"draft\":false,\"published_at\":\"2026-12-30T19:10:25Z\"},"
                + "{\"tag_name\":\"v0.8.2-Pre-Release-1\",\"prerelease\":true,\"draft\":false,\"published_at\":\"2026-12-30T20:35:46Z\"},"
                + "{\"tag_name\":\"v0.8.2-beta.23\",\"prerelease\":true,\"draft\":false,\"published_at\":\"2026-12-30T18:15:03Z\"}"
                + "]";
        java.util.List<ModUpdater.GitHubRelease> list = ModUpdater.parseRecentGitHubReleasesJson(ghJson, true, 2);
        assertEquals(2, list.size());
        assertEquals("v0.8.2-Pre-Release-1", list.get(0).tagName);
        assertEquals("v0.8.2-beta.24", list.get(1).tagName);
    }

    @Test
    public void cleansMarkdownReleaseNotesAndStripsDownloadFooter() {
        String raw = "## Что нового в `v0.8.2-beta.23`\n\n"
                + "- **AGSL шейдер (`KeyPressRipple`)**: работает в 120 FPS.\n"
                + "  - Убраны маски `clipPath`.\n"
                + "- Подробнее в [репозитории](https://github.com/example).\n\n"
                + "### Скачать (~103 МБ)\n"
                + "- [Яндекс.Диск](https://yadi.sk/d/test)\n";
        String cleaned = ModUpdater.cleanReleaseNotesMarkdown(raw);
        assertTrue(cleaned.contains("\u2022 **AGSL шейдер (KeyPressRipple)**: работает в 120 FPS."));
        assertTrue(cleaned.contains("   \u25e6 Убраны маски clipPath."));
        assertTrue(cleaned.contains("\u2022 Подробнее в репозитории."));
        assertFalse(cleaned.contains("Скачать"));
        assertFalse(cleaned.contains("yadi.sk"));
        assertFalse(cleaned.contains("`"));
    }
}
