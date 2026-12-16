package com.example.myapplication.ui.map;

/**
 * 두 버블을 잇는 선.
 *
 * @param strength 1~3은 AI가 이은 것, {@link com.example.myapplication.data.Relation#USER}는 사용자가 묶은 것.
 *                 클수록 굵고 가깝게 붙는다
 */
public record MapEdge(String a, String b, int strength) {
}
