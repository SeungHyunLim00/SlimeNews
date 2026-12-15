package com.example.myapplication.data;

/**
 * 원문 페이지에서 사용자가 칠한 문장 하나.
 * 본문 대신 text 와 앞뒤 문맥(prefix/suffix, 각 최대 32자)만 저장하고,
 * 다시 열 때 이 셋으로 같은 위치를 찾아 형광펜을 복원한다 (W3C Text Quote Selector 방식).
 */
public record Highlight(
        long id,
        String articleId,
        String text,
        String prefix,
        String suffix,
        HighlightColor color,
        long createdAt) {

    /**
     * 하이라이트 하나의 최대 글자 수.
     * 기사를 통째로 앱에 담아 두지 않도록(저작권) 핵심 문장 위주로만 저장한다.
     * assets/highlighter.js 의 MAX_QUOTE 와 같은 값으로 유지할 것.
     */
    public static final int MAX_LENGTH = 500;
}
