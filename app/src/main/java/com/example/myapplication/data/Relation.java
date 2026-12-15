package com.example.myapplication.data;

import java.util.List;

/**
 * 두 기사(a, b) 사이의 관계.
 *
 * @param shared   두 기사에 같이 나온 키워드 (없을 수도 있음: 임베딩으로 '뜻'이 비슷하다고 판단한 경우)
 * @param strength 1~3 (AI 추천), 4 = 사용자가 직접 묶음. 클수록 버블이 굵고 가깝게 붙는다
 */
public record Relation(String a, String b, List<String> shared, int strength) {
    /** 사용자가 직접 묶은 연결의 세기 (AI 연결 1~3 보다 강하게 당긴다) */
    public static final int USER = 4;
    /** 사용자가 떼어 놓은 쌍 (잇지 않기). 지도에 그리지 않는다 */
    public static final int BLOCKED = 0;

    public boolean isUserLink() {
        return strength >= USER;
    }
}
