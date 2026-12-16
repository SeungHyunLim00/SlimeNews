package com.example.myapplication.data.refresh;

import android.content.Context;

import androidx.annotation.WorkerThread;

import com.example.myapplication.ai.CorpusDoc;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.data.local.ArticleDao;
import com.example.myapplication.data.local.ArticleEntity;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.data.remote.RawArticle;
import com.example.myapplication.data.remote.RssNewsSource;
import com.example.myapplication.util.Texts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * RSS를 받아 처음 보는 기사만 DB에 넣고, 오래된 기사를 지운다.
 *
 * <p>화면에 알리는 일은 하지 않는다. DB가 바뀌면 화면은 LiveData로 알게 된다.
 */
public final class NewsRefresher {

    /** 읽지도 칠하지도 않은 기사는 3일이면 지운다. */
    private static final long KEEP_UNREAD_MS = TimeUnit.DAYS.toMillis(3);
    /** 읽거나 버블에 추가한 기사는 8일. 7일이면 '이번 주' 지도에서 마지막 날 것이 먼저 사라진다. */
    private static final long KEEP_READ_MS = TimeUnit.DAYS.toMillis(8);

    private NewsRefresher() {
    }

    /**
     * @param inserted 새로 넣은 기사 수
     * @param wasEmpty 받기 전에 DB가 비어 있었는지. 처음 켰을 때는 전부 새 기사라 "새 기사 300건"이 의미가 없다
     */
    public record Result(int inserted, int failedFeeds, int totalFeeds, boolean wasEmpty) {
        public boolean allFailed() {
            return totalFeeds > 0 && failedFeeds == totalFeeds;
        }
    }

    @WorkerThread
    public static Result refresh(Context context) throws InterruptedException {
        ArticleDao dao = NewsDatabase.get(context).articleDao();
        RssNewsSource.Result fetched = new RssNewsSource().fetchAll();

        long now = System.currentTimeMillis();
        dao.deleteJapaneseEdition();
        List<ArticleEntity> saved = dao.loadAll();
        int inserted = insertNew(dao, saved, fetched.articles(), now);
        dao.prune(now - KEEP_UNREAD_MS, now - KEEP_READ_MS);
        return new Result(inserted, fetched.failedFeeds(), fetched.totalFeeds(), saved.isEmpty());
    }

    private static int insertNew(ArticleDao dao, List<ArticleEntity> saved, List<RawArticle> fetched, long now) {
        Set<String> savedIds = new HashSet<>();
        for (ArticleEntity e : saved) {
            savedIds.add(e.id);
        }
        List<RawArticle> fresh = new ArrayList<>();
        for (RawArticle a : fetched) {
            // 피드에는 며칠 지난 기사도 섞여 있다. 넣어도 곧바로 지워지는데 새 기사로 세어져 버린다.
            boolean tooOld = a.publishedAt() < now - KEEP_UNREAD_MS;
            if (!tooOld && !savedIds.contains(a.id())) {
                fresh.add(a);
            }
        }
        if (fresh.isEmpty()) {
            return 0;
        }

        CorpusIndex index = indexOf(saved, fresh);
        List<ArticleEntity> rows = new ArrayList<>();
        for (RawArticle a : fresh) {
            rows.add(toEntity(a, index, now));
        }
        int inserted = 0;
        for (long rowId : dao.insert(rows)) {
            // 받는 사이에 속보 작업이 같은 기사를 먼저 넣었으면 -1이 온다.
            if (rowId != -1) {
                inserted++;
            }
        }
        return inserted;
    }

    /** 흔한 단어인지 알아보려면 새 기사만으로는 부족해서, 갖고 있던 기사까지 합쳐서 센다. */
    private static CorpusIndex indexOf(List<ArticleEntity> saved, List<RawArticle> fresh) {
        List<CorpusDoc> docs = new ArrayList<>();
        for (ArticleEntity e : saved) {
            docs.add(new CorpusDoc(e.title + " " + String.join(" ", e.paragraphs), e.keywords));
        }
        for (RawArticle a : fresh) {
            docs.add(new CorpusDoc(a.title() + " " + a.summary(), a.tags()));
        }
        return CorpusIndex.build(docs);
    }

    private static ArticleEntity toEntity(RawArticle a, CorpusIndex index, long now) {
        List<String> summary = Collections.singletonList(a.summary());
        ArticleEntity e = new ArticleEntity();
        e.id = a.id();
        e.category = a.category().name();
        e.title = a.title();
        e.shortTitle = KeywordEngine.titleLabel(a.title(), index);
        e.source = a.source();
        e.url = a.url();
        e.publishedAt = a.publishedAt();
        e.paragraphs = Texts.isBlank(a.summary()) ? Collections.emptyList() : summary;
        e.keywords = KeywordEngine.keywordsFor(a.title(), summary, a.tags(), index);
        e.insertedAt = now;
        return e;
    }
}
