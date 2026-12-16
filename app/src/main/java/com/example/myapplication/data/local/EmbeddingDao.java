package com.example.myapplication.data.local;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

/** 문장·단어를 숫자 벡터로 바꾼 결과를 모아 둔다. 계산이 느려서 한 번 구한 값은 다시 쓴다. */
@Dao
public interface EmbeddingDao {

    @Nullable
    @Query("SELECT * FROM embeddings WHERE textKey = :textKey")
    EmbeddingEntity load(String textKey);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void save(EmbeddingEntity embedding);

    /** 지워져도 필요할 때 다시 계산하므로 오래된 것부터 마음 놓고 지운다. */
    @Query("DELETE FROM embeddings WHERE createdAt < :cutoff")
    void prune(long cutoff);
}
