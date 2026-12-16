package com.example.myapplication.data.remote;

import com.example.myapplication.data.Category;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 구독하는 피드 목록. 언론사를 바꾸고 싶으면 여기만 고치면 된다.
 *
 * <p>주소는 github.com/akngs/knews-rss (CC0)에서 가져와 2026년 12월에 응답이 오는 것만 남겼다.
 * 한겨레와 연합뉴스는 RSS에 "AI 학습 및 활용 금지"라고 적혀 있어서 넣지 않았다.
 */
public final class NewsFeeds {
    private NewsFeeds() {
    }

    private static final String SBS = "https://news.sbs.co.kr/news/SectionRssFeed.do?sectionId=";

    public static final List<FeedConfig> DEFAULT = Arrays.asList(
            new FeedConfig(SBS + "01", Category.POLITICS, "SBS"),
            new FeedConfig(SBS + "02", Category.ECONOMY, "SBS"),
            new FeedConfig(SBS + "03", Category.SOCIETY, "SBS"),
            new FeedConfig(SBS + "07", Category.WORLD, "SBS"),
            new FeedConfig(SBS + "08", Category.CULTURE, "SBS"),
            // 분야가 정해진 피드는 아래의 '전체 기사' 피드보다 앞에 둔다. 같은 기사가 양쪽에 있으면 앞의 것을 쓴다.
            new FeedConfig("https://rss.donga.com/science.xml", Category.TECH, "동아일보"),
            new FeedConfig("https://www.khan.co.kr/rss/rssdata/science_news.xml", Category.TECH, "경향신문"),
            // 세계일보 오피니언 피드는 10월부터 새 글이 올라오지 않아서 뺐다.
            new FeedConfig("https://www.chosun.com/arc/outboundfeeds/rss/category/opinion/?outputType=xml",
                    Category.OPINION, "조선일보"),
            new FeedConfig("https://rss.donga.com/editorials.xml", Category.OPINION, "동아일보"),
            new FeedConfig("https://www.khan.co.kr/rss/rssdata/opinion_news.xml", Category.OPINION, "경향신문"),
            new FeedConfig("https://www.chosun.com/arc/outboundfeeds/rss/?outputType=xml", null, "조선일보"),
            new FeedConfig("https://rss.donga.com/total.xml", null, "동아일보"),
            new FeedConfig("https://www.khan.co.kr/rss/rssdata/total_news.xml", null, "경향신문"),
            new FeedConfig("https://www.segye.com/Articles/RSSList/segye_recent.xml", null, "세계일보"),
            new FeedConfig("https://www.mediatoday.co.kr/rss/allArticle.xml", null, "미디어오늘"));

    private static final Set<String> SOURCES = new HashSet<>();

    static {
        for (FeedConfig f : DEFAULT) SOURCES.add(f.source());
    }

    /** 구독하는 언론사인지. 아니면 다른 앱에서 공유로 가져온 글이다. */
    public static boolean isFeedSource(String source) {
        return SOURCES.contains(source);
    }
}
