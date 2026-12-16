package com.example.myapplication.data;

import android.content.Context;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.example.myapplication.ai.CorpusDoc;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.data.local.ArticleEntity;
import com.example.myapplication.data.local.HighlightEntity;
import com.example.myapplication.data.local.MapLabelEntity;
import com.example.myapplication.data.local.NewsDao;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.data.local.SummaryEntity;
import com.example.myapplication.data.local.UserLinkEntity;
import com.example.myapplication.data.remote.RawArticle;
import com.example.myapplication.data.remote.RssNewsSource;
import com.example.myapplication.util.Texts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 기사·하이라이트·요약의 단일 진입점.
 * Room 이 "진실의 원천"이고, RSS 는 새 기사를 Room 에 채워 넣는 역할만 한다.
 * LiveData 가 아닌 메서드는 DB·네트워크를 쓰므로 백그라운드 스레드에서 호출해야 한다.
 */
public class NewsRepository {

    /** 하이라이트가 없는 기사는 3일 뒤 정리 */
    private static final long RETENTION_MS = 3L * 24 * 60 * 60 * 1000;
    /** 읽은 기사는 '이번 주' 버블에 나오도록 읽은 뒤 8일 동안 남긴다 */
    private static final long READ_RETENTION_MS = 8L * 24 * 60 * 60 * 1000;

    private final NewsDao dao;
    private final RssNewsSource source;

    public final LiveData<List<Article>> articles;
    public final LiveData<List<Highlight>> highlights;
    public final LiveData<Map<String, ScrapSummary>> summaries;
    /** 사용자가 직접 묶은 버블 쌍 (strength = Relation.USER) / 떼어 놓은 쌍 (Relation.BLOCKED) */
    public final LiveData<List<Relation>> userLinks;
    /** 기사 id → 고정된 버블 제목 */
    public final LiveData<Map<String, String>> mapLabels;

    /** 화면용 LiveData 를 만들므로 메인 스레드에서만 만든다 (ViewModel). 백그라운드 작업은 {@link #refreshNow} */
    @androidx.annotation.MainThread
    public NewsRepository(NewsDao dao, RssNewsSource source) {
        this.dao = dao;
        this.source = source;

        // 예전 버전이 저장한 분류 태그(정치·일반기사 등)는 읽을 때 걸러낸다
        articles = Transformations.map(dao.observeArticles(), list -> {
            List<Article> result = new ArrayList<>();
            for (ArticleEntity e : list) {
                Article a = e.toDomain();
                result.add(a.withKeywords(KeywordEngine.cleanKeywords(a.keywords())));
            }
            return result;
        });
        highlights = Transformations.map(dao.observeHighlights(), list -> {
            List<Highlight> result = new ArrayList<>();
            for (HighlightEntity e : list) result.add(e.toDomain());
            return result;
        });
        summaries = Transformations.map(dao.observeSummaries(), list -> {
            Map<String, ScrapSummary> result = new HashMap<>();
            for (SummaryEntity e : list) result.put(e.articleId, e.toDomain());
            return result;
        });
        mapLabels = Transformations.map(dao.observeMapLabels(), list -> {
            Map<String, String> result = new HashMap<>();
            for (MapLabelEntity e : list) result.put(e.articleId, e.label);
            return result;
        });
        userLinks = Transformations.map(dao.observeUserLinks(), list -> {
            List<Relation> result = new ArrayList<>();
            for (UserLinkEntity e : list) {
                result.add(new Relation(e.a, e.b, Collections.emptyList(), e.blocked ? Relation.BLOCKED : Relation.USER));
            }
            return result;
        });
    }

    @androidx.annotation.MainThread
    public static NewsRepository create(Context context) {
        return new NewsRepository(NewsDatabase.get(context).newsDao(), new RssNewsSource());
    }

    /**
     * 새로고침 결과.
     *
     * @param wasEmpty 새로고침 전 DB가 비어 있었는지 (첫 실행이면 '새 기사 n건' 알림을 띄우지 않음)
     */
    public record RefreshResult(int inserted, int failedFeeds, int totalFeeds, boolean wasEmpty) {
        public boolean allFailed() {
            return totalFeeds > 0 && failedFeeds == totalFeeds;
        }
    }

    /** RSS 에서 새 기사를 받아 키워드를 계산한 뒤 저장하고, 오래된 기사를 정리한다 */
    @androidx.annotation.WorkerThread
    public RefreshResult refresh() throws InterruptedException {
        return refresh(dao, source);
    }

    /**
     * WorkManager 작업(세션·속보)용: 화면용 LiveData 없이 새 기사만 받아 저장한다.
     * (예전에는 워커가 레포지터리를 통째로 만들어 메인 스레드 전용인 LiveData 를 백그라운드에서 만들었다)
     */
    @androidx.annotation.WorkerThread
    public static RefreshResult refreshNow(Context context) throws InterruptedException {
        return refresh(NewsDatabase.get(context).newsDao(), new RssNewsSource());
    }

    private static RefreshResult refresh(NewsDao dao, RssNewsSource source) throws InterruptedException {
        RssNewsSource.Result fetched = source.fetchAll();
        List<ArticleEntity> existing = dao.allArticles();
        Set<String> existingIds = new HashSet<>();
        for (ArticleEntity e : existing) existingIds.add(e.id);
        List<RawArticle> fresh = new ArrayList<>();
        for (RawArticle a : fetched.articles()) {
            if (!existingIds.contains(a.id())) fresh.add(a);
        }

        int inserted = 0;
        if (!fresh.isEmpty()) {
            // IDF 는 기존 기사 + 새 기사 전체를 기준으로 계산
            List<CorpusDoc> docs = new ArrayList<>();
            for (ArticleEntity e : existing) {
                docs.add(new CorpusDoc(e.title + " " + String.join(" ", e.paragraphs), e.keywords));
            }
            for (RawArticle raw : fresh) docs.add(new CorpusDoc(raw.title() + " " + raw.summary(), raw.tags()));
            CorpusIndex index = CorpusIndex.build(docs);

            long now = System.currentTimeMillis();
            List<ArticleEntity> entities = new ArrayList<>();
            for (RawArticle raw : fresh) {
                ArticleEntity e = new ArticleEntity();
                e.id = raw.id();
                e.category = raw.category().name();
                e.title = raw.title();
                e.shortTitle = KeywordEngine.titleLabel(raw.title(), index);
                e.source = raw.source();
                e.url = raw.url();
                e.publishedAt = raw.publishedAt();
                e.paragraphs = Texts.isBlank(raw.summary())
                        ? new ArrayList<>() : new ArrayList<>(Collections.singletonList(raw.summary()));
                e.keywords = KeywordEngine.keywordsFor(
                        raw.title(), Collections.singletonList(raw.summary()), raw.tags(), index);
                e.insertedAt = now;
                entities.add(e);
            }
            for (Long rowId : dao.insertArticles(entities)) {
                if (rowId != -1L) inserted++;
            }
        }
        long now = System.currentTimeMillis();
        dao.pruneOlderThan(now - RETENTION_MS, now - READ_RETENTION_MS);
        return new RefreshResult(inserted, fetched.failedFeeds(), fetched.totalFeeds(), existing.isEmpty());
    }

    /** 오프라인일 때 둘러볼 수 있는 가상 기사 */
    public void loadDemoArticles() {
        long now = System.currentTimeMillis();
        List<Article> demo = new ArrayList<>(MockNews.initial(now));
        List<Article> incoming = MockNews.incoming();
        for (int i = 0; i < incoming.size(); i++) {
            demo.add(incoming.get(i).withPublishedAt(now - (3 + i * 4) * 60_000L));
        }
        List<ArticleEntity> entities = new ArrayList<>();
        for (Article a : demo) {
            ArticleEntity e = new ArticleEntity();
            e.id = "demo-" + a.id();
            e.category = a.category().name();
            e.title = a.title();
            e.shortTitle = a.shortTitle();
            e.source = "데모";
            e.url = "";
            e.publishedAt = a.publishedAt();
            e.paragraphs = a.paragraphs();
            e.keywords = a.keywords();
            e.isDemo = true;
            e.insertedAt = now;
            entities.add(e);
        }
        dao.insertArticles(entities);
    }

    public void markRead(String articleId) {
        dao.markRead(articleId, System.currentTimeMillis());
    }

    public void setPinned(String articleId, boolean pinned) {
        dao.setPinned(articleId, pinned ? System.currentTimeMillis() : 0L);
    }

    public void removeFromMap(String articleId) {
        dao.removeFromMap(articleId);
    }

    /** 버블 두 개를 묶는다 (지도에서 끌어다 놓기) */
    public void linkBubbles(String a, String b) {
        if (a.equals(b)) return;
        dao.insertUserLink(UserLinkEntity.of(a, b, false));
    }

    /** 두 버블을 떼어 놓는다: 직접 묶은 것도 풀고, AI 도 다시 잇지 않게 기억한다 */
    public void unlinkPair(String a, String b) {
        if (a.equals(b)) return;
        dao.insertUserLink(UserLinkEntity.of(a, b, true));
    }

    /** 사용자가 직접 고친 버블 제목 */
    public void setMapLabel(String articleId, String label) {
        dao.upsertMapLabel(MapLabelEntity.of(articleId, label));
    }

    /** 버블 제목을 정한다 (이미 정해져 있으면 바꾸지 않는다) */
    public void saveMapLabel(String articleId, String label) {
        dao.insertMapLabel(MapLabelEntity.of(articleId, label));
    }

    /**
     * 다른 앱에서 '공유 → SlimeNews' 로 보낸 웹 페이지를 기사로 등록한다.
     * 본문은 저장하지 않고 주소·제목만 남긴다 (읽을 때는 원문 페이지를 그대로 띄움).
     * 제목을 모르면 일단 주소를 제목으로 두고, 페이지가 열리면 {@link #updateTitle} 로 바꾼다.
     *
     * @return 기사 id (= 주소). 같은 주소가 이미 있으면 그 기사를 그대로 쓴다
     */
    public String importSharedPage(String url, String title) {
        if (dao.article(url) != null) return url;
        String host = android.net.Uri.parse(url).getHost();
        if (host == null) host = "공유한 글";
        if (host.startsWith("www.")) host = host.substring(4);
        long now = System.currentTimeMillis();

        ArticleEntity e = new ArticleEntity();
        e.id = url;
        e.category = Category.infer(url, Collections.emptyList()).name();
        e.title = title;
        e.shortTitle = title.equals(url) ? host : KeywordEngine.titleLabel(title, CorpusIndex.EMPTY);
        e.source = host;
        e.url = url;
        e.publishedAt = now;
        e.keywords = title.equals(url) ? new ArrayList<>()
                : KeywordEngine.keywordsFor(title, Collections.emptyList(), Collections.emptyList(), CorpusIndex.EMPTY);
        e.insertedAt = now;
        dao.insertArticles(Collections.singletonList(e));
        return url;
    }

    public void updateTitle(String articleId, String title) {
        dao.updateTitle(articleId, title, KeywordEngine.titleLabel(title, CorpusIndex.EMPTY));
    }

    /**
     * 원문 페이지에서 칠한 문장을 저장한다.
     * mergedIds 는 새 선택과 겹쳐서 하나로 합쳐진 기존 하이라이트 (원문 페이지의 스크립트가 알려준다).
     */
    public void addHighlight(String articleId, String text, String prefix, String suffix,
                             HighlightColor color, List<Long> mergedIds) {
        String quote = text.trim();
        if (quote.length() < 2 || quote.length() > Highlight.MAX_LENGTH) return;
        List<HighlightEntity> existing = dao.highlightsOf(articleId);
        // 같은 위치를 다시 칠한 경우는 무시
        if (mergedIds.isEmpty()) {
            for (HighlightEntity h : existing) {
                if (h.text.equals(quote) && h.prefix.equals(prefix)) return;
            }
        }
        List<Long> removeIds = new ArrayList<>();
        for (Long id : mergedIds) {
            for (HighlightEntity h : existing) {
                if (h.id == id) {
                    removeIds.add(id);
                    break;
                }
            }
        }
        HighlightEntity insert = new HighlightEntity();
        insert.articleId = articleId;
        insert.text = quote;
        insert.prefix = prefix;
        insert.suffix = suffix;
        insert.color = color.name();
        insert.createdAt = System.currentTimeMillis();
        dao.replaceHighlights(removeIds, insert);
    }

    public void setHighlightColor(long id, HighlightColor color) {
        dao.setHighlightColor(id, color.name());
    }

    public void removeHighlight(long id) {
        dao.removeHighlight(id);
    }

    public void saveSummary(ScrapSummary summary) {
        dao.upsertSummary(SummaryEntity.from(summary, System.currentTimeMillis()));
    }
}
