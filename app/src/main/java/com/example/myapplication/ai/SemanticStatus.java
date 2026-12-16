package com.example.myapplication.ai;

/** 기사끼리 잇는 엔진 상태. 보관함에 "연결 모델 : " 뒤에 붙여 보여 준다. */
public enum SemanticStatus {
    LOADING("준비 중"),
    READY("EmbeddingGemma 모델"),
    /** 설정에서 껐거나 임베딩 모델을 못 불러와서, 같은 키워드가 있는지로만 잇는다. */
    NOUNS_ONLY("없음 (키워드로 연결)"),
    /** 형태소 분석기도 못 불러와서 키워드를 통계로 뽑는다. */
    FAILED("없음 (키워드로 연결)");

    public final String label;

    SemanticStatus(String label) {
        this.label = label;
    }
}
