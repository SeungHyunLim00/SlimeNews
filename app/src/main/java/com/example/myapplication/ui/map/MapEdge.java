package com.example.myapplication.ui.map;

/** 두 기사 사이의 끈적한 연결. strength = 공통 키워드 수(1~3) */
public record MapEdge(String a, String b, int strength) {
}
