package com.example.myapplication.ui.home;

import android.content.Context;
import android.text.InputFilter;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;

import com.example.myapplication.R;
import com.example.myapplication.ai.KeywordEngine;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import java.util.function.BiConsumer;

/** 기사 제목과 버블 제목을 고치는 창. 버블 제목은 동그라미 안에 들어가야 해서 길이를 제한한다. */
final class EditTitlesDialog {

    private EditTitlesDialog() {
    }

    /** @param onSave 앞뒤 공백을 뗀 기사 제목과 버블 제목을 받는다. 지우고 저장하면 빈 글자가 온다 */
    static void show(Context context, String articleTitle, String bubbleTitle, BiConsumer<String, String> onSave) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_edit_titles, null, false);
        EditText articleInput = view.findViewById(R.id.edit_article_title);
        EditText bubbleInput = view.findViewById(R.id.edit_bubble_title);
        TextInputLayout bubbleLayout = view.findViewById(R.id.edit_bubble_title_layout);
        bubbleLayout.setCounterMaxLength(KeywordEngine.LABEL_MAX);
        bubbleInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(KeywordEngine.LABEL_MAX)});
        articleInput.setText(articleTitle);
        bubbleInput.setText(bubbleTitle.replace('\n', ' '));

        new MaterialAlertDialogBuilder(context)
                .setTitle("제목 편집")
                .setView(view)
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", (dialog, which) ->
                        onSave.accept(textOf(articleInput), textOf(bubbleInput)))
                .show();
    }

    private static String textOf(EditText input) {
        return input.getText().toString().trim();
    }
}
