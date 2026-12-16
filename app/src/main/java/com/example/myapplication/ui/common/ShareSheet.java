package com.example.myapplication.ui.common;

import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import com.example.myapplication.MainActivity;

import java.io.File;

/** 안드로이드 공유 시트 띄우기 */
public final class ShareSheet {
    private ShareSheet() {
    }

    /**
     * 글 공유 (카톡·메일 등).
     *
     * <p>제목(EXTRA_SUBJECT)은 따로 넘기지 않는다. 글의 첫 줄이 이미 제목인데, 받는 앱이 "제목 - 글"로 이어 붙이면
     * 제목이 두 번 나온다.
     */
    public static void text(Context context, String text) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text);
        context.startActivity(chooser(context, send, "밑줄 친 문장 공유"));
    }

    /**
     * 마크다운 파일 공유. text/markdown을 모르는 앱도 많아서 text/plain으로 받는 앱도 함께 보여 준다.
     *
     * @param file cacheDir/export 안의 파일 (res/xml/file_paths.xml에 등록된 폴더)
     */
    public static void markdownFile(Context context, File file) {
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
        Intent chooser = chooser(context, fileIntent(uri, file.getName(), "text/markdown"), "보관함 내보내기")
                .putExtra(Intent.EXTRA_ALTERNATE_INTENTS,
                        new Intent[]{fileIntent(uri, file.getName(), "text/plain")});
        context.startActivity(chooser);
    }

    private static Intent fileIntent(Uri uri, String name, String type) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(type)
                .putExtra(Intent.EXTRA_SUBJECT, name)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(name, uri)); // 읽기 권한은 ClipData의 주소에 주어진다
        return send;
    }

    /** 이 앱도 '공유 → SlimeNews'로 글을 받으므로 목록에서 자기 자신은 뺀다 */
    private static Intent chooser(Context context, Intent send, String title) {
        return Intent.createChooser(send, title)
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                        new ComponentName[]{new ComponentName(context, MainActivity.class)});
    }
}
