package com.example.myapplication.data.remote;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.parser.Parser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** 여러 언론사 RSS 피드를 받아오는 클래스. 네트워크를 쓰므로 반드시 백그라운드 스레드에서 호출한다 */
public class RssNewsSource {

    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android) SlimeNews/1.0";

    /** 받아온 결과: 기사 목록 + 실패한 피드 수 */
    public record Result(List<RawArticle> articles, int failedFeeds, int totalFeeds) {
    }

    private final List<FeedConfig> feeds;

    public RssNewsSource() {
        this(NewsFeeds.DEFAULT);
    }

    public RssNewsSource(List<FeedConfig> feeds) {
        this.feeds = feeds;
    }

    /** 모든 피드를 병렬로 받아온다. 일부 피드가 실패해도 나머지는 반환 */
    public Result fetchAll() throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(feeds.size(), 6));
        try {
            List<Future<List<RawArticle>>> futures = new ArrayList<>();
            for (FeedConfig feed : feeds) {
                futures.add(pool.submit(() -> fetch(feed)));
            }
            // 같은 기사(id)가 여러 피드에 있으면 처음 것만 남긴다
            Map<String, RawArticle> byId = new LinkedHashMap<>();
            int failed = 0;
            for (Future<List<RawArticle>> f : futures) {
                try {
                    for (RawArticle a : f.get()) byId.putIfAbsent(a.id(), a);
                } catch (ExecutionException e) {
                    failed++;
                }
            }
            return new Result(new ArrayList<>(byId.values()), failed, feeds.size());
        } finally {
            pool.shutdownNow();
        }
    }

    private List<RawArticle> fetch(FeedConfig feed) throws IOException {
        Connection.Response res = Jsoup.connect(feed.url())
                .userAgent(USER_AGENT)
                .timeout(15_000)
                .ignoreContentType(true)
                .execute();
        // 헤더에 charset 이 없으면 XML 선언(<?xml encoding=...?>)으로 판단한다
        Document doc = Jsoup.parse(res.bodyStream(), res.charset(), feed.url(), Parser.xmlParser());
        return RssParser.parse(doc, feed);
    }
}
