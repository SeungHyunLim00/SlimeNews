package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.Noun;
import com.example.myapplication.ai.SemanticKeywords;
import com.example.myapplication.ai.Vectors;
import com.example.myapplication.data.WeightedKeyword;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 명사 후보에서 핵심 단어 고르기 */
public class SemanticKeywordsTest {

    @Test
    public void embeddingScoreReordersCandidates() {
        List<Noun> candidates = Arrays.asList(Noun.plain("부담", 1), Noun.plain("기준금리", 1),
                Noun.plain("동결", 1));
        // 가짜 임베딩: 문서는 x 축, 기준금리는 문서와 같은 방향, 부담은 반대쪽
        float[] doc = Vectors.normalize(new float[]{1f, 0f, 0f});
        Map<String, float[]> vec = new HashMap<>();
        vec.put("기준금리", Vectors.normalize(new float[]{1f, 0.1f, 0f}));
        vec.put("동결", Vectors.normalize(new float[]{0.5f, 0.5f, 0f}));
        vec.put("부담", Vectors.normalize(new float[]{0f, 1f, 0f}));

        List<WeightedKeyword> picked = SemanticKeywords.pick(candidates, CorpusIndex.EMPTY, doc, vec::get, 2);
        assertEquals("기준금리", picked.get(0).word());
        assertEquals(1f, picked.get(0).weight(), 1e-6);
        assertEquals("동결", picked.get(1).word());
    }

    @Test
    public void overlappingWordsAreNotPickedTwice() {
        List<Noun> candidates = Arrays.asList(Noun.plain("금리", 2), Noun.plain("기준금리", 2),
                Noun.plain("환율", 1));
        List<WeightedKeyword> picked = SemanticKeywords.pick(candidates, CorpusIndex.EMPTY, null, null, 2);
        assertEquals(2, picked.size());
        assertTrue(picked.stream().anyMatch(k -> k.word().equals("환율"))); // 금리·기준금리 중 하나만
    }
}
