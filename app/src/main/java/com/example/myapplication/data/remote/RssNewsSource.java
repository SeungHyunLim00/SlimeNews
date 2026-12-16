package com.example.myapplication.data.remote;

import android.util.Log;

import androidx.annotation.WorkerThread;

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

/** 구독하는 피드를 모두 받아 온다. */
public class RssNewsSource {

    private static final String TAG = "RssNewsSource";
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android) SlimeNews/1.0";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_CONNECTIONS = 6;

    /** @param failedFeeds 받지 못한 피드 수. 몇 개 실패해도 나머지 기사는 쓴다 */
    public record Result(List<RawArticle> articles, int failedFeeds, int totalFeeds) {
    }

    private final List<FeedConfig> feeds;

    public RssNewsSource() {
        this(NewsFeeds.DEFAULT);
    }

    public RssNewsSource(List<FeedConfig> feeds) {
        this.feeds = feeds;
    }

    /** 피드를 동시에 받는다. 하나씩 받으면 느린 언론사 한 곳 때문에 전체가 늦어진다. */
    @WorkerThread
    public Result fetchAll() throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(feeds.size(), MAX_CONNECTIONS));
        try {
            List<Future<List<RawArticle>>> futures = new ArrayList<>();
            for (FeedConfig feed : feeds) {
                futures.add(pool.submit(() -> fetch(feed)));
            }
            // 같은 기사가 '정치' 피드와 '전체 기사' 피드에 같이 나온다. 분야를 아는 피드를 목록 앞쪽에
            // 두었으므로 먼저 나온 것을 남긴다.
            Map<String, RawArticle> articleById = new LinkedHashMap<>();
            int failed = 0;
            for (int i = 0; i < feeds.size(); i++) {
                try {
                    for (RawArticle a : futures.get(i).get()) {
                        articleById.putIfAbsent(a.id(), a);
                    }
                } catch (ExecutionException e) {
                    Log.w(TAG, "feed failed: " + feeds.get(i).url(), e.getCause());
                    failed++;
                }
            }
            return new Result(new ArrayList<>(articleById.values()), failed, feeds.size());
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<RawArticle> fetch(FeedConfig feed) throws IOException {
        Connection.Response response = Jsoup.connect(feed.url())
                .userAgent(USER_AGENT)
                .timeout(TIMEOUT_MS)
                .ignoreContentType(true)
                .execute();
        // charset이 null이면 jsoup이 XML 첫 줄에 적힌 encoding을 보고 정한다.
        Document doc = Jsoup.parse(response.bodyStream(), response.charset(), feed.url(), Parser.xmlParser());
        return RssParser.parse(doc, feed);
    }
}
