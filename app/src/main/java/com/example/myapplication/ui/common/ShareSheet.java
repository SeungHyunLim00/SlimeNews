package com.example.myapplication.ui.common;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import com.example.myapplication.MainActivity;

/** 안드로이드 공유 시트 띄우기 */
public final class ShareSheet {
    private ShareSheet() {
    }

    /** 글 공유 (카톡·메일 등) */
    public static void text(Context context, String subject, String text) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, text);
        context.startActivity(chooser(context, send, "밑줄 친 문장 공유"));
    }

    /** 이 앱도 '공유 → SlimeNews' 로 글을 받으므로 목록에서 자기 자신은 뺀다 */
    private static Intent chooser(Context context, Intent send, String title) {
        return Intent.createChooser(send, title)
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                        new ComponentName[]{new ComponentName(context, MainActivity.class)});
    }
}
