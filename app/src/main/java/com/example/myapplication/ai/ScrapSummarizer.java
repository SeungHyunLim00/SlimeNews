package com.example.myapplication.ai;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapSummary;

import java.util.List;

/**
 * 스크랩(하이라이트) 요약기.
 * UI·추천 로직은 이 인터페이스에만 의존하므로 엔진을 자유롭게 바꿔 끼울 수 있다.
 * 시간이 걸릴 수 있으므로 반드시 백그라운드 스레드에서 호출한다.
 */
public interface ScrapSummarizer {
    ScrapSummary summarize(Article article, List<Highlight> highlights, CorpusIndex index);
}
