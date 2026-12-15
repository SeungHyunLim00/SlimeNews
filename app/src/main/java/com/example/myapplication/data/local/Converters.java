package com.example.myapplication.data.local;

import androidx.room.TypeConverter;

import com.example.myapplication.data.WeightedKeyword;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 리스트를 DB 에 JSON 문자열로 저장하기 위한 변환기 */
public class Converters {

    @TypeConverter
    public static String fromStringList(List<String> list) {
        return new JSONArray(list).toString();
    }

    @TypeConverter
    public static List<String> toStringList(String json) {
        List<String> result = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) result.add(arr.getString(i));
        } catch (JSONException e) {
            return new ArrayList<>();
        }
        return result;
    }

    @TypeConverter
    public static String fromKeywords(List<WeightedKeyword> list) {
        JSONArray arr = new JSONArray();
        try {
            for (WeightedKeyword k : list) {
                arr.put(new JSONObject().put("w", k.word()).put("s", (double) k.weight()));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return arr.toString();
    }

    @TypeConverter
    public static List<WeightedKeyword> toKeywords(String json) {
        List<WeightedKeyword> result = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                result.add(new WeightedKeyword(o.getString("w"), (float) o.getDouble("s")));
            }
        } catch (JSONException e) {
            return new ArrayList<>();
        }
        return result;
    }
}
