package com.example.myapplication.ui.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.example.myapplication.viewmodel.BackupViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 무엇이 노션으로 가는지 알리고 브라우저로 로그인 화면을 연다. */
final class NotionConnectDialog {
    private NotionConnectDialog() {
    }

    static void show(Activity activity, BackupViewModel backup) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle("노션 연결")
                .setMessage("브라우저에서 노션에 로그인하고 허용을 누르면, 나만 보는 'SlimeNews 보관함' 페이지가 생기고"
                        + " 그 아래에 기사마다 페이지가 만들어져요.\n\n칠한 문장·제목·출처·AI 요약이 내 노션으로 전송돼요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("노션으로 로그인", (dialog, which) -> {
                    Toast.makeText(activity, "노션 로그인 화면을 여는 중이에요…", Toast.LENGTH_SHORT).show();
                    Context app = activity.getApplicationContext();
                    backup.loginToNotion(url -> openLogin(activity, url),
                            message -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
                })
                .show();
    }

    private static void openLogin(Activity activity, @Nullable String url) {
        if (activity.isDestroyed()) {
            return;
        }
        if (url == null) {
            Toast.makeText(activity, "노션에 연결하지 못했어요. 인터넷 연결을 확인해 주세요.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            // 이 값이 있으면 브라우저가 앱 위에 겹쳐 열린다(커스텀 탭). 앱이 뒤로 밀려나 멈추는 일이 줄어든다.
            Bundle customTab = new Bundle();
            customTab.putBinder("android.support.customtabs.extra.SESSION", null);
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(customTab));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, "브라우저가 없어요", Toast.LENGTH_SHORT).show();
        }
    }
}
