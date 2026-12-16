package com.example.myapplication.ai;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.myapplication.data.LinkRule;
import com.example.myapplication.data.SummaryEngine;

/** 설정 탭의 AI 항목을 SharedPreferences에 보관한다. 바꾼 값을 실제로 적용하는 일은 InsightsViewModel이 한다. */
public final class AiSettings {

    private static final String PREFS = "ai_settings";
    private static final String KEY_SUMMARY_ENGINE = "summary_engine";
    private static final String KEY_EMBEDDING = "use_embedding";
    private static final String KEY_LINK_LEVEL = "link_level";

    private final SharedPreferences prefs;

    public AiSettings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 요약 모델. Gemini Nano를 골랐어도 지원하지 않는 기기에서는 경량 모델이 요약한다. */
    public SummaryEngine summaryEngine() {
        return SummaryEngine.fromName(prefs.getString(KEY_SUMMARY_ENGINE, SummaryEngine.GEMINI_NANO.name()));
    }

    public void setSummaryEngine(SummaryEngine engine) {
        prefs.edit().putString(KEY_SUMMARY_ENGINE, engine.name()).apply();
    }

    /** 연결 모델로 EmbeddingGemma를 쓸지. 끄면 같은 키워드가 있는지로만 잇는다. */
    public boolean usesEmbedding() {
        return prefs.getBoolean(KEY_EMBEDDING, true);
    }

    public void setUsesEmbedding(boolean on) {
        prefs.edit().putBoolean(KEY_EMBEDDING, on).apply();
    }

    /** 슬라임 연결성 지수. {@link LinkRule#of}에 넣는다. */
    public int linkLevel() {
        return prefs.getInt(KEY_LINK_LEVEL, LinkRule.DEFAULT_LEVEL);
    }

    public void setLinkLevel(int level) {
        prefs.edit().putInt(KEY_LINK_LEVEL, level).apply();
    }
}
