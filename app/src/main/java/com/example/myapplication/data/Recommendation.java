package com.example.myapplication.data;

import java.util.List;

/** 관심 키워드로 고른 추천 기사 */
public record Recommendation(Article article, float score, List<String> matchedKeywords) {
}
