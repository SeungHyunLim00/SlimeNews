package com.example.myapplication.data;

import java.util.List;

/** 한 기사의 하이라이트 요약 */
public record ScrapSummary(
        String articleId,
        String headline,
        List<String> keySentences,
        List<WeightedKeyword> keywords,
        SummaryEngine engine) {
}
