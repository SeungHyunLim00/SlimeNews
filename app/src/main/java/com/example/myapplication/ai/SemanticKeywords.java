package com.example.myapplication.ai;

import androidx.annotation.Nullable;

import com.example.myapplication.data.WeightedKeyword;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 밑줄 친 문장에서 핵심 단어를 고른다. KeyBERT와 같은 방식이다.
 *
 * <p>후보는 {@link KoreanNouns}가 뽑은 명사다. 문장과 뜻이 가까운 정도(임베딩 코사인)에 0.6, 드물면서 자주 나온
 * 정도(TF-IDF)에 0.4를 곱해 더한 점수로 줄을 세운다. 임베딩만 쓰지 않는 건 한국어 단어 하나로는 점수가 흔들려서다.
 * 2026년 12월에 재 보니 '기준금리'가 4위로 밀렸다.
 *
 * <p>이미 고른 단어와 겹치거나(기준금리와 금리) 뜻이 거의 같은 단어는 건너뛴다. 임베딩 모델이 없으면 TF-IDF만으로
 * 고른다.
 */
public final class SemanticKeywords {
    private SemanticKeywords() {
    }

    /** 후보가 많으면 TF-IDF 상위 몇 개만 임베딩한다 (단어 하나 = 문장 하나만큼 계산이 들어서) */
    static final int MAX_EMBEDDED_CANDIDATES = 12;
    private static final float EMBEDDING_WEIGHT = 0.6f;
    /** 이미 고른 단어와 이만큼 비슷하면 같은 뜻으로 본다 */
    private static final float SAME_MEANING = 0.88f;

    private record Scored(String word, float tfidf, float score, @Nullable float[] vector) {
    }

    /**
     * @param candidates  후보 단어와 등장 횟수
     * @param documentVec 문장 전체 벡터 (없으면 null)
     * @param wordVector  후보 단어의 벡터를 주는 함수. 모델이 없으면 null이고, 함수가 null을 돌려줘도 된다
     */
    public static List<WeightedKeyword> pick(Map<String, Integer> candidates, CorpusIndex index,
                                             @Nullable float[] documentVec,
                                             @Nullable Function<String, float[]> wordVector, int limit) {
        List<WeightedKeyword> result = new ArrayList<>();
        if (candidates.isEmpty()) return result;

        // 먼저 TF-IDF로 줄을 세운다.
        List<Scored> list = new ArrayList<>();
        for (Map.Entry<String, Integer> e : candidates.entrySet()) {
            float tfidf = (1f + (float) Math.log(e.getValue())) * index.idf(e.getKey());
            list.add(new Scored(e.getKey(), tfidf, tfidf, null));
        }
        list.sort(Comparator.comparingDouble((Scored s) -> s.tfidf).reversed());
        if (list.size() > MAX_EMBEDDED_CANDIDATES) list = new ArrayList<>(list.subList(0, MAX_EMBEDDED_CANDIDATES));

        // 임베딩 점수를 섞는다.
        boolean useEmbedding = documentVec != null && wordVector != null;
        float[] cos = new float[list.size()];
        float[][] vectors = new float[list.size()][];
        if (useEmbedding) {
            for (int i = 0; i < list.size(); i++) {
                vectors[i] = wordVector.apply(list.get(i).word);
                if (vectors[i] == null) {
                    useEmbedding = false;
                    break;
                }
                cos[i] = Vectors.dot(documentVec, vectors[i]);
            }
        }
        float[] tf = new float[list.size()];
        for (int i = 0; i < list.size(); i++) tf[i] = list.get(i).tfidf;
        float[] tfN = minMax(tf);
        float[] cosN = useEmbedding ? minMax(cos) : null;

        List<Scored> scored = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            float score = useEmbedding ? EMBEDDING_WEIGHT * cosN[i] + (1 - EMBEDDING_WEIGHT) * tfN[i] : tfN[i];
            scored.add(new Scored(list.get(i).word, list.get(i).tfidf, score, useEmbedding ? vectors[i] : null));
        }
        scored.sort(Comparator.comparingDouble((Scored s) -> s.score).reversed());

        // 겹치거나 뜻이 같은 단어는 건너뛰며 limit개를 채운다.
        List<Scored> picked = new ArrayList<>();
        for (Scored s : scored) {
            if (picked.size() >= limit) break;
            boolean duplicate = false;
            for (Scored p : picked) {
                if (overlaps(p.word, s.word)
                        || (p.vector != null && s.vector != null && Vectors.dot(p.vector, s.vector) >= SAME_MEANING)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) picked.add(s);
        }
        float top = picked.isEmpty() ? 1f : Math.max(picked.get(0).score, 1e-6f);
        for (Scored s : picked) result.add(new WeightedKeyword(s.word, Math.max(0.05f, s.score / top)));
        return result;
    }

    /** 0~1로 늘이기 (모두 같으면 1) */
    private static float[] minMax(float[] v) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (float x : v) {
            min = Math.min(min, x);
            max = Math.max(max, x);
        }
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) out[i] = max - min < 1e-6f ? 1f : (v[i] - min) / (max - min);
        return out;
    }

    private static boolean overlaps(String a, String b) {
        String x = a.toLowerCase(Locale.ROOT);
        String y = b.toLowerCase(Locale.ROOT);
        return x.contains(y) || y.contains(x);
    }
}
