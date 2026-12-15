package com.example.myapplication.data.remote;

import com.example.myapplication.data.Category;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 구독할 피드 목록. 여기만 바꾸면 다른 매체·섹션으로 교체할 수 있다.
 * 주소 목록 출처: github.com/akngs/knews-rss (CC0), 2026-12 에 실제로 응답하는 피드만 골랐다.
 *
 * 앱은 피드의 제목·짧은 요약·링크만 저장하고, 기사는 언론사 원문 페이지를 그대로 띄워 읽는다.
 * 저장하는 것은 사용자가 직접 칠한 문장(하이라이트)뿐이다.
 * (한겨레·연합뉴스 RSS 는 "AI 학습 및 활용 금지"를 명시하고 있어 제외했다.)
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
            // 과학·테크 전용 피드 (2026-12 확인: 매일 갱신). '전체 기사' 피드보다 앞에 두어야 과학·테크로 분류된다
            new FeedConfig("https://rss.donga.com/science.xml", Category.TECH, "동아일보"),
            new FeedConfig("https://www.khan.co.kr/rss/rssdata/science_news.xml", Category.TECH, "경향신문"),
            // 오피니언(사설·칼럼) 전용 피드. '전체 기사' 피드보다 앞에 두어야 같은 글이 '오피니언'으로 분류된다
            // (2026-12 확인: 세계일보 오피니언 피드는 10월 이후 갱신이 없어 제외)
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

    /** 구독 중인 언론사 이름인지 (아니면 다른 앱에서 공유로 직접 가져온 글) */
    public static boolean isFeedSource(String source) {
        return SOURCES.contains(source);
    }
}
