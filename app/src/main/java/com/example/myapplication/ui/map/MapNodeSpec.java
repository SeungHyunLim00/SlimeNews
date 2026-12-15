package com.example.myapplication.ui.map;

/**
 * 맵에 그릴 기사 버블 하나.
 *
 * @param faded true = 읽기만 하고 밑줄은 안 친 기사 (작고 흐린 버블)
 */
public record MapNodeSpec(
        String id,
        String label,
        int color,
        float radiusDp,
        boolean isNew,
        boolean recommended,
        int highlightCount,
        boolean faded) {
}
