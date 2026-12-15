package com.example.myapplication.context;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.example.myapplication.MainActivity;
import com.example.myapplication.R;

/**
 * 비콘·NFC 이벤트 → 상황 모드 바꾸기 (기획안 '핵심 2. 언제'의 하루 흐름).
 *
 * <pre>
 * 집 현관 (B)     벗어나면  → 출근길 세션 열림      (HOME → COMMUTE_IN)
 *                들어서면  → 집 (세션 닫힘)       (근무 중이 아니면 → HOME)
 *                (시연은 이 비콘 하나로: 연결됨 = 집 안, 끊김 = 집 밖)
 * 회사 출입구 (B)  들어서면  → 세션 닫힘            (COMMUTE_IN/HOME → OFFICE)
 *                벗어나면  → 퇴근길 세션 열림      (LEAVING → COMMUTE_OUT)
 * 내 책상 (N)     근무 태그 → 근무 모드·뉴스 잠김·알림 0 (→ WORK)
 * 구내식당 (B)    들어서면  → 점심 세션 열림        (WORK/OFFICE → LUNCH), 나오면 원래 모드로
 * 내 책상 (N)     퇴근 태그 → 퇴근길 브리핑 미리 저장 (WORK/LUNCH/OFFICE → LEAVING)
 * </pre>
 *
 * 회사 출입구 비콘은 아침에 지나 책상으로 갈 때도 '벗어남'이 생기므로,
 * 퇴근 태그를 찍은 뒤(LEAVING)에만 퇴근길 세션을 연다.
 */
public final class ContextEngine {
    private ContextEngine() {
    }

    private static final String CHANNEL = "session";
    private static final int NOTIFICATION_ID = 2001;
    public static final String EXTRA_OPEN_FEED = "open_feed";

    /** 비콘 이벤트 (entered = true 들어섬, false 벗어남) */
    public static synchronized void onBeacon(Context context, Place place, boolean entered) {
        ContextStore store = new ContextStore(context);
        ContextMode mode = store.mode();
        String what = place.label + (entered ? " 들어섬" : " 벗어남");
        ContextMode next = null;
        switch (place) {
            case HOME_DOOR:
                // 시연: 현관 비콘과 연결되면 '집 안', 끊기면 '집 밖' → 출근길 세션 (근무 중에는 무시)
                if (entered && mode != ContextMode.HOME && mode != ContextMode.WORK) next = ContextMode.HOME;
                else if (!entered && mode == ContextMode.HOME) next = ContextMode.COMMUTE_IN;
                break;
            case OFFICE_DOOR:
                if (entered && (mode == ContextMode.COMMUTE_IN || mode == ContextMode.HOME)) next = ContextMode.OFFICE;
                else if (!entered && mode == ContextMode.LEAVING) next = ContextMode.COMMUTE_OUT;
                break;
            case CAFETERIA:
                if (entered && (mode == ContextMode.WORK || mode == ContextMode.OFFICE)) next = ContextMode.LUNCH;
                else if (!entered && mode == ContextMode.LUNCH) next = store.modeBeforeLunch();
                break;
        }
        if (next == null) {
            store.log(what + " (지금 '" + mode.label + "'이라 바뀌지 않음)");
            return;
        }
        transition(context, store, next, what);
    }

    /** NFC 태그를 찍었을 때 */
    public static synchronized void onTag(Context context, TagRole role) {
        ContextStore store = new ContextStore(context);
        ContextMode mode = store.mode();
        boolean working = mode == ContextMode.WORK || mode == ContextMode.LUNCH;
        boolean leave = role == TagRole.LEAVE || (role == TagRole.DESK && working);
        if (leave) {
            if (mode == ContextMode.LEAVING) {
                store.log("퇴근 태그 (이미 퇴근 준비 중)");
                return;
            }
            store.setWorkEnd(System.currentTimeMillis());
            transition(context, store, ContextMode.LEAVING, "퇴근 태그");
        } else {
            if (mode == ContextMode.WORK) {
                store.log("근무 시작 태그 (이미 근무 중)");
                return;
            }
            store.setWorkStart(System.currentTimeMillis());
            transition(context, store, ContextMode.WORK, "근무 시작 태그");
        }
    }

    /** 설정 화면에서 직접 고르기 (시험용) */
    public static synchronized void setManually(Context context, ContextMode mode) {
        ContextStore store = new ContextStore(context);
        if (mode == ContextMode.WORK) store.setWorkStart(System.currentTimeMillis());
        if (mode == ContextMode.LEAVING) store.setWorkEnd(System.currentTimeMillis());
        transition(context, store, mode, "직접 선택");
    }

    private static void transition(Context context, ContextStore store, ContextMode next, String reason) {
        store.setMode(next, reason);
        NotificationManagerCompat nm = NotificationManagerCompat.from(context);
        if (next == ContextMode.WORK) {
            nm.cancel(NOTIFICATION_ID); // 근무 중에는 알림 0
            return;
        }
        if (next.session) notifySession(context, store, next);
        else nm.cancel(NOTIFICATION_ID);
    }

    private static void notifySession(Context context, ContextStore store, ContextMode mode) {
        NotificationManagerCompat nm = NotificationManagerCompat.from(context);
        if (!nm.areNotificationsEnabled()) return;
        NotificationManager system = context.getSystemService(NotificationManager.class);
        system.createNotificationChannel(new NotificationChannel(CHANNEL, "뉴스 세션",
                NotificationManager.IMPORTANCE_DEFAULT));

        String text;
        int digest = store.digestIds().size();
        if (mode == ContextMode.COMMUTE_OUT && digest > 0) text = "업무 중 소식 " + digest + "건이 준비돼 있어요";
        else if (mode == ContextMode.LUNCH) text = "오전에 나온 소식을 모아 뒀어요";
        else text = "지금 볼 만한 최신 뉴스를 열어 보세요";

        Intent open = new Intent(context, MainActivity.class)
                .putExtra(EXTRA_OPEN_FEED, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_bubbles)
                .setContentTitle(mode.label + "이 열렸어요")
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true);
        try {
            nm.notify(NOTIFICATION_ID, b.build());
        } catch (SecurityException e) {
            // 알림 권한이 없으면 조용히 넘어간다
        }
    }
}
