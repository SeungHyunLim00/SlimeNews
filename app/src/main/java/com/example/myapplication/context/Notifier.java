package com.example.myapplication.context;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;

import androidx.annotation.DrawableRes;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.example.myapplication.MainActivity;
import com.example.myapplication.R;
import com.example.myapplication.data.Article;

/**
 * 꼭 필요한 알림만: NFC 태그 결과 + 출근길·퇴근길 세션 + 백업 실패 + 고른 속보 (설정에서 끌 수 있음, 업무중에는 안 보냄).
 * 태그 결과와 세션 알림은 같은 자리(ID_SESSION)를 써서, 퇴근 태그를 찍은 알림이 그대로 소식 알림으로 바뀐다.
 */
public final class Notifier {
    private Notifier() {
    }

    private static final String CHANNEL_SESSION = "session";
    private static final String CHANNEL_BREAKING = "breaking";
    private static final int ID_SESSION = 2001;
    private static final int ID_BREAKING = 2003;
    private static final String CHANNEL_BACKUP = "backup";
    private static final int ID_BACKUP = 2004;

    static void cancelSession(Context context) {
        NotificationManagerCompat.from(context).cancel(ID_SESSION);
    }

    /**
     * 출퇴근 알림 (앱을 띄우지 않고 알림만 한 번). 누르면 모은 소식 팝업이 열린다.
     * 출근길: "출근길이에요 / 밤새 모인 소식 8개를 확인해 보세요"
     * 퇴근길: "퇴근했습니다 / 그동안 모인 소식 8개를 확인해 보세요"
     */
    static void session(Context context, ContextMode mode, int articles, int breaking) {
        String title;
        String text;
        int slime;
        if (mode == ContextMode.COMMUTE_IN) {
            title = "출근길이에요";
            text = articles > 0
                    ? "밤새 모인 소식 " + articles + "개를 확인해 보세요" + (breaking > 0 ? " (속보 " + breaking + "개)" : "")
                    : "밤새 새로 모인 소식은 없어요";
            slime = R.drawable.slime_sleep;
        } else {
            title = "퇴근했습니다";
            text = articles > 0
                    ? "그동안 모인 소식 " + articles + "개를 확인해 보세요"
                    : "그동안 새로 모인 소식은 없어요";
            slime = R.drawable.slime_happy;
        }
        Intent open = new Intent(context, MainActivity.class)
                .putExtra(ContextEngine.EXTRA_OPEN_DIGEST, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        post(context, CHANNEL_SESSION, "출근길·퇴근길", NotificationManager.IMPORTANCE_DEFAULT,
                ID_SESSION, title, text, open, slime);
    }

    /**
     * NFC 태그를 찍었을 때: 토스트 대신 알림창에 바로 띄운다.
     * 퇴근이면 소식을 모는 동안 "정리하고 있어요"로 두었다가, 준비되면 같은 알림이 "모인 소식 N개"로 바뀐다.
     */
    public static void tagged(Context context, ContextMode mode) {
        String title;
        String text;
        int slime;
        boolean openDigest = false;
        if (mode == ContextMode.WORK) {
            title = "업무를 시작했어요";
            text = "일하는 동안 소식을 모아 둘게요";
            slime = R.drawable.slime_work;
        } else if (mode == ContextMode.COMMUTE_OUT) {
            title = "퇴근했습니다";
            text = "그동안 모인 소식을 정리하고 있어요…";
            slime = R.drawable.slime_happy;
            openDigest = true;
        } else {
            title = "지금: " + mode.label;
            text = "태그를 인식했어요";
            slime = R.drawable.slime_happy;
        }
        Intent open = new Intent(context, MainActivity.class)
                .putExtra(ContextEngine.EXTRA_OPEN_DIGEST, openDigest)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        post(context, CHANNEL_SESSION, "출근길·퇴근길", NotificationManager.IMPORTANCE_DEFAULT,
                ID_SESSION, title, text, open, slime);
    }

    static void breaking(Context context, Article article) {
        Intent open = new Intent(context, MainActivity.class)
                .putExtra(ContextEngine.EXTRA_ARTICLE, article.id())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        post(context, CHANNEL_BREAKING, "속보", NotificationManager.IMPORTANCE_HIGH,
                ID_BREAKING, "속보 · " + article.source(), article.title(), open, 0);
    }

    /** 자동 백업이 사용자가 고쳐야 하는 이유로 멈췄을 때만 (노션 로그인 풀림, 백업 파일 삭제) */
    public static void backupFailed(Context context, String message) {
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        post(context, CHANNEL_BACKUP, "백업", NotificationManager.IMPORTANCE_LOW,
                ID_BACKUP, "보관함을 백업하지 못했어요", message, open, 0);
    }

    /** @param slime 알림에 넣을 슬라임 그림 (0 = 없음) */
    private static void post(Context context, String channel, String channelName, int importance, int id,
                             String title, String text, Intent open, @DrawableRes int slime) {
        NotificationManagerCompat nm = NotificationManagerCompat.from(context);
        if (!nm.areNotificationsEnabled()) return;
        context.getSystemService(NotificationManager.class)
                .createNotificationChannel(new NotificationChannel(channel, channelName, importance));
        PendingIntent pi = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_bubbles)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true); // 누르면 사라지는 한 번짜리 알림
        Bitmap picture = slime != 0 ? BitmapFactory.decodeResource(context.getResources(), slime) : null;
        if (picture != null) {
            // 접힌 알림: 오른쪽에 작은 슬라임 / 펼친 알림: 슬라임 그림을 크게
            b.setLargeIcon(square(picture))
                    .setStyle(new NotificationCompat.BigPictureStyle()
                            .bigPicture(picture)
                            .bigLargeIcon((Bitmap) null)
                            .setSummaryText(text));
        } else {
            b.setStyle(new NotificationCompat.BigTextStyle().bigText(text));
        }
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {
            // 알림 권한이 없으면 조용히 넘어간다
        }
    }

    /** 알림 아이콘은 정사각형으로 잘려 보이므로, 가로로 긴 슬라임을 투명 정사각형 가운데에 놓는다 */
    private static Bitmap square(Bitmap src) {
        int size = Math.max(src.getWidth(), src.getHeight());
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(src, (size - src.getWidth()) / 2f, (size - src.getHeight()) / 2f, null);
        return out;
    }
}
