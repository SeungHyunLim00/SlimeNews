package com.example.myapplication.data.refresh;

import android.content.Context;

import androidx.lifecycle.LiveData;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

/**
 * 새로고침을 예약하고 취소한다. 실제로 받아 오는 일은 {@link RefreshWorker}가 한다.
 *
 * <p>WorkManager의 주기 작업은 15분보다 짧게 돌릴 수 없다. 화면을 보는 동안에는 5분마다 받고 싶어서,
 * 한 번짜리 작업에 지연 시간을 걸고 끝날 때마다 다음 것을 새로 예약한다.
 */
public final class RefreshManager {

    private static final String WORK_ID = "news_refresh";

    private RefreshManager() {
    }

    /**
     * delayMs 뒤에 새로고침한다. 이름이 하나뿐이라 먼저 걸어 둔 예약이 있으면 이번 것으로 바뀐다.
     *
     * @return 이번 예약의 진행 상황. 이름으로 찾으면 지난번에 끝난 작업이 먼저 나와서 id로 찾는다
     */
    public static LiveData<WorkInfo> enqueue(Context context, long delayMs) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(RefreshWorker.class)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build();
        WorkManager workManager = WorkManager.getInstance(context);
        workManager.enqueueUniqueWork(WORK_ID, ExistingWorkPolicy.REPLACE, request);
        return workManager.getWorkInfoByIdLiveData(request.getId());
    }

    public static void cancel(Context context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_ID);
    }
}
