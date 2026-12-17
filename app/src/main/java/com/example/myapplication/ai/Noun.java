package com.example.myapplication.ai;

/**
 * 글에서 뽑은 명사 하나.
 *
 * @param count  나온 횟수. 제목에 나온 말은 두 배로 센다
 * @param proper 사람, 회사, 나라 이름이나 AI 같은 영문 약어인지
 * @param verbal '확보했다', '공개된다'처럼 동사로만 쓰였는지
 */
public record Noun(String word, int count, boolean proper, boolean verbal) {

    /** 형태소 분석을 하지 못했을 때. 어떤 명사인지 모르니 보통 명사로 본다. */
    public static Noun plain(String word, int count) {
        return new Noun(word, count, false, false);
    }
}
