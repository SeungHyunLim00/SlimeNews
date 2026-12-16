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
import com.example.myapplication.data.Article;

/**
 * 꼭 필요한 알림만: 출근길·퇴근길 세션 (하루 최대 2번) + 고른 속보 (설정에서 끌 수 있음, 업무중에는 안 보냄).
 */
final class Notifier {
    private Notifier() {
    }

    private static final String CHANNEL_SESSION = "session";
    private static final String CHANNEL_BREAKING = "breaking";
    private static final int ID_SESSION = 2001;
    private static final int ID_BREAKING = 2003;

    static void cancelSession(Context context) {
        NotificationManagerCompat.from(context).cancel(ID_SESSION);
    }

    /** 출근길: "밤새 소식 8건 · 속보 1건" / 퇴근길: "일하는 동안 모인 소식 8건" */
    static void session(Context context, ContextMode mode, int articles, int breaking) {
        String title;
        String text;
        if (mode == ContextMode.COMMUTE_IN) {
            title = "좋은 아침이에요. 출근길 소식이 왔어요";
            text = "밤새 소식 " + articles + "건" + (breaking > 0 ? " · 속보 " + breaking + "건" : "");
        } else {
            title = "오늘도 고생 많으셨어요";
            text = "일하는 동안 모인 소식 " + articles + "건, 퇴근길에 터뜨려 보세요";
        }
        Intent open = new Intent(context, MainActivity.class)
                .putExtra(ContextEngine.EXTRA_OPEN_DIGEST, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        post(context, CHANNEL_SESSION, "출근길·퇴근길", NotificationManager.IMPORTANCE_DEFAULT,
                ID_SESSION, title, text, open);
    }

    static void breaking(Context context, Article article) {
        Intent open = new Intent(context, MainActivity.class)
                .putExtra(ContextEngine.EXTRA_ARTICLE, article.id())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        post(context, CHANNEL_BREAKING, "속보", NotificationManager.IMPORTANCE_HIGH,
                ID_BREAKING, "속보 · " + article.source(), article.title(), open);
    }

    private static void post(Context context, String channel, String channelName, int importance, int id,
                             String title, String text, Intent open) {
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
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true);
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {
            // 알림 권한이 없으면 조용히 넘어간다
        }
    }
}
