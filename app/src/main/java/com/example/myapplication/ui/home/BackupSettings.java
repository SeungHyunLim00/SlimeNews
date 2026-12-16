package com.example.myapplication.ui.home;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.example.myapplication.R;
import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.backup.BackupWorker;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.viewmodel.BackupViewModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * 설정 탭의 '보관함 백업' 부분. 백업할 곳(파일, 노션)과 주기를 정한다.
 *
 * <p>설정을 바꿀 때마다 {@link BackupWorker#schedule}을 부른다. 켜져 있으면 새 주기로 다시 예약하고,
 * 꺼졌거나 백업할 곳이 없으면 예약을 지운다.
 */
class BackupSettings {

    private static final int[] DAY_CHOICES = {1, 3, 7, 14, 30};

    private final Activity activity;
    private final BackupViewModel backup;
    private final Runnable pickFile;
    private final BackupStore store;

    private final MaterialButton fileButton;
    private final MaterialButton notionButton;
    private final MaterialSwitch autoSwitch;
    private final MaterialButton daysButton;
    private final MaterialButton backupNowButton;
    private final TextView resultText;

    BackupSettings(Activity activity, View root, BackupViewModel backup, Runnable pickFile) {
        this.activity = activity;
        this.backup = backup;
        this.pickFile = pickFile;
        store = new BackupStore(activity);

        fileButton = root.findViewById(R.id.backup_file);
        notionButton = root.findViewById(R.id.backup_notion);
        autoSwitch = root.findViewById(R.id.backup_auto);
        daysButton = root.findViewById(R.id.backup_days);
        backupNowButton = root.findViewById(R.id.backup_now);
        resultText = root.findViewById(R.id.backup_result);

        fileButton.setOnClickListener(v -> onFileClick());
        notionButton.setOnClickListener(v -> onNotionClick());
        daysButton.setOnClickListener(v -> chooseDays());
        backupNowButton.setOnClickListener(v -> backupNow());
        autoSwitch.setChecked(store.isAuto());
        autoSwitch.setOnCheckedChangeListener((button, checked) -> {
            // render가 스위치를 맞출 때도 불린다. 저장된 값과 다르면 사용자가 눌렀거나 백업할 곳이 없어져 꺼진 것이다.
            if (checked != store.isAuto()) {
                store.setAuto(checked);
                BackupWorker.schedule(activity);
            }
        });
    }

    void render() {
        boolean hasFile = store.file() != null;
        boolean hasNotion = store.hasNotion();
        boolean hasTarget = hasFile || hasNotion;
        fileButton.setText(hasFile ? "파일: " + store.fileName() : "백업할 .md 파일 정하기");
        notionButton.setText(hasNotion ? "노션: " + store.notionTitle() : "노션 연결하기");

        boolean auto = hasTarget && store.isAuto();
        autoSwitch.setEnabled(hasTarget);
        autoSwitch.setChecked(auto);
        daysButton.setVisibility(auto ? View.VISIBLE : View.GONE);
        daysButton.setText("주기: " + daysLabel(store.days()));
        backupNowButton.setVisibility(hasTarget ? View.VISIBLE : View.GONE);

        boolean backedUp = store.resultAt() != 0;
        resultText.setVisibility(backedUp ? View.VISIBLE : View.GONE);
        resultText.setText("마지막 백업 " + Ui.timeAgo(store.resultAt()) + "\n" + store.result());
    }

    private static String daysLabel(int days) {
        return days == 1 ? "매일" : days + "일마다";
    }

    private void onFileClick() {
        if (store.file() == null) {
            pickFile.run();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("백업 파일")
                .setMessage(store.fileName() + "\n\n그만 써도 파일은 지워지지 않아요.")
                .setNeutralButton("취소", null)
                .setNegativeButton("그만 쓰기", (dialog, which) -> {
                    store.setFile(null, "");
                    BackupWorker.schedule(activity);
                })
                .setPositiveButton("다른 파일로", (dialog, which) -> pickFile.run())
                .show();
    }

    private void onNotionClick() {
        if (!store.hasNotion()) {
            connectNotion();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("노션")
                .setMessage("'" + store.notionTitle() + "' 페이지에 백업해요.\n\n연결을 끊어도 노션에 만든 페이지는 그대로 남아요.")
                .setNeutralButton("취소", null)
                .setNegativeButton("연결 끊기", (dialog, which) -> {
                    store.disconnectNotion();
                    BackupWorker.schedule(activity);
                })
                .setPositiveButton("다시 연결", (dialog, which) -> connectNotion())
                .show();
    }

    private void connectNotion() {
        NotionConnectDialog.show(activity, backup, () -> Toast.makeText(activity,
                "노션을 연결했어요. '지금 백업'이나 자동 백업을 눌러 주세요.", Toast.LENGTH_LONG).show());
    }

    private void chooseDays() {
        String[] labels = new String[DAY_CHOICES.length];
        int selected = -1;
        for (int i = 0; i < DAY_CHOICES.length; i++) {
            labels[i] = daysLabel(DAY_CHOICES[i]);
            if (DAY_CHOICES[i] == store.days()) {
                selected = i;
            }
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("백업 주기")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    store.setDays(DAY_CHOICES[which]);
                    BackupWorker.schedule(activity);
                    dialog.dismiss();
                })
                .show();
    }

    private void backupNow() {
        backupNowButton.setEnabled(false);
        backupNowButton.setText("백업하는 중…");
        backup.backupNow(true, true, message -> {
            backupNowButton.setEnabled(true);
            backupNowButton.setText("지금 백업");
            render(); // 결과는 BackupStore에 적혀 있다
        });
    }
}
