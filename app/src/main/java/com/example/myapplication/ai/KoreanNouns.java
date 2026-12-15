package com.example.myapplication.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import kr.co.shineware.nlp.komoran.constant.DEFAULT_MODEL;
import kr.co.shineware.nlp.komoran.core.Komoran;
import kr.co.shineware.nlp.komoran.model.KomoranResult;
import kr.co.shineware.nlp.komoran.model.Token;

/**
 * 한국어 형태소 분석기(KOMORAN, Apache 2.0)로 문장에서 명사만 뽑는다 → 키워드 후보.
 * 예) "한국은행이 기준금리를 동결하면서" → 한국은행, 기준금리, 동결
 * (예전 방식은 조사를 대충 떼어 "개가", "조회하" 같은 엉뚱한 단어가 나왔다)
 *
 * 처음 만들 때 사전(약 1.7MB)을 읽느라 1~2초 걸리므로 백그라운드 스레드에서 한 번만 만든다.
 * 한 스레드에서만 쓴다.
 */
public final class KoreanNouns {

    private final Komoran komoran = new Komoran(DEFAULT_MODEL.LIGHT);

    /** 명사·고유명사·외국어(AI, HBM) */
    private static boolean isNounTag(String pos) {
        return pos.equals("NNG") || pos.equals("NNP") || pos.equals("SL");
    }

    /**
     * 후보 단어와 등장 횟수 (처음 나온 순서대로).
     * 붙어 있는 명사는 하나로 합친 것도 후보로 넣는다 (가계 + 대출 → 가계대출).
     */
    public Map<String, Integer> candidates(String text) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (text == null || text.trim().isEmpty()) return counts;
        KomoranResult result = komoran.analyze(text);
        List<Token> tokens = result.getTokenList();

        List<Token> run = new ArrayList<>();
        for (Token t : tokens) {
            boolean continues = !run.isEmpty() && run.get(run.size() - 1).getEndIndex() == t.getBeginIndex();
            // 외국어 바로 뒤에 붙은 숫자도 명사 묶음에 넣는다 (G + 20 → G20)
            boolean noun = isNounTag(t.getPos())
                    || (t.getPos().equals("SN") && continues && run.get(run.size() - 1).getPos().equals("SL"));
            if (noun && (run.isEmpty() || continues)) {
                run.add(t);
                continue;
            }
            flush(run, text, counts);
            run.clear();
            if (noun) run.add(t);
        }
        flush(run, text, counts);
        return counts;
    }

    /**
     * 붙어 있는 명사 묶음은 합친 말 하나만 후보로 넣는다 (인공 + 지능 → 인공지능).
     * 나눠서도 넣었더니 키워드·태그가 '인공', '지능' 처럼 쪼개져 나왔다.
     * 합친 말이 너무 길거나 쓸 수 없으면 그때만 낱말로 넣는다.
     */
    private static void flush(List<Token> run, String text, Map<String, Integer> counts) {
        if (run.isEmpty()) return;
        if (run.size() > 1) {
            int begin = run.get(0).getBeginIndex();
            int end = run.get(run.size() - 1).getEndIndex();
            if (begin >= 0 && end <= text.length()) {
                String joined = text.substring(begin, end).trim();
                if (isUsable(joined)) {
                    add(joined, counts);
                    return;
                }
            }
        }
        for (Token t : run) add(t.getMorph(), counts);
    }

    private static void add(String word, Map<String, Integer> counts) {
        String w = word.trim();
        if (!isUsable(w)) return;
        counts.merge(w, 1, Integer::sum);
    }

    /** 한 글자 명사(것·수·등), 숫자, 불용어(관계자·이번 …)는 뺀다 */
    static boolean isUsable(String w) {
        if (w.length() < 2 || w.length() > 12) return false;
        if (Character.isDigit(w.charAt(0))) return false;
        return !KeywordEngine.isStopword(w);
    }
}
