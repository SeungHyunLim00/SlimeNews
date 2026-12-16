package com.example.myapplication.context;

import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.remote.NewsFeeds;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 쌓인 뉴스 고르기 (밤새 소식 / 일하는 동안 소식).
 *
 * 1) 기간 안에 구독 언론사가 낸 기사만
 * 2) 같은 사건 묶기: 제목의 핵심 단어가 2개 이상 겹치면 같은 사건 (여러 언론사가 같은 일을 쓴 경우)
 * 3) 순서: 속보 → 여러 언론사가 다룬 사건 → 내 관심 키워드(하이라이트한 기사들의 키워드)와 맞는 사건 → 최신
 * 4) 버블(사건) 최대 7개, 기사는 모두 합쳐 최대 10개 (사건마다 1~3개)
 */
public final class DigestBuilder {
    private DigestBuilder() {
    }

    public static final int MAX_STORIES = 7;
    public static final int MAX_ARTICLES = 10;
    private static final int PER_STORY = 3;

    private static final class Cluster {
        final List<Article> articles = new ArrayList<>();
        final Set<String> words = new HashSet<>();
        final Set<String> sources = new HashSet<>();
        boolean breaking;
        int interest;

        /** 점수가 같으면 정렬 전 순서(최신순)가 유지된다 */
        float score() {
            return (breaking ? 100f : 0f) + sources.size() * 10f + Math.min(interest, 5) * 5f;
        }
    }

    /**
     * @param articles      모든 기사 (최신순)
     * @param interestWords 내 관심 키워드 (소문자)
     */
    public static List<Story> build(List<Article> articles, Set<String> interestWords, long from, long to) {
        List<Article> window = new ArrayList<>();
        for (Article a : articles) {
            if (a.publishedAt() < from || a.publishedAt() > to) continue;
            if (!a.url().isEmpty() && !NewsFeeds.isFeedSource(a.source())) continue; // 공유로 가져온 글 제외
            window.add(a);
        }
        window.sort(Comparator.comparingLong(Article::publishedAt).reversed());

        // 같은 사건 묶기
        List<Cluster> clusters = new ArrayList<>();
        for (Article a : window) {
            Set<String> words = new LinkedHashSet<>(KeywordEngine.tokenize(a.title()));
            Cluster home = null;
            for (Cluster c : clusters) {
                int shared = 0;
                for (String w : words) if (c.words.contains(w)) shared++;
                if (shared >= 2) {
                    home = c;
                    break;
                }
            }
            if (home == null) {
                home = new Cluster();
                clusters.add(home);
            }
            home.articles.add(a);
            home.words.addAll(words);
            home.sources.add(a.source());
            if (isBreaking(a)) home.breaking = true;
            for (String w : words) if (interestWords.contains(w)) home.interest++;
            for (String k : a.keywords()) if (interestWords.contains(k.toLowerCase(Locale.ROOT))) home.interest++;
        }
        clusters.sort(Comparator.comparingDouble(Cluster::score).reversed());

        CorpusIndex index = CorpusIndex.of(window);
        List<Story> stories = new ArrayList<>();
        int total = 0;
        for (Cluster c : clusters) {
            if (stories.size() >= MAX_STORIES || total >= MAX_ARTICLES) break;
            // 대표 기사: 속보 먼저, 그다음 언론사가 겹치지 않게
            List<Article> sorted = new ArrayList<>(c.articles);
            sorted.sort(Comparator.comparing((Article a) -> !isBreaking(a)));
            List<String> ids = new ArrayList<>();
            Set<String> usedSources = new HashSet<>();
            for (Article a : sorted) {
                if (ids.size() >= PER_STORY || total + ids.size() >= MAX_ARTICLES) break;
                if (!usedSources.add(a.source())) continue;
                ids.add(a.id());
            }
            if (ids.isEmpty()) continue;
            total += ids.size();
            String label = KeywordEngine.titleLabel(sorted.get(0).title(), index);
            stories.add(new Story(label, ids, c.sources.size(), c.breaking));
        }
        return stories;
    }

    public static boolean isBreaking(Article a) {
        return a.title().contains("속보");
    }

    public static int articleCount(List<Story> stories) {
        int n = 0;
        for (Story s : stories) n += s.articleIds().size();
        return n;
    }

    public static int breakingCount(List<Story> stories) {
        int n = 0;
        for (Story s : stories) if (s.breaking()) n++;
        return n;
    }
}
