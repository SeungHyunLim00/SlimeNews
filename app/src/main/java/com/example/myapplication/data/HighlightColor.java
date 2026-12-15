package com.example.myapplication.data;

/** 형광펜 색. 이름(name)은 DB 와 페이지 스크립트(highlighter.js)에서 그대로 쓰인다 */
public enum HighlightColor {
    YELLOW("노랑", 0xFFFFC928),
    MINT("민트", 0xFF3DDBB0),
    PINK("핑크", 0xFFFF7EB0);

    public final String label;
    public final int color;

    HighlightColor(String label, int color) {
        this.label = label;
        this.color = color;
    }

    public static HighlightColor fromName(String name) {
        for (HighlightColor c : values()) {
            if (c.name().equals(name)) return c;
        }
        return YELLOW;
    }
}
