package com.example.myapplication.context;

import androidx.annotation.Nullable;

/**
 * NFC 태그 역할. 태그에는 slimenews://tag/{path} 주소를 써 둔다
 * (이 주소가 적힌 태그를 대면 앱이 꺼져 있어도 열린다).
 */
public enum TagRole {
    /** 책상 태그 하나로 근무 시작 ↔ 퇴근을 번갈아 (기획안: 내 책상 N 두 번) */
    DESK("desk", "책상 태그 (근무 시작 ↔ 퇴근)"),
    WORK("work", "근무 시작 태그"),
    LEAVE("leave", "퇴근 태그");

    public static final String SCHEME = "slimenews";
    public static final String HOST = "tag";

    public final String path;
    public final String label;

    TagRole(String path, String label) {
        this.path = path;
        this.label = label;
    }

    public String uri() {
        return SCHEME + "://" + HOST + "/" + path;
    }

    @Nullable
    public static TagRole fromPath(@Nullable String path) {
        if (path == null) return null;
        String p = path.startsWith("/") ? path.substring(1) : path;
        for (TagRole r : values()) {
            if (r.path.equals(p)) return r;
        }
        return null;
    }

    @Nullable
    public static TagRole fromName(String name) {
        for (TagRole r : values()) {
            if (r.name().equals(name)) return r;
        }
        return null;
    }
}
