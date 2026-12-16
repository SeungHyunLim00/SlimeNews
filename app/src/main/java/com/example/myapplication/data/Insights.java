package com.example.myapplication.data;

import androidx.annotation.Nullable;

import com.example.myapplication.ai.ArticleSemantics;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.ai.Vectors;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 기사·하이라이트가 바뀔 때마다 백그라운드에서 다시 계산하는 파생 데이터.
 *
 * @param recommendations 내 관심 키워드와 겹치는, 아직 읽지 않은 기사
 * @param mapArticles     버블 지도에 올릴 기사 = 기간(오늘/이번 주) 안에 내가 읽은 기사.
 *                        하이라이트한 기사가 먼저(진한 버블), 그다음 읽기만 한 기사(흐린 버블)
 * @param mapRelations    버블 연결 (밑줄 친 기사끼리는 임베딩 유사도, 나머지는 키워드)
 * @param mapLabels       버블 제목 (밑줄 친 문장의 핵심 단어 두 개, 읽기만 한 기사는 제목의 핵심 단어)
 */
public record Insights(
        CorpusIndex index,
        List<WeightedKeyword> interestKeywords,
        List<Recommendation> recommendations,
        List<Article> mapArticles,
        List<Relation> mapRelations,
        Map<String, String> mapLabels) {

    public static final Insights EMPTY = new Insights(CorpusIndex.EMPTY, Collections.emptyList(),
            Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyMap());

    /** 관계 맵 버블 수. 16개 초과 시 지도가 넓어지고 처음엔 축소된 상태로 보인다 (확대해서 탐색) */
    private static final int MAP_SIZE = 40;
    /**
     * 기사 벡터(제목 + 밑줄 문장 평균)가 이만큼 비슷하면 버블을 잇는다.
     * 2026-12 실제 하이라이트 13기사 측정: 같은 주제 0.49~0.70, 무관 0.23~0.35.
     * (예전 기준 0.68 은 밑줄만 비교했을 때 최댓값 0.46 보다 커서 연결이 하나도 없었다)
     */
    static final float LINK_SIMILARITY = 0.48f;
    /** 버블마다 가장 비슷한 버블 하나는 이 값 이상이면 잇는다 (혼자 떨어진 버블을 줄임) */
    static final float NEAREST_SIMILARITY = 0.42f;
    /** 버블마다 AI 연결은 2개까지 (3개면 선이 너무 많아 덩어리가 아니라 거미줄처럼 보였다) */
    private static final int LINKS_PER_BUBBLE = 2;

    public float interestTotalWeight() {
        float sum = 0f;
        for (WeightedKeyword k : interestKeywords) sum += k.weight();
        return sum;
    }

    /**
     * @param semantics 기사별 분석 결과 (제목 + 밑줄, 형태소 분석 + 임베딩). 아직 없으면 예전 TF-IDF 방식
     * @param userLinks 사용자가 지도에서 직접 묶은 버블 쌍 (AI 연결보다 우선, 개수 제한 없음)
     * @param fixedLabels 한 번 정해 저장한 버블 제목 (있으면 다시 계산하지 않는다)
     */
    public static Insights compute(List<Article> articles, List<Highlight> highlights,
                                   Map<String, ScrapSummary> summaries, Map<String, ArticleSemantics> semantics,
                                   List<Relation> userLinks, Map<String, String> fixedLabels,
                                   CorpusIndex index, MapPeriod period, long now, ZoneId zone) {
        // ── 내 관심 키워드 + 추천 (전체 하이라이트 기준) ──
        StringBuilder text = new StringBuilder();
        Set<String> scrapped = new HashSet<>();
        for (Highlight h : highlights) {
            if (text.length() > 0) text.append(' ');
            text.append(h.text());
            scrapped.add(h.articleId());
        }
        List<WeightedKeyword> interests = interestsFromSemantics(scrapped, semantics);
        if (interests.isEmpty() && !text.toString().trim().isEmpty()) {
            interests = KeywordEngine.extractKeywords(text.toString(), index, 8);
        }

        // 이미 읽었거나 밑줄 친 기사는 추천하지 않는다
        List<Article> candidates = new ArrayList<>();
        for (Article a : articles) {
            if (!scrapped.contains(a.id()) && !a.isRead()) candidates.add(a);
        }
        List<Recommendation> recommendations = KeywordEngine.recommend(interests, candidates, now);

        // ── 버블 지도: 기간 안에 밑줄 친 기사 + '버블에 추가'한 기사 ──
        Map<String, List<Highlight>> byArticle = new HashMap<>();
        Map<String, Long> lastHighlightAt = new HashMap<>();
        for (Highlight h : highlights) {
            List<Highlight> list = byArticle.get(h.articleId());
            if (list == null) {
                list = new ArrayList<>();
                byArticle.put(h.articleId(), list);
            }
            list.add(h);
            lastHighlightAt.merge(h.articleId(), h.createdAt(), Math::max);
        }

        long start = period.startMillis(now, zone);
        List<Article> highlighted = new ArrayList<>();
        List<Article> pinnedOnly = new ArrayList<>();
        Map<String, Long> activity = new HashMap<>();
        for (Article a : articles) {
            Long last = lastHighlightAt.get(a.id());
            if (last == null && a.pinnedAt() == 0L) continue; // 밑줄도 없고 '버블에 추가'도 안 한 기사
            long when = Math.max(Math.max(a.readAt(), a.pinnedAt()), last == null ? 0L : last);
            if (when < start) continue; // 기간 밖
            activity.put(a.id(), when);
            if (last != null) highlighted.add(a);
            else pinnedOnly.add(a);
        }
        Comparator<Article> recentFirst = Comparator.comparingLong((Article a) -> activity.get(a.id())).reversed();
        highlighted.sort(recentFirst);
        pinnedOnly.sort(recentFirst);
        List<Article> mapArticles = new ArrayList<>(highlighted);
        for (Article a : pinnedOnly) {
            if (mapArticles.size() >= MAP_SIZE) break;
            mapArticles.add(a);
        }
        if (mapArticles.size() > MAP_SIZE) mapArticles = new ArrayList<>(mapArticles.subList(0, MAP_SIZE));

        // 버블 제목 = 기사 제목을 줄인 말 (10자 이내). 밑줄은 추천과 버블 연결에만 쓴다.
        // 연결에 쓸 키워드·벡터 = 제목 + 밑줄 문장 (밑줄이 없으면 제목만. 기사 본문은 쓰지 않는다)
        Map<String, String> labels = new HashMap<>();
        Map<String, List<String>> keywordsOf = new HashMap<>();
        Map<String, List<String>> titleWordsOf = new HashMap<>();
        Map<String, float[]> vectorOf = new HashMap<>();
        for (Article a : mapArticles) {
            List<Highlight> mine = byArticle.get(a.id());
            if (mine == null) mine = Collections.emptyList();
            ArticleSemantics sem = semantics.get(a.id());
            String fixed = fixedLabels.get(a.id());
            labels.put(a.id(), fixed != null ? fixed : labelFor(a, sem, index));
            if (sem != null && !sem.keywords().isEmpty()) {
                keywordsOf.put(a.id(), words(sem.keywords()));
            } else {
                // 분석 전: 기사 키워드(제목 기반) + 밑줄 키워드
                List<String> kw = new ArrayList<>(a.keywords());
                if (!mine.isEmpty()) kw.addAll(highlightKeywords(mine, index));
                keywordsOf.put(a.id(), kw);
            }
            titleWordsOf.put(a.id(), sem != null && !sem.titleKeywords().isEmpty()
                    ? words(sem.titleKeywords()) : a.keywords());
            if (sem != null && sem.vector() != null) vectorOf.put(a.id(), sem.vector());
        }

        return new Insights(index, interests, recommendations, mapArticles,
                relations(mapArticles, keywordsOf, titleWordsOf, vectorOf, userLinks), labels);
    }

    /** 기사별 핵심 단어를 모아 '내 관심 키워드' (여러 기사에 나올수록 큼) */
    private static List<WeightedKeyword> interestsFromSemantics(Set<String> scrapped,
                                                                Map<String, ArticleSemantics> semantics) {
        Map<String, Float> sum = new LinkedHashMap<>();
        Map<String, String> display = new HashMap<>();
        for (String id : scrapped) {
            ArticleSemantics sem = semantics.get(id);
            if (sem == null) continue;
            for (WeightedKeyword k : sem.keywords()) {
                String key = k.word().toLowerCase(Locale.ROOT);
                sum.merge(key, k.weight(), Float::sum);
                display.putIfAbsent(key, k.word());
            }
        }
        List<Map.Entry<String, Float>> sorted = new ArrayList<>(sum.entrySet());
        sorted.sort(Comparator.comparingDouble((Map.Entry<String, Float> e) -> e.getValue()).reversed());
        List<WeightedKeyword> result = new ArrayList<>();
        if (sorted.isEmpty()) return result;
        float max = sorted.get(0).getValue();
        for (int i = 0; i < Math.min(8, sorted.size()); i++) {
            result.add(new WeightedKeyword(display.get(sorted.get(i).getKey()), sorted.get(i).getValue() / max));
        }
        return result;
    }

    /**
     * 버블 연결.
     * - 두 기사 모두 벡터가 있으면: 코사인 유사도 ≥ LINK_SIMILARITY (0.54↑ 굵게, 0.62↑ 더 굵게),
     *   또는 그 버블에게 가장 비슷한 버블이고 ≥ NEAREST_SIMILARITY 일 때
     *   또는 제목의 핵심 단어가 같을 때 (예: 둘 다 'G20' 기사)
     * - 그 밖에는: 같은 키워드가 있을 때
     * 버블마다 가장 강한 연결 LINKS_PER_BUBBLE 개만 남긴다.
     * 사용자가 직접 묶은 쌍(userLinks)은 그와 상관없이 모두 넣고, 가장 강하게(Relation.USER) 당긴다.
     */
    public static List<Relation> relations(List<Article> articles, Map<String, List<String>> keywordsOf,
                                    Map<String, List<String>> titleWordsOf, Map<String, float[]> vectorOf,
                                    List<Relation> userLinks) {
        // 지도에 있는 버블끼리의 사용자 묶음
        Set<String> onMap = new HashSet<>();
        for (Article a : articles) onMap.add(a.id());
        Set<String> userPairs = new HashSet<>(); // 직접 묶었거나 떼어 놓은 쌍: AI 가 손대지 않는다
        List<Relation> user = new ArrayList<>();
        for (Relation r : userLinks) {
            if (!onMap.contains(r.a()) || !onMap.contains(r.b())) continue;
            if (userPairs.add(pairKey(r.a(), r.b())) && r.isUserLink()) user.add(r);
        }

        record Candidate(Relation relation, float score) {
        }
        // 버블마다 가장 비슷한 버블 (벡터가 있는 것끼리)
        Map<String, String> nearest = new HashMap<>();
        Map<String, Float> nearestSim = new HashMap<>();
        for (Article x : articles) {
            float[] vx = vectorOf.get(x.id());
            if (vx == null) continue;
            for (Article y : articles) {
                float[] vy = vectorOf.get(y.id());
                if (y == x || vy == null) continue;
                float sim = Vectors.dot(vx, vy);
                if (sim > nearestSim.getOrDefault(x.id(), -1f)) {
                    nearestSim.put(x.id(), sim);
                    nearest.put(x.id(), y.id());
                }
            }
        }

        List<Candidate> all = new ArrayList<>();
        for (int i = 0; i < articles.size(); i++) {
            for (int j = i + 1; j < articles.size(); j++) {
                String a = articles.get(i).id();
                String b = articles.get(j).id();
                if (userPairs.contains(pairKey(a, b))) continue; // 사용자가 묶은 쌍은 아래에서 따로
                List<String> shared = sharedWords(keywordsOf.get(a), keywordsOf.get(b));
                float[] va = vectorOf.get(a);
                float[] vb = vectorOf.get(b);
                if (va != null && vb != null) {
                    float sim = Vectors.dot(va, vb);
                    boolean mutualBest = b.equals(nearest.get(a)) || a.equals(nearest.get(b));
                    boolean sameTitleWord = !sharedWords(titleWordsOf.get(a), titleWordsOf.get(b)).isEmpty();
                    if (sim < LINK_SIMILARITY && !(mutualBest && sim >= NEAREST_SIMILARITY) && !sameTitleWord) {
                        continue;
                    }
                    if (sameTitleWord) sim = Math.max(sim, LINK_SIMILARITY);
                    int strength = sim >= 0.62f ? 3 : sim >= 0.54f ? 2 : 1;
                    all.add(new Candidate(new Relation(a, b, shared, strength), sim));
                } else if (!shared.isEmpty()) {
                    int strength = Math.min(shared.size(), 3);
                    all.add(new Candidate(new Relation(a, b, shared, strength), 0.5f + 0.05f * strength));
                }
            }
        }
        all.sort(Comparator.comparingDouble((Candidate c) -> c.score).reversed());
        Map<String, Integer> degree = new HashMap<>();
        Set<Relation> keep = new LinkedHashSet<>();
        for (Candidate c : all) {
            Relation r = c.relation;
            int da = degree.getOrDefault(r.a(), 0);
            int db = degree.getOrDefault(r.b(), 0);
            // 아직 연결이 적은 버블이 하나라도 있으면 잇는다 (각 버블의 가장 강한 연결이 빠지지 않게)
            if (da >= LINKS_PER_BUBBLE && db >= LINKS_PER_BUBBLE) continue;
            keep.add(r);
            degree.put(r.a(), da + 1);
            degree.put(r.b(), db + 1);
        }
        List<Relation> result = new ArrayList<>(user);
        result.addAll(keep);
        return result;
    }

    private static String pairKey(String a, String b) {
        return a.compareTo(b) < 0 ? a + '\u0000' + b : b + '\u0000' + a;
    }

    private static List<String> sharedWords(@Nullable List<String> a, @Nullable List<String> b) {
        List<String> shared = new ArrayList<>();
        if (a == null || b == null) return shared;
        for (String k : a) {
            for (String other : b) {
                if (other.equalsIgnoreCase(k)) {
                    shared.add(k);
                    break;
                }
            }
        }
        return shared;
    }

    private static List<String> words(List<WeightedKeyword> keywords) {
        List<String> out = new ArrayList<>();
        for (WeightedKeyword k : keywords) out.add(k.word());
        return out;
    }

    /**
     * 버블 제목: 기사 제목을 단어식으로 줄인 말 (10자 이내, 예: "푸틴 비판"). 밑줄과는 상관없다.
     * 형태소 분석 결과(제목의 핵심 단어, 중요한 순)가 있으면 그것으로, 아직 없으면 TF-IDF,
     * 그것도 안 되면 제목 앞부분을 자른다.
     */
    static String labelFor(Article a, @Nullable ArticleSemantics semantics, CorpusIndex index) {
        if (semantics != null && !semantics.titleKeywords().isEmpty()) {
            String label = KeywordEngine.shortLabel(words(semantics.titleKeywords()));
            if (label != null) return label;
        }
        return KeywordEngine.titleLabel(a.title(), index);
    }

    /** 한 기사에서 밑줄 친 문장들의 핵심 키워드 (분석 결과가 아직 없을 때 쓰는 TF-IDF 방식) */
    static List<String> highlightKeywords(List<Highlight> highlights, CorpusIndex index) {
        StringBuilder text = new StringBuilder();
        for (Highlight h : highlights) text.append(h.text()).append(' ');
        List<String> words = new ArrayList<>();
        for (WeightedKeyword k : KeywordEngine.extractKeywords(text.toString(), index, 6)) words.add(k.word());
        return words;
    }
}
