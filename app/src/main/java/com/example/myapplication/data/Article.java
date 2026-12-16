package com.example.myapplication.data;

import java.util.List;

/**
 * 기사 한 편.
 *
 * @param shortTitle 버블 안에 들어갈 짧은 이름
 * @param paragraphs RSS가 준 짧은 요약. 본문은 저장하지 않고 읽을 때 언론사 페이지를 띄운다. 데모 기사만 본문이 들어 있다
 * @param keywords   RSS 태그와 TF-IDF로 뽑은 키워드
 * @param readAt     마지막으로 원문을 연 시각. 읽지 않았으면 0
 * @param pinnedAt   '버블에 추가'를 누른 시각. 안 눌렀으면 0. 하이라이트가 없어도 버블 지도에 나온다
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

    public Article withPublishedAt(long time) {
        return new Article(id, category, title, shortTitle, source, time, paragraphs, keywords,
                url, isRead, isDemo, readAt, pinnedAt);
    }
}
