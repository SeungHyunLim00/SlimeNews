package com.example.myapplication.ai;

import androidx.annotation.Nullable;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.WeightedKeyword;

import java.util.ArrayList;
import java.util.List;

/**
 * 모델 파일 없이 모든 기기에서 되는 요약. 칠한 문장에서 중요한 것을 그대로 고른다.
 *
 * <p>키워드는 {@link KeywordSource}가 준비됐으면 거기서 받고, 아니면 TF-IDF로 뽑는다.
 */
public class LightweightScrapSummarizer implements ScrapSummarizer {

    /** 제목과 하이라이트에서 핵심 단어를 뽑아 준다. 아직 준비가 안 됐으면 null */
    public interface KeywordSource {
        @Nullable
        List<WeightedKeyword> keywords(String title, List<String> quotes, CorpusIndex index);
    }

    private static final int MAX_KEYWORDS = 5;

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
            List<String> quotes = new ArrayList<>();
            for (Highlight h : highlights) quotes.add(h.text());
            List<WeightedKeyword> keywords = keywordSource.keywords(article.title(), quotes, index);
            if (keywords != null && !keywords.isEmpty()) {
                return KeywordEngine.summarize(article, highlights,
                        new ArrayList<>(keywords.subList(0, Math.min(MAX_KEYWORDS, keywords.size()))));
            }
        }
        return KeywordEngine.summarize(article, highlights, index);
    }
}
