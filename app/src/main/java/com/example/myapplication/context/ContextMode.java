package com.example.myapplication.context;

/**
 * 하루 중 지금 어떤 세션인지 (기획안 '핵심 2. 언제').
 *
 * <pre>
 * 집      현관 비콘과 연결됨
 * 출근길  현관 비콘 연결이 끊김      → '밤새 소식' (집에 들어온 뒤 나온 기사, 속보 먼저) + 알림
 * 업무중  책상 NFC 첫 태그           → 뉴스 잠김, 알림 0 (조용히 소식을 모아 둔다)
 * 휴식    잠금 화면의 '휴식 시간'     → 지금까지 '일하는 동안 소식'
 * 퇴근길  업무중 기록이 있을 때 NFC 한 번 더 → '일하는 동안 소식' 전체 + 알림
 * </pre>
 *
 * @param label     화면에 보여 줄 이름
 * @param newsOpen  뉴스를 볼 수 있는지 (업무중에는 잠근다)
 * @param digest    이 세션에 '모아 둔 소식' 버블 팝업이 있는지
 * @param notify    이 세션이 시작될 때 알림을 보내는지 (하루 최대 2번: 출근길·퇴근길)
 */
public enum ContextMode {
    HOME("집", true, false, false),
    COMMUTE_IN("출근길", true, true, true),
    WORK("업무중", false, false, false),
    BREAK("휴식 시간", true, true, false),
    COMMUTE_OUT("퇴근길", true, true, true);

    public final String label;
    public final boolean newsOpen;
    public final boolean digest;
    public final boolean notify;

    ContextMode(String label, boolean newsOpen, boolean digest, boolean notify) {
        this.label = label;
        this.newsOpen = newsOpen;
        this.digest = digest;
        this.notify = notify;
    }

    /** 모은 소식 팝업 제목 */
    public String digestTitle() {
        return this == COMMUTE_IN ? "밤새 소식" : "일하는 동안 소식";
    }

    public static ContextMode fromName(String name) {
        for (ContextMode m : values()) {
            if (m.name().equals(name)) return m;
        }
        // 예전 버전의 모드 (회사 도착·점심·퇴근 준비)
        if ("LUNCH".equals(name)) return BREAK;
        if ("LEAVING".equals(name)) return COMMUTE_OUT;
        if ("OFFICE".equals(name)) return WORK;
        return HOME;
    }
}
