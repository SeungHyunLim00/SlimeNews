package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KoreanNouns;
import com.example.myapplication.ai.SemanticKeywords;
import com.example.myapplication.ai.Vectors;
import com.example.myapplication.data.WeightedKeyword;

import org.junit.BeforeClass;
import org.junit.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 형태소 분석기 후보 + 임베딩 점수로 핵심 단어 고르기 */
public class SemanticKeywordsTest {

    private static KoreanNouns nouns;

    @BeforeClass
    public static void load() {
        nouns = new KoreanNouns(); // KOMORAN 사전은 jar 안에 있어 JVM 테스트에서도 읽힌다
    }

    @Test
    public void nounsAreCleanCandidates() {
        Map<String, Integer> c = nouns.candidates("한국은행이 기준금리를 동결하면서 가계대출 부담이 커졌다");
        assertTrue(c.toString(), c.containsKey("한국은행"));
        assertTrue(c.toString(), c.containsKey("기준금리") || c.containsKey("금리"));
        assertTrue(c.toString(), c.containsKey("가계대출") || c.containsKey("대출"));
        // 예전 방식에서 나오던 조사·어미 붙은 조각은 후보가 아니다
        for (String w : c.keySet()) {
            assertFalse(w, w.endsWith("이") || w.endsWith("를") || w.endsWith("다"));
        }
        Map<String, Integer> c2 = nouns.candidates("잔여석을 조회하세요. 개가 짖었다");
        assertFalse(c2.toString(), c2.containsKey("조회하"));
        assertFalse(c2.toString(), c2.containsKey("개가"));
        // 영어 약어도 후보
        assertTrue(nouns.candidates("AI 반도체 HBM 양산").containsKey("HBM"));
    }

    @Test
    public void embeddingScoreReordersCandidates() {
        Map<String, Integer> candidates = new LinkedHashMap<>();
        candidates.put("부담", 1);
        candidates.put("기준금리", 1);
        candidates.put("동결", 1);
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
        Map<String, Integer> candidates = new LinkedHashMap<>();
        candidates.put("금리", 2);
        candidates.put("기준금리", 2);
        candidates.put("환율", 1);
        List<WeightedKeyword> picked = SemanticKeywords.pick(candidates, CorpusIndex.EMPTY, null, null, 2);
        assertEquals(2, picked.size());
        assertTrue(picked.stream().anyMatch(k -> k.word().equals("환율"))); // 금리·기준금리 중 하나만
    }
}
