package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.HighlightColor;
import com.example.myapplication.data.ScrapExport;
import com.example.myapplication.data.ScrapGroup;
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

/** 하이라이트 내보내기: 메신저용 글과 보관함 마크다운 */
public class ScrapExportTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 2026-12-16 00:30 KST (UTC 로는 아직 15일) */
    private static final long NOW = ZonedDateTime.of(2026, 12, 16, 0, 30, 0, 0, KST).toInstant().toEpochMilli();
    private static final String BODY = "내보내면 안 되는 본문";

    private static Article article(String id, String title, String url) {
        return new Article(id, Category.ECONOMY, title, title, "가상일보", NOW,
                Arrays.asList(BODY, BODY + " 둘째 문단"), Collections.singletonList("RSS태그"), url,
                true, false, NOW, 0L);
    }

    private static Highlight hl(long id, String articleId, String text, long time) {
        return new Highlight(id, articleId, text, "", "", HighlightColor.YELLOW, time);
    }

    private static ScrapSummary summary(String articleId, String headline, String... words) {
        List<WeightedKeyword> keywords = new java.util.ArrayList<>();
        for (String w : words) keywords.add(new WeightedKeyword(w, 1f));
        return new ScrapSummary(articleId, headline, Collections.singletonList("핵심"), keywords, SummaryEngine.GEMINI_NANO);
    }

    private static ScrapExport.Entry entry(Article a, ScrapSummary s, String... texts) {
        List<Highlight> list = new java.util.ArrayList<>();
        for (String t : texts) list.add(hl(list.size() + 1, a.id(), t, NOW + list.size()));
        return new ScrapExport.Entry(a, list, s);
    }

    @Test
    public void articleBlock() {
        String md = ScrapExport.articleMarkdown(entry(article("a", "Title", "https://e.com/1"),
                summary("a", "한 줄 요약", "수출", "반도체"), "first", "second"), KST);
        assertEquals("""
                ## Title

                - 가상일보 · 경제 · 2026-12-16
                - 원문: https://e.com/1

                > first

                [원문에서 이 문장 보기](https://e.com/1#:~:text=first)

                > second

                [원문에서 이 문장 보기](https://e.com/1#:~:text=second)

                **AI 요약 (Gemini Nano):** 한 줄 요약

                **키워드:** 수출, 반도체
                """, md);
    }

    @Test
    public void shareTextIsPlainAndSigned() {
        String text = ScrapExport.shareText(entry(article("a", "Title", "https://e.com/1"),
                summary("a", "한 줄 요약", "수출"), "first *별*", "둘째 문장"), KST);
        assertEquals("""
                Title
                가상일보 · 경제 · 2026-12-16

                • first *별*
                • 둘째 문장

                AI 요약 (Gemini Nano): 한 줄 요약
                키워드: 수출

                원문에서 밑줄 친 곳 보기
                https://e.com/1#:~:text=first%20%2A별%2A&text=둘째%20문장

                — SlimeNews 에서 밑줄 친 문장""", text);
    }

    @Test
    public void shareLinkStaysShortWithManyHighlights() {
        String[] many = new String[40];
        for (int i = 0; i < many.length; i++) many[i] = "문장" + i + " 가나다라 마바사아 자차카타 파하";
        String text = ScrapExport.shareText(entry(article("a", "t", "https://e.com/1"), null, many), KST);
        assertTrue(text.contains("• 문장39 "));
        for (String line : text.split("\n")) {
            if (line.startsWith("https://")) assertTrue("" + line.length(), line.length() < 700);
        }
    }

    @Test
    public void neverExportsArticleBody() {
        ScrapExport.Entry e = entry(article("a", "제목", "https://e.com/1"), summary("a", "요약", "단어"), "칠한 문장");
        assertFalse(ScrapExport.shareText(e, KST).contains(BODY));
        assertFalse(ScrapExport.archiveMarkdown(Collections.singletonList(e), NOW, KST).contains(BODY));
    }

    @Test
    public void leavesOutMissingUrlAndSummary() {
        ScrapExport.Entry e = entry(article("demo", "데모", ""), null, "문장");
        assertEquals("""
                ## 데모

                - 가상일보 · 경제 · 2026-12-16

                > 문장
                """, ScrapExport.articleMarkdown(e, KST));
        String text = ScrapExport.shareText(e, KST);
        assertFalse(text.contains("원문"));
        assertFalse(text.contains("AI 요약"));
        // 요약은 있는데 키워드가 없으면 키워드 줄만 뺀다
        assertFalse(ScrapExport.shareText(entry(article("a", "t", ""), summary("a", "요약"), "x"), KST).contains("키워드"));
    }

    @Test
    public void escapesMarkdownSymbols() {
        String md = ScrapExport.articleMarkdown(entry(article("a", "[속보] 3~5월 [표](x)", "https://e.com/a_(b)"), null,
                "# 제목\n아님", "1. 목록 아님", "- 목록 아님", "a_b *c* <d>", "2026년 전망"), KST);
        assertTrue(md, md.startsWith("## [속보] 3\\~5월 [표\\](x)\n"));
        assertTrue(md, md.contains("\n> \\# 제목 아님\n"));
        assertTrue(md, md.contains("\n> 1\\. 목록 아님\n"));
        assertTrue(md, md.contains("\n> \\- 목록 아님\n"));
        assertTrue(md, md.contains("\n> a\\_b \\*c\\* \\<d>\n"));
        assertTrue(md, md.contains("\n> 2026년 전망\n"));
        assertTrue(md, md.contains("](https://e.com/a_%28b%29#:~:text="));
    }

    @Test
    public void archiveHeaderAndFileName() {
        String md = ScrapExport.archiveMarkdown(Arrays.asList(
                entry(article("a", "첫째", ""), null, "1", "2"),
                entry(article("b", "둘째", ""), null, "3")), NOW, KST);
        assertTrue(md, md.startsWith("""
                # SlimeNews 보관함

                - 내보낸 날짜: 2026-12-16
                - 기사 2개 · 하이라이트 3개

                ## 첫째
                """));
        assertTrue(md.indexOf("## 첫째") < md.indexOf("## 둘째"));
        assertEquals("SlimeNews_보관함_2026-12-16.md", ScrapExport.fileName(NOW, KST));
    }

    @Test
    public void groupsMostRecentlyHighlightedArticleFirst() {
        Map<String, Article> articles = new HashMap<>();
        articles.put("a", article("a", "A", ""));
        articles.put("b", article("b", "B", ""));
        List<ScrapGroup> groups = ScrapGroup.of(Arrays.asList(
                hl(1, "a", "a1", 10), hl(2, "b", "b1", 20), hl(3, "gone", "x", 25), hl(4, "a", "a2", 30)), articles::get);
        assertEquals(2, groups.size()); // 지워진 기사는 건너뛴다
        assertEquals("a", groups.get(0).article().id());
        assertEquals(30, groups.get(0).latest());
        assertEquals("a1", groups.get(0).highlights().get(0).text()); // 안에서는 칠한 순서대로
        assertEquals("a2", groups.get(0).highlights().get(1).text());
        assertEquals("b", groups.get(1).article().id());
    }
}
