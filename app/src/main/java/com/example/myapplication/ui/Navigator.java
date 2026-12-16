package com.example.myapplication.ui;

import androidx.annotation.Nullable;

/** 화면 이동 요청. MainActivity 가 구현한다 */
public interface Navigator {

    /** 칠한 문장이 있는 기사는 스크랩(내 문장만)으로, 없으면 바로 원문으로 */
    void openArticle(String articleId);

    /** 원문 읽기 화면 열기. focusHighlightId 가 있으면 그 문장 위치로 스크롤 */
    void openReader(String articleId, @Nullable Long focusHighlightId);

    /** 내가 칠한 문장만 모아 보는 화면 */
    void openScrap(String articleId);

    /** 홈의 '리스트' 탭으로 */
    void showFeedTab();

    /** 모은 소식(밤새 소식 / 일하는 동안 소식) 버블 팝업 띄우기 */
    void showDigest();

    /** 버블(기사 하나) 삭제 확인 창을 띄우고, 확인하면 지운다 */
    void confirmRemoveBubble(String articleId);
}
