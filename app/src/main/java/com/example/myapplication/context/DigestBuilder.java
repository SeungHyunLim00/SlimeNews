package com.example.myapplication.context;

import androidx.annotation.Nullable;

import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.Grouping;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.ai.KoreanNouns;
import com.example.myapplication.ai.Noun;
import com.example.myapplication.ai.SemanticKeywords;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.LinkRule;
import com.example.myapplication.data.Relation;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.data.remote.NewsFeeds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 쌓인 뉴스에서 '모은 소식'에 넣을 사건을 고른다. 업무 중 잠금 화면의 '토픽 N개'도 이 계산을 쓴다.
 *
 * <p>기간 안에 나온 기사를 버블 지도와 같은 방법({@link Insights#relations}, {@link Grouping})으로 묶는다.
 * 다만 앱이 꺼진 채로도 돌아야 해서 무거운 임베딩 모델은 쓰지 않고 제목의 명사만 본다.
 *
 * <p>속보, 여러 언론사가 다룬 사건, 내 관심 키워드와 맞는 사건, 최신 순으로 고른다. 이름은 지도에서 이미 정한
 * 버블 제목이 있으면 그대로 쓴다.
 */
public final class DigestBuilder {
    private DigestBuilder() {
    }

    public static final int MAX_STORIES = 7;
    public static final int MAX_ARTICLES = 10;
    private static final int PER_STORY = 3;
    private static final int MAX_CANDIDATES = 150;

    private static final class Cluster {
        final List<Article> articles = new ArrayList<>();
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
     * @param nouns         형태소 분석기 (없으면 간단한 단어 나누기)
     * @param fixedLabels   버블 지도에서 이미 정한 이름. 키는 기사 id
     */
    public static List<Story> build(List<Article> articles, Set<String> interestWords, long from, long to,
                                    @Nullable KoreanNouns nouns, Map<String, String> fixedLabels) {
        List<Article> window = new ArrayList<>();
        for (Article a : articles) {
            if (a.publishedAt() < from || a.publishedAt() > to) continue;
            if (!a.url().isEmpty() && !NewsFeeds.isFeedSource(a.source())) continue; // 공유로 가져온 글 제외
            window.add(a);
        }
        window.sort(Comparator.comparingLong(Article::publishedAt).reversed());
        if (window.size() > MAX_CANDIDATES) window = new ArrayList<>(window.subList(0, MAX_CANDIDATES));
        if (window.isEmpty()) return new ArrayList<>();

        // 제목 명사 (지도와 같은 형태소 분석)
        // 단어가 흔한지는 모든 기사로 센다. 기간 안의 기사만 세면 큰 사건의 이름이 흔한 말이 되어 버린다.
        CorpusIndex index = CorpusIndex.of(articles);
        Map<String, List<Noun>> titleNouns = new HashMap<>();
        Map<String, List<WeightedKeyword>> titleKeywords = new HashMap<>();
        for (Article a : window) {
            List<Noun> found = nouns != null ? nouns.ofTitle(a.title()) : tokenNouns(a.title());
            titleNouns.put(a.id(), found);
            titleKeywords.put(a.id(), SemanticKeywords.pick(found, index, null, null, 4));
        }

        // 지도와 같은 관계 계산 + 그룹 나누기. 연결성 지수는 지도만 바꾼다.
        List<Relation> relations = Insights.relations(window, titleNouns, Collections.emptyMap(),
                Collections.emptyList(), LinkRule.HEADLINES, index);
        List<String> ids = new ArrayList<>();
        for (Article a : window) ids.add(a.id());
        List<Grouping.Link> links = new ArrayList<>();
        for (Relation r : relations) links.add(new Grouping.Link(r.a(), r.b(), r.strength()));
        Grouping.Result groups = Grouping.group(ids, links, Grouping.MAX_GROUP, Relation.USER);

        Map<String, Cluster> byGroup = new LinkedHashMap<>(); // 최신 기사가 있는 그룹부터
        for (Article a : window) {
            Cluster c = byGroup.get(groups.groupOf(a.id()));
            if (c == null) {
                c = new Cluster();
                byGroup.put(groups.groupOf(a.id()), c);
            }
            c.articles.add(a);
            c.sources.add(a.source());
            if (isBreaking(a)) c.breaking = true;
            for (Noun n : titleNouns.get(a.id())) {
                if (interestWords.contains(n.word().toLowerCase(Locale.ROOT))) c.interest++;
            }
            for (String k : a.keywords()) if (interestWords.contains(k.toLowerCase(Locale.ROOT))) c.interest++;
        }
        List<Cluster> clusters = new ArrayList<>(byGroup.values());
        clusters.sort(Comparator.comparingDouble(Cluster::score).reversed());

        List<Story> stories = new ArrayList<>();
        int total = 0;
        for (Cluster c : clusters) {
            if (stories.size() >= MAX_STORIES || total >= MAX_ARTICLES) break;
            // 대표 기사: 속보 먼저, 그다음 언론사가 겹치지 않게
            List<Article> sorted = new ArrayList<>(c.articles);
            sorted.sort(Comparator.comparing((Article a) -> !isBreaking(a)));
            List<String> picked = new ArrayList<>();
            Set<String> usedSources = new HashSet<>();
            for (Article a : sorted) {
                if (picked.size() >= PER_STORY || total + picked.size() >= MAX_ARTICLES) break;
                if (!usedSources.add(a.source())) continue;
                picked.add(a.id());
            }
            if (picked.isEmpty()) continue;
            total += picked.size();
            Article lead = sorted.get(0);
            stories.add(new Story(label(lead, titleKeywords.get(lead.id()), fixedLabels, index),
                    picked, c.sources.size(), c.breaking));
        }
        return stories;
    }

    /** 지도에서 정한 이름이 없으면 제목의 명사 두 개, 그것도 없으면 제목 앞부분을 쓴다. */
    private static String label(Article a, @Nullable List<WeightedKeyword> keywords,
                                Map<String, String> fixedLabels, CorpusIndex index) {
        String fixed = fixedLabels.get(a.id());
        if (fixed != null && !fixed.trim().isEmpty()) return fixed.replace('\n', ' ');
        if (keywords != null && !keywords.isEmpty()) {
            List<String> words = new ArrayList<>();
            for (WeightedKeyword k : keywords) words.add(k.word());
            String label = KeywordEngine.shortLabel(words, a.title());
            if (label != null) return label;
        }
        return KeywordEngine.titleLabel(a.title(), index);
    }

    /** 형태소 분석기를 못 쓸 때: 간단한 단어 나누기 */
    private static List<Noun> tokenNouns(String title) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String t : KeywordEngine.tokenize(title)) counts.merge(t, 1, Integer::sum);
        List<Noun> nouns = new ArrayList<>();
        counts.forEach((word, count) -> nouns.add(Noun.plain(word, count)));
        return nouns;
    }

    public static boolean isBreaking(Article a) {
        return a.title().contains("속보");
    }

    /** 관심 있는 단어(소문자). 하이라이트한 기사의 키워드와 제목에서 모은다. */
    public static Set<String> interestWords(List<Article> articles, List<Highlight> highlights) {
        Set<String> highlightedIds = new HashSet<>();
        for (Highlight h : highlights) {
            highlightedIds.add(h.articleId());
        }
        Set<String> words = new HashSet<>();
        for (Article a : articles) {
            if (!highlightedIds.contains(a.id())) {
                continue;
            }
            for (String k : a.keywords()) {
                words.add(k.toLowerCase(Locale.ROOT));
            }
            words.addAll(KeywordEngine.tokenize(a.title()));
        }
        return words;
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
