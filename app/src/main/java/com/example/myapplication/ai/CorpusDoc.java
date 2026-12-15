package com.example.myapplication.ai;

import java.util.List;

/** IDF 계산용 문서 하나 (본문 + 이미 알고 있는 키워드) */
public record CorpusDoc(String text, List<String> keywords) {
}
