package com.example.myapplication.data;

import java.util.List;

/**
 * 두 기사(a, b) 사이의 관계.
 *
 * @param shared   두 기사에 같이 나온 키워드 (없을 수도 있음: 임베딩으로 '뜻'이 비슷하다고 판단한 경우)
 * @param strength 1~3. 클수록 버블이 굵고 가깝게 붙는다
 */
public record Relation(String a, String b, List<String> shared, int strength) {
}
