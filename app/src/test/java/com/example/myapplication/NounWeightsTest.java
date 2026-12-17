package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.ai.CorpusDoc;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.Noun;
import com.example.myapplication.ai.NounWeights;
import com.example.myapplication.ai.SemanticKeywords;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 명사가 얼마나 흔한지 세고, 두 기사의 단어가 겹치는지 보기 */
public class NounWeightsTest {

    /** 기사 100개: 모두 AI가 나오고, 5개에 조희대가, 1개에 said가 나온다 */
    private static CorpusIndex index() {
        List<CorpusDoc> docs = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            String text = "AI 소식 " + i + (i < 5 ? " 조희대가 말했다" : "") + (i == 99 ? " said" : "");
            docs.add(new CorpusDoc(text, Collections.emptyList()));
        }
        return CorpusIndex.build(docs);
    }

    private static Noun name(String word) {
        return new Noun(word, 1, true, false);
    }

    @Test
    public void commonWordsDoNotJoinArticles() {
        CorpusIndex index = index();
        List<Noun> a = Arrays.asList(name("AI"), name("조희대"), Noun.plain("정부", 1));

        // AI는 모든 기사에 나오고 '정부'는 어떤 기사에나 나올 수 있는 말이라 근거가 못 된다
        assertEquals(Collections.singletonList("조희대"), NounWeights.shared(a, a, index));
        assertTrue(NounWeights.shared(Collections.singletonList(name("ai")), a, index).isEmpty());
    }

    @Test
    public void latinWordsMatchWhole() {
        List<CorpusDoc> docs = new ArrayList<>();
        for (int i = 0; i < 20; i++) docs.add(new CorpusDoc("he said so", Collections.emptyList()));
        CorpusIndex index = CorpusIndex.build(docs);

        // said 안의 ai는 세지 않으므로 흔한 말이 아니다
        assertEquals(1, NounWeights.shared(Collections.singletonList(name("AI")),
                Collections.singletonList(name("AI")), index).size());
    }

    @Test
    public void overlapIsOneForSameWords() {
        List<Noun> a = Arrays.asList(name("조희대"), Noun.plain("탄핵심판", 2));
        List<Noun> b = Collections.singletonList(Noun.plain("날씨", 1));

        assertEquals(1f, NounWeights.overlap(NounWeights.table(a, index()), NounWeights.table(a, index())), 1e-4);
        assertEquals(0f, NounWeights.overlap(NounWeights.table(a, index()), NounWeights.table(b, index())), 0f);
    }

    @Test
    public void namesComeBeforeGeneralWords() {
        List<Noun> nouns = Arrays.asList(Noun.plain("확보", 1), Noun.plain("지분", 1), name("러트닉"));

        assertEquals("러트닉", SemanticKeywords.pick(nouns, index(), null, null, 3).get(0).word());
        assertEquals("확보", SemanticKeywords.pick(nouns, index(), null, null, 3).get(2).word());
    }
}
