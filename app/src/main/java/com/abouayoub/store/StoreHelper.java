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
    public static final String APPS_JSON_URL =
            "https://raw.githubusercontent.com/belaroug/abouayoub-store/main/apps.json";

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
            HttpURLConnection conn = null;
            try {
                String urlWithBust = APPS_JSON_URL + "?t=" + System.currentTimeMillis();
                conn = openConnectionWithRedirects(urlWithBust);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IOException("HTTP " + code);
                }

                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                }

                JSONArray array = new JSONArray(sb.toString());
                List<AppItem> result = new ArrayList<>();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    result.add(AppItem.fromJson(obj));
                }

                MAIN_HANDLER.post(() -> listener.onSuccess(result));
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                MAIN_HANDLER.post(() -> listener.onError(msg));
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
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
