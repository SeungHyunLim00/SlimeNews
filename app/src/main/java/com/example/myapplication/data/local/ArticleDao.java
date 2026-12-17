package com.example.myapplication.data.local;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * 기사 테이블.
 *
 * <p>observe로 시작하는 메서드는 LiveData라 화면에서 바로 관찰해도 된다. 나머지는 쿼리가 끝날 때까지
 * 기다리므로 메인 스레드에서 부르면 Room이 예외를 던진다. 다른 Dao도 규칙은 같다.
 */
@Dao
public interface ArticleDao {

    @Query("SELECT * FROM articles ORDER BY publishedAt DESC")
    LiveData<List<ArticleEntity>> observeAll();

    @Query("SELECT * FROM articles ORDER BY publishedAt DESC")
    List<ArticleEntity> loadAll();

    @Nullable
    @Query("SELECT * FROM articles WHERE id = :id")
    ArticleEntity load(String id);

    /**
     * 이미 있는 기사는 건너뛴다. REPLACE로 하면 새로고침할 때마다 읽음 표시가 사라진다.
     *
     * @return 넣은 줄 번호. 건너뛴 기사는 -1
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    List<Long> insert(List<ArticleEntity> articles);

    @Query("UPDATE articles SET isRead = 1, readAt = :now WHERE id = :id")
    void markRead(String id, long now);

    @Query("UPDATE articles SET title = :title, shortTitle = :shortTitle WHERE id = :id")
    void updateTitle(String id, String title, String shortTitle);

    /** @param time '버블에 추가'를 누른 시각. 0이면 뺀다 */
    @Query("UPDATE articles SET pinnedAt = :time WHERE id = :id")
    void setPinned(String id, long time);

    /** 오래된 기사를 지운다. 하이라이트가 있는 기사는 보관함에 있어야 하므로 날짜와 상관없이 남긴다. */
    @Query("DELETE FROM articles WHERE publishedAt < :cutoff AND readAt < :readCutoff AND pinnedAt < :readCutoff "
            + "AND id NOT IN (SELECT DISTINCT articleId FROM highlights)")
    void prune(long cutoff, long readCutoff);

    /** 예전 버전이 받아 둔 조선일보 일본어판을 지운다. 사용자가 칠하거나 버블에 추가한 글은 남긴다. */
    @Query("DELETE FROM articles WHERE url LIKE '%chosun.com/jp/%' AND pinnedAt = 0 "
            + "AND id NOT IN (SELECT DISTINCT articleId FROM highlights)")
    void deleteJapaneseEdition();
}
