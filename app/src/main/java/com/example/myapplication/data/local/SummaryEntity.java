package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.SummaryEngine;
import com.example.myapplication.data.WeightedKeyword;

import java.util.ArrayList;
import java.util.List;

/** summaries 테이블의 한 줄. 기사마다 요약이 하나씩 있다. */
@Entity(tableName = "summaries")
public class SummaryEntity {
    @PrimaryKey
    @NonNull
    public String articleId = "";
    @NonNull
    public String headline = "";
    @NonNull
    public List<String> keySentences = new ArrayList<>();
    @NonNull
    public List<WeightedKeyword> keywords = new ArrayList<>();
    @NonNull
    public String engine = "";
    public long createdAt;

    public ScrapSummary toDomain() {
        return new ScrapSummary(articleId, headline, keySentences, keywords, SummaryEngine.fromName(engine));
    }

    public static SummaryEntity from(ScrapSummary summary, long now) {
        SummaryEntity e = new SummaryEntity();
        e.articleId = summary.articleId();
        e.headline = summary.headline();
        e.keySentences = summary.keySentences();
        e.keywords = summary.keywords();
        e.engine = summary.engine().name();
        e.createdAt = now;
        return e;
    }
}
