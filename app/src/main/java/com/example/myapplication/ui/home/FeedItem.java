package com.example.myapplication.ui.home;

import androidx.annotation.Nullable;

import com.example.myapplication.data.Article;

/**
 * 리스트 탭의 카드 한 장에 필요한 값.
 *
 * @param interest 이 기사에 들어 있는 내 관심 키워드. 없으면 null
 */
record FeedItem(Article article, boolean isNew, int highlightCount, @Nullable String interest) {
}
