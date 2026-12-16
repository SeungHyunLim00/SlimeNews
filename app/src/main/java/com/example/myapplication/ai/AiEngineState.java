package com.example.myapplication.ai;

/** 요약 엔진 상태. 보관함에 "요약 모델 : " 뒤에 붙여 보여 준다. */
public enum AiEngineState {
    CHECKING("확인 중"),
    READY("Gemini Nano 모델"),
    DOWNLOADABLE("Gemini Nano 모델 (다운로드 필요)"),
    DOWNLOADING("Gemini Nano 모델 (내려받는 중)"),
    UNAVAILABLE("경량 키워드 모델");

    public final String label;

    AiEngineState(String label) {
        this.label = label;
    }
}
