package com.example.myapplication.ai;

import androidx.annotation.Nullable;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.WeightedKeyword;

import java.util.ArrayList;
import java.util.List;

/**
 * 모델 파일 없이도 모든 기기에서 동작하는 추출 요약.
 * 키워드는 keywordSource(형태소 분석 + EmbeddingGemma)가 있으면 그것으로, 없으면 TF-IDF 로 뽑는다.
 */
public class LightweightScrapSummarizer implements ScrapSummarizer {

    /** 글 → 핵심 단어. 준비가 안 됐으면 null */
    public interface KeywordSource {
        @Nullable
        List<WeightedKeyword> keywords(String text, CorpusIndex index, int limit);
    }

    @Nullable
    private final KeywordSource keywordSource;

    public LightweightScrapSummarizer() {
        this(null);
    }

    public LightweightScrapSummarizer(@Nullable KeywordSource keywordSource) {
        this.keywordSource = keywordSource;
    }

    @Override
    public ScrapSummary summarize(Article article, List<Highlight> highlights, CorpusIndex index) {
        if (keywordSource != null) {
            List<String> texts = new ArrayList<>();
            texts.add(article.title()); // 제목을 항상 함께 넣는다 (버블 분석과 같은 기준)
            for (Highlight h : highlights) texts.add(h.text());
            List<WeightedKeyword> keywords = keywordSource.keywords(String.join(" ", texts), index, 5);
            if (keywords != null && !keywords.isEmpty()) {
                return KeywordEngine.summarize(article, highlights, keywords);
            }
        }
        return KeywordEngine.summarize(article, highlights, index);
    }
}
