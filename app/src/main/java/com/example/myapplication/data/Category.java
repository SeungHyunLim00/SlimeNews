package com.example.myapplication.data;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** 기사 분야. color 는 ARGB 정수 (버블·태그 색) */
public enum Category {
    POLITICS("정치", 0xFF8B6CEF),
    ECONOMY("경제", 0xFF14B3A3),
    SOCIETY("사회", 0xFFFF8A4C),
    WORLD("국제", 0xFFE5609C),
    CULTURE("문화·라이프", 0xFF3FA3E6),
    /** 과학·IT·의학 */
    TECH("과학·테크", 0xFF6C7BFF),
    /** 사설·칼럼·기고 */
    OPINION("오피니언", 0xFFB07A4F),

    /** 분류 정보를 주지 않는 피드 (세계일보·미디어오늘 등) */
    GENERAL("종합", 0xFF8E8A9A),

    // 데모(가상) 기사용
    CLIMATE("기후·에너지", 0xFF45BC68);

    public final String label;
    public final int color;

    Category(String label, int color) {
        this.label = label;
        this.color = color;
    }

    public static Category fromName(String name) {
        for (Category c : values()) {
            if (c.name().equals(name)) return c;
        }
        return GENERAL;
    }

    /** 분야 하나와 그 분야를 가리키는 힌트 단어들 */
    private static final class Hint {
        final Category category;
        final List<String> keys;

        Hint(Category category, String... keys) {
            this.category = category;
            this.keys = Arrays.asList(keys);
        }
    }

    // 오피니언을 가장 먼저 본다 (예: /opinion/politics/... 는 정치가 아니라 칼럼)
    private static final List<Hint> URL_HINTS = Arrays.asList(
            new Hint(OPINION, "opinion", "column", "editorial", "sasul"),
            new Hint(POLITICS, "politics"),
            // 경제 섹션 아래의 IT 기사(/economy/tech_it/...)도 과학·테크로 보도록 경제보다 먼저 본다
            new Hint(TECH, "science", "tech", "it_", "digital"),
            new Hint(ECONOMY, "economy", "business", "money", "finance"),
            new Hint(WORLD, "international", "inter", "world"),
            new Hint(SOCIETY, "national", "society", "local"),
            new Hint(CULTURE, "culture", "life", "sports", "entertain"));

    private static final List<Hint> TAG_HINTS = Arrays.asList(
            new Hint(OPINION, "사설", "칼럼", "오피니언", "시론", "기고"),
            new Hint(POLITICS, "정치"),
            new Hint(TECH, "과학", "IT", "테크", "디지털", "의학", "인공지능", "우주"),
            new Hint(ECONOMY, "경제", "산업", "금융", "부동산", "증권"),
            new Hint(WORLD, "국제", "세계", "미국", "중남미", "유럽", "러시아", "아시아", "중동", "중국", "일본"),
            new Hint(SOCIETY, "사회", "전국", "지역", "사건"),
            new Hint(CULTURE, "문화", "연예", "스포츠", "라이프", "여행"));

    /** 섹션 피드가 아닌 '전체 기사' 피드에서 기사 주소의 경로나 RSS 분류 태그로 분야를 추정 */
    public static Category infer(String url, List<String> tags) {
        String path = url;
        int scheme = path.indexOf("://");
        if (scheme >= 0) path = path.substring(scheme + 3);
        int slash = path.indexOf('/');
        path = slash >= 0 ? path.substring(slash + 1) : path;
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        String[] segments = path.toLowerCase(Locale.ROOT).split("/");

        for (Hint hint : URL_HINTS) {
            for (String segment : segments) {
                for (String key : hint.keys) {
                    if (segment.startsWith(key)) return hint.category;
                }
            }
        }
        for (Hint hint : TAG_HINTS) {
            for (String tag : tags) {
                for (String key : hint.keys) {
                    if (tag.contains(key)) return hint.category;
                }
            }
        }
        return GENERAL;
    }
}
