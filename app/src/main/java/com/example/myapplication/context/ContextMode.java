package com.example.myapplication.context;

/**
 * 하루 중 지금 어떤 상황인지 (기획안 '핵심 2. 언제').
 *
 * 집 현관(B) 벗어남 → COMMUTE_IN · 회사 출입구(B) 들어섬 → OFFICE · 책상(N) 태그 → WORK
 * → 구내식당(B) 들어섬 → LUNCH (나오면 다시 WORK) → 책상(N) 퇴근 태그 → LEAVING (브리핑 저장)
 * → 회사 출입구(B) 벗어남 → COMMUTE_OUT → 집 현관(B) 들어섬 → HOME
 *
 * @param label     화면에 보여 줄 이름
 * @param newsOpen  뉴스를 볼 수 있는 '세션'인지 (false 인 WORK 에서는 뉴스가 잠긴다)
 * @param session   알림을 띄울 만한 '뉴스 세션'인지 (출근길·점심·퇴근길)
 */
public enum ContextMode {
    HOME("집", true, false),
    COMMUTE_IN("출근길 세션", true, true),
    OFFICE("회사 도착 · 세션 닫힘", true, false),
    WORK("근무 모드 · 뉴스 잠김", false, false),
    LUNCH("점심 세션", true, true),
    LEAVING("퇴근 준비 · 브리핑 저장됨", true, false),
    COMMUTE_OUT("퇴근길 세션", true, true);

    public final String label;
    public final boolean newsOpen;
    public final boolean session;

    ContextMode(String label, boolean newsOpen, boolean session) {
        this.label = label;
        this.newsOpen = newsOpen;
        this.session = session;
    }

    public static ContextMode fromName(String name) {
        for (ContextMode m : values()) {
            if (m.name().equals(name)) return m;
        }
        return HOME;
    }
}
