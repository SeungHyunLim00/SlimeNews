package com.example.myapplication.ui.home;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.lifecycle.ViewModelProvider;

import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.backup.BackupWorker;
import com.example.myapplication.context.BreakingWorker;
import com.example.myapplication.context.ContextActivity;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.viewmodel.BackupViewModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

/** '설정' 탭: 속보 알림 켜기/끄기, 보관함 자동 백업, 상황 설정(현관 비콘·NFC 책상 태그) */
public class SettingsTab {

    private final ScrollView root;
    private final ContextStore store;
    private final MaterialSwitch breaking;
    private final TextView sessionText;

    private static final int[] BACKUP_DAYS = {1, 3, 7, 14, 30};

    private final Activity activity;
    private final BackupViewModel backupModel;
    /** 백업할 파일을 고르는 시스템 창 열기 (결과는 MainActivity 가 받아 BackupStore 에 저장한다) */
    private final Runnable pickBackupFile;
    private final BackupStore backup;
    private final MaterialButton backupFile;
    private final MaterialButton backupNotion;
    private final MaterialSwitch backupAuto;
    private final MaterialButton backupDays;
    private final MaterialButton backupNow;
    private final TextView backupResult;

    public SettingsTab(Activity activity, ViewGroup parent, ViewModelProvider models, Runnable pickBackupFile) {
        this.activity = activity;
        backupModel = models.get(BackupViewModel.class);
        this.pickBackupFile = pickBackupFile;
        Context c = parent.getContext();
        backup = new BackupStore(c);
        store = new ContextStore(c);
        root = new ScrollView(c);
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(c, 16);
        content.setPadding(pad, pad, pad, pad);
        root.addView(content);

        TextView title = new TextView(c);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setText("설정");
        content.addView(title);

        android.widget.ImageView logo = new android.widget.ImageView(c);
        logo.setImageResource(com.example.myapplication.R.drawable.slime_logo_full);
        logo.setContentDescription("SlimeNews");
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(c, 140), Ui.dp(c, 126));
        llp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        llp.topMargin = Ui.dp(c, 16);
        content.addView(logo, llp);

        // 알림
        content.addView(section(c, "알림"), lp(c, 20));
        breaking = new MaterialSwitch(c);
        breaking.setText("속보 알림 받기");
        breaking.setChecked(store.breakingAlerts());
        breaking.setOnCheckedChangeListener((b, on) -> {
            store.setBreakingAlerts(on);
            BreakingWorker.schedule(c);
        });
        content.addView(breaking, lp(c, 4));

        // 원문 화면
        content.addView(section(c, "원문 보기"), lp(c, 24));
        MaterialSwitch ads = new MaterialSwitch(c);
        ads.setText("광고 가리기");
        ads.setChecked(com.example.myapplication.ui.reader.AdBlocker.isEnabled(c));
        ads.setOnCheckedChangeListener((b, on) -> com.example.myapplication.ui.reader.AdBlocker.setEnabled(c, on));
        content.addView(ads, lp(c, 4));

        // 보관함 백업
        content.addView(section(c, "보관함 백업"), lp(c, 24));
        TextView about = caption(c);
        about.setText("밑줄 친 기사는 자동으로 지워지지 않아요. 밑줄이 없는 기사는 3일, 읽었거나 버블에 추가한 기사는 8일이 지나면 정리돼요.\n"
                + "백업은 새 기사를 추가하고 바뀐 기사만 고쳐요. 파일이나 노션에서 직접 고친 기사는 덮어쓰지 않아요.");
        content.addView(about, lp(c, 4));
        backupFile = outlined(c, v -> onFileClick());
        content.addView(backupFile, lp(c, 8));
        backupNotion = outlined(c, v -> onNotionClick());
        content.addView(backupNotion, lp(c, 0));
        backupAuto = new MaterialSwitch(c);
        backupAuto.setText("자동 백업");
        backupAuto.setChecked(backup.isAuto());
        backupAuto.setOnCheckedChangeListener((b, on) -> {
            if (on == backup.isAuto()) return;
            backup.setAuto(on);
            BackupWorker.schedule(c);
        });
        content.addView(backupAuto, lp(c, 4));
        backupDays = outlined(c, v -> chooseDays());
        content.addView(backupDays, lp(c, 0));
        backupNow = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonTonalStyle);
        backupNow.setText("지금 백업");
        backupNow.setOnClickListener(v -> runBackup());
        content.addView(backupNow, lp(c, 4));
        backupResult = caption(c);
        content.addView(backupResult, lp(c, 4));

        // 상황 (세션)
        content.addView(section(c, "출퇴근 세션"), lp(c, 24));
        sessionText = caption(c);
        content.addView(sessionText, lp(c, 4));
        MaterialButton open = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        open.setText("상황 설정 (현관 비콘 · NFC 책상 태그)");
        open.setOnClickListener(v -> ContextActivity.open(c));
        content.addView(open, lp(c, 8));
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        breaking.setChecked(store.breakingAlerts());
        renderBackup();
        sessionText.setText("지금: " + store.mode().label + (store.isMonitoring() ? " · 현관 비콘 감지 켜짐" : " · 현관 비콘 감지 꺼짐"));
    }

    // ───────────── 보관함 백업 ─────────────

    private void renderBackup() {
        boolean hasFile = backup.file() != null;
        boolean hasNotion = backup.hasNotion();
        backupFile.setText(hasFile ? "파일: " + backup.fileName() : "백업할 .md 파일 정하기");
        backupNotion.setText(hasNotion ? "노션: " + backup.notionTitle() : "노션 연결하기");
        boolean ready = hasFile || hasNotion;
        backupAuto.setEnabled(ready);
        backupAuto.setChecked(ready && backup.isAuto());
        backupDays.setVisibility(ready && backup.isAuto() ? View.VISIBLE : View.GONE);
        backupDays.setText("주기: " + daysLabel(backup.days()));
        backupNow.setVisibility(ready ? View.VISIBLE : View.GONE);
        String when = backup.resultAt() == 0 ? "" : "마지막 백업 " + Ui.timeAgo(backup.resultAt()) + "\n" + backup.result();
        backupResult.setText(when);
        backupResult.setVisibility(when.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static String daysLabel(int days) {
        return days == 1 ? "매일" : days + "일마다";
    }

    private void onFileClick() {
        if (backup.file() == null) {
            pickBackupFile.run();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("백업 파일")
                .setMessage(backup.fileName() + "\n\n그만 써도 파일은 지워지지 않아요.")
                .setNeutralButton("취소", null)
                .setNegativeButton("그만 쓰기", (d, w) -> {
                    backup.setFile(null, "");
                    BackupWorker.schedule(activity);
                })
                .setPositiveButton("다른 파일로", (d, w) -> pickBackupFile.run())
                .show();
    }

    private void onNotionClick() {
        if (!backup.hasNotion()) {
            connectNotion();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("노션")
                .setMessage("'" + backup.notionTitle() + "' 페이지에 백업해요.\n\n연결을 끊어도 노션에 만든 페이지는 그대로 남아요.")
                .setNeutralButton("취소", null)
                .setNegativeButton("연결 끊기", (d, w) -> {
                    backup.disconnectNotion();
                    BackupWorker.schedule(activity);
                })
                .setPositiveButton("다시 연결", (d, w) -> connectNotion())
                .show();
    }

    private void connectNotion() {
        NotionConnectDialog.show(activity, backupModel, () ->
                Toast.makeText(activity, "노션을 연결했어요. '지금 백업'이나 자동 백업을 눌러 주세요.", Toast.LENGTH_LONG).show());
    }

    private void chooseDays() {
        String[] labels = new String[BACKUP_DAYS.length];
        int checked = -1;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = daysLabel(BACKUP_DAYS[i]);
            if (BACKUP_DAYS[i] == backup.days()) checked = i;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("백업 주기")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    backup.setDays(BACKUP_DAYS[which]);
                    BackupWorker.schedule(activity);
                    d.dismiss();
                })
                .show();
    }

    private void runBackup() {
        backupNow.setEnabled(false);
        backupNow.setText("백업하는 중…");
        backupModel.backupNow(true, true, message -> {
            backupNow.setEnabled(true);
            backupNow.setText("지금 백업");
            renderBackup();
        });
    }

    private static MaterialButton outlined(Context c, View.OnClickListener onClick) {
        MaterialButton b = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setOnClickListener(onClick);
        return b;
    }

    private static TextView section(Context c, String text) {
        TextView t = new TextView(c);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setText(text);
        return t;
    }

    private static TextView caption(Context c) {
        TextView t = new TextView(c);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        t.setTextColor(Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurfaceVariant));
        return t;
    }

    private static LinearLayout.LayoutParams lp(Context c, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(c, topDp);
        return p;
    }
}
