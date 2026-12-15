package com.example.myapplication.ai;

/** 키워드·버블 연결에 쓰는 엔진 상태 (보관함·스크랩 화면 안내에 표시) */
public enum SemanticStatus {
    LOADING("키워드·버블 연결: AI 임베딩 모델 준비 중…"),
    READY("키워드·버블 연결: EmbeddingGemma + 형태소 분석 (기기 안)"),
    NOUNS_ONLY("키워드: 형태소 분석 (임베딩 모델을 불러오지 못해 연결은 키워드로)"),
    FAILED("키워드: 통계 방식 (분석기를 불러오지 못했어요)");

    public final String label;

    SemanticStatus(String label) {
        this.label = label;
    }
}
