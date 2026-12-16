package com.example.myapplication.data;

/**
 * 기사 둘을 이을지 정하는 기준. 지도에서는 설정의 '슬라임 연결성 지수'(0~100)로 만든다.
 *
 * <p>두 기사에 흔하지 않은 같은 단어가 있고, 거기에 뜻까지 비슷해야 잇는다. 뜻만 보면 상관없는 기사가 이어진다.
 * 2026년 12월에 지도에서 직접 떼어 놓은 9쌍 중 5쌍이 기본 기준(0.48)보다 비슷했다. 같은 단어를 함께 보니 9쌍은 하나도
 * 이어지지 않고, 직접 묶은 4쌍은 모두 이어졌다.
 *
 * <p>지수를 끝까지 올려도 상관없는 기사가 마구 이어지지 않게 기준은 0.1까지만 움직인다.
 *
 * @param similarity     기사 벡터가 이만큼 비슷하면 잇는다
 * @param nearest        서로가 서로에게 가장 비슷한 짝이면 이만큼만 비슷해도 잇는다 (혼자 떨어진 슬라임을 줄임)
 * @param medium         이만큼 비슷하면 중간 세기로 잇는다
 * @param strong         이만큼 비슷하면 가장 세게 잇는다. 이때만 큰 덩어리끼리도 합쳐진다
 * @param overlap        벡터가 없을 때, 단어가 이만큼 겹치면 잇는다
 * @param sharedWords    흔하지 않은 같은 단어가 몇 개 있어야 하는지
 * @param linksPerBubble 슬라임마다 AI가 잇는 수. 많으면 선이 거미줄처럼 보인다
 */
public record LinkRule(float similarity, float nearest, float medium, float strong, float overlap, int sharedWords,
                       int linksPerBubble) {

    public static final int MIN_LEVEL = 0;
    public static final int MAX_LEVEL = 100;
    public static final int LEVEL_STEP = 10;
    public static final int DEFAULT_LEVEL = 50;

    public static final LinkRule DEFAULT = of(DEFAULT_LEVEL);

    /** '모은 소식'에서 같은 사건을 묶는 기준. 제목만 비교하면 단어가 몇 개 없어 쉽게 겹치므로 더 깐깐하게 본다. */
    public static final LinkRule HEADLINES = new LinkRule(DEFAULT.similarity, DEFAULT.nearest, DEFAULT.medium,
            DEFAULT.strong, 0.30f, DEFAULT.sharedWords, DEFAULT.linksPerBubble);

    /** @param level 높을수록 잘 이어진다 */
    public static LinkRule of(int level) {
        float shift = (DEFAULT_LEVEL - level) / 500f;
        int sharedWords = level <= 20 ? 2 : 1;
        int linksPerBubble = level <= 20 ? 1 : level >= 80 ? 3 : 2;
        return new LinkRule(0.48f + shift, 0.42f + shift, 0.54f + shift, 0.62f + shift, 0.08f + shift / 2,
                sharedWords, linksPerBubble);
    }

    /** 벡터로 잰 비슷한 정도를 연결 세기(1~3)로 바꾼다. */
    int strengthOf(float similarity) {
        return similarity >= strong ? 3 : similarity >= medium ? 2 : 1;
    }

    /** 단어가 겹치는 정도를 연결 세기(1~3)로 바꾼다. */
    int strengthOfOverlap(float words) {
        return words >= overlap * 2 ? 3 : words >= overlap * 1.4f ? 2 : 1;
    }
}
