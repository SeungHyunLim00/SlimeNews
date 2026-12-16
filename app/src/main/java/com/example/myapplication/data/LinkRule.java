package com.example.myapplication.data;

/**
 * 슬라임 둘을 이을지 정하는 기준. 설정의 '슬라임 연결성 지수'(0~100)로 만든다.
 *
 * <p>기본값 50의 기준은 2026년 12월에 실제로 하이라이트한 기사 13개로 정했다. 같은 주제는 0.49~0.70, 상관없는
 * 기사는 0.23~0.35만큼 비슷했다. 지수를 끝까지 올려도 상관없는 기사가 마구 이어지지 않게 기준은 0.1까지만 움직인다.
 *
 * @param similarity     기사 벡터가 이만큼 비슷하면 잇는다
 * @param nearest        가장 비슷한 짝은 이만큼만 비슷해도 잇는다 (혼자 떨어진 슬라임을 줄임)
 * @param medium         이만큼 비슷하면 중간 세기로 잇는다
 * @param strong         이만큼 비슷하면 가장 세게 잇는다. 이때만 큰 덩어리끼리도 합쳐진다
 * @param sharedWords    단어로 이을 때 같은 단어가 몇 개 있어야 하는지
 * @param linksPerBubble 슬라임마다 AI가 잇는 수. 많으면 선이 거미줄처럼 보인다
 */
public record LinkRule(float similarity, float nearest, float medium, float strong, int sharedWords,
                       int linksPerBubble) {

    public static final int MIN_LEVEL = 0;
    public static final int MAX_LEVEL = 100;
    public static final int LEVEL_STEP = 10;
    public static final int DEFAULT_LEVEL = 50;

    public static final LinkRule DEFAULT = of(DEFAULT_LEVEL);

    /** @param level 높을수록 잘 이어진다 */
    public static LinkRule of(int level) {
        float shift = (DEFAULT_LEVEL - level) / 500f;
        int sharedWords = level <= 20 ? 2 : 1;
        int linksPerBubble = level <= 20 ? 1 : level >= 80 ? 3 : 2;
        return new LinkRule(0.48f + shift, 0.42f + shift, 0.54f + shift, 0.62f + shift, sharedWords, linksPerBubble);
    }
}
