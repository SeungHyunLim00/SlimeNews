package com.example.myapplication.data.local;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import java.util.List;

/** 버블 지도에서 사용자가 손댄 것: 버블 제목과, 직접 묶거나 떼어 놓은 쌍 */
@Dao
public interface BubbleDao {

    @Query("SELECT * FROM map_labels")
    LiveData<List<MapLabelEntity>> observeLabels();

    @Query("SELECT * FROM map_labels")
    List<MapLabelEntity> loadLabels();

    /** 앱이 정한 제목. 이미 제목이 있으면 그대로 둔다. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertLabelIfAbsent(MapLabelEntity label);

    /** 사용자가 고친 제목. 있던 제목을 덮어쓴다. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void replaceLabel(MapLabelEntity label);

    @Query("SELECT * FROM user_links")
    LiveData<List<UserLinkEntity>> observeLinks();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void saveLink(UserLinkEntity link);

    @Transaction
    default void deleteAllOf(String articleId) {
        deleteLabel(articleId);
        deleteLinksOf(articleId);
    }

    @Query("DELETE FROM map_labels WHERE articleId = :articleId")
    void deleteLabel(String articleId);

    @Query("DELETE FROM user_links WHERE a = :articleId OR b = :articleId")
    void deleteLinksOf(String articleId);
}
