package com.example.myapplication.context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 모은 소식 버블 하나 = 사건 하나 (여러 언론사가 같은 일을 쓴 기사는 한 버블로 묶는다).
 *
 * @param label      버블에 쓸 키워드 (10자 이내)
 * @param articleIds 이 사건의 기사 1~3개 (중요한 순)
 * @param sources    이 사건을 다룬 언론사 수 ("4개 언론사")
 * @param breaking   제목에 '속보'가 있었는지 (빨간 테두리)
 */
public record Story(String label, List<String> articleIds, int sources, boolean breaking) {

    static String toJson(List<Story> stories) {
        JSONArray arr = new JSONArray();
        try {
            for (Story s : stories) {
                JSONArray ids = new JSONArray();
                for (String id : s.articleIds) ids.put(id);
                arr.put(new JSONObject()
                        .put("label", s.label)
                        .put("ids", ids)
                        .put("sources", s.sources)
                        .put("breaking", s.breaking));
            }
        } catch (JSONException ignored) {
        }
        return arr.toString();
    }

    static List<Story> fromJson(String json) {
        List<Story> list = new ArrayList<>();
        if (json == null || json.isEmpty()) return list;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                JSONArray ids = o.getJSONArray("ids");
                List<String> idList = new ArrayList<>();
                for (int j = 0; j < ids.length(); j++) idList.add(ids.getString(j));
                list.add(new Story(o.getString("label"), idList, o.optInt("sources", 1), o.optBoolean("breaking")));
            }
        } catch (JSONException ignored) {
        }
        return list;
    }
}
