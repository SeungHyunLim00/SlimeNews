package com.example.myapplication.context;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.NewsReader;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.data.refresh.NewsRefresher;
import com.example.myapplication.data.remote.NewsFeeds;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 속보 알림: 15분마다 (안드로이드가 허락하는 가장 짧은 주기) 뉴스를 받아
 * 최근 1시간 안의 '속보' 하나만 알린다. 하루 최대 3번, 업무중에는 보내지 않는다.
 * 설정 탭에서 끌 수 있다.
 */
public class BreakingWorker extends Worker {

    private static final String TAG = "BreakingWorker";
    private static final String UNIQUE = "breaking_alerts";
    private static final long FRESH_MS = 60L * 60 * 1000;
    private static final int MAX_PER_DAY = 3;

    public BreakingWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /** 설정에 맞춰 켜거나 끈다 (앱 시작·설정 변경 때 부른다) */
    public static void schedule(Context context) {
        WorkManager wm = WorkManager.getInstance(context);
        if (!new ContextStore(context).breakingAlerts()) {
            wm.cancelUniqueWork(UNIQUE);
            return;
        }
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(BreakingWorker.class, 15, TimeUnit.MINUTES)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        ContextStore store = new ContextStore(context);
        if (!store.breakingAlerts() || store.mode() == ContextMode.WORK) return Result.success();
        if (store.breakingSentToday() >= MAX_PER_DAY) return Result.success();
        try {
            NewsRefresher.refresh(context);
        } catch (Exception e) {
            Log.w(TAG, "refresh failed", e);
            return Result.success();
        }
        long now = System.currentTimeMillis();
        List<Article> articles = NewsReader.articles(NewsDatabase.get(context)); // 최신순
        for (Article a : articles) {
            if (now - a.publishedAt() > FRESH_MS) break;
            if (!DigestBuilder.isBreaking(a) || !NewsFeeds.isFeedSource(a.source())) continue;
            if (store.wasBreakingSent(a.id())) continue;
            store.markBreakingSent(a.id());
            Notifier.breaking(context, a);
            store.log("속보 알림: " + a.title());
            break; // 한 번에 하나만
        }
        return Result.success();
    }
}
