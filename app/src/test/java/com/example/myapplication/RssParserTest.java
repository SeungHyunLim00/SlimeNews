package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.ai.CorpusDoc;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.Relation;
import com.example.myapplication.data.remote.FeedConfig;
import com.example.myapplication.data.remote.RawArticle;
import com.example.myapplication.data.remote.RssDates;
import com.example.myapplication.data.remote.RssParser;
import com.example.myapplication.data.remote.RssText;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** SBS·조선일보 RSS 와 같은 구조의 가상 피드로 파서·키워드 엔진을 검증한다 (문장은 모두 지어낸 것). */
public class RssParserTest {

    private final FeedConfig feed = new FeedConfig("https://example.com/rss", Category.ECONOMY, "테스트 뉴스");

    private final String xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/">
              <channel>
                <title>경제 - 테스트</title>
                <item>
                  <title><![CDATA[반도체 수출 늘자 환율 안정…항만 물류도 활기]]></title>
                  <link><![CDATA[https://example.com/news/1]]></link>
                  <guid isPermaLink="true">https://example.com/news/1</guid>
                  <pubDate>Fri, 4 Dec 2026 12:53:00 +0900</pubDate>
                  <category><![CDATA[반도체]]></category>
                  <category><![CDATA[환율]]></category>
                  <description><![CDATA[반도체 수출이 석 달 연속 늘면서 환율이 안정을 찾고 있습니다.]]></description>
                  <content:encoded><![CDATA[
                    <p>ⓒ 테스트 : 무단복제 및 재배포 금지</p>
                    <p class='change'> 반도체 수출이 석 달 연속 늘면서 원·달러 환율이 안정을 찾고 있습니다.</p>
                    <p class='change'> 항만 물동량도 함께 늘어 물류 업계에 활기가 돌고 있습니다.</p>
                  ]]></content:encoded>
                </item>
                <item>
                  <title>요약에 사진 캡션이 섞인 기사</title>
                  <link>https://example.com/news/2</link>
                  <pubDate>Fri, 4 Dec 2026 11:00:00 +0900</pubDate>
                  <description><![CDATA[<img src='x.jpg'>▲ 캡션 본문 첫 문장입니다. 두 번째 문장입니다.]]></description>
                </item>
                <item>
                  <title>요약이 본문 칸에만 있는 기사</title>
                  <link>https://example.com/news/3</link>
                  <content:encoded><![CDATA[<p>짧은 미리보기 문장입니다.</p>]]></content:encoded>
                </item>
                <item>
                  <title>제목만 있는 기사</title>
                  <link>https://example.com/news/4</link>
                </item>
              </channel>
            </rss>
            """;

    private CorpusIndex indexOf(List<RawArticle> raw) {
        List<CorpusDoc> docs = new ArrayList<>();
        for (RawArticle a : raw) docs.add(new CorpusDoc(a.title() + " " + a.summary(), a.tags()));
        return CorpusIndex.build(docs);
    }

    @Test
    public void keepsOnlyShortSummaryNotBody() {
        List<RawArticle> items = RssParser.parse(xml, feed);
        assertEquals(4, items.size());

        RawArticle first = items.get(0);
        assertEquals("https://example.com/news/1", first.id());
        assertEquals("반도체 수출 늘자 환율 안정…항만 물류도 활기", first.title());
        assertEquals(Arrays.asList("반도체", "환율"), first.tags());
        // description 이 있으면 그것만 쓰고, content:encoded 의 본문은 저장하지 않는다
        assertEquals("반도체 수출이 석 달 연속 늘면서 환율이 안정을 찾고 있습니다.", first.summary());
        assertFalse(first.summary().contains("항만 물동량"));
        // 2026-12-04T12:53:00+09:00
        assertEquals(1796356380000L, first.publishedAt());

        assertEquals("캡션 본문 첫 문장입니다. 두 번째 문장입니다.", items.get(1).summary());
        assertEquals("짧은 미리보기 문장입니다.", items.get(2).summary());
        assertEquals("", items.get(3).summary());
    }

    @Test
    public void skipsArticlesWithoutKoreanTitle() {
        String mixed = """
                <rss version="2.0"><channel>
                  <item><title>【社説】テスト用の見出し</title><link>https://example.com/jp/opinion-jp/1</link></item>
                  <item><title>English only title</title><link>https://example.com/en/2</link></item>
                  <item><title>[사설] 테스트용 AI 제목</title><link>https://example.com/opinion/3</link></item>
                </channel></rss>
                """;
        List<RawArticle> articles = RssParser.parse(mixed, new FeedConfig("https://example.com/rss", null, "테스트 뉴스"));

        assertEquals(1, articles.size());
        assertEquals("[사설] 테스트용 AI 제목", articles.get(0).title());
        assertEquals(Category.OPINION, articles.get(0).category());
    }

    @Test
    public void shortensLongSummaryAtSentence() {
        String s = RssText.shorten("가나다라마바사 문장입니다. ".repeat(40));
        assertTrue(s.length() <= 301);
        assertTrue(s.endsWith("."));
    }

    @Test
    public void parsesVariousDateFormats() {
        long expected = 1796356380000L; // 2026-12-04T12:53:00+09:00
        assertEquals(expected, RssDates.parse("Fri, 4 Dec 2026 12:53:00 +0900"));
        assertEquals(expected, RssDates.parse("Fri,04 Dec 2026 12:53:00 +0900"));
        assertEquals(expected, RssDates.parse("Fri, 04 Dec 2026 03:53:00 +0000"));
        assertEquals(expected, RssDates.parse("2026-12-04T12:53:00+09:00"));
        assertEquals(expected, RssDates.parse("2026-12-04 12:53:00"));
    }

    @Test
    public void infersCategoryFromUrlOrTags() {
        List<String> none = Collections.emptyList();
        assertEquals(Category.SOCIETY, Category.infer("https://www.chosun.com/national/incident/2026/12/14/X/", none));
        assertEquals(Category.ECONOMY, Category.infer("https://www.donga.com/news/Economy/article/all/20261214/1/1", none));
        assertEquals(Category.WORLD, Category.infer("https://www.khan.co.kr/article/1", Collections.singletonList("미국·중남미")));
        assertEquals(Category.POLITICS, Category.infer("https://www.khan.co.kr/article/2", Collections.singletonList("정치일반")));
        assertEquals(Category.GENERAL, Category.infer("https://www.segye.com/newsView/20261214513469", none));
    }

    @Test
    public void keywordsPreferTagsThenTfIdf() {
        List<RawArticle> raw = RssParser.parse(xml, feed);
        CorpusIndex index = indexOf(raw);
        RawArticle first = raw.get(0);
        List<String> keywords = KeywordEngine.keywordsFor(
                first.title(), Collections.singletonList(first.summary()), first.tags(), index);

        assertEquals(Arrays.asList("반도체", "환율"), keywords.subList(0, 2));
        assertTrue(keywords.size() > 2);
        // 조사·어미가 붙은 형태나 불용어는 키워드가 되지 않는다
        for (String k : keywords) {
            assertFalse(k.endsWith("습니다") || k.equals("함께"));
        }
    }

    @Test
    public void readsBodyTextOutsideParagraphTags() {
        String html = """
                <!-- tracking Pixel -->ⓒ 테스트 / RSS 피드는 개인 리더 이용 목적으로 허용 되어 있습니다.<img src="t.gif">
                <p><a href="x">▶ 앱 다운로드</a></p>
                <p>ⓒ 테스트 : 무단복제 및 재배포 금지</p>
                해안가에 <b>눈</b>이 내리고 있습니다.<br><br>내일까지 이어질 전망입니다.
                <iframe src="player"></iframe><p><a href="y">▶ 영상 시청</a></p>""";
        assertEquals(
                Arrays.asList("해안가에 눈이 내리고 있습니다.", "내일까지 이어질 전망입니다."),
                RssText.paragraphs(html, true));
    }

    @Test
    public void genericSectionTagsAreNotKeywords() {
        List<String> tags = Arrays.asList("SBS 뉴스", "POLITICS", "정치", "일반기사", "주영진의 뉴스브리핑", "사회 일반", "국회", "김정은");
        List<String> keywords = KeywordEngine.keywordsFor(
                "국회 본회의 열려", Collections.singletonList("국회 본회의가 열렸습니다."), tags, CorpusIndex.EMPTY);
        assertEquals(Arrays.asList("국회", "김정은"), keywords.subList(0, 2));
        for (String k : keywords) assertFalse(KeywordEngine.isGenericTag(k));
    }

    /** 버블 제목은 기사 제목을 줄인 말: [속보] 같은 말머리는 빼고, 제목에 있는 단어만 쓴다 */
    @Test
    public void bubbleLabelComesFromTitle() {
        CorpusIndex index = indexOf(RssParser.parse(xml, feed));
        String title = "[속보] 반도체 수출 늘자 환율 안정…항만 물류도 활기";

        String label = KeywordEngine.titleLabel(title, index);
        assertFalse(label.isEmpty());
        assertFalse(label.contains("속보"));
        for (String word : label.split("\\s+")) assertTrue(title.contains(word));
    }

    private static Article article(String id, String... keywords) {
        return new Article(id, Category.ECONOMY, id, id, "t", 0L,
                Collections.singletonList(id), Arrays.asList(keywords), "", false, false, 0L, 0L);
    }

    @Test
    public void relatedArticlesShareKeywords() {
        List<Relation> relations = KeywordEngine.relations(Arrays.asList(
                article("a", "반도체", "환율"),
                article("b", "환율", "금리"),
                article("c", "날씨")));
        assertEquals(1, relations.size());
        assertEquals(Collections.singletonList("환율"), relations.get(0).shared());
    }
}
