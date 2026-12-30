package app.morphe.extension.swiftkey.mods.settings;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-contained in-app update checker, APK downloader, and native PackageInstaller launcher.
 *
 * <p>Checks Yandex Disk's permanent public release folder anonymously (no token or VPN required),
 * picks the APK matching the installed channel (beta vs stable) and variant (standard vs clone),
 * optionally enriches with changelog and release URL from GitHub Releases, downloads with
 * progress/cancellation + local cache reuse, and triggers Android's native update confirmation
 * via {@link PackageInstaller}.
 */
public final class ModUpdater {
    private static final String TAG = "SwiftKeyModUpdater";

    public static final String YADISK_PUBLIC_FOLDER = "https://yadi.sk/d/JdJRbO2WQrChTQ";
    private static final String YADISK_API_BASE = "https://cloud-api.yandex.net/v1/disk/public/resources";
    private static final String GITHUB_RELEASES_API =
            "https://api.github.com/repos/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/releases?per_page=40";
    private static final String GITHUB_RELEASES_PAGE =
            "https://github.com/ElectroUndead/SwiftKey-GigaAM-Offline-Voice/releases";

    // Matches tags like v0.8.2-beta.23, v0.8.2-Pre-Release-1, v0.8.1, v1.0.0-rc.1 inside APK filenames.
    private static final Pattern APK_VERSION_PATTERN = Pattern.compile(
            "(?:^|[-_])(v\\d+\\.\\d+(?:\\.\\d+)*(?:-[a-zA-Z]+(?:-[a-zA-Z]+)*[.-]\\d+)?)(?:[-_.]|$)");

    private static final String UPDATES_SUBDIR = "updates";
    private static final int MAX_REDIRECTS = 6;

    public static final class ReleaseNote {
        public final String tag;
        public final String date;
        public final String body;

        public ReleaseNote(String tag, String date, String body) {
            this.tag = tag;
            this.date = date;
            this.body = body;
        }
    }

    public static final class UpdateInfo {
        public final String currentVersion;
        public final String remoteTag;
        public final boolean updateAvailable;
        public final boolean isBeta;
        public final boolean isClone;
        public final String apkName;
        public final long apkSizeBytes;
        public final String downloadUrl;
        public final String releasePageUrl;
        public final String changelog;
        public final List<ReleaseNote> releaseNotes;

        public UpdateInfo(
                String currentVersion,
                String remoteTag,
                boolean updateAvailable,
                boolean isBeta,
                boolean isClone,
                String apkName,
                long apkSizeBytes,
                String downloadUrl,
                String releasePageUrl,
                String changelog,
                List<ReleaseNote> releaseNotes) {
            this.currentVersion = currentVersion;
            this.remoteTag = remoteTag;
            this.updateAvailable = updateAvailable;
            this.isBeta = isBeta;
            this.isClone = isClone;
            this.apkName = apkName;
            this.apkSizeBytes = apkSizeBytes;
            this.downloadUrl = downloadUrl;
            this.releasePageUrl = releasePageUrl;
            this.changelog = changelog;
            this.releaseNotes = releaseNotes != null ? releaseNotes : new ArrayList<>();
        }

        public boolean hasDirectApk() {
            return downloadUrl != null && !downloadUrl.isEmpty()
                    && apkName != null && !apkName.isEmpty();
        }
    }

    public interface DownloadListener {
        void onProgress(long downloadedBytes, long totalBytes);
        void onReadyToInstall(File apkFile);
        void onError(String message);
        void onCancelled();
    }

    public interface InstallStatusListener {
        void onInstallStatus(int status, String message);
    }

    private static volatile WeakReference<InstallStatusListener> activeInstallListenerRef = new WeakReference<>(null);
    private static volatile WeakReference<Activity> activeHostActivityRef = new WeakReference<>(null);

    private ModUpdater() {}

    public static void setActiveActivity(Activity activity) {
        activeHostActivityRef = new WeakReference<>(activity);
    }

    public static void setInstallStatusListener(InstallStatusListener listener) {
        activeInstallListenerRef = new WeakReference<>(listener);
    }

    /**
     * Launches Android's PackageInstaller confirmation UI from the foreground host Activity when
     * available so Android 14-16 Background Activity Launch (BAL) restrictions on BroadcastReceiver
     * never block the update prompt on OriginOS / HyperOS / ColorOS / Pixel.
     */
    static boolean launchInstallConfirm(Context fallbackContext, Intent confirmIntent) {
        if (confirmIntent == null) return false;
        Activity host = activeHostActivityRef.get();
        if (host != null && !host.isFinishing() && !host.isDestroyed()) {
            try {
                host.runOnUiThread(() -> {
                    try {
                        host.startActivity(confirmIntent);
                    } catch (Throwable t) {
                        Log.w(TAG, "Foreground confirm launch failed, falling back", t);
                        try {
                            Intent fb = new Intent(confirmIntent);
                            fb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            fallbackContext.startActivity(fb);
                        } catch (Throwable t2) {
                            dispatchInstallStatus(PackageInstaller.STATUS_FAILURE, t2.getMessage());
                        }
                    }
                });
                return true;
            } catch (Throwable t) {
                Log.w(TAG, "Could not dispatch install confirm to foreground activity", t);
            }
        }
        try {
            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            fallbackContext.startActivity(confirmIntent);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to launch install confirmation UI", t);
            return false;
        }
    }

    static void dispatchInstallStatus(int status, String message) {
        InstallStatusListener l = activeInstallListenerRef.get();
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            activeInstallListenerRef = new WeakReference<>(null);
        }
        if (l != null) {
            l.onInstallStatus(status, message);
        }
    }

    public static boolean isBetaBuild(String packageName, String buildVersion) {
        if (packageName != null && packageName.contains(".beta")) {
            return true;
        }
        if (buildVersion == null) return false;
        String low = buildVersion.toLowerCase(Locale.US);
        return low.contains("beta") || low.contains("pre") || low.contains("rc") || low.contains("alpha");
    }

    public static boolean isCloneBuild(String packageName) {
        return packageName != null && packageName.endsWith(".modded");
    }

    public static boolean canInstallPackages(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return true;
        }
        try {
            return context.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable t) {
            return false;
        }
    }

    public static Intent buildUnknownSourcesSettingsIntent(Context context) {
        Intent intent = new Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    /**
     * Checks Yandex Disk (primary, works without VPN) and GitHub Releases (optional changelog).
     * Must be called from a background thread.
     */
    public static UpdateInfo checkForUpdate(Context context, String currentVersion) {
        String pkg = context != null ? context.getPackageName() : "";
        boolean isBeta = isBetaBuild(pkg, currentVersion);
        boolean isClone = isCloneBuild(pkg);

        ApkCandidate yadiskApk = fetchLatestYadiskApk(isBeta, isClone);
        List<GitHubRelease> ghReleases = fetchRecentGitHubReleases(isBeta, 6);
        GitHubRelease ghRelease = ghReleases.isEmpty() ? null : ghReleases.get(0);

        String remoteTag = null;
        if (yadiskApk != null && yadiskApk.versionTag != null) {
            remoteTag = yadiskApk.versionTag;
        }
        if (ghRelease != null && ghRelease.tagName != null && !ghRelease.tagName.isEmpty()) {
            if (remoteTag == null || isRemoteNewer(ghRelease.tagName, remoteTag)) {
                remoteTag = ghRelease.tagName;
            }
        }

        if (remoteTag == null) {
            return null;
        }

        boolean updateAvailable = isRemoteNewer(remoteTag, currentVersion);
        // Only attach direct APK download if the Yandex Disk APK is at least as new as remoteTag
        // (or if user explicitly wants to reinstall current/latest available Yandex Disk APK).
        String apkName = yadiskApk != null ? yadiskApk.name : null;
        long apkSize = yadiskApk != null ? yadiskApk.size : 0L;
        String downloadUrl = yadiskApk != null ? yadiskApk.downloadUrl : null;
        if (yadiskApk != null && yadiskApk.versionTag != null
                && isRemoteNewer(remoteTag, yadiskApk.versionTag)) {
            // GitHub release exists, but Yandex Disk APK hasn't been uploaded for that tag yet.
            apkName = null;
            apkSize = 0L;
            downloadUrl = null;
        }

        String releaseUrl = (ghRelease != null && ghRelease.htmlUrl != null && !ghRelease.htmlUrl.isEmpty())
                ? ghRelease.htmlUrl
                : YADISK_PUBLIC_FOLDER;
        List<ReleaseNote> notes = new ArrayList<>();
        for (GitHubRelease rel : ghReleases) {
            String cleaned = cleanReleaseNotesMarkdown(rel.body);
            if (!cleaned.isEmpty()) {
                notes.add(new ReleaseNote(rel.tagName, rel.publishedDate, cleaned));
            }
        }
        String changelog = !notes.isEmpty() ? notes.get(0).body : "";

        // Clean up cached APKs if we're already up to date.
        if (context != null && !updateAvailable) {
            cleanupCachedUpdates(context, null);
        }
        ModJournal.record(ModJournal.Event.UPDATE_CHECK,
                remoteTag + (updateAvailable ? " (доступно)" : " (актуальна)"));

        return new UpdateInfo(
                currentVersion,
                remoteTag,
                updateAvailable,
                isBeta,
                isClone,
                apkName,
                apkSize,
                downloadUrl,
                releaseUrl,
                changelog,
                notes);
    }

    /**
     * Checks if the exact APK for {@code info} is already downloaded and valid in cache.
     */
    public static File getCachedApkIfValid(Context context, UpdateInfo info) {
        if (context == null || info == null || !info.hasDirectApk()) {
            return null;
        }
        File file = new File(getUpdatesDir(context), sanitizeFileName(info.apkName));
        if (!file.isFile() || file.length() <= 1024 * 1024) {
            return null;
        }
        if (info.apkSizeBytes > 0 && file.length() != info.apkSizeBytes) {
            return null;
        }
        return isZipMagic(file) ? file : null;
    }

    /**
     * Downloads the APK to cache (reusing cached file if intact) and notifies {@code listener}.
     * Must be called from a background thread.
     */
    public static void downloadApk(
            Context context,
            UpdateInfo info,
            AtomicBoolean cancelled,
            DownloadListener listener) {
        if (info == null || !info.hasDirectApk()) {
            listener.onError("No APK download link available");
            return;
        }

        File cached = getCachedApkIfValid(context, info);
        if (cached != null) {
            listener.onProgress(cached.length(), cached.length());
            listener.onReadyToInstall(cached);
            return;
        }

        File dir = getUpdatesDir(context);
        if (!dir.exists() && !dir.mkdirs()) {
            listener.onError("Could not create cache directory");
            return;
        }
        String safeName = sanitizeFileName(info.apkName);
        cleanupCachedUpdates(context, safeName);

        File targetFile = new File(dir, safeName);
        File partFile = new File(dir, safeName + ".part");
        if (partFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            partFile.delete();
        }

        HttpURLConnection conn = null;
        try {
            String urlToFetch = info.downloadUrl;
            conn = openFollowingRedirects(urlToFetch, 15000, 30000);
            int code = conn.getResponseCode();
            if (code != 200) {
                // Yandex Disk pre-signed file URLs can expire; refresh once via download API.
                conn.disconnect();
                String refreshed = fetchFreshYadiskDownloadUrl(info.isBeta, info.apkName);
                if (refreshed == null || refreshed.isEmpty()) {
                    listener.onError("HTTP " + code);
                    return;
                }
                conn = openFollowingRedirects(refreshed, 15000, 30000);
                code = conn.getResponseCode();
                if (code != 200) {
                    listener.onError("HTTP " + code);
                    return;
                }
            }

            long contentLength = conn.getContentLengthLong();
            long totalBytes = contentLength > 0 ? contentLength : info.apkSizeBytes;
            long downloaded = 0L;
            long lastNotifyMs = 0L;

            byte[] buf = new byte[32 * 1024];
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 32 * 1024);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(partFile), 32 * 1024)) {
                int read;
                while ((read = in.read(buf)) != -1) {
                    if (cancelled != null && cancelled.get()) {
                        out.close();
                        //noinspection ResultOfMethodCallIgnored
                        partFile.delete();
                        listener.onCancelled();
                        return;
                    }
                    out.write(buf, 0, read);
                    downloaded += read;
                    long now = System.currentTimeMillis();
                    if (now - lastNotifyMs >= 150) {
                        lastNotifyMs = now;
                        listener.onProgress(downloaded, totalBytes);
                    }
                }
                out.flush();
            }

            if (cancelled != null && cancelled.get()) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                listener.onCancelled();
                return;
            }

            if (info.apkSizeBytes > 0 && downloaded != info.apkSizeBytes) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                listener.onError("Incomplete download (" + downloaded + "/" + info.apkSizeBytes + ")");
                return;
            }
            if (!isZipMagic(partFile)) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                listener.onError("Downloaded file is not a valid APK");
                return;
            }

            if (targetFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                targetFile.delete();
            }
            if (!partFile.renameTo(targetFile)) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                listener.onError("Failed to finalize APK file");
                return;
            }

            listener.onProgress(downloaded, totalBytes > 0 ? totalBytes : downloaded);
            ModJournal.record(ModJournal.Event.UPDATE_DOWNLOAD, info.apkName + " (" + formatMegabytes(downloaded) + ")");
            listener.onReadyToInstall(targetFile);
        } catch (Throwable t) {
            if (partFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
            }
            if (cancelled != null && cancelled.get()) {
                listener.onCancelled();
            } else {
                Log.w(TAG, "APK download failed", t);
                listener.onError(t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Streams a verified APK into Android's native {@link PackageInstaller} session and commits it.
     * {@link ModUpdateReceiver} will receive {@code STATUS_PENDING_USER_ACTION} and launch the
     * system confirmation dialog ("Update this app?").
     * Must be called from a background thread.
     */
    public static void installApkViaPackageInstaller(Context context, File apkFile) throws IOException {
        if (apkFile == null || !apkFile.isFile()) {
            throw new IOException("APK file not found");
        }
        Context appCtx = context.getApplicationContext();
        PackageInstaller installer = appCtx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setSize(apkFile.length());
        params.setAppPackageName(appCtx.getPackageName());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        }

        int sessionId = installer.createSession(params);
        PackageInstaller.Session session = null;
        try {
            session = installer.openSession(sessionId);
            byte[] buf = new byte[64 * 1024];
            try (InputStream in = new BufferedInputStream(new FileInputStream(apkFile), 64 * 1024);
                 OutputStream out = session.openWrite("swiftkey_reborn_update.apk", 0, apkFile.length())) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            }

            Intent callbackIntent = new Intent(ModUpdateReceiver.ACTION_INSTALL_RESULT);
            callbackIntent.setComponent(new ComponentName(appCtx, ModUpdateReceiver.class));
            callbackIntent.setPackage(appCtx.getPackageName());

            // FLAG_MUTABLE is mandatory on Android 12+ so PackageInstaller can populate EXTRA_STATUS / EXTRA_INTENT.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(appCtx, sessionId, callbackIntent, flags);
            session.commit(pi.getIntentSender());
        } catch (Throwable t) {
            if (session != null) {
                try {
                    session.abandon();
                } catch (Throwable ignored) {
                }
            }
            if (t instanceof IOException) {
                throw (IOException) t;
            }
            throw new IOException(t.getMessage() != null ? t.getMessage() : "PackageInstaller failed", t);
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void cleanupCachedUpdates(Context context, String keepFileName) {
        try {
            File dir = getUpdatesDir(context);
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (keepFileName != null && keepFileName.equals(f.getName())) continue;
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    public static String formatMegabytes(long bytes) {
        if (bytes <= 0) return "";
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    // ---- Parsing & version comparison (package-private for unit testing) ----

    static final class ApkCandidate {
        final String name;
        final String versionTag;
        final long size;
        final String downloadUrl;

        ApkCandidate(String name, String versionTag, long size, String downloadUrl) {
            this.name = name;
            this.versionTag = versionTag;
            this.size = size;
            this.downloadUrl = downloadUrl;
        }
    }

    static final class GitHubRelease {
        final String tagName;
        final String htmlUrl;
        final String body;
        final String publishedDate;

        GitHubRelease(String tagName, String htmlUrl, String body, String publishedDate) {
            this.tagName = tagName;
            this.htmlUrl = htmlUrl;
            this.body = body;
            this.publishedDate = publishedDate;
        }
    }

    static String extractVersionTagFromFilename(String fileName) {
        if (fileName == null || fileName.isEmpty()) return null;
        Matcher m = APK_VERSION_PATTERN.matcher(fileName);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    static boolean isCloneApkFilename(String fileName) {
        if (fileName == null) return false;
        String lower = fileName.toLowerCase(Locale.US);
        return lower.contains("-clone-") || lower.contains("_clone_") || lower.contains("-clone.");
    }

    static ApkCandidate parseLatestYadiskApkJson(String json, boolean wantClone) {
        if (json == null || json.isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(json);
            JSONObject embedded = root.optJSONObject("_embedded");
            if (embedded == null) return null;
            JSONArray items = embedded.optJSONArray("items");
            if (items == null) return null;

            ApkCandidate best = null;
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                if (!"file".equals(item.optString("type"))) continue;
                String name = item.optString("name", "");
                if (!name.toLowerCase(Locale.US).endsWith(".apk")) continue;
                if (isCloneApkFilename(name) != wantClone) continue;

                String versionTag = extractVersionTagFromFilename(name);
                if (versionTag == null) continue;
                long size = item.optLong("size", 0L);
                String fileUrl = item.optString("file", "");
                ApkCandidate cand = new ApkCandidate(name, versionTag, size, fileUrl);
                if (best == null || isRemoteNewer(cand.versionTag, best.versionTag)) {
                    best = cand;
                }
            }
            return best;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to parse Yandex Disk JSON", t);
            return null;
        }
    }

    static GitHubRelease parseLatestGitHubReleaseJson(String json, boolean wantBeta) {
        List<GitHubRelease> list = parseRecentGitHubReleasesJson(json, wantBeta, 1);
        return list.isEmpty() ? null : list.get(0);
    }

    static List<GitHubRelease> parseRecentGitHubReleasesJson(String json, boolean wantBeta, int limit) {
        List<GitHubRelease> result = new ArrayList<>();
        if (json == null || json.isEmpty() || limit <= 0) return result;
        try {
            // GitHub orders the list by tag name, not by date (e.g. "Pre-Release-1" lands below all
            // "beta.N"), so collect every match and sort newest-first by publish timestamp.
            JSONArray arr = new JSONArray(json);
            List<String[]> keyed = new ArrayList<>();
            List<GitHubRelease> all = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject rel = arr.optJSONObject(i);
                if (rel == null || rel.optBoolean("draft", false)) continue;
                boolean pre = rel.optBoolean("prerelease", false);
                if (pre == wantBeta) {
                    String pub = rel.optString("published_at", "");
                    String date = pub.length() >= 10 ? pub.substring(0, 10) : "";
                    keyed.add(new String[]{pub});
                    all.add(new GitHubRelease(
                            rel.optString("tag_name", ""),
                            rel.optString("html_url", ""),
                            rel.optString("body", ""),
                            date));
                }
            }
            Integer[] order = new Integer[all.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            java.util.Arrays.sort(order, (a, b) -> keyed.get(b)[0].compareTo(keyed.get(a)[0]));
            for (int i = 0; i < order.length && result.size() < limit; i++) {
                result.add(all.get(order[i]));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to parse GitHub releases JSON", t);
        }
        return result;
    }

    /**
     * Converts GitHub release markdown into clean, human-readable patch notes:
     * trims the download/links footer, drops the redundant top "Что нового в ..." heading,
     * normalizes bullets, and keeps **bold** markers so the UI can render styled spans.
     */
    public static String cleanReleaseNotesMarkdown(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        StringBuilder out = new StringBuilder();
        boolean firstHeadingSkipped = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.equals("---") || trimmed.equals("***")) {
                break;
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (lower.startsWith("## скачать") || lower.startsWith("### скачать")
                    || lower.startsWith("## download") || lower.startsWith("### download")
                    || lower.startsWith("## установка") || lower.startsWith("### установка")) {
                break;
            }
            if (!firstHeadingSkipped && trimmed.startsWith("#")) {
                firstHeadingSkipped = true;
                continue;
            }
            if (trimmed.isEmpty()) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
                    out.append('\n');
                }
                continue;
            }
            String cleaned = line.replaceAll("\\[([^\\]]+)]\\([^)]+\\)", "$1")
                    .replace("`", "");
            String cleanTrim = cleaned.trim();
            if (cleanTrim.startsWith("### ")) {
                cleaned = "**" + cleanTrim.substring(4).trim() + "**";
            } else if (cleanTrim.startsWith("## ")) {
                cleaned = "**" + cleanTrim.substring(3).trim() + "**";
            } else if (cleaned.startsWith("  - ") || cleaned.startsWith("    - ") || cleaned.startsWith("  * ")) {
                cleaned = "   \u25e6 " + cleanTrim.substring(2).trim();
            } else if (cleanTrim.startsWith("- ") || cleanTrim.startsWith("* ")) {
                cleaned = "\u2022 " + cleanTrim.substring(2).trim();
            } else {
                cleaned = cleanTrim;
            }
            if (out.length() > 0) out.append('\n');
            out.append(cleaned);
        }
        return out.toString().trim();
    }

    /**
     * Semantic version comparison supporting pre-release stages:
     * {@code 0.8.2 > 0.8.2-rc.1 > 0.8.2-Pre-Release-2 > 0.8.2-Pre-Release-1 > 0.8.2-beta.24 > 0.8.1}.
     */
    public static boolean isRemoteNewer(String remote, String current) {
        if (remote == null || current == null) return false;
        ParsedVersion r = ParsedVersion.parse(remote);
        ParsedVersion c = ParsedVersion.parse(current);
        if (r == null || c == null) return false;
        return r.compareTo(c) > 0;
    }

    private static final class ParsedVersion implements Comparable<ParsedVersion> {
        final int[] core;
        final boolean isPrerelease;
        final int prereleaseStage;
        final int prereleaseNum;

        ParsedVersion(int[] core, boolean isPrerelease, int prereleaseStage, int prereleaseNum) {
            this.core = core;
            this.isPrerelease = isPrerelease;
            this.prereleaseStage = prereleaseStage;
            this.prereleaseNum = prereleaseNum;
        }

        private static int stageRank(String prePart) {
            String low = prePart.toLowerCase(Locale.US);
            if (low.startsWith("alpha")) return 1;
            if (low.startsWith("beta")) return 2;
            if (low.startsWith("pre")) return 3;
            if (low.startsWith("rc")) return 4;
            return 2;
        }

        static ParsedVersion parse(String raw) {
            String s = raw.trim();
            if (s.startsWith("v") || s.startsWith("V")) {
                s = s.substring(1);
            }
            if (s.isEmpty()) return null;
            int dashIdx = s.indexOf('-');
            String corePart = dashIdx >= 0 ? s.substring(0, dashIdx) : s;
            String prePart = dashIdx >= 0 ? s.substring(dashIdx + 1) : "";

            List<Integer> nums = new ArrayList<>();
            for (String tok : corePart.split("\\.")) {
                String digits = tok.replaceAll("[^0-9]", "");
                if (!digits.isEmpty()) {
                    try {
                        nums.add(Integer.parseInt(digits));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (nums.isEmpty()) return null;
            int[] coreArr = new int[nums.size()];
            for (int i = 0; i < nums.size(); i++) coreArr[i] = nums.get(i);

            boolean isPre = !prePart.isEmpty();
            int preStage = isPre ? stageRank(prePart) : 100;
            int preNum = 0;
            if (isPre) {
                Matcher m = Pattern.compile("(\\d+)").matcher(prePart);
                if (m.find()) {
                    try {
                        preNum = Integer.parseInt(m.group(1));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            return new ParsedVersion(coreArr, isPre, preStage, preNum);
        }

        @Override
        public int compareTo(ParsedVersion o) {
            int len = Math.max(this.core.length, o.core.length);
            for (int i = 0; i < len; i++) {
                int a = i < this.core.length ? this.core[i] : 0;
                int b = i < o.core.length ? o.core[i] : 0;
                if (a != b) return Integer.compare(a, b);
            }
            // Same core version: stable (non-prerelease) > prerelease.
            if (this.isPrerelease != o.isPrerelease) {
                return this.isPrerelease ? -1 : 1;
            }
            if (this.prereleaseStage != o.prereleaseStage) {
                return Integer.compare(this.prereleaseStage, o.prereleaseStage);
            }
            return Integer.compare(this.prereleaseNum, o.prereleaseNum);
        }
    }

    // ---- Network & file helpers ----

    private static ApkCandidate fetchLatestYadiskApk(boolean isBeta, boolean isClone) {
        try {
            String folderPath = isBeta ? "/Бeta" : "/";
            String apiUrl = YADISK_API_BASE
                    + "?public_key=" + URLEncoder.encode(YADISK_PUBLIC_FOLDER, "UTF-8")
                    + "&path=" + URLEncoder.encode(folderPath, "UTF-8")
                    + "&limit=30";
            String body = httpGetString(apiUrl, 7000, 7000, null);
            ApkCandidate cand = parseLatestYadiskApkJson(body, isClone);
            if (cand != null && (cand.downloadUrl == null || cand.downloadUrl.isEmpty())) {
                String fresh = fetchFreshYadiskDownloadUrl(isBeta, cand.name);
                if (fresh != null && !fresh.isEmpty()) {
                    cand = new ApkCandidate(cand.name, cand.versionTag, cand.size, fresh);
                }
            }
            return cand;
        } catch (Throwable t) {
            Log.w(TAG, "Yandex Disk update check failed", t);
            return null;
        }
    }

    private static String fetchFreshYadiskDownloadUrl(boolean isBeta, String apkName) {
        try {
            String itemPath = (isBeta ? "/Бeta/" : "/") + apkName;
            String apiUrl = YADISK_API_BASE + "/download"
                    + "?public_key=" + URLEncoder.encode(YADISK_PUBLIC_FOLDER, "UTF-8")
                    + "&path=" + URLEncoder.encode(itemPath, "UTF-8");
            String body = httpGetString(apiUrl, 7000, 7000, null);
            if (body == null) return null;
            return new JSONObject(body).optString("href", "");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to refresh Yandex Disk download URL", t);
            return null;
        }
    }

    private static List<GitHubRelease> fetchRecentGitHubReleases(boolean isBeta, int limit) {
        try {
            String body = httpGetString(GITHUB_RELEASES_API, 4000, 4000, "application/vnd.github+json");
            return parseRecentGitHubReleasesJson(body, isBeta, limit);
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    private static String httpGetString(String urlStr, int connectMs, int readMs, String accept) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestProperty("User-Agent", "SwiftKeyReborn/" + ModBuildVersion.VALUE);
            if (accept != null) {
                conn.setRequestProperty("Accept", accept);
            }
            if (conn.getResponseCode() != 200) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection openFollowingRedirects(String urlStr, int connectMs, int readMs)
            throws IOException {
        String current = urlStr;
        for (int hop = 0; hop < MAX_REDIRECTS; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "SwiftKeyReborn/" + ModBuildVersion.VALUE);
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new IOException("Redirect without Location header");
                }
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private static File getUpdatesDir(Context context) {
        return new File(context.getCacheDir(), UPDATES_SUBDIR);
    }

    private static String sanitizeFileName(String name) {
        String cleaned = name.replaceAll("[^a-zA-Z0-9._-]", "_");
        return cleaned.endsWith(".apk") ? cleaned : cleaned + ".apk";
    }

    private static boolean isZipMagic(File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] hdr = new byte[4];
            int n = in.read(hdr);
            return n == 4 && hdr[0] == 'P' && hdr[1] == 'K' && hdr[2] == 3 && hdr[3] == 4;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String getFallbackReleasesUrl() {
        return GITHUB_RELEASES_PAGE;
    }
}
