package com.example.myapplication.backup;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.myapplication.context.Notifier;

import java.util.concurrent.TimeUnit;

/** N일마다 자동 백업. 앱을 닫아 두거나 휴대폰을 다시 켜도 이어진다 */
public class BackupWorker extends Worker {

    private static final String UNIQUE = "archive_backup";
    private static final int MAX_ATTEMPTS = 3;

    public BackupWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /** 설정에 맞춰 켜거나 끈다. 처음 켜면 바로 한 번 백업한다 */
    public static void schedule(Context context) {
        WorkManager wm = WorkManager.getInstance(context);
        BackupStore store = new BackupStore(context);
        if (!store.isAuto() || (store.file() == null && !store.hasNotion())) {
            wm.cancelUniqueWork(UNIQUE);
            return;
        }
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(BackupWorker.class, store.days(), TimeUnit.DAYS)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(store.hasNotion() ? NetworkType.CONNECTED : NetworkType.NOT_REQUIRED)
                        .build())
                .build();
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        Backup.Result r = Backup.run(context, true, true);
        if (r.needsUser()) Notifier.backupFailed(context, r.message());
        return r.retry() && getRunAttemptCount() < MAX_ATTEMPTS ? Result.retry() : Result.success();
    }
}
