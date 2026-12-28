package com.abouayoub.store;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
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

import java.util.List;

public class MainActivity extends AppCompatActivity {
    private ProgressBar progressBar;
    private RecyclerView recyclerApps;
    private SwipeRefreshLayout swipeRefresh;
    private LinearLayout emptyState;
    private TextView txtEmptyMessage;
    private AppAdapter adapter;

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
        Button btnRetry = findViewById(R.id.btnRetry);

        recyclerApps.setLayoutManager(new LinearLayoutManager(this));
        swipeRefresh.setColorSchemeColors(0xFF1E3A8A);
        swipeRefresh.setOnRefreshListener(() -> loadStoreApps(false));
        btnRetry.setOnClickListener(v -> loadStoreApps(true));

        loadStoreApps(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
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

        StoreHelper.fetchApps(new StoreHelper.OnAppsLoadedListener() {
            @Override
            public void onSuccess(List<AppItem> apps) {
                progressBar.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                if (adapter != null) {
                    adapter.shutdown();
                }
                if (apps.isEmpty()) {
                    txtEmptyMessage.setText(R.string.empty_store);
                    emptyState.setVisibility(View.VISIBLE);
                    recyclerApps.setAdapter(null);
                    return;
                }
                adapter = new AppAdapter(MainActivity.this, apps, MainActivity.this::showInstallPermissionDialog);
                recyclerApps.setAdapter(adapter);
            }

            @Override
            public void onError(String error) {
                progressBar.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                String msg = getString(R.string.connection_error, error);
                if (adapter == null || adapter.getItemCount() == 0) {
                    txtEmptyMessage.setText(msg);
                    emptyState.setVisibility(View.VISIBLE);
                } else {
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                }
            }
        });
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
}
