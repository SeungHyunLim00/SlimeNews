package com.example.myapplication.context;

/** 비콘을 붙여 둘 장소 (비콘 하나를 어느 장소로 쓸지 설정 화면에서 고른다) */
public enum Place {
    HOME_DOOR("집 현관"),
    OFFICE_DOOR("회사 출입구"),
    CAFETERIA("구내식당");

    public final String label;

    Place(String label) {
        this.label = label;
    }

    public static Place fromName(String name) {
        for (Place p : values()) {
            if (p.name().equals(name)) return p;
        }
        return HOME_DOOR;
    }
}
