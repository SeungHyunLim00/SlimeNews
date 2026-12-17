package com.example.myapplication.ai;

import androidx.annotation.Nullable;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.Recommendation;
import com.example.myapplication.data.Relation;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.SummaryEngine;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.util.Texts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 모델 파일 없이 도는 한국어 키워드 엔진. 조사와 어미를 떼는 간단한 토크나이저에 TF-IDF를 얹었다.
 *
 * <p>기사 키워드, 관심 키워드, 추천, 기사 사이의 관계 계산이 모두 이 클래스를 쓴다.
 */
public final class KeywordEngine {
    private KeywordEngine() {
    }

    // 긴 조사부터 검사해야 "에서는" 이 "는"보다 먼저 잘림
    private static final List<String> PARTICLES = Arrays.asList(
            "에서는", "으로는", "에게서", "이라는", "에서도", "으로도", "까지는", "에서의", "으로서", "으로써",
            "에서", "으로", "에게", "까지", "부터", "보다", "처럼", "마다", "이나", "이며", "라는",
            "과의", "와의", "에는", "에도", "께서", "한테",
            "은", "는", "이", "가", "을", "를", "의", "에", "와", "과", "도", "만", "로", "들", "인");

    // 동사/형용사 활용형으로 보이는 토큰은 버림
    private static final List<String> VERB_ENDINGS = Arrays.asList(
            "다", "면서", "하며", "으며", "지만", "는데", "하고", "했고", "되고", "하게", "되며", "해서", "하여",
            "졌기", "했기", "하는", "되는", "있는", "없는", "라며", "려면", "라고", "다고", "냐고", "는지",
            "인지", "으면", "하면", "되면", "려고", "도록", "했던", "하던", "된", "할", "져", "게", "요");

    private static final Set<String> STOPWORDS = new HashSet<>(Arrays.asList(
            "있다", "없다", "이번", "지난", "지난해", "올해", "내년", "오늘", "어제", "내일", "이날", "당시",
            "최근", "현재", "이후", "이전", "가운데", "관계자", "통해", "대한", "대해", "위한", "위해", "따른",
            "따라", "따르면", "또한", "하지만", "그러나", "다만", "한편", "이어", "특히", "아울러", "그러면서",
            "가장", "매우", "모든", "모두", "이런", "그런", "때문", "정도", "경우", "관련", "전문가들", "전문가",
            "업계", "분석", "평가", "지적", "전망", "목소리", "시각", "판단", "우려", "예상", "함께", "대비",
            "핵심", "핵심적", "덕분", "대표적", "수준", "차이", "크게", "다시", "상황", "과제", "이같이",
            "sbs", "뉴스", "기자", "사진", "영상", "취재", "보도", "앵커", "리포트", "연합뉴스", "오전", "오후",
            "그는", "그녀", "이에", "여기", "것으로", "것이", "것은", "것을",
            // 제목에 흔한데 뜻이 없는 말 (2026-12 실제 로그: '최대', '필요', '어치'가 버블 제목이 됐다)
            "필요", "최대", "최소", "어치", "주요", "사실", "과정", "이유", "결과", "가능성", "입장",
            "확인", "강조", "언급", "진행", "cm", "mm", "km", "kg"));

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    /** 키워드로 쓰지 않는 단어인지 (이번·관계자·기자 …) */
    static boolean isStopword(String word) {
        return STOPWORDS.contains(lower(word));
    }

    /** 문장을 명사 위주의 단어(토큰) 목록으로 자른다 */
    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        for (String raw : text.split("[^\\p{L}\\p{N}]+")) {
            String t = stripParticle(lower(raw));
            if (t.length() < 2) continue;
            if (Character.isDigit(t.charAt(0))) continue;
            if (STOPWORDS.contains(t)) continue;
            boolean verbLike = false;
            for (String ending : VERB_ENDINGS) {
                if (t.endsWith(ending)) {
                    verbLike = true;
                    break;
                }
            }
            if (!verbLike) tokens.add(t);
        }
        return tokens;
    }

    private static String stripParticle(String token) {
        for (String p : PARTICLES) {
            if (token.length() - p.length() >= 2 && token.endsWith(p)) {
                return token.substring(0, token.length() - p.length());
            }
        }
        return token;
    }

    private static int countOccurrences(String text, String term) {
        String t = lower(text);
        String k = lower(term);
        int count = 0;
        int from = 0;
        while (true) {
            int i = t.indexOf(k, from);
            if (i < 0) return count;
            count++;
            from = i + k.length();
        }
    }

    /** 두 단어가 같거나 한쪽이 다른 쪽을 포함하는지 (대소문자 무시) */
    private static boolean overlaps(String a, String b) {
        String x = lower(a);
        String y = lower(b);
        return x.equals(y) || x.contains(y) || y.contains(x);
    }

    private static boolean overlapsAny(List<String> words, String term) {
        for (String w : words) {
            if (overlaps(w, term)) return true;
        }
        return false;
    }

    public static List<String> keywordsFor(String title, List<String> paragraphs, List<String> tags,
                                           CorpusIndex index) {
        return keywordsFor(title, paragraphs, tags, index, 6);
    }

    /**
     * 기사 한 편의 키워드: RSS가 준 태그를 먼저 쓰고, 나머지는 TF-IDF 상위 단어로 채운다.
     * 제목에 나온 단어는 가중치 2배.
     */
    public static List<String> keywordsFor(String title, List<String> paragraphs, List<String> tags,
                                           CorpusIndex index, int limit) {
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String tag : tags) {
            if (result.size() >= 4) break;
            String t = tag.trim();
            if (t.length() < 2 || t.length() > 15 || isGenericTag(t)) continue;
            if (seen.add(lower(t))) result.add(t);
        }

        Map<String, Float> tf = new HashMap<>();
        for (String t : tokenize(title)) tf.merge(t, 2f, Float::sum);
        for (String p : paragraphs) {
            for (String t : tokenize(p)) tf.merge(t, 1f, Float::sum);
        }
        List<Map.Entry<String, Float>> ranked = new ArrayList<>(tf.entrySet());
        ranked.sort(Comparator.comparingDouble(
                (Map.Entry<String, Float> e) -> e.getValue() * index.idf(e.getKey())).reversed());

        for (Map.Entry<String, Float> e : ranked) {
            if (result.size() >= limit) break;
            if (!overlapsAny(result, e.getKey())) result.add(e.getKey());
        }
        return result;
    }

    // SBS RSS가 모든 기사에 붙이는 분류·프로그램 태그 (키워드로 쓰면 같은 섹션 기사가 전부 이어져 버림)
    private static final Set<String> GENERIC_TAGS = new HashSet<>(Arrays.asList(
            "일반기사", "정치", "경제", "사회", "국제", "문화", "생활", "생활·문화", "연예", "스포츠", "과학",
            "it", "it·과학", "politics", "economy", "society", "international", "world", "culture", "life",
            "entertainment", "sports", "science", "사설", "칼럼", "인터뷰", "속보", "단독", "여담야담"));
    private static final List<String> GENERIC_TAG_PARTS =
            Arrays.asList("sbs", "뉴스", "브리핑", "나이트라인", "모닝와이드", "기사", "리포트");

    /** 기사 내용과 무관한 분류용 태그인지 (DB에 이미 저장된 키워드를 거를 때도 사용) */
    public static boolean isGenericTag(String tag) {
        String t = lower(tag.trim());
        if (GENERIC_TAGS.contains(t)) return true;
        for (String part : GENERIC_TAG_PARTS) {
            if (t.contains(part)) return true;
        }
        return t.replace(" ", "").endsWith("일반") // 경향신문 '사회 일반', '정치일반' 등
                || t.equals("news") || t.equals("최신") || t.equals("breakingnews");
    }

    public static List<String> cleanKeywords(List<String> keywords) {
        List<String> result = new ArrayList<>();
        for (String k : keywords) {
            if (!isGenericTag(k)) result.add(k);
        }
        return result;
    }

    /** 버블 제목 최대 글자 수 (띄어쓰기 포함) */
    public static final int LABEL_MAX = 10;

    /**
     * 제목 요약 라벨 (버블 제목, 10자 이내): [속보]·(종합) 같은 머리말을 떼고 IDF가 높은 단어 두 개.
     * 형태소 분석 결과가 있으면 {@link #shortLabel}을 먼저 쓰고, 이건 그 전의 대체 방식이다.
     */
    public static String titleLabel(String title, CorpusIndex index) {
        String clean = cleanTitle(title);
        String picked = pickLabelWords(clean, index);
        if (picked != null) {
            String label = shortLabel(java.util.Arrays.asList(picked.split("\n")));
            if (label != null) return label;
        }
        String first = Texts.take(clean.split("[,…·]", -1)[0].trim(), LABEL_MAX);
        return first.isEmpty() ? Texts.take(title, LABEL_MAX) : first;
    }

    /**
     * 핵심 단어를 중요한 순서대로 이어 10자 이내 이름을 만든다. [푸틴, 비판, G20]이면 "푸틴 비판"이다.
     * 두 단어가 10자를 넘으면 첫 단어만. 쓸 단어가 없으면 null.
     */
    @Nullable
    public static String shortLabel(List<String> words) {
        List<String> picked = new ArrayList<>();
        int length = -1;
        for (String raw : words) {
            String w = raw.trim();
            if (w.isEmpty() || w.length() > LABEL_MAX || overlapsAny(picked, w)) continue;
            if (length + 1 + w.length() > LABEL_MAX) continue;
            picked.add(w);
            length += 1 + w.length();
            if (picked.size() == 2) break;
        }
        return picked.isEmpty() ? null : String.join(" ", picked);
    }

    /** 제목에서 [속보]나 (종합)처럼 괄호로 묶인 부분을 뺀다. */
    static String cleanTitle(String title) {
        return title.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)|<[^>]*>", " ").trim();
    }

    /** {@link #shortLabel}로 고른 단어를 제목에 나온 순서대로 놓는다. '현대캐피탈 박우영'보다 제목 순서가 읽기 좋다. */
    @Nullable
    public static String shortLabel(List<String> words, String title) {
        String label = shortLabel(words);
        if (label == null) return null;
        String lowerTitle = lower(title);
        List<String> ordered = new ArrayList<>(Arrays.asList(label.split(" ")));
        ordered.sort(Comparator.comparingInt((String w) -> lowerTitle.indexOf(lower(w))));
        return String.join(" ", ordered);
    }

    @Nullable
    private static String pickLabelWords(String text, CorpusIndex index) {
        List<String> tokens = tokenize(text);
        if (tokens.isEmpty()) return null;
        Map<String, Integer> firstPos = new HashMap<>();
        Map<String, Integer> tf = new HashMap<>();
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            firstPos.putIfAbsent(t, i);
            tf.merge(t, 1, Integer::sum);
        }
        List<String> candidates = new ArrayList<>();
        for (String t : tf.keySet()) {
            if (t.length() >= 2 && t.length() <= 6) candidates.add(t);
        }
        candidates.sort(Comparator.comparingDouble(
                (String t) -> (1f + (float) Math.log(tf.get(t))) * index.idf(t)).reversed());

        List<String> picked = new ArrayList<>();
        for (String t : candidates) {
            if (picked.size() < 2 && !overlapsAny(picked, t)) picked.add(t);
        }
        if (picked.isEmpty()) return null;

        // 토크나이저가 소문자로 바꾼 영문(HBM, AI 등)은 원문 표기로 되돌린다
        picked.sort(Comparator.comparingInt(firstPos::get));
        String lowerText = lower(text);
        List<String> lines = new ArrayList<>();
        for (String t : picked) {
            int i = lowerText.indexOf(t);
            lines.add(i >= 0 ? text.substring(i, i + t.length()) : t);
        }
        return String.join("\n", lines);
    }

    /** 텍스트(스크랩 모음)에서 키워드를 뽑아 0~1 가중치로 반환 */
    public static List<WeightedKeyword> extractKeywords(String text, CorpusIndex index, int limit) {
        Map<String, Float> scores = new HashMap<>();

        // 기사 키워드 사전에 있는 말에는 점수를 더 준다.
        for (String term : index.vocabulary) {
            int c = countOccurrences(text, term);
            if (c > 0) scores.merge(term, c * 1.5f * index.idf(term), Float::sum);
        }
        // 사전에 없는 명사도 넣되 점수를 낮게 준다.
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String t : tokenize(text)) counts.merge(t, 1, Integer::sum);
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            String token = e.getKey();
            if (!overlapsAny(new ArrayList<>(scores.keySet()), token)) {
                scores.merge(token, e.getValue() * 0.6f * index.idf(token), Float::sum);
            }
        }
        // 서로 포함 관계인 단어는 점수가 높은 쪽만 남김 (예: 전력 / 전력망)
        List<Map.Entry<String, Float>> sorted = new ArrayList<>(scores.entrySet());
        sorted.sort(Comparator.comparingDouble((Map.Entry<String, Float> e) -> e.getValue()).reversed());
        List<String> pickedWords = new ArrayList<>();
        List<Float> pickedScores = new ArrayList<>();
        for (Map.Entry<String, Float> e : sorted) {
            if (pickedWords.size() >= limit) break;
            if (!overlapsAny(pickedWords, e.getKey())) {
                pickedWords.add(e.getKey());
                pickedScores.add(e.getValue());
            }
        }
        List<WeightedKeyword> result = new ArrayList<>();
        if (pickedWords.isEmpty()) return result;
        float max = pickedScores.get(0);
        for (int i = 0; i < pickedWords.size(); i++) {
            result.add(new WeightedKeyword(pickedWords.get(i), pickedScores.get(i) / max));
        }
        return result;
    }

    /** 하이라이트만으로 만드는 추출 요약 (Gemini Nano가 없을 때의 기본 엔진) */
    public static ScrapSummary summarize(Article article, List<Highlight> highlights, CorpusIndex index) {
        List<String> texts = new ArrayList<>();
        texts.add(article.title()); // 1단계 요약 입력에는 기사 제목을 항상 넣는다
        for (Highlight h : highlights) texts.add(h.text());
        return summarize(article, highlights, extractKeywords(String.join(" ", texts), index, 5));
    }

    /** 키워드를 밖에서(형태소 분석 + 임베딩) 받아 만드는 추출 요약 */
    public static ScrapSummary summarize(Article article, List<Highlight> highlights, List<WeightedKeyword> keywords) {

        Set<String> sentenceSet = new LinkedHashSet<>();
        for (Highlight h : highlights) {
            for (String s : h.text().split("(?<=[.!?])\\s+")) {
                String trimmed = s.trim();
                if (trimmed.length() > 4) sentenceSet.add(trimmed);
            }
        }
        List<String> sentences = new ArrayList<>(sentenceSet);

        // 관심 키워드를 많이 담은 문장 두 개를 원래 순서대로
        List<String> ranked = new ArrayList<>(sentences);
        ranked.sort(Comparator.comparingDouble((String s) -> {
            double score = 0;
            for (WeightedKeyword k : keywords) {
                if (Texts.containsIgnoreCase(s, k.word())) score += k.weight();
            }
            return score;
        }).reversed());
        List<String> keySentences = new ArrayList<>(ranked.subList(0, Math.min(2, ranked.size())));
        keySentences.sort(Comparator.comparingInt(sentences::indexOf));

        List<String> words = new ArrayList<>();
        for (WeightedKeyword k : keywords) words.add(k.word());
        return new ScrapSummary(article.id(), headline(words, highlights.size()), keySentences, keywords,
                SummaryEngine.LIGHTWEIGHT);
    }

    private static String headline(List<String> words, int count) {
        if (words.isEmpty()) return "밑줄 " + count + "개, 뚜렷한 키워드 없음";
        if (words.size() == 1) return "‘" + words.get(0) + "’ 관련 밑줄 " + count + "개";
        return "‘" + words.get(0) + "’" + wa(words.get(0)) + " ‘" + words.get(1) + "’ 관련 밑줄 "
                + count + "개";
    }

    /** 받침 유무에 따라 와/과 선택 */
    private static String wa(String word) {
        if (word.isEmpty()) return "와";
        char c = word.charAt(word.length() - 1);
        if (c >= '가' && c <= '힣') return (c - '가') % 28 != 0 ? "과" : "와";
        if ("lmnr".indexOf(Character.toLowerCase(c)) >= 0) return "과";
        return "와";
    }

    public static List<Recommendation> recommend(List<WeightedKeyword> interests, List<Article> candidates,
                                                 long now) {
        return recommend(interests, candidates, 5, now);
    }

    /**
     * 관심 키워드와 기사 키워드/제목·요약을 매칭해 추천.
     * score = 내 관심사와 얼마나 겹치는지 (화면의 '일치 %'). 순서는 여기에 최신성을 조금 더해 정한다
     * (48시간 이내 기사일수록 최대 +30%).
     */
    public static List<Recommendation> recommend(List<WeightedKeyword> interests, List<Article> candidates,
                                                 int limit, long now) {
        List<Recommendation> result = new ArrayList<>();
        if (interests.isEmpty()) return result;
        for (Article a : candidates) {
            float score = 0f;
            List<String> matched = new ArrayList<>();
            String fullText = null;
            for (WeightedKeyword k : interests) {
                boolean inKeywords = false;
                for (String kw : a.keywords()) {
                    if (kw.equalsIgnoreCase(k.word())) {
                        inKeywords = true;
                        break;
                    }
                }
                if (inKeywords) {
                    score += k.weight();
                    matched.add(k.word());
                } else {
                    if (fullText == null) fullText = a.fullText();
                    if (Texts.containsIgnoreCase(fullText, k.word())) {
                        score += k.weight() * 0.4f;
                        matched.add(k.word());
                    }
                }
            }
            if (score > 0f) result.add(new Recommendation(a, score, matched));
        }
        result.sort(Comparator.comparingDouble((Recommendation r) -> {
            float ageHours = Math.max(0, now - r.article().publishedAt()) / 3_600_000f;
            float freshness = 1f + 0.3f * Math.max(0f, 1f - ageHours / 48f);
            return r.score() * freshness;
        }).reversed());
        return new ArrayList<>(result.subList(0, Math.min(limit, result.size())));
    }

    public static List<Relation> relations(List<Article> articles) {
        return relations(articles, 3);
    }

    /** 공통 키워드 기반 관계. 맵이 너무 빽빽해지지 않도록 기사마다 가장 강한 관계 perNode 개만 남김 */
    public static List<Relation> relations(List<Article> articles, int perNode) {
        List<Relation> all = new ArrayList<>();
        for (int i = 0; i < articles.size(); i++) {
            for (int j = i + 1; j < articles.size(); j++) {
                List<String> shared = new ArrayList<>();
                for (String k : articles.get(i).keywords()) {
                    for (String other : articles.get(j).keywords()) {
                        if (other.equalsIgnoreCase(k)) {
                            shared.add(k);
                            break;
                        }
                    }
                }
                if (!shared.isEmpty()) {
                    all.add(new Relation(articles.get(i).id(), articles.get(j).id(), shared,
                            Math.min(shared.size(), 3)));
                }
            }
        }
        Set<Relation> keep = new LinkedHashSet<>();
        for (Article a : articles) {
            List<Relation> mine = new ArrayList<>();
            for (Relation r : all) {
                if (r.a().equals(a.id()) || r.b().equals(a.id())) mine.add(r);
            }
            mine.sort(Comparator.comparingInt((Relation r) -> r.shared().size()).reversed());
            keep.addAll(mine.subList(0, Math.min(perNode, mine.size())));
        }
        return new ArrayList<>(keep);
    }
}
