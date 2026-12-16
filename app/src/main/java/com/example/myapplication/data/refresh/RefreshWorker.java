package com.example.myapplication.data.refresh;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.Data;
import androidx.work.WorkInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** 새로고침 한 번. 언제 돌릴지는 {@link RefreshManager}가 정한다. */
public class RefreshWorker extends Worker {

    private static final String TAG = "RefreshWorker";
    private static final String KEY_NEW_COUNT = "new_count";
    private static final String KEY_ERROR = "error";

    public RefreshWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        try {
            NewsRefresher.Result r = NewsRefresher.refresh(getApplicationContext());
            if (r.allFailed()) {
                return failure("뉴스를 불러오지 못했어요. 인터넷 연결을 확인해 주세요.");
            }
            int newCount = r.wasEmpty() ? 0 : r.inserted();
            return Result.success(new Data.Builder().putInt(KEY_NEW_COUNT, newCount).build());
        } catch (InterruptedException e) {
            return Result.failure(); // 기다리던 중에 작업이 취소됐다
        } catch (RuntimeException e) {
            Log.w(TAG, "refresh failed", e);
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return failure("뉴스를 불러오지 못했어요: " + reason);
        }
    }

    private static Result failure(String message) {
        return Result.failure(new Data.Builder().putString(KEY_ERROR, message).build());
    }

    /** 끝난 작업에서 새 기사 수를 꺼낸다. 첫 실행이면 0이다. */
    public static int newCountOf(WorkInfo finished) {
        return finished.getOutputData().getInt(KEY_NEW_COUNT, 0);
    }

    @Nullable
    public static String errorOf(WorkInfo finished) {
        return finished.getOutputData().getString(KEY_ERROR);
    }
}
