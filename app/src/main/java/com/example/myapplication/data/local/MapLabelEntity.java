package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * 버블 제목 (기사 제목을 줄인 말). 한 번 정하면 바꾸지 않는다.
 * (계산 때마다 단어 점수가 조금씩 달라져 버블 이름이 왔다 갔다 하던 문제를 막는다)
 */
@Entity(tableName = "map_labels")
public class MapLabelEntity {
    @PrimaryKey
    @NonNull
    public String articleId = "";
    @NonNull
    public String label = "";

    public static MapLabelEntity of(String articleId, String label) {
        MapLabelEntity e = new MapLabelEntity();
        e.articleId = articleId;
        e.label = label;
        return e;
    }
}
