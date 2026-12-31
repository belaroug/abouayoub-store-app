package com.abouayoub.store;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
    private static final int FILTER_ALL = 0;
    private static final int FILTER_INSTALLED = 1;
    private static final int FILTER_UPDATES = 2;

    private static final int SORT_DOWNLOADS = 0;
    private static final int SORT_DEFAULT = 1;
    private static final int SORT_NAME = 2;
    private static final int SORT_SIZE = 3;
    private static final int SORT_UPDATES_FIRST = 4;

    private static final String[] SORT_LABELS = new String[]{
            "الأكثر تحميلاً",
            "الترتيب الافتراضي",
            "الاسم (أ - ي)",
            "الأكبر حجماً",
            "التحديثات المتاحة أولاً"
    };

    private ProgressBar progressBar;
    private RecyclerView recyclerApps;
    private SwipeRefreshLayout swipeRefresh;
    private LinearLayout emptyState;
    private TextView txtEmptyMessage;
    private TextView txtStatTotal;
    private TextView txtStatInstalled;
    private TextView txtStatUpdates;
    private TextView txtStatDownloads;
    private TextView txtActiveFilter;
    private TextView txtResultCount;
    private TextView txtSortLabel;
    private LinearLayout statTotalCard;
    private LinearLayout statInstalledCard;
    private LinearLayout statUpdatesCard;
    private LinearLayout statDownloadsCard;
    private LinearLayout layoutCategories;
    private EditText edtSearch;
    private ImageButton btnClearSearch;

    private AppAdapter adapter;
    private final List<AppItem> allApps = new ArrayList<>();
    private int totalDownloads = 0;
    private boolean downloadsLoaded = false;

    private int statusFilter = FILTER_ALL;
    private String activeCategory = "الكل";
    private String searchQuery = "";
    private int sortMode = SORT_DOWNLOADS;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        View headerBar = findViewById(R.id.headerBar);
        int baseTop = headerBar.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootContainer), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            headerBar.setPadding(
                    headerBar.getPaddingLeft(),
                    baseTop + systemBars.top,
                    headerBar.getPaddingRight(),
                    headerBar.getPaddingBottom()
            );
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });

        progressBar = findViewById(R.id.progressBar);
        recyclerApps = findViewById(R.id.recyclerApps);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        emptyState = findViewById(R.id.emptyState);
        txtEmptyMessage = findViewById(R.id.txtEmptyMessage);
        txtStatTotal = findViewById(R.id.txtStatTotal);
        txtStatInstalled = findViewById(R.id.txtStatInstalled);
        txtStatUpdates = findViewById(R.id.txtStatUpdates);
        txtStatDownloads = findViewById(R.id.txtStatDownloads);
        txtActiveFilter = findViewById(R.id.txtActiveFilter);
        txtResultCount = findViewById(R.id.txtResultCount);
        txtSortLabel = findViewById(R.id.txtSortLabel);
        statTotalCard = findViewById(R.id.statTotalCard);
        statInstalledCard = findViewById(R.id.statInstalledCard);
        statUpdatesCard = findViewById(R.id.statUpdatesCard);
        statDownloadsCard = findViewById(R.id.statDownloadsCard);
        layoutCategories = findViewById(R.id.layoutCategories);
        edtSearch = findViewById(R.id.edtSearch);
        btnClearSearch = findViewById(R.id.btnClearSearch);

        recyclerApps.setLayoutManager(new LinearLayoutManager(this));
        swipeRefresh.setColorSchemeColors(0xFF1E3A8A);
        swipeRefresh.setOnRefreshListener(() -> loadStoreApps(false));
        findViewById(R.id.btnRetry).setOnClickListener(v -> loadStoreApps(true));

        adapter = new AppAdapter(this, new ArrayList<>(), new AppAdapter.OnAppInteractionListener() {
            @Override
            public void onInstallPermissionRequired() {
                showInstallPermissionDialog();
            }

            @Override
            public void onAppDetailsRequested(AppItem app) {
                showAppDetailsDialog(app);
            }

            @Override
            public void onDownloadCompleted(AppItem app) {
                if (downloadsLoaded) {
                    totalDownloads += 1;
                    updateHeaderStats();
                }
            }
        });
        recyclerApps.setAdapter(adapter);

        statTotalCard.setOnClickListener(v -> {
            statusFilter = FILTER_ALL;
            updateStatCardSelection();
            applyFiltersAndSort();
        });
        statInstalledCard.setOnClickListener(v -> {
            statusFilter = FILTER_INSTALLED;
            updateStatCardSelection();
            applyFiltersAndSort();
        });
        statUpdatesCard.setOnClickListener(v -> {
            statusFilter = FILTER_UPDATES;
            updateStatCardSelection();
            applyFiltersAndSort();
        });
        statDownloadsCard.setOnClickListener(v -> {
            sortMode = SORT_DOWNLOADS;
            txtSortLabel.setText(R.string.sort_label);
            statusFilter = FILTER_ALL;
            updateStatCardSelection();
            applyFiltersAndSort();
            Toast.makeText(this, "تم الفرز حسب الأكثر تحميلاً", Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.btnSort).setOnClickListener(v -> showSortDialog());

        btnClearSearch.setOnClickListener(v -> edtSearch.setText(""));
        edtSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.US);
                btnClearSearch.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                applyFiltersAndSort();
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        loadStoreApps(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!allApps.isEmpty()) {
            updateHeaderStats();
            applyFiltersAndSort();
        }
    }

    @Override
    protected void onDestroy() {
        if (adapter != null) {
            adapter.shutdown();
        }
        super.onDestroy();
    }

    private void loadStoreApps(boolean showCenterLoader) {
        if (showCenterLoader) {
            progressBar.setVisibility(View.VISIBLE);
        }
        emptyState.setVisibility(View.GONE);

        StoreHelper.fetchCatalog(new StoreHelper.OnCatalogLoadedListener() {
            @Override
            public void onSuccess(StoreHelper.CatalogResult result) {
                progressBar.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                allApps.clear();
                allApps.addAll(result.apps);
                totalDownloads = result.totalDownloads;
                downloadsLoaded = result.downloadsLoaded;

                updateHeaderStats();
                renderCategoryChips();
                applyFiltersAndSort();
            }

            @Override
            public void onError(String error) {
                progressBar.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                String msg = getString(R.string.connection_error, error);
                if (allApps.isEmpty()) {
                    txtEmptyMessage.setText(msg);
                    emptyState.setVisibility(View.VISIBLE);
                } else {
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void updateHeaderStats() {
        int installedCount = 0;
        int updatesCount = 0;
        for (AppItem app : allApps) {
            int status = StoreHelper.getAppStatus(this, app);
            if (status == StoreHelper.STATUS_INSTALLED) {
                installedCount++;
            } else if (status == StoreHelper.STATUS_UPDATE_AVAILABLE) {
                installedCount++;
                updatesCount++;
            }
        }
        txtStatTotal.setText(String.valueOf(allApps.size()));
        txtStatInstalled.setText(String.valueOf(installedCount));
        txtStatUpdates.setText(String.valueOf(updatesCount));
        txtStatDownloads.setText(downloadsLoaded ? String.format(Locale.US, "%,d", totalDownloads) : "—");
    }

    private void updateStatCardSelection() {
        statTotalCard.setBackgroundResource(statusFilter == FILTER_ALL ? R.drawable.stat_card_active_bg : R.drawable.stat_card_bg);
        statInstalledCard.setBackgroundResource(statusFilter == FILTER_INSTALLED ? R.drawable.stat_card_active_bg : R.drawable.stat_card_bg);
        statUpdatesCard.setBackgroundResource(statusFilter == FILTER_UPDATES ? R.drawable.stat_card_active_bg : R.drawable.stat_card_bg);
    }

    private void renderCategoryChips() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (AppItem app : allApps) {
            String cat = app.category == null || app.category.trim().isEmpty() ? "عام" : app.category.trim();
            counts.put(cat, counts.getOrDefault(cat, 0) + 1);
        }

        layoutCategories.removeAllViews();
        addCategoryChip("الكل", allApps.size());
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            addCategoryChip(entry.getKey(), entry.getValue());
        }
    }

    private void addCategoryChip(String category, int count) {
        TextView chip = new TextView(this);
        chip.setText(category + " (" + count + ")");
        chip.setTextSize(12f);
        chip.setPadding(dp(12), dp(6), dp(12), dp(6));

        boolean active = category.equals(activeCategory);
        chip.setBackgroundResource(active ? R.drawable.chip_active_bg : R.drawable.pill_category);
        chip.setTextColor(active ? Color.WHITE : Color.parseColor("#334155"));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.setMarginEnd(dp(6));
        chip.setLayoutParams(params);
        chip.setOnClickListener(v -> {
            activeCategory = category;
            renderCategoryChips();
            applyFiltersAndSort();
        });
        layoutCategories.addView(chip);
    }

    private void applyFiltersAndSort() {
        List<AppItem> filtered = new ArrayList<>();
        for (AppItem app : allApps) {
            String cat = app.category == null || app.category.trim().isEmpty() ? "عام" : app.category.trim();
            if (!"الكل".equals(activeCategory) && !activeCategory.equals(cat)) {
                continue;
            }
            int status = StoreHelper.getAppStatus(this, app);
            if (statusFilter == FILTER_INSTALLED && status == StoreHelper.STATUS_NOT_INSTALLED) {
                continue;
            }
            if (statusFilter == FILTER_UPDATES && status != StoreHelper.STATUS_UPDATE_AVAILABLE) {
                continue;
            }
            if (!searchQuery.isEmpty()) {
                String hay = (app.name + " " + app.category + " " + app.description + " " + app.packageName).toLowerCase(Locale.US);
                if (!hay.contains(searchQuery)) {
                    continue;
                }
            }
            filtered.add(app);
        }

        Collator arabicCollator = Collator.getInstance(new Locale("ar"));
        if (sortMode == SORT_DOWNLOADS) {
            filtered.sort((a, b) -> Integer.compare(b.downloadCount, a.downloadCount));
        } else if (sortMode == SORT_NAME) {
            filtered.sort((a, b) -> arabicCollator.compare(a.name, b.name));
        } else if (sortMode == SORT_SIZE) {
            filtered.sort((a, b) -> Double.compare(StoreHelper.parseSizeMb(b.size), StoreHelper.parseSizeMb(a.size)));
        } else if (sortMode == SORT_UPDATES_FIRST) {
            filtered.sort((a, b) -> {
                int sa = StoreHelper.getAppStatus(this, a) == StoreHelper.STATUS_UPDATE_AVAILABLE ? 0 : 1;
                int sb = StoreHelper.getAppStatus(this, b) == StoreHelper.STATUS_UPDATE_AVAILABLE ? 0 : 1;
                if (sa != sb) return Integer.compare(sa, sb);
                return Integer.compare(b.downloadCount, a.downloadCount);
            });
        }

        String filterLabel = activeCategory;
        if (statusFilter == FILTER_INSTALLED) filterLabel += " • المثبتة";
        else if (statusFilter == FILTER_UPDATES) filterLabel += " • تحديثات متاحة";
        txtActiveFilter.setText(filterLabel);

        txtResultCount.setVisibility(View.VISIBLE);
        txtResultCount.setText(filtered.size() + " تطبيق");

        adapter.submitList(filtered);
        if (filtered.isEmpty() && !allApps.isEmpty()) {
            txtEmptyMessage.setText(R.string.empty_store);
            emptyState.setVisibility(View.VISIBLE);
        } else if (!filtered.isEmpty()) {
            emptyState.setVisibility(View.GONE);
        }
    }

    private void showSortDialog() {
        new AlertDialog.Builder(this)
                .setTitle("ترتيب التطبيقات حسب")
                .setSingleChoiceItems(SORT_LABELS, sortMode, (dialog, which) -> {
                    sortMode = which;
                    applyFiltersAndSort();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showAppDetailsDialog(AppItem app) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_app_details, null);
        ImageView icon = view.findViewById(R.id.dlgIcon);
        TextView name = view.findViewById(R.id.dlgName);
        TextView cat = view.findViewById(R.id.dlgCategory);
        TextView downloads = view.findViewById(R.id.dlgDownloads);
        TextView version = view.findViewById(R.id.dlgVersion);
        TextView size = view.findViewById(R.id.dlgSize);
        TextView desc = view.findViewById(R.id.dlgDesc);
        TextView pkg = view.findViewById(R.id.dlgPackage);
        Button btnAction = view.findViewById(R.id.dlgBtnAction);
        Button btnShare = view.findViewById(R.id.dlgBtnShare);

        Bitmap cached = adapter.getCachedIcon(app.iconUrl);
        if (cached != null) {
            icon.setImageBitmap(cached);
        }
        name.setText(app.name);
        cat.setText(app.category == null || app.category.isEmpty() ? "عام" : app.category);
        downloads.setText(StoreHelper.formatDownloads(app.downloadCount));
        version.setText(app.versionName == null || app.versionName.isEmpty() ? "—" : app.versionName);
        size.setText(app.size == null || app.size.isEmpty() ? "—" : app.size);
        desc.setText(app.description == null || app.description.isEmpty() ? "لا يوجد وصف إضافي." : app.description);
        if (app.packageName != null && !app.packageName.isEmpty()) {
            pkg.setVisibility(View.VISIBLE);
            pkg.setText(app.packageName);
        } else {
            pkg.setVisibility(View.GONE);
        }

        int status = StoreHelper.getAppStatus(this, app);
        if (status == StoreHelper.STATUS_INSTALLED) {
            btnAction.setText(R.string.action_open);
            btnAction.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#059669")));
        } else if (status == StoreHelper.STATUS_UPDATE_AVAILABLE) {
            btnAction.setText(R.string.action_update);
            btnAction.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#D97706")));
        } else {
            btnAction.setText(R.string.action_install);
            btnAction.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#1E3A8A")));
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(view)
                .create();

        btnAction.setOnClickListener(v -> {
            dialog.dismiss();
            adapter.triggerPrimaryAction(app);
        });
        btnShare.setOnClickListener(v -> adapter.shareApp(app));
        dialog.show();
    }

    private void showInstallPermissionDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.permission_title)
                .setMessage(R.string.permission_message)
                .setPositiveButton(R.string.permission_allow, (dialog, which) ->
                        StoreHelper.openInstallPermissionSettings(this))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
