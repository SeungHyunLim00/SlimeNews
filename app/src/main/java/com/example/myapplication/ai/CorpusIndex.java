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

/**
 * 기사 전체에 대한 문서 빈도(df) 인덱스.
 * 기사 목록이 바뀔 때 한 번만 만들고(백그라운드 스레드), 키워드 추출·추천에서 재사용한다.
 */
public final class CorpusIndex {

    public static final CorpusIndex EMPTY =
            new CorpusIndex(0, Collections.emptyMap(), Collections.emptySet());

    private final int size;
    private final Map<String, Integer> documentFrequency;
    /** 모든 기사 키워드의 합집합 (스크랩 텍스트에서 우선적으로 찾는 사전) */
    public final Set<String> vocabulary;

    private CorpusIndex(int size, Map<String, Integer> documentFrequency, Set<String> vocabulary) {
        this.size = size;
        this.documentFrequency = documentFrequency;
        this.vocabulary = vocabulary;
    }

    /** 흔한 단어일수록 작고, 드문 단어일수록 큰 값 */
    public float idf(String term) {
        Integer df = documentFrequency.get(term.toLowerCase(Locale.ROOT));
        int count = df == null ? 0 : df;
        return (float) Math.log((size + 1f) / (count + 1f)) + 1f;
    }

    public static CorpusIndex build(List<CorpusDoc> docs) {
        Map<String, Integer> df = new HashMap<>();
        Set<String> vocabulary = new LinkedHashSet<>();
        for (CorpusDoc doc : docs) {
            Set<String> terms = new HashSet<>(KeywordEngine.tokenize(doc.text()));
            for (String k : doc.keywords()) terms.add(k.toLowerCase(Locale.ROOT));
            for (String t : terms) df.merge(t, 1, Integer::sum);
            vocabulary.addAll(doc.keywords());
        }
        return new CorpusIndex(docs.size(), df, vocabulary);
    }

    public static CorpusIndex of(List<Article> articles) {
        List<CorpusDoc> docs = new ArrayList<>();
        for (Article a : articles) docs.add(new CorpusDoc(a.fullText(), a.keywords()));
        return build(docs);
    }
}
