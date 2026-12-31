package com.abouayoub.store;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StoreHelper {
    public static final String APPS_JSON_API_URL =
            "https://api.github.com/repos/belaroug/abouayoub-store/contents/apps.json?ref=main";
    public static final String APPS_JSON_URL =
            "https://raw.githubusercontent.com/belaroug/abouayoub-store/main/apps.json";
    public static final String DOWNLOADS_JSON_URL =
            "https://raw.githubusercontent.com/belaroug/abouayoub-store/main/downloads.json";
    public static final String RELEASES_API_URL =
            "https://api.github.com/repos/belaroug/abouayoub-store/releases?per_page=100";

    public static final int STATUS_NOT_INSTALLED = 0;
    public static final int STATUS_UPDATE_AVAILABLE = 1;
    public static final int STATUS_INSTALLED = 2;

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_REDIRECTS = 10;

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public static class CatalogResult {
        public final List<AppItem> apps;
        public final int totalDownloads;
        public final boolean downloadsLoaded;

        public CatalogResult(List<AppItem> apps, int totalDownloads, boolean downloadsLoaded) {
            this.apps = apps;
            this.totalDownloads = totalDownloads;
            this.downloadsLoaded = downloadsLoaded;
        }
    }

    public interface OnCatalogLoadedListener {
        void onSuccess(CatalogResult result);
        void onError(String error);
    }

    public interface OnDownloadListener {
        void onProgress(int percent);
        void onSuccess(File apkFile);
        void onError(String error);
    }

    public static void fetchCatalog(OnCatalogLoadedListener listener) {
        EXECUTOR.execute(() -> {
            List<AppItem> result = new ArrayList<>();
            Set<String> knownApkUrls = new HashSet<>();
            Set<String> knownIds = new HashSet<>();
            boolean loadedCatalog = false;
            String lastError = null;

            // 1. Fetch apps.json (GitHub API first for zero lag, fallback to raw CDN).
            String body = null;
            try {
                body = fetchFromGitHubApi(APPS_JSON_API_URL, "application/vnd.github.raw+json");
            } catch (Exception e) {
                lastError = errorMessage(e);
            }
            if (body == null) {
                try {
                    body = fetchText(APPS_JSON_URL + "?t=" + System.currentTimeMillis());
                } catch (Exception e) {
                    lastError = errorMessage(e);
                }
            }

            if (body != null) {
                try {
                    JSONArray array = new JSONArray(body);
                    for (int i = 0; i < array.length(); i++) {
                        AppItem item = AppItem.fromJson(array.getJSONObject(i));
                        result.add(item);
                        if (item.apkUrl != null && !item.apkUrl.isEmpty()) {
                            knownApkUrls.add(item.apkUrl.trim());
                        }
                        if (item.id != null && !item.id.isEmpty()) {
                            knownIds.add(item.id.trim().toLowerCase(Locale.US));
                        }
                    }
                    loadedCatalog = true;
                } catch (Exception e) {
                    lastError = errorMessage(e);
                }
            }

            // 2. Fetch live download counts (GitHub Releases API first, fallback to downloads.json snapshot).
            Map<String, Integer> countsByUrl = new HashMap<>();
            Map<String, Integer> countsByAsset = new HashMap<>();
            boolean downloadsLoaded = false;
            int totalFromSource = 0;

            try {
                String releasesBody = fetchFromGitHubApi(RELEASES_API_URL, "application/vnd.github+json");
                JSONArray releases = new JSONArray(releasesBody);
                boolean hasStoreEntry = knownIds.contains("store") || knownIds.contains("abouayoub_store");

                for (int i = 0; i < releases.length(); i++) {
                    JSONObject rel = releases.getJSONObject(i);
                    if (rel.optBoolean("draft", false)) {
                        continue;
                    }
                    String tag = rel.optString("tag_name", "release_" + i);
                    String tagLower = tag.toLowerCase(Locale.US);
                    JSONArray assets = rel.optJSONArray("assets");
                    if (assets == null) {
                        continue;
                    }

                    for (int j = 0; j < assets.length(); j++) {
                        JSONObject asset = assets.getJSONObject(j);
                        String assetName = asset.optString("name", "");
                        if (!assetName.toLowerCase(Locale.US).endsWith(".apk")) {
                            continue;
                        }
                        String downloadUrl = asset.optString("browser_download_url", "").trim();
                        int dlCount = asset.optInt("download_count", 0);
                        if (!downloadUrl.isEmpty()) {
                            countsByUrl.put(downloadUrl, dlCount);
                        }
                        if (!assetName.isEmpty()) {
                            countsByAsset.put(assetName, dlCount);
                        }
                        totalFromSource += dlCount;

                        // Auto-discover unlisted releases, avoiding duplicates of existing catalog apps.
                        if (!downloadUrl.isEmpty() && !knownApkUrls.contains(downloadUrl)) {
                            if (hasStoreEntry && tagLower.startsWith("store-")) {
                                continue;
                            }
                            String prefix = tagLower.split("-v")[0];
                            if (!prefix.isEmpty() && !"app".equals(prefix) && knownIds.contains(prefix)) {
                                continue;
                            }
                            String title = rel.optString("name", "").trim();
                            if (title.isEmpty()) {
                                title = tag;
                            }
                            String relBody = rel.optString("body", "").trim();
                            if (relBody.isEmpty()) {
                                relBody = "تطبيق مضاف تلقائياً من إصدارات GitHub.";
                            }
                            long sizeBytes = asset.optLong("size", 0);
                            result.add(new AppItem(
                                    "release_" + tag,
                                    title,
                                    "",
                                    tag,
                                    1,
                                    formatBytes(sizeBytes),
                                    "إصدار مباشر",
                                    relBody,
                                    "",
                                    downloadUrl,
                                    dlCount
                            ));
                            knownApkUrls.add(downloadUrl);
                        }
                    }
                }
                downloadsLoaded = true;
            } catch (Exception e) {
                // Fallback to downloads.json snapshot maintained by GitHub Actions.
                try {
                    String snapText = fetchText(DOWNLOADS_JSON_URL + "?t=" + System.currentTimeMillis());
                    JSONObject snap = new JSONObject(snapText);
                    totalFromSource = snap.optInt("totalDownloads", 0);
                    JSONObject byUrl = snap.optJSONObject("byUrl");
                    if (byUrl != null) {
                        Iterator<String> keys = byUrl.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            countsByUrl.put(k.trim(), byUrl.optInt(k, 0));
                        }
                    }
                    JSONObject byAsset = snap.optJSONObject("byAssetName");
                    if (byAsset != null) {
                        Iterator<String> keys = byAsset.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            countsByAsset.put(k.trim(), byAsset.optInt(k, 0));
                        }
                    }
                    downloadsLoaded = true;
                } catch (Exception ignored) {
                    if (!loadedCatalog && lastError == null) {
                        lastError = errorMessage(e);
                    }
                }
            }

            // 3. Apply download counts to every catalog item.
            int sumDisplayed = 0;
            if (downloadsLoaded) {
                for (AppItem item : result) {
                    String url = item.apkUrl != null ? item.apkUrl.trim() : "";
                    if (countsByUrl.containsKey(url)) {
                        item.downloadCount = countsByUrl.get(url);
                    } else {
                        String assetName = extractFileName(url);
                        if (countsByAsset.containsKey(assetName)) {
                            item.downloadCount = countsByAsset.get(assetName);
                        } else if (item.downloadCount < 0) {
                            item.downloadCount = 0;
                        }
                    }
                    sumDisplayed += Math.max(0, item.downloadCount);
                }
            }

            int totalDownloads = Math.max(sumDisplayed, totalFromSource);
            boolean finalLoaded = downloadsLoaded;

            if (loadedCatalog || !result.isEmpty()) {
                MAIN_HANDLER.post(() -> listener.onSuccess(new CatalogResult(result, totalDownloads, finalLoaded)));
            } else {
                String msg = lastError != null ? lastError : "تعذر جلب قائمة التطبيقات";
                MAIN_HANDLER.post(() -> listener.onError(msg));
            }
        });
    }

    public static String formatDownloads(int count) {
        if (count < 0) {
            return "—";
        }
        String formatted = String.format(Locale.US, "%,d", count);
        if (count == 0) {
            return "0 تحميل";
        }
        if (count == 1) {
            return "تحميل واحد";
        }
        if (count == 2) {
            return "تحميلان";
        }
        if (count <= 10) {
            return formatted + " تحميلات";
        }
        return formatted + " تحميل";
    }

    public static double parseSizeMb(String sizeStr) {
        if (sizeStr == null || sizeStr.isEmpty()) {
            return 0;
        }
        String clean = sizeStr.trim().toUpperCase(Locale.US);
        try {
            String[] parts = clean.split("\\s+");
            double val = Double.parseDouble(parts[0]);
            if (parts.length > 1) {
                if (parts[1].startsWith("GB")) return val * 1024.0;
                if (parts[1].startsWith("KB")) return val / 1024.0;
            }
            return val;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String fetchFromGitHubApi(String urlStr, String acceptHeader) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", acceptHeader);
            conn.setRequestProperty("User-Agent", "AbouAyoubStore/2.2.0");
            conn.connect();

            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            return readUtf8(conn.getInputStream());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String fetchText(String urlStr) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = openConnectionWithRedirects(urlStr);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            return readUtf8(conn.getInputStream());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readUtf8(InputStream is) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static String extractFileName(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        int slash = url.lastIndexOf('/');
        return slash >= 0 && slash + 1 < url.length() ? url.substring(slash + 1) : url;
    }

    private static String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "";
        }
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.0f KB", Math.max(1.0, bytes / 1024.0));
    }

    private static String errorMessage(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    public static int getAppStatus(Context context, AppItem app) {
        if (app.packageName == null || app.packageName.isEmpty()) {
            return STATUS_NOT_INSTALLED;
        }
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                info = pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0));
            } else {
                info = pm.getPackageInfo(app.packageName, 0);
            }
            long installedVersion = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode()
                    : info.versionCode;
            return installedVersion < app.versionCode ? STATUS_UPDATE_AVAILABLE : STATUS_INSTALLED;
        } catch (PackageManager.NameNotFoundException e) {
            return STATUS_NOT_INSTALLED;
        }
    }

    public static boolean canInstallPackages(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return context.getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    public static void openInstallPermissionSettings(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.getPackageName())
            );
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        }
    }

    public static void downloadAndInstall(Context context, AppItem app, OnDownloadListener listener) {
        Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            HttpURLConnection conn = null;
            File tempFile = null;
            try {
                File dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (dir == null) {
                    dir = appContext.getCacheDir();
                }
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IOException("تعذر إنشاء مجلد التحميل");
                }

                String safeId = app.id.replaceAll("[^a-zA-Z0-9_-]", "_");
                if (safeId.isEmpty()) {
                    safeId = "app";
                }
                File targetFile = new File(dir, safeId + "_v" + app.versionCode + ".apk");
                tempFile = new File(dir, safeId + "_v" + app.versionCode + ".apk.tmp");

                conn = openConnectionWithRedirects(app.apkUrl);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IOException("HTTP " + code);
                }

                long totalBytes = conn.getContentLengthLong();
                long downloaded = 0;
                int lastPercent = -1;

                try (InputStream is = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream fos = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[16 * 1024];
                    int read;
                    while ((read = is.read(buffer)) != -1) {
                        fos.write(buffer, 0, read);
                        downloaded += read;
                        if (totalBytes > 0) {
                            int percent = (int) Math.min(100, (downloaded * 100L) / totalBytes);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                int p = percent;
                                MAIN_HANDLER.post(() -> listener.onProgress(p));
                            }
                        } else if (lastPercent == -1) {
                            lastPercent = 0;
                            MAIN_HANDLER.post(() -> listener.onProgress(-1));
                        }
                    }
                    fos.flush();
                }

                if (targetFile.exists() && !targetFile.delete()) {
                    throw new IOException("تعذر استبدال الملف السابق");
                }
                if (!tempFile.renameTo(targetFile)) {
                    throw new IOException("تعذر حفظ ملف التطبيق");
                }

                File finalFile = targetFile;
                MAIN_HANDLER.post(() -> {
                    listener.onSuccess(finalFile);
                    installApk(appContext, finalFile);
                });
            } catch (Exception e) {
                if (tempFile != null && tempFile.exists()) {
                    tempFile.delete();
                }
                String msg = errorMessage(e);
                MAIN_HANDLER.post(() -> listener.onError(msg));
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    public static void installApk(Context context, File apkFile) {
        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context);
            return;
        }
        Uri apkUri = FileProvider.getUriForFile(
                context,
                context.getPackageName() + ".fileprovider",
                apkFile
        );
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    public static HttpURLConnection openConnectionWithRedirects(String urlStr) throws IOException {
        String currentUrl = urlStr;
        for (int i = 0; i < MAX_REDIRECTS; i++) {
            URL url = new URL(currentUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "AbouAyoubStore/2.2.0");
            conn.connect();

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("تحويل رابط غير صالح");
                }
                currentUrl = new URL(url, location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("تجاوز عدد تحويلات الرابط المسموح به");
    }
}
