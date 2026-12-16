package com.example.myapplication.context;

/**
 * 비콘을 붙여 둘 장소. 현관 하나만 쓴다. 연결되면 집 안, 끊기면 집 밖이다.
 *
 * <p>옛 버전이 저장한 값(회사 출입구, 구내식당)은 읽을 때 현관으로 바꾼다.
 */
public enum Place {
    HOME_DOOR("집 현관");

    public final String label;

    Place(String label) {
        this.label = label;
    }

    public static Place fromName(String name) {
        return HOME_DOOR;
    }
}
