package com.example.myapplication.ui.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.example.myapplication.R;
import com.example.myapplication.backup.BackupWorker;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.viewmodel.BackupViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 노션 연결 창. 토큰과 페이지가 맞는지 확인된 뒤에만 닫힌다 */
final class NotionConnectDialog {
    private NotionConnectDialog() {
    }

    private static final String TOKENS_URL = "https://www.notion.so/developers/tokens";

    static void show(Activity activity, BackupViewModel backup, Runnable onConnected) {
        Context c = activity;
        View view = LayoutInflater.from(c).inflate(R.layout.dialog_notion, null, false);
        TextView token = view.findViewById(R.id.notion_token);
        TextView page = view.findViewById(R.id.notion_page);
        TextView message = view.findViewById(R.id.notion_message);
        view.findViewById(R.id.notion_open_tokens).setOnClickListener(v -> {
            try {
                c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(TOKENS_URL)));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(c, "브라우저가 없어요", Toast.LENGTH_SHORT).show();
            }
        });

        AlertDialog dialog = new MaterialAlertDialogBuilder(c)
                .setTitle("노션 연결")
                .setView(view)
                .setNegativeButton("취소", null)
                .setPositiveButton("연결", null)
                .setCancelable(false) // 토큰을 복사하러 다녀오는 사이 바깥을 눌러 닫히지 않게
                .show();
        Button connect = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        connect.setOnClickListener(v -> {
            String t = token.getText().toString().trim();
            if (t.isEmpty()) {
                showError(message, "토큰을 붙여 넣어 주세요.");
                return;
            }
            connect.setEnabled(false);
            backup.connectNotion(t, page.getText().toString(), error -> {
                if (activity.isDestroyed()) return;
                connect.setEnabled(true);
                if (error != null) {
                    showError(message, error);
                    return;
                }
                BackupWorker.schedule(c);
                if (dialog.isShowing()) dialog.dismiss();
                onConnected.run();
            });
        });
    }

    private static void showError(TextView message, String text) {
        message.setText(text);
        message.setTextColor(Ui.themeColor(message.getContext(), androidx.appcompat.R.attr.colorError));
    }
}
