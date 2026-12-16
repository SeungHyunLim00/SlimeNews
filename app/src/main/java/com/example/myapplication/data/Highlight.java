package com.example.myapplication.data;

/**
 * 원문에서 칠한 문장 하나.
 *
 * <p>본문 대신 문장과 앞뒤 문맥(최대 32자씩)만 저장한다. 다시 열 때 이 셋으로 같은 자리를 찾아 칠한다. W3C의 Text
 * Quote Selector와 같은 방식이다.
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
     * assets/highlighter.js의 MAX_QUOTE와 같은 값으로 유지할 것.
     */
    public static final int MAX_LENGTH = 500;
}
