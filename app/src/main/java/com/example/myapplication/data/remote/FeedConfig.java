package com.example.myapplication.data.remote;

import androidx.annotation.Nullable;

import com.example.myapplication.data.Category;

/**
 * RSS 피드 하나 = 매체의 한 섹션(또는 전체 기사).
 * category 가 null 이면 '전체 기사' 피드라서 기사마다 주소·태그로 분야를 추정한다.
 */
public record FeedConfig(String url, @Nullable Category category, String source) {
}
