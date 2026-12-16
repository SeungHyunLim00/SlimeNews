package com.example.myapplication.ai;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapSummary;

import java.util.List;

/**
 * 하이라이트 요약기. 화면과 추천은 이 인터페이스만 알고 있어서 엔진을 바꿔 끼울 수 있다.
 *
 * <p>오래 걸릴 수 있으니 백그라운드 스레드에서 부른다.
 */
public interface ScrapSummarizer {
    ScrapSummary summarize(Article article, List<Highlight> highlights, CorpusIndex index);
}
