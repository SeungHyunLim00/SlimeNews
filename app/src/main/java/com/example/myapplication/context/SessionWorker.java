package com.example.myapplication.context;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.myapplication.ai.KoreanNouns;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.NewsReader;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.data.refresh.NewsRefresher;

import java.util.List;

/**
 * 출근길, 휴식, 퇴근길이 시작되면 그동안 쌓인 소식을 골라 저장하고 알림을 띄운다.
 *
 * <p>현관 비콘은 앱이 꺼져 있을 때도 잡힌다. 그때도 끝까지 돌아야 해서 WorkManager를 쓴다.
 */
public class SessionWorker extends Worker {

    private static final String TAG = "SessionWorker";
    private static final String UNIQUE = "session_digest";

    public SessionWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /** 앱에서: 지금 세션의 모은 소식이 아직 없으면 만들기 */
    public static void enqueueNow(Context context) {
        enqueue(context);
    }

    static void enqueue(Context context) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SessionWorker.class).build();
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        ContextStore store = new ContextStore(context);
        ContextMode mode = store.mode();
        if (!mode.digest) return Result.success();
        String session = store.sessionKey();

        // 인터넷이 안 되면 갖고 있던 기사로 만든다.
        try {
            NewsRefresher.refresh(context);
        } catch (Exception e) {
            Log.w(TAG, "refresh failed", e);
        }
        if (!session.equals(store.sessionKey())) {
            return Result.success(); // 받는 사이 다른 세션으로 넘어갔다
        }

        NewsDatabase database = NewsDatabase.get(context);
        List<Article> articles = NewsReader.articles(database);
        KoreanNouns nouns = loadNouns(context);
        List<Story> stories;
        try {
            stories = DigestBuilder.build(articles,
                    DigestBuilder.interestWords(articles, NewsReader.highlights(database)),
                    startOf(mode, store), endOf(mode, store), nouns, NewsReader.bubbleLabels(database));
        } finally {
            if (nouns != null) nouns.close();
        }
        store.saveDigest(stories);
        int count = DigestBuilder.articleCount(stories);
        store.log(mode.digestTitle() + " " + count + "건 준비");

        // 0건이어도 알린다. 안 그러면 태그를 댔을 때 띄운 "정리 중" 알림이 그대로 남는다.
        if (mode.notify) {
            Notifier.session(context, mode, count, DigestBuilder.breakingCount(stories));
        }
        return Result.success();
    }

    /** 출근길에는 어젯밤 집에 들어온 뒤부터, 휴식과 퇴근길에는 일을 시작한 뒤부터 모은다. */
    private static long startOf(ContextMode mode, ContextStore store) {
        return mode == ContextMode.COMMUTE_IN ? store.homeSince() : store.workStart();
    }

    private static long endOf(ContextMode mode, ContextStore store) {
        boolean workEnded = mode == ContextMode.COMMUTE_OUT && store.workEnd() > store.workStart();
        return workEnded ? store.workEnd() : System.currentTimeMillis();
    }

    /** 형태소 분석기. 사전을 읽느라 몇 초 걸린다. 못 읽으면 null이고, 그때는 띄어쓰기로만 나눈다. */
    @Nullable
    private static KoreanNouns loadNouns(Context context) {
        try {
            return new KoreanNouns(context);
        } catch (Throwable t) {
            Log.w(TAG, "Kiwi load failed", t);
            return null;
        }
    }
}
