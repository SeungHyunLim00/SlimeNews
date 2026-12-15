package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.HighlightColor;

/** highlights 테이블의 한 줄 (사용자가 칠한 문장 + 앞뒤 문맥) */
@Entity(tableName = "highlights", indices = {@Index("articleId")})
public class HighlightEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;
    @NonNull
    public String articleId = "";
    @NonNull
    public String text = "";
    @NonNull
    public String prefix = "";
    @NonNull
    public String suffix = "";
    @NonNull
    public String color = "";
    public long createdAt;

    public Highlight toDomain() {
        return new Highlight(id, articleId, text, prefix, suffix, HighlightColor.fromName(color), createdAt);
    }
}
