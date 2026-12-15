package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * 임베딩 계산 결과 보관 (같은 문장·단어를 다시 계산하지 않도록).
 * textKey = 모델에 넣은 글 그대로 (앞말 포함), vector = float 768개 (3KB)
 */
@Entity(tableName = "embeddings")
public class EmbeddingEntity {
    @PrimaryKey
    @NonNull
    public String textKey = "";
    @NonNull
    public byte[] vector = new byte[0];
    public long createdAt;
}
