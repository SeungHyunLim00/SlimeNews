package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;

import java.util.ArrayList;
import java.util.List;

/**
 * articles 테이블의 한 줄.
 * 주의: 컬럼 순서·이름·NOT NULL 여부를 바꾸면 기존 DB 와 스키마가 달라지므로 마이그레이션이 필요하다.
 */
@Entity(tableName = "articles")
public class ArticleEntity {
    @PrimaryKey
    @NonNull
    public String id = "";
    @NonNull
    public String category = "";
    @NonNull
    public String title = "";
    @NonNull
    public String shortTitle = "";
    @NonNull
    public String source = "";
    @NonNull
    public String url = "";
    public long publishedAt;
    @NonNull
    public List<String> paragraphs = new ArrayList<>();
    @NonNull
    public List<String> keywords = new ArrayList<>();
    /** v1 에서 쓰던 컬럼 (본문 저장 여부). 지금은 쓰지 않지만 스키마 호환을 위해 남겨 둔다 */
    public boolean isFullText;
    public boolean isRead;
    public boolean isDemo;
    public long insertedAt;
    /** v3: 마지막으로 원문을 연 시각 (0 = 읽지 않음) */
    @ColumnInfo(defaultValue = "0")
    public long readAt;
    /** v6: '버블에 추가'를 누른 시각 (0 = 안 누름) */
    @ColumnInfo(defaultValue = "0")
    public long pinnedAt;

    public Article toDomain() {
        return new Article(id, Category.fromName(category), title, shortTitle, source, publishedAt,
                paragraphs, keywords, url, isRead, isDemo, readAt, pinnedAt);
    }
}
