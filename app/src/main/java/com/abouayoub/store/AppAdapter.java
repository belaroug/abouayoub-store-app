package com.abouayoub.store;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AppAdapter extends RecyclerView.Adapter<AppAdapter.ViewHolder> {
    public interface OnPermissionRequiredListener {
        void onInstallPermissionRequired();
    }

    private static final int COLOR_INSTALL = Color.parseColor("#1E3A8A");
    private static final int COLOR_UPDATE = Color.parseColor("#D97706");
    private static final int COLOR_OPEN = Color.parseColor("#059669");
    private static final int COLOR_DOWNLOADING = Color.parseColor("#475569");

    private final Context context;
    private final List<AppItem> apps;
    private final OnPermissionRequiredListener permissionListener;
    private final ExecutorService iconExecutor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, Integer> downloadProgress = new HashMap<>();
    private final LruCache<String, Bitmap> iconCache = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override
        protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
            return value.getByteCount();
        }
    };

    public AppAdapter(Context context, List<AppItem> apps, OnPermissionRequiredListener permissionListener) {
        this.context = context;
        this.apps = apps;
        this.permissionListener = permissionListener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_app, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        AppItem app = apps.get(position);
        holder.txtName.setText(app.name);
        holder.txtMeta.setText(app.category + " • الإصدار " + app.versionName + " • " + app.size);
        holder.txtDesc.setText(app.description);

        loadIcon(app.iconUrl, holder.imgIcon);

        Integer progress = downloadProgress.get(app.id);
        if (progress != null) {
            holder.btnAction.setEnabled(false);
            holder.btnAction.setBackgroundTintList(ColorStateList.valueOf(COLOR_DOWNLOADING));
            holder.progressDownload.setVisibility(View.VISIBLE);
            if (progress >= 0) {
                holder.btnAction.setText(progress + "%");
                holder.progressDownload.setIndeterminate(false);
                holder.progressDownload.setProgress(progress);
            } else {
                holder.btnAction.setText(R.string.downloading);
                holder.progressDownload.setIndeterminate(true);
            }
        } else {
            holder.progressDownload.setVisibility(View.GONE);
            holder.btnAction.setEnabled(true);
            int status = StoreHelper.getAppStatus(context, app);
            if (status == StoreHelper.STATUS_NOT_INSTALLED) {
                holder.btnAction.setText(R.string.action_install);
                holder.btnAction.setBackgroundTintList(ColorStateList.valueOf(COLOR_INSTALL));
            } else if (status == StoreHelper.STATUS_UPDATE_AVAILABLE) {
                holder.btnAction.setText(R.string.action_update);
                holder.btnAction.setBackgroundTintList(ColorStateList.valueOf(COLOR_UPDATE));
            } else {
                holder.btnAction.setText(R.string.action_open);
                holder.btnAction.setBackgroundTintList(ColorStateList.valueOf(COLOR_OPEN));
            }
        }

        holder.btnAction.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION) {
                return;
            }
            AppItem currentApp = apps.get(pos);
            if (downloadProgress.containsKey(currentApp.id)) {
                return;
            }

            int currentStatus = StoreHelper.getAppStatus(context, currentApp);
            if (currentStatus == StoreHelper.STATUS_INSTALLED) {
                Intent launchIntent = context.getPackageManager().getLaunchIntentForPackage(currentApp.packageName);
                if (launchIntent != null) {
                    context.startActivity(launchIntent);
                } else {
                    Toast.makeText(context, R.string.open_failed, Toast.LENGTH_SHORT).show();
                }
                return;
            }

            if (!StoreHelper.canInstallPackages(context)) {
                if (permissionListener != null) {
                    permissionListener.onInstallPermissionRequired();
                } else {
                    StoreHelper.openInstallPermissionSettings(context);
                }
                return;
            }

            startDownload(currentApp);
        });
    }

    private void startDownload(AppItem app) {
        downloadProgress.put(app.id, 0);
        notifyAppChanged(app.id);
        Toast.makeText(context, context.getString(R.string.download_started, app.name), Toast.LENGTH_SHORT).show();

        StoreHelper.downloadAndInstall(context, app, new StoreHelper.OnDownloadListener() {
            @Override
            public void onProgress(int percent) {
                downloadProgress.put(app.id, percent);
                notifyAppChanged(app.id);
            }

            @Override
            public void onSuccess(File apkFile) {
                downloadProgress.remove(app.id);
                notifyAppChanged(app.id);
            }

            @Override
            public void onError(String error) {
                downloadProgress.remove(app.id);
                notifyAppChanged(app.id);
                Toast.makeText(context, context.getString(R.string.download_failed, error), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void notifyAppChanged(String appId) {
        for (int i = 0; i < apps.size(); i++) {
            if (appId.equals(apps.get(i).id)) {
                notifyItemChanged(i, "progress");
                break;
            }
        }
    }

    @Override
    public int getItemCount() {
        return apps.size();
    }

    public void shutdown() {
        iconExecutor.shutdownNow();
    }

    private void loadIcon(String urlStr, ImageView imageView) {
        imageView.setTag(urlStr);
        if (urlStr == null || urlStr.isEmpty()) {
            imageView.setImageResource(R.mipmap.ic_launcher);
            return;
        }
        Bitmap cached = iconCache.get(urlStr);
        if (cached != null) {
            imageView.setImageBitmap(cached);
            return;
        }
        imageView.setImageResource(R.mipmap.ic_launcher);
        iconExecutor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = StoreHelper.openConnectionWithRedirects(urlStr);
                try (InputStream is = conn.getInputStream()) {
                    Bitmap bitmap = BitmapFactory.decodeStream(is);
                    if (bitmap != null) {
                        iconCache.put(urlStr, bitmap);
                        mainHandler.post(() -> {
                            if (urlStr.equals(imageView.getTag())) {
                                imageView.setImageBitmap(bitmap);
                            }
                        });
                    }
                }
            } catch (Exception ignored) {
                // Keep placeholder launcher icon when icon fetch fails.
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgIcon;
        final TextView txtName;
        final TextView txtMeta;
        final TextView txtDesc;
        final Button btnAction;
        final ProgressBar progressDownload;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            imgIcon = itemView.findViewById(R.id.imgIcon);
            txtName = itemView.findViewById(R.id.txtName);
            txtMeta = itemView.findViewById(R.id.txtMeta);
            txtDesc = itemView.findViewById(R.id.txtDesc);
            btnAction = itemView.findViewById(R.id.btnAction);
            progressDownload = itemView.findViewById(R.id.progressDownload);
        }
    }
}
