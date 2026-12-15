package com.example.myapplication.ai;

/** 글 → 뜻을 담은 숫자 벡터 (길이 1로 정규화된 값을 돌려준다) */
public interface TextEmbedder {

    /** 문서(하이라이트 문장)용 앞말 (EmbeddingGemma 모델 카드의 형식) */
    String DOCUMENT_PREFIX = "title: none | text: ";
    /** 검색어(후보 단어)용 앞말 */
    String QUERY_PREFIX = "task: search result | query: ";

    float[] embed(String text) throws Exception;
}
