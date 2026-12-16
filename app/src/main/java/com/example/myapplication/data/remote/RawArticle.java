package com.example.myapplication.data.remote;

import com.example.myapplication.data.Category;

import java.util.List;

/**
 * 피드에서 막 읽은 기사. 키워드는 아직 없다.
 *
 * @param summary 리스트에 보여 줄 짧은 요약. 300자쯤에서 자른다
 * @param tags    RSS의 &lt;category&gt; 태그
 */
public record RawArticle(
        String id,
        Category category,
        String title,
        String source,
        String url,
        long publishedAt,
        String summary,
        List<String> tags) {
}
