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
import android.widget.LinearLayout;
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
    public interface OnAppInteractionListener {
        void onInstallPermissionRequired();
        void onAppDetailsRequested(AppItem app);
        void onDownloadCompleted(AppItem app);
    }

    private static final int COLOR_INSTALL = Color.parseColor("#1E3A8A");
    private static final int COLOR_UPDATE = Color.parseColor("#D97706");
    private static final int COLOR_OPEN = Color.parseColor("#059669");
    private static final int COLOR_DOWNLOADING = Color.parseColor("#475569");
    private static final int COLOR_EMERALD_TEXT = Color.parseColor("#047857");
    private static final int COLOR_AMBER_TEXT = Color.parseColor("#B45309");
    private static final int COLOR_SLATE_TEXT = Color.parseColor("#475569");
    private static final int COLOR_BLUE_TEXT = Color.parseColor("#1E3A8A");

    private final Context context;
    private List<AppItem> apps;
    private final OnAppInteractionListener listener;
    private final ExecutorService iconExecutor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, Integer> downloadProgress = new HashMap<>();
    private final LruCache<String, Bitmap> iconCache = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
            return value.getByteCount();
        }
    };

    public AppAdapter(Context context, List<AppItem> apps, OnAppInteractionListener listener) {
        this.context = context;
        this.apps = apps;
        this.listener = listener;
    }

    public void submitList(List<AppItem> newApps) {
        this.apps = newApps;
        notifyDataSetChanged();
    }

    public Bitmap getCachedIcon(String url) {
        if (url == null || url.isEmpty()) return null;
        return iconCache.get(url);
    }

    public void triggerPrimaryAction(AppItem app) {
        if (downloadProgress.containsKey(app.id)) {
            return;
        }
        int status = StoreHelper.getAppStatus(context, app);
        if (status == StoreHelper.STATUS_INSTALLED) {
            Intent launchIntent = context.getPackageManager().getLaunchIntentForPackage(app.packageName);
            if (launchIntent != null) {
                context.startActivity(launchIntent);
            } else {
                Toast.makeText(context, R.string.open_failed, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (!StoreHelper.canInstallPackages(context)) {
            if (listener != null) {
                listener.onInstallPermissionRequired();
            } else {
                StoreHelper.openInstallPermissionSettings(context);
            }
            return;
        }
        startDownload(app);
    }

    public void shareApp(AppItem app) {
        String text = app.name + "\nالإصدار: " + app.versionName
                + (app.size != null && !app.size.isEmpty() ? " (" + app.size + ")" : "")
                + "\nتحميل مباشر:\n" + app.apkUrl
                + "\n\nعبر متجر أبو أيوب للتطبيقات:\nhttps://belaroug.github.io/abouayoub-store/";
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        shareIntent.putExtra(Intent.EXTRA_TEXT, text);
        context.startActivity(Intent.createChooser(shareIntent, "مشاركة " + app.name));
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
        holder.txtDesc.setText(app.description);
        holder.txtCategoryPill.setText(app.category == null || app.category.isEmpty() ? "عام" : app.category);

        String ver = app.versionName == null ? "1.0" : app.versionName.replaceFirst("^v", "");
        String meta = "v" + ver + (app.size != null && !app.size.isEmpty() ? "  •  " + app.size : "");
        holder.txtMeta.setText(meta);

        // Live download count badge
        if (app.downloadCount >= 0) {
            holder.badgeDownloads.setVisibility(View.VISIBLE);
            holder.txtDownloadCount.setText(StoreHelper.formatDownloads(app.downloadCount));
            if (app.downloadCount >= 5) {
                holder.badgeDownloads.setBackgroundResource(R.drawable.pill_downloads_popular);
                holder.txtDownloadCount.setTextColor(COLOR_EMERALD_TEXT);
                holder.imgDownloadIcon.setImageTintList(ColorStateList.valueOf(COLOR_EMERALD_TEXT));
            } else {
                holder.badgeDownloads.setBackgroundResource(R.drawable.pill_downloads);
                holder.txtDownloadCount.setTextColor(COLOR_BLUE_TEXT);
                holder.imgDownloadIcon.setImageTintList(ColorStateList.valueOf(COLOR_BLUE_TEXT));
            }
        } else {
            holder.badgeDownloads.setVisibility(View.GONE);
        }

        loadIcon(app.iconUrl, holder.imgIcon);

        int status = StoreHelper.getAppStatus(context, app);
        if (status == StoreHelper.STATUS_INSTALLED) {
            holder.txtStatusBadge.setText(R.string.status_updated_badge);
            holder.txtStatusBadge.setBackgroundResource(R.drawable.pill_downloads_popular);
            holder.txtStatusBadge.setTextColor(COLOR_EMERALD_TEXT);
            holder.txtStatusFooter.setText(R.string.status_installed_text);
        } else if (status == StoreHelper.STATUS_UPDATE_AVAILABLE) {
            holder.txtStatusBadge.setText(R.string.status_update_badge);
            holder.txtStatusBadge.setBackgroundResource(R.drawable.pill_status_update);
            holder.txtStatusBadge.setTextColor(COLOR_AMBER_TEXT);
            holder.txtStatusFooter.setText(R.string.status_update_text);
        } else {
            holder.txtStatusBadge.setText(R.string.status_available_badge);
            holder.txtStatusBadge.setBackgroundResource(R.drawable.pill_category);
            holder.txtStatusBadge.setTextColor(COLOR_SLATE_TEXT);
            holder.txtStatusFooter.setText(R.string.status_available_text);
        }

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
            if (pos != RecyclerView.NO_POSITION) {
                triggerPrimaryAction(apps.get(pos));
            }
        });

        holder.btnShare.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                shareApp(apps.get(pos));
            }
        });

        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && listener != null) {
                listener.onAppDetailsRequested(apps.get(pos));
            }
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
                if (app.downloadCount >= 0) {
                    app.downloadCount += 1;
                }
                notifyAppChanged(app.id);
                if (listener != null) {
                    listener.onDownloadCompleted(app);
                }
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
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgIcon;
        final ImageView imgDownloadIcon;
        final TextView txtName;
        final TextView txtMeta;
        final TextView txtDesc;
        final TextView txtCategoryPill;
        final TextView txtStatusBadge;
        final TextView txtStatusFooter;
        final TextView txtDownloadCount;
        final LinearLayout badgeDownloads;
        final LinearLayout btnShare;
        final Button btnAction;
        final ProgressBar progressDownload;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            imgIcon = itemView.findViewById(R.id.imgIcon);
            imgDownloadIcon = itemView.findViewById(R.id.imgDownloadIcon);
            txtName = itemView.findViewById(R.id.txtName);
            txtMeta = itemView.findViewById(R.id.txtMeta);
            txtDesc = itemView.findViewById(R.id.txtDesc);
            txtCategoryPill = itemView.findViewById(R.id.txtCategoryPill);
            txtStatusBadge = itemView.findViewById(R.id.txtStatusBadge);
            txtStatusFooter = itemView.findViewById(R.id.txtStatusFooter);
            txtDownloadCount = itemView.findViewById(R.id.txtDownloadCount);
            badgeDownloads = itemView.findViewById(R.id.badgeDownloads);
            btnShare = itemView.findViewById(R.id.btnShare);
            btnAction = itemView.findViewById(R.id.btnAction);
            progressDownload = itemView.findViewById(R.id.progressDownload);
        }
    }
}
