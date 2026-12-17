package com.example.myapplication.ui.home;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;

import com.example.myapplication.R;
import com.example.myapplication.context.BreakingWorker;
import com.example.myapplication.context.ContextActivity;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.ui.reader.AdBlocker;
import com.example.myapplication.viewmodel.BackupViewModel;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.google.android.material.materialswitch.MaterialSwitch;

/** '설정' 탭. 항목이 많은 AI와 보관함 백업은 {@link AiModelSettings}와 {@link BackupSettings}로 따로 뺐다. */
public class SettingsTab {

    private final View root;
    private final ContextStore contextStore;
    private final AiModelSettings aiSettings;
    private final BackupSettings backupSettings;
    private final MaterialSwitch breakingSwitch;
    private final TextView sessionText;

    /** @param pickBackupFile 백업 파일을 고르는 시스템 창을 연다 */
    public SettingsTab(Activity activity, ViewGroup parent, ViewModelProvider models, Runnable pickBackupFile) {
        contextStore = new ContextStore(activity);
        root = LayoutInflater.from(activity).inflate(R.layout.tab_settings, parent, false);
        breakingSwitch = root.findViewById(R.id.settings_breaking);
        sessionText = root.findViewById(R.id.settings_session);
        aiSettings = new AiModelSettings(activity, root, models.get(InsightsViewModel.class));
        backupSettings = new BackupSettings(activity, root, models.get(BackupViewModel.class), pickBackupFile);

        setupBreakingAlerts(activity);
        setupAdBlocker(activity);
        root.findViewById(R.id.settings_context).setOnClickListener(v -> ContextActivity.open(activity));
        root.findViewById(R.id.settings_licenses).setOnClickListener(v -> LicenseDialog.show(activity));
    }

    private void setupBreakingAlerts(Activity activity) {
        breakingSwitch.setChecked(contextStore.breakingAlerts());
        breakingSwitch.setOnCheckedChangeListener((button, checked) -> {
            contextStore.setBreakingAlerts(checked);
            BreakingWorker.schedule(activity);
        });
    }

    private void setupAdBlocker(Activity activity) {
        MaterialSwitch adBlock = root.findViewById(R.id.settings_ad_block);
        adBlock.setChecked(AdBlocker.isEnabled(activity));
        adBlock.setOnCheckedChangeListener((button, checked) -> AdBlocker.setEnabled(activity, checked));
    }

    public View getRoot() {
        return root;
    }

    /** 내보낼 파일을 막 골랐을 때 */
    public void exportToFile() {
        backupSettings.exportToFile();
    }

    public void render() {
        breakingSwitch.setChecked(contextStore.breakingAlerts());
        aiSettings.render();
        backupSettings.render();
        sessionText.setText("지금: " + contextStore.mode().label
                + " · 현관 비콘 감지 " + (contextStore.isMonitoring() ? "켜짐" : "꺼짐"));
    }
}
