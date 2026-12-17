package com.example.myapplication.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 명사가 기사를 얼마나 잘 나타내는지 점수를 매기고, 그 점수로 두 기사의 단어가 얼마나 겹치는지 잰다.
 *
 * <p>숫자는 2026년 12월에 모은 기사 1,068개와, 지도에서 직접 묶거나 떼어 놓은 13쌍으로 맞췄다.
 */
public final class NounWeights {

    private static final float COMMON_NOUN = 0.75f;
    private static final float VERBAL = 0.7f;
    private static final float WEAK = 0.4f;
    private static final float LONG_WORD = 1.15f;
    /** 이보다 드문 말은 모두 똑같이 드물다고 본다. 안 그러면 '포석'처럼 어쩌다 한 번 나온 말이 1위가 된다. */
    private static final float RARE_RATIO = 0.006f;
    /** 기사 중 이만큼보다 많이 나오면 흔한 말이다. 큰 사건의 이름은 많이 나와도 뜻이 있어서 고유명사는 너그럽게 본다. */
    private static final float COMMON_RATIO = 0.03f;
    private static final float COMMON_PROPER_RATIO = 0.08f;
    /** 기사가 적을 때 두세 번 나왔다고 흔한 말로 치지 않게 한다. */
    private static final int MIN_COMMON = 3;

    /** 어떤 기사에나 나와서 그 기사를 나타내지 못하는 말 */
    private static final Set<String> WEAK_WORDS = new HashSet<>(Arrays.asList(
            "대통령", "정부", "국회", "장관", "의원", "대표", "기업", "업체", "시장", "사회", "국가", "국민", "지역",
            "국내", "전국", "해외", "세계", "글로벌", "기술", "서비스", "정책", "사업", "산업", "제품", "사람", "시민",
            "여성", "남성", "청년", "최고", "최저", "최초", "처음", "시간", "시대", "순간", "공개", "관심", "시작",
            "성공", "발표", "개최", "문제", "대상", "추가", "확보", "확대", "추진", "강화", "개선", "지원", "운영",
            "사용", "이용", "포함", "발생", "내용", "사건", "규모", "계획", "현장", "일부", "대부분", "다수", "전체",
            "이상", "이하", "기준", "중심", "계기", "방식", "방안", "조치", "의미", "모습", "소식", "자리", "자신",
            "향후", "직전", "직접", "기대", "기대치", "요청", "요구", "제안", "태도", "행사", "전면", "각국", "한때",
            "한계", "형태", "사항", "복수", "소식통", "대응", "참여", "진출", "공동", "도입", "논의", "확정", "예정",
            "제공", "단독", "사진", "포토", "인사", "변화", "활동", "활용", "효과", "영향", "기회", "능력", "역할",
            "목표", "방향", "부분", "분야", "이야기", "주장", "규명", "이행", "시사", "고조", "용어", "화두", "뜻밖",
            "포석", "양국", "기능", "해석", "공략", "독자", "현지", "현지시간", "상대", "대신", "마련", "선정", "차지",
            "주목", "지속", "돌파", "도약", "개발", "성장", "기반"));

    private NounWeights() {
    }

    private static String key(Noun noun) {
        return noun.word().toLowerCase(Locale.ROOT);
    }

    /** 자주 나오고, 드물고, 고유명사일수록 크다. */
    static float weight(Noun noun, CorpusIndex index) {
        float mostRare = index.idf(Math.max(MIN_COMMON, Math.round(index.size() * RARE_RATIO)));
        float rarity = Math.min(index.idf(index.articlesWith(noun.word())), Math.max(1f, mostRare));
        float weight = (1f + (float) Math.log(noun.count())) * rarity;
        if (!noun.proper()) weight *= COMMON_NOUN;
        if (noun.verbal()) weight *= VERBAL;
        if (WEAK_WORDS.contains(key(noun))) weight *= WEAK;
        if (noun.word().length() >= 3) weight *= LONG_WORD;
        return weight;
    }

    /** 두 기사에 같이 나와도 이을 근거가 못 되는 말인지 */
    private static boolean isCommon(String word, boolean proper, CorpusIndex index) {
        float ratio = proper ? COMMON_PROPER_RATIO : COMMON_RATIO;
        return WEAK_WORDS.contains(word) || index.articlesWith(word) > Math.max(MIN_COMMON, index.size() * ratio);
    }

    /** 두 기사에 같이 나온, 흔하지 않은 명사 */
    public static List<String> shared(List<Noun> a, List<Noun> b, CorpusIndex index) {
        Map<String, Noun> other = new HashMap<>();
        for (Noun n : b) {
            other.put(key(n), n);
        }
        List<String> shared = new ArrayList<>();
        for (Noun n : a) {
            Noun same = other.get(key(n));
            if (same != null && !isCommon(key(n), n.proper() || same.proper(), index)) {
                shared.add(n.word());
            }
        }
        return shared;
    }

    /** 기사 하나를 '명사와 점수' 표로 바꾼다. {@link #overlap}에 넣는다. */
    public static Map<String, Float> table(List<Noun> nouns, CorpusIndex index) {
        Map<String, Float> table = new HashMap<>();
        for (Noun n : nouns) {
            table.put(key(n), weight(n, index));
        }
        return table;
    }

    /** 두 기사의 명사가 얼마나 겹치는지 (0~1, 코사인 유사도) */
    public static float overlap(Map<String, Float> a, Map<String, Float> b) {
        float dot = 0f;
        for (Map.Entry<String, Float> e : a.entrySet()) {
            dot += e.getValue() * b.getOrDefault(e.getKey(), 0f);
        }
        return dot == 0f ? 0f : dot / (length(a) * length(b));
    }

    private static float length(Map<String, Float> table) {
        float sum = 0f;
        for (float v : table.values()) {
            sum += v * v;
        }
        return (float) Math.sqrt(sum);
    }
}
