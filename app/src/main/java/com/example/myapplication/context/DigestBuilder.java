package com.example.myapplication.context;

import androidx.annotation.Nullable;

import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.Grouping;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.ai.KoreanNouns;
import com.example.myapplication.ai.SemanticKeywords;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.Insights;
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
 * 쌓인 뉴스 고르기 (밤새 소식 / 그동안 소식). 업무 중 잠금 화면의 '토픽 N개'도 같은 계산을 쓴다. 버블 지도와 같은 방법으로 묶고 이름 붙인다.
 *
 * 1) 기간 안에 구독 언론사가 낸 기사만 (최근 것부터 최대 {@link #MAX_CANDIDATES}개)
 * 2) 버블 지도와 같은 관계 계산({@link Insights#relations}): 제목 명사가 겹치는 기사끼리 연결
 *    (지도는 임베딩 유사도도 쓰지만, 앱이 꺼진 채 백그라운드에서 돌 때는 무거운 모델 없이 형태소 분석만 쓴다)
 * 3) 버블 지도와 같은 그룹 나누기({@link Grouping}): 강한 연결부터, 그룹 최대 6개, 약한 사슬은 끊기
 * 4) 순서: 속보 → 여러 언론사가 다룬 사건 → 내 관심 키워드와 맞는 사건 → 최신
 * 5) 버블(사건) 최대 7개, 기사는 모두 합쳐 최대 10개 (사건마다 1~3개)
 * 6) 버블 이름: 버블 지도에 이미 정해진 이름이 있으면 그것, 없으면 지도와 같은 방법(제목 명사 → 10자 이내)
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
     * @param fixedLabels   버블 지도에 이미 정해 둔 버블 이름 (기사 id → 이름)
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
        CorpusIndex index = CorpusIndex.of(window);
        Map<String, List<String>> titleWords = new HashMap<>();
        Map<String, List<WeightedKeyword>> titleKeywords = new HashMap<>();
        for (Article a : window) {
            Map<String, Integer> candidates = nouns != null ? nouns.candidates(a.title()) : tokenCounts(a.title());
            titleWords.put(a.id(), new ArrayList<>(candidates.keySet()));
            titleKeywords.put(a.id(), SemanticKeywords.pick(candidates, index, null, null, 4));
        }

        // 지도와 같은 관계 계산 + 그룹 나누기
        List<Relation> relations = Insights.relations(window, titleWords, titleWords,
                Collections.emptyMap(), Collections.emptyList());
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
            for (String w : titleWords.get(a.id())) if (interestWords.contains(w.toLowerCase(Locale.ROOT))) c.interest++;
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

    /** 버블 이름: 지도에서 정한 이름 → 제목 명사 두 개(10자 이내) → 제목 앞부분 */
    private static String label(Article a, @Nullable List<WeightedKeyword> keywords,
                                Map<String, String> fixedLabels, CorpusIndex index) {
        String fixed = fixedLabels.get(a.id());
        if (fixed != null && !fixed.trim().isEmpty()) return fixed.replace('\n', ' ');
        if (keywords != null && !keywords.isEmpty()) {
            List<String> words = new ArrayList<>();
            for (WeightedKeyword k : keywords) words.add(k.word());
            String label = KeywordEngine.shortLabel(words);
            if (label != null) return label;
        }
        return KeywordEngine.titleLabel(a.title(), index);
    }

    /** 형태소 분석기를 못 쓸 때: 간단한 단어 나누기 */
    private static Map<String, Integer> tokenCounts(String title) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String t : KeywordEngine.tokenize(title)) counts.merge(t, 1, Integer::sum);
        return counts;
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
