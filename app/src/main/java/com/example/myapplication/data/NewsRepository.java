package com.example.myapplication.data;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.MainThread;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.example.myapplication.AppExecutors;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.data.local.ArticleDao;
import com.example.myapplication.data.local.ArticleEntity;
import com.example.myapplication.data.local.BubbleDao;
import com.example.myapplication.data.local.HighlightEntity;
import com.example.myapplication.data.local.MapLabelEntity;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.data.local.ScrapDao;
import com.example.myapplication.data.local.SummaryEntity;
import com.example.myapplication.data.local.UserLinkEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 화면이 쓰는 데이터를 한곳에서 내주는 저장소. ViewModel은 DB를 직접 만지지 않고 항상 여기를 거친다.
 *
 * <p>읽기는 LiveData로 준다. Room이 테이블이 바뀔 때마다 새 목록을 보내 주기 때문에 저장한 뒤에
 * 화면을 따로 갱신할 필요가 없다. 쓰기 메서드는 안에서 알아서 백그라운드로 넘어가므로 메인 스레드에서
 * 그냥 불러도 된다.
 *
 * <p>새 기사를 받아 오는 일은 {@link com.example.myapplication.data.refresh.NewsRefresher},
 * 화면 없이 도는 작업에서 DB를 읽는 일은 {@link NewsReader}가 맡는다.
 */
public class NewsRepository {

    private static NewsRepository instance;

    private final NewsDatabase database;
    private final ArticleDao articleDao;
    private final ScrapDao scrapDao;
    private final BubbleDao bubbleDao;
    private final AppExecutors executors;

    private final LiveData<List<Article>> articles;
    private final LiveData<List<Highlight>> highlights;
    private final LiveData<Map<String, ScrapSummary>> summaries;
    private final LiveData<Map<String, String>> bubbleLabels;
    private final LiveData<List<Relation>> userLinks;

    /** Transformations.map이 메인 스레드에서만 안전해서 첫 호출도 메인 스레드여야 한다. */
    @MainThread
    public static NewsRepository get(Context context) {
        if (instance == null) {
            instance = new NewsRepository(NewsDatabase.get(context), AppExecutors.get());
        }
        return instance;
    }

    private NewsRepository(NewsDatabase database, AppExecutors executors) {
        this.database = database;
        this.executors = executors;
        articleDao = database.articleDao();
        scrapDao = database.scrapDao();
        bubbleDao = database.bubbleDao();

        articles = Transformations.map(articleDao.observeAll(), rows -> mapAll(rows, ArticleEntity::toDomain));
        highlights = Transformations.map(scrapDao.observeHighlights(), rows -> mapAll(rows, HighlightEntity::toDomain));
        summaries = Transformations.map(scrapDao.observeSummaries(), rows -> {
            Map<String, ScrapSummary> result = new HashMap<>();
            for (SummaryEntity e : rows) {
                result.put(e.articleId, e.toDomain());
            }
            return result;
        });
        bubbleLabels = Transformations.map(bubbleDao.observeLabels(), MapLabelEntity::byArticle);
        userLinks = Transformations.map(bubbleDao.observeLinks(), rows -> mapAll(rows, e ->
                new Relation(e.a, e.b, Collections.emptyList(), e.blocked ? Relation.BLOCKED : Relation.USER)));
    }

    private static <E, T> List<T> mapAll(List<E> rows, Function<E, T> toDomain) {
        List<T> result = new ArrayList<>(rows.size());
        for (E row : rows) {
            result.add(toDomain.apply(row));
        }
        return result;
    }

    /** 최신 기사부터 */
    public LiveData<List<Article>> getArticles() {
        return articles;
    }

    /** 칠한 순서대로 */
    public LiveData<List<Highlight>> getHighlights() {
        return highlights;
    }

    /** 기사 id로 찾는 AI 요약 */
    public LiveData<Map<String, ScrapSummary>> getSummaries() {
        return summaries;
    }

    /** 기사 id로 찾는 버블 제목 */
    public LiveData<Map<String, String>> getBubbleLabels() {
        return bubbleLabels;
    }

    /** 사용자가 묶은 쌍({@link Relation#USER})과 떼어 놓은 쌍({@link Relation#BLOCKED}) */
    public LiveData<List<Relation>> getUserLinks() {
        return userLinks;
    }

    // 기사

    public void markRead(String articleId) {
        long now = System.currentTimeMillis();
        executors.diskIO().execute(() -> articleDao.markRead(articleId, now));
    }

    public void updateTitle(String articleId, String title) {
        executors.diskIO().execute(() ->
                articleDao.updateTitle(articleId, title, KeywordEngine.titleLabel(title, CorpusIndex.EMPTY)));
    }

    /**
     * 다른 앱에서 공유한 웹 페이지를 기사로 등록한다. 본문은 저장하지 않고 주소와 제목만 남긴다.
     *
     * @param title 모르면 주소를 그대로 넣는다. 페이지가 열린 뒤 {@link #updateTitle}로 바꾼다
     * @param onReady 저장이 끝나면 기사 id를 받는다 (메인 스레드)
     */
    public void importSharedPage(String url, String title, Consumer<String> onReady) {
        executors.diskIO().execute(() -> {
            if (articleDao.load(url) == null) {
                articleDao.insert(Collections.singletonList(sharedPage(url, title)));
            }
            executors.mainThread().execute(() -> onReady.accept(url));
        });
    }

    private static ArticleEntity sharedPage(String url, String title) {
        String host = Uri.parse(url).getHost();
        if (host == null) {
            host = "공유한 글";
        } else if (host.startsWith("www.")) {
            host = host.substring(4);
        }
        boolean titleUnknown = title.equals(url);
        long now = System.currentTimeMillis();

        ArticleEntity e = new ArticleEntity();
        e.id = url;
        e.category = Category.infer(url, Collections.emptyList()).name();
        e.title = title;
        e.shortTitle = titleUnknown ? host : KeywordEngine.titleLabel(title, CorpusIndex.EMPTY);
        e.source = host;
        e.url = url;
        e.publishedAt = now;
        if (!titleUnknown) {
            e.keywords = KeywordEngine.keywordsFor(
                    title, Collections.emptyList(), Collections.emptyList(), CorpusIndex.EMPTY);
        }
        e.insertedAt = now;
        return e;
    }

    /** 인터넷이 안 될 때 앱을 둘러볼 수 있게 지어낸 기사를 넣는다. */
    public void loadDemoArticles(Runnable onDone) {
        executors.diskIO().execute(() -> {
            articleDao.insert(MockNews.entities(System.currentTimeMillis()));
            executors.mainThread().execute(onDone);
        });
    }

    // 하이라이트와 요약

    /**
     * @param prefix    원문에서 칠한 문장 바로 앞의 글자들. 같은 문장이 여러 번 나와도 자리를 찾을 수 있다
     * @param suffix    바로 뒤의 글자들
     * @param mergedIds 새로 칠한 범위와 겹쳐서 하나로 합칠 기존 하이라이트
     */
    public void addHighlight(String articleId, String text, String prefix, String suffix,
                             HighlightColor color, List<Long> mergedIds) {
        String quote = text.trim();
        if (quote.length() < 2 || quote.length() > Highlight.MAX_LENGTH) {
            return;
        }
        HighlightEntity highlight = new HighlightEntity();
        highlight.articleId = articleId;
        highlight.text = quote;
        highlight.prefix = prefix;
        highlight.suffix = suffix;
        highlight.color = color.name();
        highlight.createdAt = System.currentTimeMillis();

        executors.diskIO().execute(() -> {
            // 이미 칠한 자리를 똑같이 한 번 더 칠한 경우
            if (mergedIds.isEmpty() && scrapDao.countSame(articleId, quote, prefix) > 0) {
                return;
            }
            scrapDao.addHighlight(highlight, mergedIds);
        });
    }

    public void setHighlightColor(long id, HighlightColor color) {
        executors.diskIO().execute(() -> scrapDao.setColor(id, color.name()));
    }

    public void removeHighlight(long id) {
        executors.diskIO().execute(() -> scrapDao.removeHighlight(id));
    }

    public void saveSummary(ScrapSummary summary, Runnable onDone) {
        executors.diskIO().execute(() -> {
            scrapDao.saveSummary(SummaryEntity.from(summary, System.currentTimeMillis()));
            executors.mainThread().execute(onDone);
        });
    }

    /** 이 엔진이 만든 요약을 지운다. 다른 엔진으로 다시 요약하려고 할 때 쓴다. */
    public void deleteSummariesBy(SummaryEngine engine) {
        executors.diskIO().execute(() -> scrapDao.deleteSummariesBy(engine.name()));
    }

    // 버블 지도

    /** 원문 화면의 '버블에 추가' / '버블에서 빼기' */
    public void setPinned(String articleId, boolean pinned) {
        long time = pinned ? System.currentTimeMillis() : 0L;
        executors.diskIO().execute(() -> articleDao.setPinned(articleId, time));
    }

    /** 버블을 지운다. 테이블 네 개를 고치므로 중간에 앱이 죽어도 반만 지워지지 않게 트랜잭션으로 묶는다. */
    public void removeBubble(String articleId) {
        executors.diskIO().execute(() -> database.runInTransaction(() -> {
            scrapDao.deleteAllOf(articleId);
            bubbleDao.deleteAllOf(articleId);
            articleDao.setPinned(articleId, 0L);
        }));
    }

    public void linkBubbles(String a, String b) {
        saveLink(a, b, false);
    }

    /** 떼어 놓았다는 사실도 저장한다. 그냥 지우기만 하면 다음 계산 때 AI가 다시 이어 붙인다. */
    public void unlinkBubbles(String a, String b) {
        saveLink(a, b, true);
    }

    private void saveLink(String a, String b, boolean blocked) {
        if (a.equals(b)) {
            return;
        }
        executors.diskIO().execute(() -> bubbleDao.saveLink(UserLinkEntity.of(a, b, blocked)));
    }

    /** 사용자가 고친 버블 제목 */
    public void renameBubble(String articleId, String label) {
        executors.diskIO().execute(() -> bubbleDao.replaceLabel(MapLabelEntity.of(articleId, label)));
    }

    /** 앱이 정한 버블 제목. 이미 제목이 있으면 아무 일도 하지 않는다. */
    public void saveBubbleLabel(String articleId, String label) {
        executors.diskIO().execute(() -> bubbleDao.insertLabelIfAbsent(MapLabelEntity.of(articleId, label)));
    }
}
