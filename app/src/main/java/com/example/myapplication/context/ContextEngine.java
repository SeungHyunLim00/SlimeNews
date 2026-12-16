package com.example.myapplication.context;

import android.content.Context;

/**
 * 비콘, NFC, 버튼에서 온 일을 보고 지금 세션({@link ContextMode})을 바꾼다.
 *
 * <pre>
 * 현관 비콘 연결됨    집         업무중이나 휴식 중에는 무시한다
 * 현관 비콘 끊김      출근길     집에 있을 때만. 알림 '밤새 소식'
 * 책상 NFC 첫 태그    업무중     뉴스를 잠그고 알림을 보내지 않는다
 * 책상 NFC 한 번 더   퇴근길     업무중이나 휴식 기록이 있을 때. 알림 '일하는 동안 소식'
 * '휴식 시간' 버튼    휴식       휴식 화면의 '다시 업무로'를 누르면 업무중으로 돌아간다
 * </pre>
 *
 * <p>세션이 바뀌면 {@link SessionWorker}가 뉴스를 새로 받아 모은 소식을 고르고 필요하면 알림을 보낸다.
 */
public final class ContextEngine {
    private ContextEngine() {
    }

    public static final String EXTRA_OPEN_DIGEST = "open_digest";
    public static final String EXTRA_ARTICLE = "open_article";

    /** 비콘 이벤트 (entered = true 연결됨, false 끊김) */
    public static synchronized void onBeacon(Context context, Place place, boolean entered) {
        ContextStore store = new ContextStore(context);
        store.setBeaconInside(entered);
        ContextMode mode = store.mode();
        String what = place.label + " 비콘 " + (entered ? "연결됨" : "끊김");
        ContextMode next = null;
        if (entered && (mode == ContextMode.COMMUTE_IN || mode == ContextMode.COMMUTE_OUT)) next = ContextMode.HOME;
        else if (!entered && mode == ContextMode.HOME) next = ContextMode.COMMUTE_IN;
        if (next == null) {
            store.log(what + " ('" + mode.label + "'이라 그대로)");
            return;
        }
        transition(context, store, next, what);
    }

    /** NFC 태그를 찍었을 때 */
    public static synchronized void onTag(Context context, TagRole role) {
        ContextStore store = new ContextStore(context);
        ContextMode mode = store.mode();
        boolean working = mode == ContextMode.WORK || mode == ContextMode.BREAK;
        if (working && role != TagRole.WORK) {
            store.setWorkEnd(System.currentTimeMillis());
            transition(context, store, ContextMode.COMMUTE_OUT, "퇴근 태그");
        } else if (!working && role != TagRole.LEAVE) {
            store.setWorkStart(System.currentTimeMillis());
            transition(context, store, ContextMode.WORK, "업무 시작 태그");
        } else {
            store.log(role.label + " ('" + mode.label + "'이라 그대로)");
        }
    }

    /** 잠금 화면의 '휴식 시간' */
    public static synchronized void takeBreak(Context context) {
        ContextStore store = new ContextStore(context);
        if (store.mode() == ContextMode.WORK) transition(context, store, ContextMode.BREAK, "휴식 시간 버튼");
    }

    /** 휴식 화면의 '다시 업무로' */
    public static synchronized void backToWork(Context context) {
        ContextStore store = new ContextStore(context);
        if (store.mode() == ContextMode.BREAK) transition(context, store, ContextMode.WORK, "다시 업무로 버튼");
    }

    /** 상황 설정 화면에서 직접 고르기 (시험용) */
    public static synchronized void setManually(Context context, ContextMode mode) {
        ContextStore store = new ContextStore(context);
        if (mode == ContextMode.WORK && store.mode() != ContextMode.BREAK) store.setWorkStart(System.currentTimeMillis());
        if (mode == ContextMode.COMMUTE_OUT) {
            if (store.workStart() == 0L) store.setWorkStart(System.currentTimeMillis() - 8L * 60 * 60 * 1000);
            store.setWorkEnd(System.currentTimeMillis());
        }
        transition(context, store, mode, "직접 선택");
    }

    private static void transition(Context context, ContextStore store, ContextMode next, String reason) {
        store.setMode(next, reason);
        Notifier.cancelSession(context); // 지난 세션 알림은 치운다 (업무중에는 알림 0)
        if (next.digest) SessionWorker.enqueue(context);
    }
}
