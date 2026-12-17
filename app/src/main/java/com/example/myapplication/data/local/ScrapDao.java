package com.example.myapplication.data.local;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Upsert;

import java.util.List;

/**
 * 하이라이트와 AI 요약 테이블.
 *
 * <p>요약은 칠한 문장으로 만들기 때문에, 하이라이트가 늘거나 줄면 그 기사의 요약도 같이 지운다.
 * 지워진 요약은 앱이 알아서 다시 만든다.
 */
@Dao
public interface ScrapDao {

    @Query("SELECT * FROM highlights ORDER BY createdAt")
    LiveData<List<HighlightEntity>> observeHighlights();

    @Query("SELECT * FROM highlights ORDER BY createdAt")
    List<HighlightEntity> loadHighlights();

    @Query("SELECT COUNT(*) FROM highlights WHERE articleId = :articleId AND text = :text AND prefix = :prefix")
    int countSame(String articleId, String text, String prefix);

    @Query("UPDATE highlights SET color = :color WHERE id = :id")
    void setColor(long id, String color);

    /** 새로 칠한 문장이 기존 하이라이트와 겹치면 겹친 것들(mergedIds)을 지우고 하나로 합쳐 넣는다. */
    @Transaction
    default void addHighlight(HighlightEntity highlight, List<Long> mergedIds) {
        deleteHighlights(highlight.articleId, mergedIds);
        insertHighlight(highlight);
        deleteSummary(highlight.articleId);
    }

    @Transaction
    default void removeHighlight(long id) {
        String articleId = articleOf(id);
        if (articleId == null) {
            return;
        }
        deleteHighlight(id);
        deleteSummary(articleId);
    }

    /** 이 기사의 하이라이트와 요약을 모두 지운다. */
    @Transaction
    default void deleteAllOf(String articleId) {
        deleteHighlightsOf(articleId);
        deleteSummary(articleId);
    }

    @Query("SELECT * FROM summaries")
    LiveData<List<SummaryEntity>> observeSummaries();

    @Query("SELECT * FROM summaries")
    List<SummaryEntity> loadSummaries();

    @Upsert
    void saveSummary(SummaryEntity summary);

    @Query("DELETE FROM summaries WHERE engine = :engine")
    void deleteSummariesBy(String engine);

    // 아래는 위의 트랜잭션 메서드가 쓰는 조각들

    @Insert
    void insertHighlight(HighlightEntity highlight);

    @Nullable
    @Query("SELECT articleId FROM highlights WHERE id = :id")
    String articleOf(long id);

    @Query("DELETE FROM highlights WHERE id = :id")
    void deleteHighlight(long id);

    @Query("DELETE FROM highlights WHERE articleId = :articleId AND id IN (:ids)")
    void deleteHighlights(String articleId, List<Long> ids);

    @Query("DELETE FROM highlights WHERE articleId = :articleId")
    void deleteHighlightsOf(String articleId);

    @Query("DELETE FROM summaries WHERE articleId = :articleId")
    void deleteSummary(String articleId);
}
