package com.example.myapplication.data.remote;

import com.example.myapplication.data.Category;

import java.util.List;

/**
 * 피드에서 막 파싱한 기사 (키워드 계산 전).
 *
 * @param summary 리스트 미리보기용 짧은 요약 (최대 약 300자)
 * @param tags    RSS &lt;category&gt; 태그 (SBS 는 편집자가 붙인 키워드)
 */
public record RawArticle(
        String id,
        Category category,
        String title,
        String source,
        String url,
        long publishedAt,
        String summary,
        List<String> tags) {
}
