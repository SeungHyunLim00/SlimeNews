package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * 계산해 둔 임베딩. 같은 글을 다시 계산하지 않으려고 저장한다. textKey는 모델에 넣은 글 그대로고, vector는 float
 * 768개(3KB)다.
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
