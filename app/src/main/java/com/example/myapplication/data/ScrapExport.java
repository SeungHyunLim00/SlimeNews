package com.example.myapplication.data;

import com.example.myapplication.util.TextFragments;
import com.example.myapplication.util.Texts;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 하이라이트를 다른 앱으로 내보낼 글 만들기 (안드로이드에 의존하지 않는다).
 *
 * 저작권: 기사 본문은 내보내지 않는다. 내보내는 것은 칠한 문장 + 제목·언론사·날짜·원문 링크 + AI 요약·키워드뿐이다.
 * (Article.paragraphs 는 RSS 요약문이지만 이것도 넣지 않는다)
 */
public final class ScrapExport {
    private ScrapExport() {
    }

    private static final String SIGNATURE = "— SlimeNews 에서 밑줄 친 문장";

    /**
     * 내보낼 기사 하나.
     *
     * @param highlights 칠한 순서대로
     * @param summary    아직 없으면 null (요약 줄을 뺀다)
     */
    public record Entry(Article article, List<Highlight> highlights, ScrapSummary summary) {
    }

    // ───────────── 메신저용 글 (기사 하나) ─────────────

    /** 링크의 문장 표시 부분이 이보다 길어지면 나머지 문장은 링크에서 뺀다 (글에는 모두 들어간다) */
    private static final int MAX_FRAGMENT = 500;

    /**
     * 메신저에서 그대로 읽히도록 마크다운 기호 없이.
     * 링크는 하나만: 원문을 열면 칠한 문장이 모두 표시된다.
     */
    public static String shareText(Entry entry, ZoneId zone) {
        Article a = entry.article();
        StringBuilder out = new StringBuilder();
        out.append(Texts.collapseSpaces(a.title())).append('\n');
        out.append(meta(a, zone)).append("\n\n");
        for (Highlight h : entry.highlights()) {
            out.append("• ").append(Texts.collapseSpaces(h.text())).append('\n');
        }

        ScrapSummary s = entry.summary();
        if (s != null) {
            out.append("\nAI 요약 (").append(s.engine().label).append("): ")
                    .append(Texts.collapseSpaces(s.headline())).append('\n');
            String keywords = keywords(s);
            if (!keywords.isEmpty()) out.append("키워드: ").append(keywords).append('\n');
        }

        String link = linkToAll(a, entry.highlights());
        if (!link.isEmpty()) out.append("\n원문에서 밑줄 친 곳 보기\n").append(link).append('\n');
        return out.append('\n').append(SIGNATURE).toString();
    }

    /** 칠한 문장을 모두 표시하는 링크 하나 */
    private static String linkToAll(Article a, List<Highlight> highlights) {
        List<String> directives = new ArrayList<>();
        int length = 0;
        for (Highlight h : highlights) {
            String d = TextFragments.shortDirective(h.text(), h.prefix(), h.suffix());
            if (d.isEmpty()) continue;
            length += d.length();
            if (!directives.isEmpty() && length > MAX_FRAGMENT) break;
            directives.add(d);
        }
        return TextFragments.attach(a.url(), directives);
    }

    // ───────────── 마크다운 파일 (보관함 전체) ─────────────

    /** 예: SlimeNews_보관함_2026-12-16.md */
    public static String fileName(long now, ZoneId zone) {
        return "SlimeNews_보관함_" + date(now, zone) + ".md";
    }

    /** entries 순서 그대로 쓴다 (보관함 화면과 같은 순서로 넘길 것) */
    public static String archiveMarkdown(List<Entry> entries, long now, ZoneId zone) {
        int highlights = 0;
        for (Entry e : entries) highlights += e.highlights().size();

        StringBuilder out = new StringBuilder("# SlimeNews 보관함\n\n");
        out.append("- 내보낸 날짜: ").append(date(now, zone)).append('\n');
        out.append("- 기사 ").append(entries.size()).append("개 · 하이라이트 ").append(highlights).append("개\n");
        for (Entry e : entries) out.append('\n').append(articleMarkdown(e, zone));
        return out.toString();
    }

    /** 기사 하나의 마크다운 블록 */
    public static String articleMarkdown(Entry entry, ZoneId zone) {
        return heading(entry.article()) + body(entry, zone);
    }

    /** "## 제목" 줄 */
    public static String heading(Article a) {
        return "## " + escape(a.title()) + "\n\n";
    }

    /** 제목을 뺀 나머지 (노션은 제목을 페이지 제목으로 쓴다) */
    public static String body(Entry entry, ZoneId zone) {
        Article a = entry.article();
        StringBuilder out = new StringBuilder();
        out.append("- ").append(escape(meta(a, zone))).append('\n');
        if (!Texts.isBlank(a.url())) out.append("- 원문: ").append(linkTarget(a.url())).append('\n');

        for (Highlight h : entry.highlights()) {
            out.append('\n').append(quote(a, h));
        }

        ScrapSummary s = entry.summary();
        if (s != null) {
            out.append("\n**AI 요약 (").append(s.engine().label).append("):** ").append(escape(s.headline())).append('\n');
            String keywords = keywords(s);
            if (!keywords.isEmpty()) out.append("\n**키워드:** ").append(escape(keywords)).append('\n');
        }
        return out.toString();
    }

    /** 칠한 문장 하나와 그 문장으로 가는 링크 */
    public static String quote(Article a, Highlight h) {
        String link = TextFragments.link(a.url(), h.text(), h.prefix(), h.suffix());
        return "> " + escapeLine(h.text()) + "\n"
                + (link.isEmpty() ? "" : "\n[원문에서 이 문장 보기](" + linkTarget(link) + ")\n");
    }

    // ───────────── 공통 ─────────────

    /** 언론사 · 분야 · 발행일 */
    private static String meta(Article a, ZoneId zone) {
        List<String> parts = new ArrayList<>();
        if (!Texts.isBlank(a.source())) parts.add(Texts.collapseSpaces(a.source()));
        parts.add(a.category().label);
        if (a.publishedAt() > 0) parts.add(date(a.publishedAt(), zone));
        return String.join(" · ", parts);
    }

    private static String keywords(ScrapSummary s) {
        List<String> words = new ArrayList<>();
        for (WeightedKeyword k : s.keywords()) words.add(k.word());
        return String.join(", ", words);
    }

    /** yyyy-MM-dd */
    private static String date(long millis, ZoneId zone) {
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toString();
    }

    /** 마크다운 링크 주소가 중간에 끊기지 않도록 공백·괄호만 인코딩한다 */
    private static String linkTarget(String url) {
        return url.trim().replace(" ", "%20").replace("(", "%28").replace(")", "%29");
    }

    // '~' 는 "3~5월, 7~9월" 이 취소선이 되는 것을 막고, '$' 는 노션에서 수식이 되는 것을 막는다. ']' 는 링크가 되는 "](" 모양일 때만 (예: [속보] 는 그대로)
    private static final Pattern INLINE = Pattern.compile("[\\\\`*_<~$]|](?=\\()");
    private static final Pattern LINE_START = Pattern.compile("^(?:(\\d{1,9})([.)])|([#>+=-]))");

    /** 기사 문장에 든 기호가 마크다운 서식으로 바뀌지 않게 한다 */
    private static String escape(String s) {
        return INLINE.matcher(Texts.collapseSpaces(s)).replaceAll("\\\\$0");
    }

    /** 줄 맨 앞에 오는 글: "- ", "1. ", "# " 이 목록·제목이 되지 않게 한다 */
    private static String escapeLine(String s) {
        String line = escape(s);
        Matcher m = LINE_START.matcher(line);
        if (!m.find()) return line;
        int mark = m.group(1) != null ? m.end(1) : 0;
        return line.substring(0, mark) + "\\" + line.substring(mark);
    }
}
