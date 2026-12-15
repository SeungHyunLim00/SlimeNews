package com.example.myapplication.ui.map;

/** 두 기사 사이의 끈적한 연결. strength = 1~3 (AI 추천), 4 = 사용자가 직접 묶음 */
public record MapEdge(String a, String b, int strength) {
}
