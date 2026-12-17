package com.example.myapplication.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 형태소 분석 결과에서 키워드로 쓸 명사를 골라낸다. 분석기와 떨어져 있어서 분석기 없이도 테스트할 수 있다. */
public final class NounCollector {

    private static final int MAX_LENGTH = 12;

    /** 명사 뒤에 붙지만 단어로 치지 않는 말. 시민들은 시민, 정치적은 정치가 된다. */
    private static final Set<String> LOOSE_SUFFIXES = new HashSet<>(Arrays.asList(
            "들", "님", "씨", "째", "별", "당", "경", "쯤", "어치", "가량", "끼리", "하", "적", "상", "간"));

    /** 사전에 없는 말이면 분석기가 조사까지 한 단어로 볼 때가 있다 (튀르키예에). 명사는 이 글자로 거의 끝나지 않는다. */
    private static final String STRAY_ENDINGS = "에를땐";

    private NounCollector() {
    }

    /** 분석기가 나눈 조각 하나. begin과 end는 원문에서의 위치다. */
    public record Morph(String form, String tag, int begin, int end) {

        boolean isNoun() {
            return tag.equals("NNG") || tag.equals("NNP") || isLatin();
        }

        boolean isLatin() {
            return tag.equals("SL");
        }
    }

    /**
     * 붙어 있는 조각을 이어 명사로 만든다. 무+소속은 무소속, 상승+률은 상승률, F+-+35는 F-35가 된다.
     * 인공+지능을 나눠 두면 키워드가 '인공'과 '지능'으로 쪼개져서 붙어 있는 명사는 늘 합친다.
     */
    public static List<Noun> collect(String text, List<Morph> morphs) {
        Map<String, Noun> found = new LinkedHashMap<>();
        List<Morph> run = new ArrayList<>();
        for (int i = 0; i < morphs.size(); i++) {
            Morph morph = morphs.get(i);
            Morph last = run.isEmpty() ? null : run.get(run.size() - 1);
            boolean attached = last != null && last.end() == morph.begin();
            boolean starts = morph.isNoun() || morph.tag().equals("XPN");
            if (attached && (starts || continues(morph, last, i + 1 < morphs.size() ? morphs.get(i + 1) : null))) {
                run.add(morph);
                continue;
            }
            addRun(run, text, morph, found);
            run.clear();
            if (starts) {
                run.add(morph);
            }
        }
        addRun(run, text, null, found);
        return new ArrayList<>(found.values());
    }

    /** 명사는 아니지만 앞 명사에 이어 붙일 조각인지 */
    private static boolean continues(Morph morph, Morph last, Morph next) {
        switch (morph.tag()) {
            case "XSN":
                return !LOOSE_SUFFIXES.contains(morph.form());
            case "SN": // G20, F-35
                return last.isLatin() || last.form().equals("-");
            default:
                return morph.form().equals("-") && last.isLatin()
                        && next != null && next.tag().equals("SN") && next.begin() == morph.end();
        }
    }

    /** @param next 묶음 바로 다음 조각. 문장이 끝났으면 null */
    private static void addRun(List<Morph> run, String text, Morph next, Map<String, Noun> found) {
        // '신'이나 '무'만 남으면 뜻이 없다.
        while (!run.isEmpty() && run.get(run.size() - 1).tag().equals("XPN")) {
            run.remove(run.size() - 1);
        }
        boolean hasNoun = false;
        boolean proper = false;
        for (Morph m : run) {
            hasNoun |= m.isNoun();
            proper |= m.tag().equals("NNP") || m.isLatin();
        }
        if (!hasNoun) {
            return;
        }
        int end = run.get(run.size() - 1).end();
        boolean verbal = next != null && next.begin() == end
                && (next.tag().equals("XSV") || next.tag().equals("XSA"));
        String joined = text.substring(run.get(0).begin(), end);
        if (joined.length() <= MAX_LENGTH) {
            add(new Noun(joined, 1, proper, verbal), found);
            return;
        }
        // 합친 말이 너무 길면 낱말로 넣는다.
        for (Morph m : run) {
            if (m.isNoun()) {
                add(new Noun(m.form(), 1, !m.tag().equals("NNG"), verbal), found);
            }
        }
    }

    private static void add(Noun noun, Map<String, Noun> found) {
        String word = noun.word();
        int last = word.length() - 1;
        if (!noun.proper() && word.length() >= 3 && STRAY_ENDINGS.indexOf(word.charAt(last)) >= 0) {
            word = word.substring(0, last);
        }
        if (isUsable(word)) {
            merge(new Noun(word, noun.count(), noun.proper(), noun.verbal()), found);
        }
    }

    private static void merge(Noun noun, Map<String, Noun> found) {
        found.merge(noun.word().toLowerCase(Locale.ROOT), noun, (a, b) -> new Noun(a.word(), a.count() + b.count(),
                a.proper() || b.proper(), a.verbal() && b.verbal()));
    }

    /** 한 글자 명사, 숫자로 시작하는 말, 불용어(관계자, 이번 등)는 뺀다. */
    private static boolean isUsable(String word) {
        return word.length() >= 2 && !Character.isDigit(word.charAt(0)) && !KeywordEngine.isStopword(word);
    }

    /** 제목과 하이라이트의 명사를 하나로 합친다. 제목에는 핵심만 들어가므로 두 배로 센다. */
    public static List<Noun> combine(List<Noun> title, List<List<Noun>> quotes) {
        Map<String, Noun> found = new LinkedHashMap<>();
        for (Noun n : title) {
            merge(new Noun(n.word(), n.count() * 2, n.proper(), n.verbal()), found);
        }
        for (List<Noun> quote : quotes) {
            for (Noun n : quote) {
                merge(n, found);
            }
        }
        return new ArrayList<>(found.values());
    }
}
