package com.example.myapplication.data;

/** 요약을 만든 엔진 */
public enum SummaryEngine {
    GEMINI_NANO("Gemini Nano"),
    LIGHTWEIGHT("경량 키워드 모델");

    public final String label;

    SummaryEngine(String label) {
        this.label = label;
    }

    public static SummaryEngine fromName(String name) {
        for (SummaryEngine e : values()) {
            if (e.name().equals(name)) return e;
        }
        return LIGHTWEIGHT;
    }
}
