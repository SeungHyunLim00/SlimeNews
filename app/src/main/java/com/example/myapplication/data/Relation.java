package com.example.myapplication.data;

import java.util.List;

/**
 * 두 기사 사이의 관계.
 *
 * @param shared   두 기사에 같이 나온, 흔하지 않은 단어. 사용자가 묶은 연결에서는 비어 있다
 * @param strength AI가 찾은 연결은 1~3, 사용자가 묶은 연결은 {@link #USER}. 클수록 버블이 가깝고 굵게 붙는다
 */
public record Relation(String a, String b, List<String> shared, int strength) {
    /** 사용자가 직접 묶은 연결의 세기 (AI 연결 1~3보다 강하게 당긴다) */
    public static final int USER = 4;
    /** 사용자가 떼어 놓은 쌍 (잇지 않기). 지도에 그리지 않는다 */
    public static final int BLOCKED = 0;

    public boolean isUserLink() {
        return strength >= USER;
    }
}
