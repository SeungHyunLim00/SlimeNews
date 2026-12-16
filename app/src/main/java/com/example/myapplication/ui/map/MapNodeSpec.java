package com.example.myapplication.ui.map;

/**
 * 지도에 그릴 버블 하나.
 *
 * @param faded 작고 흐리게 그릴지. 밑줄 없이 '버블에 추가'만 한 기사가 그렇다
 */
public record MapNodeSpec(
        String id,
        String label,
        int color,
        float radiusDp,
        int highlightCount,
        boolean faded) {
}
