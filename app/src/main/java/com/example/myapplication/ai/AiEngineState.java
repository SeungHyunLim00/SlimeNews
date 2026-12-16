package com.example.myapplication.ai;

/** 요약 엔진 상태 (보관함·스크랩 화면에 표시) */
public enum AiEngineState {
    CHECKING("확인 중", "휴대폰 기기에서 온디바이스(Gemini Nano) 모델이 있는지 확인중"),
    READY("Gemini Nano", "기기 안의 Gemini Nano가 스크랩을 요약합니다. 데이터는 유출되지 않아요."),
    DOWNLOADABLE("Gemini Nano (다운로드 필요)", "처음 요약할 때 Gemini Nano를 내려받아요. 그동안은 경량 모델을 써요."),
    DOWNLOADING("Gemini Nano 내려받는 중", "다운로드가 끝날 때까지 경량 키워드 모델로 요약해요."),
    UNAVAILABLE("경량 키워드 모델", "이 기기는 Gemini Nano를 지원하지 않아 기기 안의 경량 모델로 요약합니다.");

    public final String label;
    public final String description;

    AiEngineState(String label, String description) {
        this.label = label;
        this.description = description;
    }
}
