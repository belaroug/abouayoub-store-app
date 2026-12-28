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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StoreHelper {
    public static final String APPS_JSON_API_URL =
            "https://api.github.com/repos/belaroug/abouayoub-store/contents/apps.json?ref=main";
    public static final String APPS_JSON_URL =
            "https://raw.githubusercontent.com/belaroug/abouayoub-store/main/apps.json";
    public static final String RELEASES_API_URL =
            "https://api.github.com/repos/belaroug/abouayoub-store/releases";

    public static final int STATUS_NOT_INSTALLED = 0;
    public static final int STATUS_UPDATE_AVAILABLE = 1;
    public static final int STATUS_INSTALLED = 2;

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_REDIRECTS = 10;

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public interface OnAppsLoadedListener {
        void onSuccess(List<AppItem> apps);
        void onError(String error);
    }

    public interface OnDownloadListener {
        void onProgress(int percent);
        void onSuccess(File apkFile);
        void onError(String error);
    }

    public static void fetchApps(OnAppsLoadedListener listener) {
        EXECUTOR.execute(() -> {
            List<AppItem> result = new ArrayList<>();
            java.util.Set<String> knownApkUrls = new java.util.HashSet<>();
            java.util.Set<String> knownIds = new java.util.HashSet<>();
            boolean loadedCatalog = false;
            String lastError = null;

            // Try GitHub API first so changes to apps.json appear immediately without 5-min CDN delay.
            String body = null;
            try {
                body = fetchCatalogJsonFromApi();
            } catch (Exception e) {
                lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }

            // Fallback to raw.githubusercontent.com if API fails or is rate-limited.
            if (body == null) {
                HttpURLConnection conn = null;
                try {
                    String urlWithBust = APPS_JSON_URL + "?t=" + System.currentTimeMillis();
                    conn = openConnectionWithRedirects(urlWithBust);
                    int code = conn.getResponseCode();
                    if (code != HttpURLConnection.HTTP_OK) {
                        throw new IOException("HTTP " + code);
                    }
                    body = readUtf8(conn.getInputStream());
                } catch (Exception e) {
                    lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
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
                            knownIds.add(item.id.trim());
                        }
                    }
                    loadedCatalog = true;
                } catch (Exception e) {
                    lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                }
            }

            // Also auto-discover any unlisted APK releases uploaded directly to GitHub Releases.
            try {
                List<AppItem> discovered = fetchUnlistedReleases(knownApkUrls, knownIds);
                result.addAll(discovered);
            } catch (Exception e) {
                if (!loadedCatalog && lastError == null) {
                    lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                }
            }

            if (loadedCatalog || !result.isEmpty()) {
                MAIN_HANDLER.post(() -> listener.onSuccess(result));
            } else {
                String msg = lastError != null ? lastError : "تعذر جلب قائمة التطبيقات";
                MAIN_HANDLER.post(() -> listener.onError(msg));
            }
        });
    }

    private static String fetchCatalogJsonFromApi() throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(APPS_JSON_API_URL);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/vnd.github.raw+json");
            conn.setRequestProperty("User-Agent", "AbouAyoubStore/1.0.2");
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

    private static List<AppItem> fetchUnlistedReleases(
            java.util.Set<String> knownApkUrls,
            java.util.Set<String> knownIds
    ) throws Exception {
        List<AppItem> extras = new ArrayList<>();
        boolean hasStoreEntry = knownIds.contains("abouayoub_store");
        HttpURLConnection conn = null;
        try {
            URL url = new URL(RELEASES_API_URL);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "AbouAyoubStore/1.0.2");
            conn.connect();

            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return extras;
            }

            JSONArray releases = new JSONArray(readUtf8(conn.getInputStream()));
            for (int i = 0; i < releases.length(); i++) {
                JSONObject rel = releases.getJSONObject(i);
                if (rel.optBoolean("draft", false)) {
                    continue;
                }
                String tag = rel.optString("tag_name", "release_" + i);
                if (hasStoreEntry && tag.toLowerCase(java.util.Locale.US).startsWith("store-")) {
                    continue;
                }
                JSONArray assets = rel.optJSONArray("assets");
                if (assets == null) {
                    continue;
                }
                for (int j = 0; j < assets.length(); j++) {
                    JSONObject asset = assets.getJSONObject(j);
                    String assetName = asset.optString("name", "");
                    if (!assetName.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
                        continue;
                    }
                    String downloadUrl = asset.optString("browser_download_url", "").trim();
                    if (downloadUrl.isEmpty() || knownApkUrls.contains(downloadUrl)) {
                        break;
                    }
                    String title = rel.optString("name", "").trim();
                    if (title.isEmpty()) {
                        title = tag;
                    }
                    String body = rel.optString("body", "").trim();
                    if (body.isEmpty()) {
                        body = "تطبيق مضاف تلقائياً من إصدارات GitHub.";
                    }
                    long sizeBytes = asset.optLong("size", 0);
                    String sizeLabel = formatBytes(sizeBytes);
                    extras.add(new AppItem(
                            "release_" + tag,
                            title,
                            "",
                            tag,
                            1,
                            sizeLabel,
                            "إصدار مباشر",
                            body,
                            "",
                            downloadUrl
                    ));
                    knownApkUrls.add(downloadUrl);
                    break;
                }
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return extras;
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

    private static String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "";
        }
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1.0) {
            return String.format(java.util.Locale.US, "%.1f MB", mb);
        }
        return String.format(java.util.Locale.US, "%.0f KB", Math.max(1.0, bytes / 1024.0));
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
                    // Clean up partial download.
                    tempFile.delete();
                }
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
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
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "AbouAyoubStore/1.0");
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
