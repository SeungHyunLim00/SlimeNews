package com.example.myapplication.ai;

import com.example.myapplication.data.Article;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 단어가 얼마나 흔한지 알려 준다. 기사 목록이 바뀔 때 한 번 만들어 키워드 추출과 추천, 기사 연결에서 같이 쓴다.
 *
 * <p>세는 방법이 둘이다. {@link KeywordEngine}이 띄어쓰기로 자른 단어는 미리 세어 둔 표에서 찾는다. 형태소
 * 분석기가 뽑은 명사는 그 표에 없을 때가 많아서(조사를 떼는 방법이 다르다) 그 말이 들어 있는 기사를 직접 센다. 예전에는
 * 명사도 표에서 찾는 바람에, 64건에 나온 말이 1건으로 세어져 드문 핵심어 대접을 받았다.
 */
public final class CorpusIndex {

    public static final CorpusIndex EMPTY =
            new CorpusIndex(Collections.emptyList(), Collections.emptyMap(), Collections.emptySet());

    /** 소문자로 바꾼 기사 글 (제목과 RSS 요약) */
    private final List<String> texts;
    /** 한 번 센 명사는 다시 세지 않는다. 여러 스레드가 같이 쓴다. */
    private final Map<String, Integer> nounCounts = new ConcurrentHashMap<>();
    private final Map<String, Integer> documentFrequency;
    /** 모든 기사 키워드의 합집합 (스크랩 텍스트에서 우선적으로 찾는 사전) */
    public final Set<String> vocabulary;

    private CorpusIndex(List<String> texts, Map<String, Integer> documentFrequency, Set<String> vocabulary) {
        this.texts = texts;
        this.documentFrequency = documentFrequency;
        this.vocabulary = vocabulary;
    }

    /** {@link KeywordEngine#tokenize}로 자른 단어의 값. 흔할수록 작고, 드물수록 크다. */
    public float idf(String term) {
        return idf(documentFrequency.getOrDefault(term.toLowerCase(Locale.ROOT), 0));
    }

    /** 기사 count개에 나오는 말의 값 */
    float idf(int count) {
        return (float) Math.log((texts.size() + 1f) / (count + 1f)) + 1f;
    }

    /** 전체 기사 수 */
    int size() {
        return texts.size();
    }

    /** 이 명사가 들어 있는 기사 수 */
    int articlesWith(String noun) {
        return nounCounts.computeIfAbsent(noun.toLowerCase(Locale.ROOT), word -> {
            int count = 0;
            for (String text : texts) {
                if (contains(text, word)) count++;
            }
            return count;
        });
    }

    /** 영문은 낱말이 통째로 같아야 한다. 그러지 않으면 ai를 세는데 said까지 들어간다. */
    private static boolean contains(String text, String word) {
        boolean startsLatin = isLatin(word.charAt(0));
        boolean endsLatin = isLatin(word.charAt(word.length() - 1));
        for (int i = text.indexOf(word); i >= 0; i = text.indexOf(word, i + 1)) {
            int end = i + word.length();
            boolean cutBefore = startsLatin && i > 0 && isLatin(text.charAt(i - 1));
            boolean cutAfter = endsLatin && end < text.length() && isLatin(text.charAt(end));
            if (!cutBefore && !cutAfter) return true;
        }
        return false;
    }

    private static boolean isLatin(char c) {
        return c >= 'a' && c <= 'z';
    }

    public static CorpusIndex build(List<CorpusDoc> docs) {
        Map<String, Integer> df = new HashMap<>();
        Set<String> vocabulary = new LinkedHashSet<>();
        List<String> texts = new ArrayList<>();
        for (CorpusDoc doc : docs) {
            texts.add(doc.text().toLowerCase(Locale.ROOT));
            Set<String> terms = new HashSet<>(KeywordEngine.tokenize(doc.text()));
            for (String k : doc.keywords()) terms.add(k.toLowerCase(Locale.ROOT));
            for (String t : terms) df.merge(t, 1, Integer::sum);
            vocabulary.addAll(doc.keywords());
        }
        return new CorpusIndex(texts, df, vocabulary);
    }

    public static CorpusIndex of(List<Article> articles) {
        List<CorpusDoc> docs = new ArrayList<>();
        for (Article a : articles) docs.add(new CorpusDoc(a.fullText(), a.keywords()));
        return build(docs);
    }
}
