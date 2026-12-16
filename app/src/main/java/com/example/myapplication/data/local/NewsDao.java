package com.example.myapplication.data.local;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Upsert;

import java.util.Collections;
import java.util.List;

/**
 * DB 접근 메서드 모음.
 * LiveData 를 돌려주는 메서드는 화면이 관찰(observe)하고, 나머지는 반드시 백그라운드 스레드에서 호출한다.
 */
@Dao
public abstract class NewsDao {

    @Query("SELECT * FROM articles ORDER BY publishedAt DESC")
    public abstract LiveData<List<ArticleEntity>> observeArticles();

    @Query("SELECT * FROM articles")
    public abstract List<ArticleEntity> allArticles();

    @Query("SELECT * FROM articles WHERE id = :id")
    public abstract ArticleEntity article(String id);

    /** 이미 있는 기사(id)는 건너뛰어 읽음 상태를 보존한다. 반환값 -1 = 건너뜀 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract List<Long> insertArticles(List<ArticleEntity> articles);

    @Query("UPDATE articles SET isRead = 1, readAt = :now WHERE id = :id")
    public abstract void markRead(String id, long now);

    /** 공유로 가져온 글은 처음엔 주소밖에 모르므로, 페이지가 열리면 진짜 제목으로 바꾼다 */
    @Query("UPDATE articles SET title = :title, shortTitle = :shortTitle WHERE id = :id")
    public abstract void updateTitle(String id, String title, String shortTitle);

    /**
     * 오래된 기사 정리. 하이라이트가 있는 기사는 보관함을 위해 남기고,
     * 최근에 읽은 기사(readCutoff 이후)는 버블 지도의 '이번 주' 필터를 위해 남긴다.
     */
    @Query("DELETE FROM articles WHERE publishedAt < :cutoff AND readAt < :readCutoff AND pinnedAt < :readCutoff "
            + "AND id NOT IN (SELECT DISTINCT articleId FROM highlights)")
    public abstract void pruneOlderThan(long cutoff, long readCutoff);

    /** '버블에 추가' (time = 0 이면 빼기) */
    @Query("UPDATE articles SET pinnedAt = :time WHERE id = :id")
    public abstract void setPinned(String id, long time);

    @Query("DELETE FROM highlights WHERE articleId = :articleId")
    public abstract void deleteHighlightsOf(String articleId);

    /** 버블(기사 하나) 삭제: 그 기사의 하이라이트·요약·묶음을 지우고 '메인에 추가'도 푼다 */
    @Transaction
    public void removeFromMap(String articleId) {
        deleteHighlightsOf(articleId);
        deleteSummary(articleId);
        deleteUserLinksOf(articleId);
        deleteMapLabel(articleId);
        setPinned(articleId, 0);
    }

    // ── 버블 제목 (한 번 정하면 고정) ──

    @Query("SELECT * FROM map_labels")
    public abstract LiveData<List<MapLabelEntity>> observeMapLabels();

    @Query("SELECT * FROM map_labels")
    public abstract List<MapLabelEntity> allMapLabels();

    /** 이미 있으면 그대로 둔다 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertMapLabel(MapLabelEntity label);

    /** 사용자가 직접 고친 버블 제목 (덮어쓴다) */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void upsertMapLabel(MapLabelEntity label);

    @Query("DELETE FROM map_labels WHERE articleId = :articleId")
    public abstract void deleteMapLabel(String articleId);

    // ── 사용자가 직접 묶은 버블 ──

    @Query("SELECT * FROM user_links")
    public abstract LiveData<List<UserLinkEntity>> observeUserLinks();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void insertUserLink(UserLinkEntity link);

    /** 이 버블의 묶음을 모두 푼다 */
    @Query("DELETE FROM user_links WHERE a = :articleId OR b = :articleId")
    public abstract void deleteUserLinksOf(String articleId);

    @Query("UPDATE highlights SET color = :color WHERE id = :id")
    public abstract void setHighlightColor(long id, String color);

    @Query("SELECT * FROM highlights ORDER BY createdAt")
    public abstract LiveData<List<HighlightEntity>> observeHighlights();

    /** 백업용 (칠한 순서대로) */
    @Query("SELECT * FROM highlights ORDER BY createdAt")
    public abstract List<HighlightEntity> allHighlights();

    @Query("SELECT * FROM summaries")
    public abstract List<SummaryEntity> allSummaries();

    /** 하이라이트가 있는 기사 id (내 관심 키워드용) */
    @Query("SELECT DISTINCT articleId FROM highlights")
    public abstract List<String> highlightedArticleIds();

    @Query("SELECT * FROM highlights WHERE articleId = :articleId")
    public abstract List<HighlightEntity> highlightsOf(String articleId);

    @Query("SELECT * FROM highlights WHERE id = :id")
    public abstract HighlightEntity highlight(long id);

    @Insert
    public abstract long insertHighlight(HighlightEntity highlight);

    @Query("DELETE FROM highlights WHERE id IN (:ids)")
    public abstract void deleteHighlights(List<Long> ids);

    @Query("SELECT * FROM summaries")
    public abstract LiveData<List<SummaryEntity>> observeSummaries();

    @Upsert
    public abstract void upsertSummary(SummaryEntity summary);

    @Query("DELETE FROM summaries WHERE articleId = :articleId")
    public abstract void deleteSummary(String articleId);

    @Query("SELECT * FROM embeddings WHERE textKey = :textKey")
    public abstract EmbeddingEntity embedding(String textKey);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void putEmbedding(EmbeddingEntity embedding);

    /** 오래된 임베딩 정리 (다시 필요하면 다시 계산한다) */
    @Query("DELETE FROM embeddings WHERE createdAt < :cutoff")
    public abstract void pruneEmbeddings(long cutoff);

    /** 겹치는 하이라이트를 지우고 합친 하나를 넣는다. 스크랩이 바뀌었으니 요약도 무효화 */
    @Transaction
    public void replaceHighlights(List<Long> removeIds, HighlightEntity insert) {
        if (!removeIds.isEmpty()) deleteHighlights(removeIds);
        insertHighlight(insert);
        deleteSummary(insert.articleId);
    }

    @Transaction
    public void removeHighlight(long id) {
        HighlightEntity h = highlight(id);
        if (h == null) return;
        deleteHighlights(Collections.singletonList(id));
        deleteSummary(h.articleId);
    }
}
