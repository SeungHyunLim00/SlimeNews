package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.HighlightColor;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.MapPeriod;
import com.example.myapplication.data.Recommendation;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.SummaryEngine;
import com.example.myapplication.data.WeightedKeyword;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 버블 지도: 기간 안에 읽은 기사만 (밑줄 친 기사 = 진한 버블, 읽기만 한 기사 = 흐린 버블) */
public class InsightsTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 2026-12-16 (수) 15:00 KST */
    private static final long NOW = ZonedDateTime.of(2026, 12, 16, 15, 0, 0, 0, KST).toInstant().toEpochMilli();
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    private static Article article(String id, String title, long readAt, String... rssKeywords) {
        return new Article(id, Category.ECONOMY, title, title, "t", NOW - DAY,
                Collections.singletonList(title), Arrays.asList(rssKeywords), "", readAt > 0, false, readAt, 0L);
    }

    /** 하이라이트 없이 원문 화면에서 '버블에 추가'한 기사 */
    private static Article pinned(String id, String title, long pinnedAt, String... rssKeywords) {
        return new Article(id, Category.ECONOMY, title, title, "t", NOW - DAY,
                Collections.singletonList(title), Arrays.asList(rssKeywords), "", true, false, pinnedAt, pinnedAt);
    }

    private static Highlight hl(long id, String articleId, String text, long time) {
        return new Highlight(id, articleId, text, "", "", HighlightColor.YELLOW, time);
    }

    private static Insights compute(List<Article> articles, List<Highlight> highlights, MapPeriod period) {
        return compute(articles, highlights, Collections.emptyMap(), period);
    }

    private static Insights compute(List<Article> articles, List<Highlight> highlights,
                                    Map<String, ScrapSummary> summaries, MapPeriod period) {
        return Insights.compute(articles, highlights, summaries, Collections.emptyMap(),
                CorpusIndex.EMPTY, period, NOW, KST);
    }

    private static float[] unit(float... v) {
        return com.example.myapplication.ai.Vectors.normalize(v);
    }

    @Test
    public void bubblesLinkByMeaningWhenVectorsExist() {
        List<Article> articles = Arrays.asList(
                article("rate", "기준금리 동결", NOW - 3 * HOUR),
                article("loan", "대출 이자 부담", NOW - 2 * HOUR),
                article("chip", "반도체 수출", NOW - HOUR));
        // 글자는 안 겹치지만(기준금리 / 이자) 뜻이 가까운 두 기사
        List<Highlight> highlights = Arrays.asList(
                hl(1, "rate", "한국은행이 기준금리를 동결했다", NOW - 3 * HOUR),
                hl(2, "loan", "가계의 이자 부담이 커졌다", NOW - 2 * HOUR),
                hl(3, "chip", "반도체 수출이 늘었다", NOW - HOUR));
        Map<String, com.example.myapplication.ai.ArticleSemantics> sem = new HashMap<>();
        sem.put("rate", new com.example.myapplication.ai.ArticleSemantics("s", unit(1f, 0.1f, 0f),
                Arrays.asList(new WeightedKeyword("기준금리", 1f), new WeightedKeyword("한국은행", 0.8f))));
        sem.put("loan", new com.example.myapplication.ai.ArticleSemantics("s", unit(0.9f, 0.3f, 0f),
                Arrays.asList(new WeightedKeyword("이자", 1f), new WeightedKeyword("가계", 0.7f))));
        sem.put("chip", new com.example.myapplication.ai.ArticleSemantics("s", unit(0f, 0.2f, 1f),
                Arrays.asList(new WeightedKeyword("반도체", 1f), new WeightedKeyword("수출", 0.9f))));

        Insights insights = Insights.compute(articles, highlights, Collections.emptyMap(), sem,
                CorpusIndex.EMPTY, MapPeriod.TODAY, NOW, KST);

        // rate–loan 만 연결 (코사인 ≈ 0.96 → 가장 굵게), chip 은 따로
        assertEquals(1, insights.mapRelations().size());
        assertEquals(3, insights.mapRelations().get(0).strength());
        assertTrue(insights.mapRelations().get(0).shared().isEmpty());
        // 버블 제목 = 분석한 핵심 단어 두 개 (밑줄 문장에 나온 순서)
        assertEquals("한국은행\n기준금리", insights.mapLabels().get("rate"));
        // 내 관심 키워드도 분석 결과에서
        assertTrue(insights.interestKeywords().stream().anyMatch(k -> k.word().equals("반도체")));
    }

    private static List<String> mapIds(Insights insights) {
        return insights.mapArticles().stream().map(Article::id).toList();
    }

    @Test
    public void periodStartsAtMidnightAndMonday() {
        assertEquals(ZonedDateTime.of(2026, 12, 16, 0, 0, 0, 0, KST).toInstant().toEpochMilli(),
                MapPeriod.TODAY.startMillis(NOW, KST));
        assertEquals(ZonedDateTime.of(2026, 12, 14, 0, 0, 0, 0, KST).toInstant().toEpochMilli(), // 월요일
                MapPeriod.WEEK.startMillis(NOW, KST));
    }

    @Test
    public void mapShowsHighlightedThenPinnedArticles() {
        List<Article> articles = Arrays.asList(
                // RSS 키워드는 모두 '경제'로 같지만, 밑줄 친 기사의 관계는 밑줄 친 문장으로만 정한다
                article("a", "기준금리 동결 결정", NOW - 5 * HOUR, "경제"),
                article("b", "주택담보대출 금리 상승", NOW - 4 * HOUR, "경제"),
                article("c", "반도체 수출 호조", NOW - 3 * HOUR, "경제"),
                pinned("p", "버블에 추가한 기사", NOW - 2 * HOUR, "날씨"),
                article("r", "읽기만 한 기사", NOW - 1 * HOUR, "날씨"),
                article("u", "읽지 않은 기사", 0L, "경제"));
        List<Highlight> highlights = Arrays.asList(
                hl(1, "a", "한국은행이 기준금리를 동결했다", NOW - 5 * HOUR),
                hl(2, "b", "주택담보대출 기준금리 인상 우려", NOW - 4 * HOUR),
                hl(3, "c", "반도체 수출이 늘었다", NOW - 3 * HOUR));

        Insights insights = compute(articles, highlights, MapPeriod.TODAY);

        // 밑줄 친 기사(최근 순) → '버블에 추가'한 기사. 읽기만 한 r 과 읽지 않은 u 는 없다
        assertEquals(Arrays.asList("c", "b", "a", "p"), mapIds(insights));
        // 밑줄 친 문장에 '기준금리'가 공통인 a-b 만 연결된다
        assertEquals(1, insights.mapRelations().size());
        assertTrue(insights.mapRelations().get(0).shared().contains("기준금리"));
        // 밑줄 친 기사의 제목은 밑줄 친 문장에서
        for (String line : insights.mapLabels().get("c").split("\n")) {
            assertTrue("반도체 수출이 늘었다".contains(line));
        }
    }

    @Test
    public void periodFilterKeepsOnlyThisWeekOrToday() {
        List<Article> articles = Arrays.asList(
                pinned("today", "오늘 추가한 기사", NOW - 2 * HOUR),
                pinned("monday", "월요일에 추가한 기사", NOW - 2 * DAY),
                pinned("lastweek", "지난주에 추가한 기사", NOW - 6 * DAY));
        // 지난주에 읽은 기사라도 오늘 밑줄을 쳤다면 오늘 버블에 나온다
        List<Highlight> highlights = Collections.singletonList(hl(1, "lastweek", "오늘 다시 열어 밑줄", NOW - HOUR));

        assertEquals(Arrays.asList("lastweek", "today"), mapIds(compute(articles, highlights, MapPeriod.TODAY)));
        assertEquals(Arrays.asList("lastweek", "today", "monday"),
                mapIds(compute(articles, highlights, MapPeriod.WEEK)));
        assertTrue(compute(articles.subList(2, 3), Collections.emptyList(), MapPeriod.WEEK).mapArticles().isEmpty());
    }

    @Test
    public void bubbleTitleComesFromAutoSummary() {
        List<Article> articles = Collections.singletonList(article("a", "기사", NOW - HOUR));
        List<Highlight> highlights = Collections.singletonList(
                hl(1, "a", "환율이 오르자 수입 물가가 뛰었다", NOW - HOUR));
        Map<String, ScrapSummary> summaries = new HashMap<>();
        summaries.put("a", new ScrapSummary("a", "요약", Collections.emptyList(),
                Arrays.asList(new WeightedKeyword("수입 물가", 1f), new WeightedKeyword("환율", 0.8f)),
                SummaryEngine.GEMINI_NANO));

        // 요약 키워드 두 개를 밑줄 문장에 나온 순서대로
        assertEquals("환율\n수입 물가", compute(articles, highlights, summaries, MapPeriod.TODAY).mapLabels().get("a"));
    }

    @Test
    public void recommendationsSkipArticlesAlreadyRead() {
        List<Article> articles = Arrays.asList(
                article("scrap", "금리 기사", NOW - HOUR, "금리"),
                article("readOnly", "금리 칼럼", NOW - HOUR, "금리"),
                article("fresh", "금리 전망", 0L, "금리"));
        List<Highlight> highlights = Collections.singletonList(hl(1, "scrap", "금리가 오른다", NOW - HOUR));

        List<Recommendation> recs = compute(articles, highlights, MapPeriod.TODAY).recommendations();
        assertEquals(1, recs.size());
        assertEquals("fresh", recs.get(0).article().id());
        assertFalse(recs.get(0).matchedKeywords().isEmpty());
    }
}
