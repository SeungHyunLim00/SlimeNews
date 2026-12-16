package com.example.myapplication.ui.home;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import com.example.myapplication.R;
import com.example.myapplication.ai.AiEngineState;
import com.example.myapplication.data.LinkRule;
import com.example.myapplication.data.SummaryEngine;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;

/** 설정 탭의 'AI' 부분. 요약 모델과 연결 모델, 슬라임을 얼마나 잘 이을지 정한다. */
class AiModelSettings {

    private final Activity activity;
    private final InsightsViewModel insights;

    private final TextView summaryText;
    private final TextView linkText;
    private final TextView levelText;
    private final Slider levelSlider;

    AiModelSettings(Activity activity, View root, InsightsViewModel insights) {
        this.activity = activity;
        this.insights = insights;
        summaryText = root.findViewById(R.id.ai_summary_value);
        linkText = root.findViewById(R.id.ai_link_value);
        levelText = root.findViewById(R.id.ai_link_level_value);
        levelSlider = root.findViewById(R.id.ai_link_level);

        root.findViewById(R.id.ai_summary).setOnClickListener(v -> chooseSummaryModel());
        root.findViewById(R.id.ai_link).setOnClickListener(v -> chooseLinkModel());

        levelSlider.setValueFrom(LinkRule.MIN_LEVEL);
        levelSlider.setValueTo(LinkRule.MAX_LEVEL);
        levelSlider.setStepSize(LinkRule.LEVEL_STEP);
        levelSlider.setValue(insights.getLinkLevel());
        levelSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                insights.setLinkLevel(Math.round(value));
                renderLevel();
            }
        });
    }

    void render() {
        summaryText.setText(summaryLabel());
        linkText.setText(linkLabel());
        levelSlider.setValue(insights.getLinkLevel());
        renderLevel();
    }

    private void renderLevel() {
        levelText.setText(String.valueOf(insights.getLinkLevel()));
    }

    private String summaryLabel() {
        if (insights.getSummaryEngine() == SummaryEngine.LIGHTWEIGHT) {
            return SummaryEngine.LIGHTWEIGHT.label;
        }
        String name = SummaryEngine.GEMINI_NANO.label;
        return switch (insights.getAiEngineState()) {
            case CHECKING -> name + " · 확인 중";
            case READY -> name;
            case DOWNLOADABLE -> name + " · 다운로드 필요";
            case DOWNLOADING -> name + " · 내려받는 중";
            case UNAVAILABLE -> name + " · 사용 불가, 경량 모델로 요약";
        };
    }

    private String linkLabel() {
        if (!insights.usesEmbedding()) {
            return "키워드";
        }
        return switch (insights.getSemanticStatus()) {
            case LOADING -> "EmbeddingGemma · 준비 중";
            case READY -> "EmbeddingGemma";
            case NOUNS_ONLY, FAILED -> "EmbeddingGemma · 사용 불가, 키워드로 연결";
        };
    }

    private void chooseSummaryModel() {
        AiEngineState state = insights.getAiEngineState();
        String nanoNote = state == AiEngineState.UNAVAILABLE ? " (이 기기에서 사용 불가)"
                : state == AiEngineState.DOWNLOADABLE ? " (선택하면 다운로드)" : " (지원 기기만)";
        SummaryEngine[] engines = {SummaryEngine.GEMINI_NANO, SummaryEngine.LIGHTWEIGHT};
        String[] labels = {SummaryEngine.GEMINI_NANO.label + nanoNote, SummaryEngine.LIGHTWEIGHT.label + " (모든 기기)"};
        int selected = insights.getSummaryEngine() == SummaryEngine.GEMINI_NANO ? 0 : 1;
        new MaterialAlertDialogBuilder(activity)
                .setTitle("요약 모델")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    insights.setSummaryEngine(engines[which]);
                    dialog.dismiss();
                })
                .show();
    }

    private void chooseLinkModel() {
        String[] labels = {"EmbeddingGemma (뜻이 비슷하면 연결)", "키워드 (같은 단어가 있으면 연결)"};
        new MaterialAlertDialogBuilder(activity)
                .setTitle("연결 모델")
                .setSingleChoiceItems(labels, insights.usesEmbedding() ? 0 : 1, (dialog, which) -> {
                    insights.setUsesEmbedding(which == 0);
                    dialog.dismiss();
                })
                .show();
    }
}
