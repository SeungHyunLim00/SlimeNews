package com.example.myapplication.ui.home;

import android.app.Activity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

/** 앱에 들어 있는 모델과 라이브러리의 라이선스를 보여 준다. 전문은 assets/licenses에 있다. */
final class LicenseDialog {

    private static final String[] NAMES = {
            "EmbeddingGemma 300M\nGemma Terms of Use",
            "Kiwi 0.26\nApache License 2.0",
            "AndroidX, Material Components\nApache License 2.0",
            "jsoup\nMIT License",
    };
    private static final String[] FILES = {"gemma.txt", "apache-2.0.txt", "apache-2.0.txt", "jsoup.txt"};

    private LicenseDialog() {
    }

    static void show(Activity activity) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle("오픈소스 라이선스")
                .setItems(NAMES, (dialog, which) -> showText(activity, which))
                .setNegativeButton("닫기", null)
                .show();
    }

    private static void showText(Activity activity, int index) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(NAMES[index].substring(0, NAMES[index].indexOf('\n')))
                .setMessage(read(activity, FILES[index]))
                .setPositiveButton("목록", (dialog, which) -> show(activity))
                .setNegativeButton("닫기", null)
                .show();
    }

    private static String read(Activity activity, String file) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                activity.getAssets().open("licenses/" + file), StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n"));
        } catch (IOException e) {
            return "라이선스 파일 읽기 실패";
        }
    }
}
