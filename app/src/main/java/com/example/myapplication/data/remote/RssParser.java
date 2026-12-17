package com.example.myapplication.data.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.myapplication.data.Category;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * RSS 2.0 피드에서 기사 목록을 읽는다.
 *
 * <p>언론사마다 비워 두는 태그가 달라서 대신 쓸 태그를 정해 두었다. 글을 다듬는 일은 {@link RssText},
 * 날짜를 읽는 일은 {@link RssDates}에 있다.
 */
public final class RssParser {

    private static final String ITEM = "item";
    private static final String TITLE = "title";
    private static final String LINK = "link";
    private static final String GUID = "guid";
    private static final String DESCRIPTION = "description";
    private static final String CONTENT = "content:encoded";
    private static final String CATEGORY = "category";
    private static final String PUB_DATE = "pubDate";
    private static final String DC_DATE = "dc:date";

    /** 이보다 긴 태그는 키워드가 아니라 문장을 넣어 둔 것이다. */
    private static final int MAX_TAG_LENGTH = 20;

    private static final Pattern HANGUL = Pattern.compile("[가-힣]");

    private RssParser() {
    }

    public static List<RawArticle> parse(String xml, FeedConfig feed) {
        return parse(Jsoup.parse(xml, "", Parser.xmlParser()), feed);
    }

    public static List<RawArticle> parse(Document doc, FeedConfig feed) {
        List<RawArticle> result = new ArrayList<>();
        for (Element item : doc.getElementsByTag(ITEM)) {
            RawArticle article = parseItem(item, feed);
            if (article != null) {
                result.add(article);
            }
        }
        return result;
    }

    /** @return 제목이나 주소가 없어서 쓸 수 없거나 한국어가 아닌 기사면 null */
    @Nullable
    private static RawArticle parseItem(Element item, FeedConfig feed) {
        String title = plainTitle(item);
        String guid = textOf(item, GUID);
        String link = firstNonNull(textOf(item, LINK), guid);
        if (title == null || link == null) {
            return null;
        }
        // 조선일보 '전체 기사' 피드에는 일본어판(/jp/...)이 섞여 온다. 주소에 opinion이 있으면 오피니언에까지 들어간다.
        if (!HANGUL.matcher(title).find()) {
            return null;
        }
        List<String> tags = tagsOf(item);
        return new RawArticle(
                firstNonNull(guid, link),
                feed.category() != null ? feed.category() : Category.infer(link, tags),
                title,
                feed.source(),
                link,
                RssDates.parse(firstNonNull(textOf(item, PUB_DATE), textOf(item, DC_DATE))),
                summaryOf(item),
                tags);
    }

    /** 제목에 HTML 기호가 풀리지 않은 채 들어 있는 피드가 있어서 한 번 더 HTML로 읽는다. */
    @Nullable
    private static String plainTitle(Element item) {
        String raw = textOf(item, TITLE);
        if (raw == null) {
            return null;
        }
        String title = Jsoup.parse(raw).text().trim();
        return title.isEmpty() ? null : title;
    }

    /** 요약은 보통 description에 있다. 비어 있을 때만 content:encoded를 본다. */
    private static String summaryOf(Element item) {
        List<String> paragraphs = new ArrayList<>();
        Element description = item.getElementsByTag(DESCRIPTION).first();
        if (description != null) {
            for (String p : RssText.paragraphs(description.wholeText(), false)) {
                if (RssText.isArticleText(p)) {
                    paragraphs.add(p);
                }
            }
        }
        Element content = item.getElementsByTag(CONTENT).first();
        if (paragraphs.isEmpty() && content != null) {
            paragraphs = RssText.paragraphs(content.wholeText(), true);
        }
        return RssText.shorten(String.join(" ", paragraphs));
    }

    private static List<String> tagsOf(Element item) {
        Set<String> tags = new LinkedHashSet<>();
        for (Element category : item.getElementsByTag(CATEGORY)) {
            String tag = category.text().trim();
            if (!tag.isEmpty() && tag.length() <= MAX_TAG_LENGTH) {
                tags.add(tag);
            }
        }
        return new ArrayList<>(tags);
    }

    /** @return 태그가 없거나 비어 있으면 null */
    @Nullable
    private static String textOf(@NonNull Element item, String tag) {
        Element child = item.getElementsByTag(tag).first();
        String text = child == null ? "" : child.text().trim();
        return text.isEmpty() ? null : text;
    }

    @Nullable
    private static String firstNonNull(@Nullable String a, @Nullable String b) {
        return a != null ? a : b;
    }
}
