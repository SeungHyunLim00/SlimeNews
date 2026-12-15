package com.example.myapplication.data.remote;

import androidx.annotation.Nullable;

import com.example.myapplication.data.Category;
import com.example.myapplication.util.Texts;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** RSS 2.0 파서. 제목·링크·날짜·태그와, description(없으면 content:encoded)에서 짧은 요약만 뽑는다 */
public final class RssParser {
    private RssParser() {
    }

    private static final int SUMMARY_MAX = 300;

    public static List<RawArticle> parse(String xml, FeedConfig feed) {
        return parse(Jsoup.parse(xml, "", Parser.xmlParser()), feed);
    }

    public static List<RawArticle> parse(Document doc, FeedConfig feed) {
        List<RawArticle> result = new ArrayList<>();
        for (Element item : doc.getElementsByTag("item")) {
            RawArticle a = parseItem(item, feed);
            if (a != null) result.add(a);
        }
        return result;
    }

    @Nullable
    private static RawArticle parseItem(Element item, FeedConfig feed) {
        String rawTitle = childText(item, "title");
        if (rawTitle == null) return null;
        String title = Jsoup.parse(rawTitle).text().trim();
        if (title.isEmpty()) return null;

        String link = childText(item, "link");
        if (link == null) link = childText(item, "guid");
        if (link == null) return null;
        String guid = childText(item, "guid");
        String id = guid != null ? guid : link;

        // description 을 먼저 쓰고, 비어 있으면 content:encoded 에서 요약을 만든다
        List<String> paragraphs = new ArrayList<>();
        Element description = item.getElementsByTag("description").first();
        if (description != null) {
            for (String p : htmlToParagraphs(description.wholeText(), false)) {
                if (isArticleParagraph(p)) paragraphs.add(p);
            }
        }
        if (paragraphs.isEmpty()) {
            Element encoded = item.getElementsByTag("content:encoded").first();
            if (encoded != null) paragraphs = htmlToParagraphs(encoded.wholeText(), true);
        }

        Set<String> tagSet = new LinkedHashSet<>();
        for (Element c : item.getElementsByTag("category")) {
            String t = c.text().trim();
            if (!t.isEmpty() && t.length() <= 20) tagSet.add(t);
        }
        List<String> tags = new ArrayList<>(tagSet);

        String date = childText(item, "pubDate");
        if (date == null) date = childText(item, "dc:date");

        return new RawArticle(
                id,
                feed.category() != null ? feed.category() : Category.infer(link, tags),
                title,
                feed.source(),
                link,
                parseDate(date),
                shorten(String.join(" ", paragraphs)),
                tags);
    }

    /** 자식 태그의 글자. 없거나 비어 있으면 null */
    @Nullable
    private static String childText(Element element, String tag) {
        Element child = element.getElementsByTag(tag).first();
        if (child == null) return null;
        String text = child.text().trim();
        return text.isEmpty() ? null : text;
    }

    /** SUMMARY_MAX 자 안에서 문장 단위로 자른다 */
    public static String shorten(String text) {
        String t = text.replaceAll("\\s+", " ").trim();
        if (t.length() <= SUMMARY_MAX) return t;
        String cut = t.substring(0, SUMMARY_MAX);
        int end = Math.max(cut.lastIndexOf(". "), cut.lastIndexOf("다."));
        if (end >= SUMMARY_MAX / 3) {
            return cut.substring(0, end + 1).trim() + (cut.charAt(end) == '다' ? "." : "");
        }
        return Texts.trimEnd(cut) + "…";
    }

    private static final Set<String> INLINE_TAGS =
            new HashSet<>(Arrays.asList("b", "strong", "i", "em", "span", "a", "u", "font"));

    /**
     * HTML 조각 → 문단 목록.
     * strict 이면 앱 설치 링크(▶), 저작권 줄(ⓒ), 사진 캡션(▲, (사진=…)) 같은 부가 문단을 걸러낸다.
     */
    public static List<String> htmlToParagraphs(String html, boolean strict) {
        Element body = Jsoup.parseBodyFragment(html).body();
        // <p> 문단과, <p> 밖에 <br> 로만 나눠 둔 줄글(방송 리포트형 기사)을 원래 순서대로 모은다
        List<String> blocks = new ArrayList<>();
        StringBuilder loose = new StringBuilder();
        for (Node node : body.childNodes()) {
            if (node instanceof TextNode textNode) {
                loose.append(textNode.text());
            } else if (node instanceof Element el && el.tagName().equals("p")) {
                flushLoose(loose, blocks);
                blocks.add(el.text());
            } else if (node instanceof Element el && INLINE_TAGS.contains(el.tagName())) {
                loose.append(el.text());
            } else {
                flushLoose(loose, blocks); // br, img, iframe, div 등은 문단 경계
            }
        }
        flushLoose(loose, blocks);
        if (blocks.isEmpty()) blocks.add(body.text());

        Set<String> result = new LinkedHashSet<>(); // 순서를 지키며 중복 제거
        for (String block : blocks) {
            String p = block.replace(' ', ' ').trim();
            if (p.length() < 2) continue;
            if (strict && !isArticleParagraph(p)) continue;
            result.add(strict ? p : Texts.trimStart(p, "▲ "));
        }
        return new ArrayList<>(result);
    }

    private static void flushLoose(StringBuilder loose, List<String> blocks) {
        if (!Texts.isBlank(loose.toString())) blocks.add(loose.toString());
        loose.setLength(0);
    }

    private static final Pattern CAPTION = Pattern.compile("^\\((사진|영상|그래픽|자료|화면|출처)[^)]*\\)$");

    private static boolean isArticleParagraph(String text) {
        return !text.startsWith("▶")
                && !text.startsWith("ⓒ")
                && !text.startsWith("▲")
                && !text.startsWith("※")
                && !text.contains("무단복제")
                && !text.contains("무단 전재")
                && !CAPTION.matcher(text).matches();
    }

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final List<DateTimeFormatter> LOCAL_FORMATS = Arrays.asList(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm:ss"));

    /**
     * 매체마다 다른 날짜 형식을 받아준다.
     * - RFC 1123: "Mon, 14 Dec 2026 16:26:10 +0900" (쉼표 뒤 공백이 없는 "Mon,14 Dec ..." 포함)
     * - ISO-8601: "2026-12-14T16:27:01+09:00"
     * - 시간대 없는 "2026-12-14 15:50:37" (한국 시간으로 간주)
     */
    public static long parseDate(@Nullable String value) {
        String s = value == null ? "" : value.trim().replaceAll(",(?=\\S)", ", ");
        if (s.isEmpty()) return System.currentTimeMillis();
        try {
            return ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // 다음 형식 시도
        }
        try {
            return OffsetDateTime.parse(s).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // 다음 형식 시도
        }
        for (DateTimeFormatter f : LOCAL_FORMATS) {
            try {
                return LocalDateTime.parse(s, f).atZone(KST).toInstant().toEpochMilli();
            } catch (DateTimeParseException ignored) {
                // 다음 형식 시도
            }
        }
        return System.currentTimeMillis();
    }
}
