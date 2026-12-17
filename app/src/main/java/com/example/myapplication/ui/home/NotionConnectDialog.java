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
    private static final String CHROME = "com.android.chrome";

    private NotionConnectDialog() {
    }

    static void show(Activity activity, BackupViewModel backup) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle("노션 연결")
                .setMessage("브라우저에서 노션 로그인 후 허용\n\n저장 위치: 'SlimeNews 보관함' 페이지 (나만 보기)"
                        + "\n전송 내용: 칠한 문장, 제목, 출처, AI 요약")
                .setNegativeButton("취소", null)
                .setPositiveButton("노션으로 로그인", (dialog, which) -> {
                    Toast.makeText(activity, "노션 로그인 화면 여는 중", Toast.LENGTH_SHORT).show();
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
            Toast.makeText(activity, "노션 연결 실패. 인터넷 연결 확인", Toast.LENGTH_LONG).show();
            return;
        }
        // 이 값이 있으면 브라우저가 앱 위에 겹쳐 열린다(커스텀 탭). 앱이 뒤로 밀려나 멈추는 일이 줄어든다.
        Bundle customTab = new Bundle();
        customTab.putBinder("android.support.customtabs.extra.SESSION", null);
        Intent login = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(customTab);
        try {
            // 노션 앱이 있으면 로그인 도중 주소를 가로채 크롬으로 넘긴다. 삼성 인터넷에서 시작하면 쿠키가 거기 남아
            // "Invalid MCP state"로 끝나므로 처음부터 크롬에서 연다.
            activity.startActivity(new Intent(login).setPackage(CHROME));
        } catch (ActivityNotFoundException noChrome) {
            try {
                activity.startActivity(login);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(activity, "브라우저 없음", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
