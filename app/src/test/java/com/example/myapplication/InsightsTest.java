package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.ai.ArticleSemantics;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.ai.Noun;
import com.example.myapplication.ai.Vectors;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.HighlightColor;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.LinkRule;
import com.example.myapplication.data.MapPeriod;
import com.example.myapplication.data.Recommendation;
import com.example.myapplication.data.WeightedKeyword;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 버블 지도·추천 계산.
 * - 지도: 기간 안에 밑줄 친 기사(진한 버블) → '버블에 추가'한 기사
 * - 버블 제목: 기사 제목에서 (한 번 정한 제목이 있으면 그대로)
 * - 연결: 흔하지 않은 같은 단어가 있고 기사 벡터(제목 + 밑줄)도 비슷할 때. 벡터가 없으면 단어가 겹치는 정도
 */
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
        return compute(articles, highlights, Collections.emptyMap(), Collections.emptyMap(), period);
    }

    private static Insights compute(List<Article> articles, List<Highlight> highlights,
                                    Map<String, ArticleSemantics> semantics, Map<String, String> fixedLabels,
                                    MapPeriod period) {
        return Insights.compute(articles, highlights, semantics, Collections.emptyList(), fixedLabels,
                LinkRule.DEFAULT, CorpusIndex.EMPTY, period, NOW, KST);
    }

    private static ArticleSemantics sem(float[] vector, List<WeightedKeyword> keywords, List<Noun> nouns,
                                        String... titleWords) {
        List<WeightedKeyword> title = new ArrayList<>();
        for (String w : titleWords) title.add(new WeightedKeyword(w, 1f));
        return new ArticleSemantics("s", Vectors.normalize(vector), keywords, title, nouns);
    }

    private static List<Noun> nouns(String... words) {
        List<Noun> nouns = new ArrayList<>();
        for (String w : words) nouns.add(Noun.plain(w, 1));
        return nouns;
    }

    private static List<String> mapIds(Insights insights) {
        return insights.mapArticles().stream().map(Article::id).toList();
    }

    @Test
    public void bubblesLinkWhenBothWordsAndMeaningMatch() {
        List<Article> articles = Arrays.asList(
                article("rate", "기준금리 동결", NOW - 3 * HOUR),
                article("loan", "대출 이자 부담", NOW - 2 * HOUR),
                article("chip", "반도체 수출", NOW - HOUR),
                article("bank", "은행 실적", NOW - HOUR));
        List<Highlight> highlights = Arrays.asList(
                hl(1, "rate", "한국은행이 기준금리를 동결했다", NOW - 3 * HOUR),
                hl(2, "loan", "가계의 이자 부담이 커졌다", NOW - 2 * HOUR),
                hl(3, "chip", "반도체 수출이 늘었다", NOW - HOUR),
                hl(4, "bank", "은행 실적이 좋아졌다", NOW - HOUR));
        // chip은 rate와 같은 단어가 있지만 뜻이 멀고, bank는 뜻이 가깝지만 같은 단어가 없다
        Map<String, ArticleSemantics> semantics = new HashMap<>();
        semantics.put("rate", sem(new float[]{1f, 0.1f, 0f},
                Arrays.asList(new WeightedKeyword("기준금리", 1f), new WeightedKeyword("한국은행", 0.8f)),
                nouns("기준금리", "한국은행", "부담"), "기준금리", "동결"));
        semantics.put("loan", sem(new float[]{0.9f, 0.3f, 0f},
                Arrays.asList(new WeightedKeyword("이자", 1f), new WeightedKeyword("가계", 0.7f)),
                nouns("이자", "가계", "기준금리")));
        semantics.put("chip", sem(new float[]{0f, 0.2f, 1f},
                Arrays.asList(new WeightedKeyword("반도체", 1f), new WeightedKeyword("수출", 0.9f)),
                nouns("반도체", "수출", "한국은행")));
        semantics.put("bank", sem(new float[]{1f, 0.2f, 0f},
                Collections.singletonList(new WeightedKeyword("실적", 1f)), nouns("은행", "실적")));

        Insights insights = compute(articles, highlights, semantics, Collections.emptyMap(), MapPeriod.TODAY);

        // rate–loan 만 연결 (코사인 ≈ 0.98 → 가장 굵게), chip 과 bank 는 따로
        assertEquals(1, insights.mapRelations().size());
        assertEquals(3, insights.mapRelations().get(0).strength());
        assertEquals(Collections.singletonList("기준금리"), insights.mapRelations().get(0).shared());
        // 버블 제목 = 제목의 핵심 단어 (밑줄과 상관없이)
        assertEquals(KeywordEngine.shortLabel(Arrays.asList("기준금리", "동결")), insights.mapLabels().get("rate"));
        // 내 관심 키워드는 분석 결과에서
        assertTrue(insights.interestKeywords().stream().anyMatch(k -> k.word().equals("반도체")));
    }

    @Test
    public void linkLevelChangesHowManyBubblesJoin() {
        List<Article> articles = Arrays.asList(pinned("a", "가", NOW - HOUR), pinned("b", "나", NOW - HOUR));
        Map<String, List<Noun>> nouns = new HashMap<>();
        nouns.put("a", nouns("금리", "환율"));
        nouns.put("b", nouns("금리", "환율"));
        // 코사인 0.45: 기본값에서는 서로 가장 비슷한 짝이라 이어지고, 지수를 내리면 끊어진다
        Map<String, float[]> vectors = new HashMap<>();
        vectors.put("a", new float[]{1f, 0f});
        vectors.put("b", new float[]{0.45f, 0.893f});

        assertEquals(1, Insights.relations(articles, nouns, vectors, Collections.emptyList(),
                LinkRule.of(50), CorpusIndex.EMPTY).size());
        assertEquals(0, Insights.relations(articles, nouns, vectors, Collections.emptyList(),
                LinkRule.of(20), CorpusIndex.EMPTY).size());
        // 지수를 올리면 같은 짝이 더 세게 붙는다
        assertEquals(1, Insights.relations(articles, nouns, vectors, Collections.emptyList(),
                LinkRule.of(50), CorpusIndex.EMPTY).get(0).strength());
        assertEquals(2, Insights.relations(articles, nouns, vectors, Collections.emptyList(),
                LinkRule.of(100), CorpusIndex.EMPTY).get(0).strength());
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
                article("a", "기준금리 동결 결정", NOW - 5 * HOUR, "통화정책"),
                article("b", "주택담보대출 금리 상승", NOW - 4 * HOUR, "부동산"),
                article("c", "반도체 수출 호조", NOW - 3 * HOUR, "산업"),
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
        // 분석 전(벡터 없음)에는 같은 키워드로 잇는다: 밑줄 문장에 '기준금리'가 공통인 a-b 만
        assertEquals(1, insights.mapRelations().size());
        assertTrue(insights.mapRelations().get(0).shared().contains("기준금리"));
        // 버블 제목은 밑줄 문장이 아니라 기사 제목에서
        assertEquals(KeywordEngine.titleLabel("반도체 수출 호조", CorpusIndex.EMPTY), insights.mapLabels().get("c"));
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
    public void savedBubbleTitleIsKept() {
        List<Article> articles = Collections.singletonList(article("a", "환율 급등에 수입 물가 비상", NOW - HOUR));
        List<Highlight> highlights = Collections.singletonList(hl(1, "a", "환율이 오르자 수입 물가가 뛰었다", NOW - HOUR));
        Map<String, String> saved = Collections.singletonMap("a", "환율 급등");

        // 한 번 정해 저장한 제목(또는 사용자가 고친 제목)은 다시 계산하지 않는다
        assertEquals("환율 급등",
                compute(articles, highlights, Collections.emptyMap(), saved, MapPeriod.TODAY).mapLabels().get("a"));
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
