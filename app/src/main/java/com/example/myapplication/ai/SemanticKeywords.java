package com.example.myapplication.ai;

import androidx.annotation.Nullable;

import com.example.myapplication.data.WeightedKeyword;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * 글에서 뽑은 명사 중 핵심 단어를 고른다.
 *
 * <p>{@link NounWeights}로 줄을 세우고, 임베딩 모델이 있으면 글과 뜻이 가까운 정도를 조금 섞는다. 예전에는 임베딩을 더
 * 크게(0.6) 봤는데, 한국어 단어 하나로는 점수가 흔들려서 '확보', '국내' 같은 말이 위로 올라왔다.
 *
 * <p>이미 고른 단어와 겹치거나(기준금리와 금리) 뜻이 거의 같은 단어는 건너뛴다.
 */
public final class SemanticKeywords {
    private SemanticKeywords() {
    }

    /** 후보가 많으면 점수가 높은 몇 개만 임베딩한다. 단어 하나에도 문장 하나만큼 계산이 든다. */
    static final int MAX_EMBEDDED_CANDIDATES = 12;
    private static final float EMBEDDING_WEIGHT = 0.3f;
    /** 후보끼리 글과 가까운 정도가 이만큼도 차이 나지 않으면, 그 차이를 크게 늘려 보지 않는다. */
    private static final float MIN_SPREAD = 0.12f;
    /** 이미 고른 단어와 이만큼 비슷하면 같은 뜻으로 본다 */
    private static final float SAME_MEANING = 0.88f;

    private record Scored(String word, float score, @Nullable float[] vector) {
    }

    /**
     * @param documentVec 글 전체 벡터 (없으면 null)
     * @param wordVector  후보 단어의 벡터를 주는 함수. 모델이 없으면 null이고, 함수가 null을 돌려줘도 된다
     */
    public static List<WeightedKeyword> pick(List<Noun> candidates, CorpusIndex index,
                                             @Nullable float[] documentVec,
                                             @Nullable Function<String, float[]> wordVector, int limit) {
        List<WeightedKeyword> result = new ArrayList<>();
        if (candidates.isEmpty()) return result;

        List<Scored> scored = new ArrayList<>();
        for (Noun n : candidates) scored.add(new Scored(n.word(), NounWeights.weight(n, index), null));
        scored.sort(Comparator.comparingDouble((Scored s) -> s.score).reversed());
        if (scored.size() > MAX_EMBEDDED_CANDIDATES) {
            scored = new ArrayList<>(scored.subList(0, MAX_EMBEDDED_CANDIDATES));
        }
        if (documentVec != null && wordVector != null) {
            scored = mixEmbedding(scored, documentVec, wordVector);
        }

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

    /** 단어 점수와 '글과 가까운 정도'를 각각 0~1로 맞춰 더한다. 벡터를 하나라도 못 구하면 받은 그대로 돌려준다. */
    private static List<Scored> mixEmbedding(List<Scored> scored, float[] documentVec,
                                             Function<String, float[]> wordVector) {
        float[][] vectors = new float[scored.size()][];
        float[] closeness = new float[scored.size()];
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int i = 0; i < vectors.length; i++) {
            vectors[i] = wordVector.apply(scored.get(i).word);
            if (vectors[i] == null) return scored;
            closeness[i] = Vectors.dot(documentVec, vectors[i]);
            min = Math.min(min, closeness[i]);
            max = Math.max(max, closeness[i]);
        }
        float top = scored.get(0).score;
        float spread = Math.max(max - min, MIN_SPREAD);
        List<Scored> mixed = new ArrayList<>();
        for (int i = 0; i < vectors.length; i++) {
            Scored s = scored.get(i);
            float score = (1 - EMBEDDING_WEIGHT) * s.score / top
                    + EMBEDDING_WEIGHT * (closeness[i] - min) / spread;
            mixed.add(new Scored(s.word, score, vectors[i]));
        }
        mixed.sort(Comparator.comparingDouble((Scored s) -> s.score).reversed());
        return mixed;
    }

    private static boolean overlaps(String a, String b) {
        String x = a.toLowerCase(Locale.ROOT);
        String y = b.toLowerCase(Locale.ROOT);
        return x.contains(y) || y.contains(x);
    }
}
