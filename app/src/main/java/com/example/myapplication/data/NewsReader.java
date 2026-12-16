package com.example.myapplication.data;

import androidx.annotation.WorkerThread;

import com.example.myapplication.data.local.ArticleEntity;
import com.example.myapplication.data.local.HighlightEntity;
import com.example.myapplication.data.local.MapLabelEntity;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.data.local.SummaryEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 화면 없이 도는 작업(Worker)이 DB를 한 번 읽을 때 쓴다. 다 읽을 때까지 기다리므로 메인 스레드에서는
 * 부르면 안 된다. 화면에서는 {@link NewsRepository}의 LiveData를 쓴다.
 */
@WorkerThread
public final class NewsReader {

    private NewsReader() {
    }

    /** 모든 기사, 최신순 */
    public static List<Article> articles(NewsDatabase database) {
        List<Article> result = new ArrayList<>();
        for (ArticleEntity e : database.articleDao().loadAll()) {
            result.add(e.toDomain());
        }
        return result;
    }

    /** 모든 하이라이트, 칠한 순서대로 */
    public static List<Highlight> highlights(NewsDatabase database) {
        List<Highlight> result = new ArrayList<>();
        for (HighlightEntity e : database.scrapDao().loadHighlights()) {
            result.add(e.toDomain());
        }
        return result;
    }

    public static Map<String, String> bubbleLabels(NewsDatabase database) {
        return MapLabelEntity.byArticle(database.bubbleDao().loadLabels());
    }

    /** 보관함 전체. 보관함 화면과 같은 묶음, 같은 순서다. */
    public static List<ScrapExport.Entry> scraps(NewsDatabase database) {
        Map<String, Article> articleById = new HashMap<>();
        for (Article a : articles(database)) {
            articleById.put(a.id(), a);
        }
        Map<String, ScrapSummary> summaries = new HashMap<>();
        for (SummaryEntity e : database.scrapDao().loadSummaries()) {
            summaries.put(e.articleId, e.toDomain());
        }

        List<ScrapExport.Entry> result = new ArrayList<>();
        for (ScrapGroup g : ScrapGroup.of(highlights(database), articleById::get)) {
            result.add(new ScrapExport.Entry(g.article(), g.highlights(), summaries.get(g.article().id())));
        }
        return result;
    }
}
