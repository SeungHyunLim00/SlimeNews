package com.example.myapplication.viewmodel;

import android.util.Log;

import androidx.annotation.MainThread;
import androidx.annotation.Nullable;

import com.example.myapplication.AppExecutors;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.ScrapSummarizer;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.NewsRepository;
import com.example.myapplication.data.ScrapGroup;
import com.example.myapplication.data.ScrapSummary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * 하이라이트는 있는데 요약이 없는 기사를 찾아 하나씩 요약한다.
 *
 * <p>새로 칠하거나 지우면 DB에서 그 기사의 요약이 지워지므로, 바뀐 기사도 저절로 다시 요약된다.
 */
@MainThread
class AutoSummarizer {

    private static final String TAG = "AutoSummarizer";

    private final ScrapSummarizer summarizer;
    private final NewsRepository repository;
    private final Supplier<CorpusIndex> index;
    private final Runnable onChanged;
    /** 모델은 한 번에 하나씩만 돌린다. */
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private List<Article> articles = Collections.emptyList();
    private List<Highlight> highlights = Collections.emptyList();
    private Map<String, ScrapSummary> summaries = Collections.emptyMap();

    private final Set<String> running = new HashSet<>();
    /** 이미 해 본 '기사 + 하이라이트 묶음'. 없으면 요약이 실패하는 기사를 끝없이 다시 돌린다. */
    private final Set<String> attempted = new HashSet<>();
    private boolean closed = false;

    /**
     * @param index     단어가 얼마나 흔한지 알려 주는 색인. 계속 새로 계산되므로 쓸 때마다 받아 온다
     * @param onChanged 요약을 시작하거나 마쳤을 때
     */
    AutoSummarizer(ScrapSummarizer summarizer, NewsRepository repository, Supplier<CorpusIndex> index,
                   Runnable onChanged) {
        this.summarizer = summarizer;
        this.repository = repository;
        this.index = index;
        this.onChanged = onChanged;
    }

    boolean isRunning(String articleId) {
        return running.contains(articleId);
    }

    /** 셋 중 하나라도 바뀌면 부른다. DB에서 세 가지를 다 읽기 전에 부르면 있는 요약을 또 만든다. */
    void update(List<Article> articles, List<Highlight> highlights, Map<String, ScrapSummary> summaries) {
        this.articles = articles;
        this.highlights = highlights;
        this.summaries = summaries;
        summarizeMissing();
    }

    /** 요약 모델을 바꿨을 때. 이미 해 본 기사도 요약이 지워지면 다시 요약하게 한다. */
    void forgetAttempts() {
        attempted.clear();
    }

    private void summarizeMissing() {
        for (ScrapGroup scrap : ScrapGroup.of(highlights, this::article)) {
            String id = scrap.article().id();
            if (summaries.containsKey(id) || running.contains(id)) {
                continue;
            }
            if (attempted.add(id + idsOf(scrap.highlights()))) {
                summarize(scrap);
            }
        }
    }

    private void summarize(ScrapGroup scrap) {
        String id = scrap.article().id();
        CorpusIndex currentIndex = index.get();
        running.add(id);
        onChanged.run();

        executor.execute(() -> {
            ScrapSummary summary = null;
            try {
                summary = summarizer.summarize(scrap.article(), scrap.highlights(), currentIndex);
            } catch (RuntimeException e) {
                Log.w(TAG, "summarize failed", e);
            }
            ScrapSummary result = summary;
            AppExecutors.get().mainThread().execute(() -> onSummarized(scrap, result));
        });
    }

    private void onSummarized(ScrapGroup scrap, @Nullable ScrapSummary summary) {
        String id = scrap.article().id();
        // 요약하는 동안 하이라이트가 바뀌었으면 이 결과는 버린다. 새 묶음은 finish에서 다시 요약한다.
        boolean stale = !idsOf(scrap.highlights()).equals(currentIds(id));
        if (summary == null || stale) {
            finish(id);
        } else {
            repository.saveSummary(summary, () -> finish(id));
        }
    }

    private void finish(String articleId) {
        if (closed) {
            return;
        }
        running.remove(articleId);
        summarizeMissing();
        onChanged.run();
    }

    void close() {
        closed = true;
        executor.shutdownNow();
    }

    @Nullable
    private Article article(String id) {
        for (Article a : articles) {
            if (a.id().equals(id)) {
                return a;
            }
        }
        return null;
    }

    private List<Long> currentIds(String articleId) {
        List<Long> ids = new ArrayList<>();
        for (Highlight h : highlights) {
            if (h.articleId().equals(articleId)) {
                ids.add(h.id());
            }
        }
        return ids;
    }

    static List<Long> idsOf(List<Highlight> highlights) {
        List<Long> ids = new ArrayList<>();
        for (Highlight h : highlights) {
            ids.add(h.id());
        }
        return ids;
    }
}
