package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.ai.Noun;
import com.example.myapplication.ai.NounCollector;
import com.example.myapplication.ai.NounCollector.Morph;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 형태소 조각에서 명사 고르기. Kiwi는 JVM에서 돌지 않아서 실제로 나온 분석 결과를 적어 두고 쓴다. */
public class NounCollectorTest {

    /** @param morphs "조각/품사/시작/끝"을 띄어쓰기로 이은 글 */
    private static List<Noun> collect(String text, String morphs) {
        List<Morph> list = new ArrayList<>();
        for (String m : morphs.split(" ")) {
            String[] p = m.split("/");
            list.add(new Morph(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3])));
        }
        return NounCollector.collect(text, list);
    }

    private static List<String> words(List<Noun> nouns) {
        List<String> words = new ArrayList<>();
        for (Noun n : nouns) words.add(n.word());
        return words;
    }

    @Test
    public void joinsPiecesOfOneWord() {
        List<Noun> nouns = collect("무소속 조희대 의원이 G20에서 F-35 물량을 확보했다",
                "무/XPN/0/1 소속/NNG/1/3 조희대/NNP/4/7 의원/NNG/8/10 이/JKS/10/11 G/SL/12/13 20/SN/13/15 "
                        + "에서/JKB/15/17 F/SL/18/19 -/SO/19/20 35/SN/20/22 물량/NNG/23/25 을/JKO/25/26 "
                        + "확보/NNG/27/29 하/XSV/29/30 었/EP/29/30 다/EF/30/31");

        assertEquals(Arrays.asList("무소속", "조희대", "의원", "G20", "F-35", "물량", "확보"), words(nouns));
        assertTrue(nouns.get(1).proper());
        assertFalse(nouns.get(2).proper());
        assertTrue(nouns.get(6).verbal()); // '확보했다'
        assertFalse(nouns.get(5).verbal());
    }

    @Test
    public void dropsLooseSuffixes() {
        // 지지자들은 지지자, 정치적은 정치. 상승률과 공시가는 붙은 채로 한 단어다
        assertEquals(Arrays.asList("개혁신당", "지지자", "공시가", "상승률", "정치", "반발"),
                words(collect("개혁신당 지지자들, 공시가 상승률에 정치적 반발",
                        "개혁/NNG/0/2 신/XPN/2/3 당/NNG/3/4 지지자/NNG/5/8 들/XSN/8/9 ,/SP/9/10 공시/NNG/11/13 "
                                + "가/XSN/13/14 상승/NNG/15/17 률/XSN/17/18 에/JKG/18/19 정치/NNG/20/22 "
                                + "적/XSN/22/23 반발/NNG/24/26")));
    }

    @Test
    public void cutsParticleLeftOnUnknownName() {
        assertEquals(Arrays.asList("튀르키예", "F-35"),
                words(collect("美, 튀르키예에 F-35 48대 판다",
                        "美/SH/0/1 ,/SP/1/2 튀르키예에/NNG/3/8 F/SL/9/10 -/SO/10/11 35/SN/11/13 48/SN/14/16 "
                                + "대/NNB/16/17 팔/VV/18/19 ᆫ다/EF/18/20")));
    }

    @Test
    public void titleWordsCountTwice() {
        List<Noun> all = NounCollector.combine(
                Collections.singletonList(new Noun("금리", 1, false, false)),
                Collections.singletonList(Arrays.asList(new Noun("금리", 1, false, true),
                        new Noun("환율", 1, false, true))));

        assertEquals(Arrays.asList("금리", "환율"), words(all));
        assertEquals(3, all.get(0).count());
        assertFalse(all.get(0).verbal()); // 제목에서는 명사로 쓰였다
        assertTrue(all.get(1).verbal());
    }
}
