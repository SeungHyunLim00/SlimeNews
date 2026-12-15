package com.example.myapplication.ui.reader;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 원문 페이지에서 사용자가 고른 문장 (페이지 스크립트 highlighter.js 가 돌려준 값).
 *
 * @param mergedIds 새 선택과 겹쳐서 하나로 합쳐진 기존 하이라이트
 */
public record CapturedQuote(String text, String prefix, String suffix, List<Long> mergedIds) {

    /** 선택이 너무 길어 거절됐으면 그 글자 수, 아니면 0 */
    public static int tooLongLength(@Nullable String result) {
        if (result == null || result.equals("null")) return 0;
        try {
            JSONObject o = new JSONObject(result);
            return o.optBoolean("tooLong") ? o.optInt("length") : 0;
        } catch (JSONException e) {
            return 0;
        }
    }

    /** evaluateJavascript 결과(JSON 문자열)를 읽는다. 선택이 없거나 너무 길면 null */
    @Nullable
    public static CapturedQuote parse(@Nullable String result) {
        if (result == null || result.equals("null")) return null;
        try {
            JSONObject o = new JSONObject(result);
            if (o.optBoolean("tooLong")) return null;
            JSONArray merged = o.optJSONArray("merged");
            List<Long> ids = new ArrayList<>();
            if (merged != null) {
                for (int i = 0; i < merged.length(); i++) ids.add(merged.getLong(i));
            }
            return new CapturedQuote(o.getString("text"), o.optString("prefix"), o.optString("suffix"), ids);
        } catch (JSONException e) {
            return null;
        }
    }
}
