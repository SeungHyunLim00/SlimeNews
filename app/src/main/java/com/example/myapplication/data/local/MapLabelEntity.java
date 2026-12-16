package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 버블 제목. 기사 제목을 열 글자 안쪽으로 줄인 말이다.
 *
 * <p>단어 점수가 계산할 때마다 조금씩 달라서, 저장해 두지 않으면 같은 버블의 이름이 자꾸 바뀐다.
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

    /** 기사 id로 제목을 찾을 수 있게 바꾼다. */
    public static Map<String, String> byArticle(List<MapLabelEntity> rows) {
        Map<String, String> result = new HashMap<>();
        for (MapLabelEntity e : rows) {
            result.put(e.articleId, e.label);
        }
        return result;
    }
}
