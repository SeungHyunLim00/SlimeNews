package com.example.myapplication.data;

import java.util.List;

/**
 * 기사 한 편.
 *
 * @param shortTitle 관계 맵 버블 안에 들어갈 짧은 라벨
 * @param paragraphs RSS 가 준 짧은 요약문(리스트 미리보기·키워드 계산용).
 *                   본문은 저장하지 않고, 읽을 때는 언론사 원문 페이지를 그대로 띄운다. 데모 기사만 본문 전체를 갖는다.
 * @param keywords   RSS 태그 + 온디바이스 TF-IDF로 뽑은 기사 키워드 (추천에 사용)
 * @param readAt     마지막으로 원문을 연 시각 (0 = 읽지 않음)
 * @param pinnedAt   원문 화면에서 '버블에 추가'를 누른 시각 (0 = 안 누름). 하이라이트가 없어도 버블 지도에 나온다
 */
public record Article(
        String id,
        Category category,
        String title,
        String shortTitle,
        String source,
        long publishedAt,
        List<String> paragraphs,
        List<String> keywords,
        String url,
        boolean isRead,
        boolean isDemo,
        long readAt,
        long pinnedAt) {

    /** 리스트에 보여줄 요약 (첫 문단) */
    public String summary() {
        return paragraphs.isEmpty() ? "" : paragraphs.get(0);
    }

    /** 제목 + 모든 문단 (키워드 검색용) */
    public String fullText() {
        return title + " " + String.join(" ", paragraphs);
    }

    public Article withKeywords(List<String> newKeywords) {
        return new Article(id, category, title, shortTitle, source, publishedAt, paragraphs, newKeywords,
                url, isRead, isDemo, readAt, pinnedAt);
    }

    public Article withPublishedAt(long time) {
        return new Article(id, category, title, shortTitle, source, time, paragraphs, keywords,
                url, isRead, isDemo, readAt, pinnedAt);
    }
}
