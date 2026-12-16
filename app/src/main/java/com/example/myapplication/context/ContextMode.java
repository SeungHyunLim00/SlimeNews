package com.example.myapplication.context;

/**
 * 하루 중 지금 어떤 세션인지. 언제 바뀌는지는 {@link ContextEngine}에 적어 두었다.
 *
 * @param label     화면에 보여 줄 이름
 * @param newsOpen  뉴스를 볼 수 있는지. 업무중에만 잠근다
 * @param digest    이 세션에 모은 소식 팝업이 있는지
 * @param notify    세션이 시작될 때 알림을 보내는지. 출근길과 퇴근길, 하루 두 번뿐이다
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
        return this == COMMUTE_IN ? "밤새 소식" : "그동안 소식";
    }

    public static ContextMode fromName(String name) {
        for (ContextMode m : values()) {
            if (m.name().equals(name)) return m;
        }
        // 옛 버전이 저장했을 수 있는 모드 (회사 도착·점심·퇴근 준비)
        if ("LUNCH".equals(name)) return BREAK;
        if ("LEAVING".equals(name)) return COMMUTE_OUT;
        if ("OFFICE".equals(name)) return WORK;
        return HOME;
    }
}
