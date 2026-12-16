package com.example.myapplication.ui.common;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.myapplication.R;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.SummaryEngine;
import com.example.myapplication.data.WeightedKeyword;
import com.google.android.material.chip.ChipGroup;

/** 보관함 탭과 스크랩 화면이 같이 쓰는 부품 (칠한 문장 한 줄, 자동 요약 키워드) */
public final class ScrapWidgets {
    private ScrapWidgets() {
    }

    /**
     * 칠한 문장 한 줄.
     *
     * @param missing true 면 "원문에서 위치를 찾지 못함" 표시
     */
    public static View highlightRow(ViewGroup parent, Highlight h, boolean missing,
                                    @Nullable Runnable onClick, Runnable onDelete) {
        Context c = parent.getContext();
        View row = LayoutInflater.from(c).inflate(R.layout.item_highlight_quote, parent, false);
        row.setBackground(Ui.rounded(Ui.withAlpha(h.color().color, 0.16f), Ui.dp(c, 14)));
        row.setClipToOutline(true); // 눌렀을 때 퍼지는 물결도 둥근 모서리에서 잘리게
        row.findViewById(R.id.quote_stripe).setBackground(Ui.rounded(h.color().color, Ui.dp(c, 2)));
        ((TextView) row.findViewById(R.id.quote_text)).setText("“" + h.text() + "”");
        row.findViewById(R.id.quote_missing).setVisibility(missing ? View.VISIBLE : View.GONE);
        row.findViewById(R.id.quote_delete).setOnClickListener(v -> onDelete.run());
        if (onClick != null) row.setOnClickListener(v -> onClick.run());
        else row.setClickable(false);
        return row;
    }

    /**
     * 요약 키워드와, Gemini Nano가 쓴 요약이면 그 문장 한 줄을 보여 준다. 경량 요약의 문장은 바로 위의
     * 하이라이트와 같은 내용이라 뺀다.
     */
    public static View summaryBlock(ViewGroup parent, @Nullable ScrapSummary summary, boolean summarizing) {
        Context c = parent.getContext();
        View view = LayoutInflater.from(c).inflate(R.layout.view_ai_summary, parent, false);
        View loading = view.findViewById(R.id.summary_loading);
        View done = view.findViewById(R.id.summary_done);
        loading.setVisibility(View.GONE);
        done.setVisibility(View.GONE);

        if (summarizing || summary == null) {
            loading.setVisibility(View.VISIBLE);
        } else {
            done.setVisibility(View.VISIBLE);
            if (summary.engine() == SummaryEngine.GEMINI_NANO) {
                TextView headline = view.findViewById(R.id.summary_headline);
                headline.setVisibility(View.VISIBLE);
                headline.setText(summary.headline());
            }
            ChipGroup keywords = view.findViewById(R.id.summary_keywords);
            for (WeightedKeyword k : summary.keywords()) {
                keywords.addView(Ui.keywordChip(c, k.word(), k.weight()));
            }
        }
        return view;
    }
}
