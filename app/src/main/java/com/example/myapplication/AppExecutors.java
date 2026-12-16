package com.example.myapplication;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * 앱 전체가 같이 쓰는 스레드 모음.
 *
 * <p>일을 종류별로 나눠 두면 오래 걸리는 네트워크 요청 때문에 DB 저장이 밀리는 일이 없다.
 */
public final class AppExecutors {

    private static final AppExecutors INSTANCE = new AppExecutors();

    private final Executor diskIO;
    private final Executor networkIO;
    private final Executor mainThread;

    private AppExecutors() {
        // DB 쓰기는 스레드 하나로만 한다. 여러 개면 "칠하기 → 지우기"가 거꾸로 실행될 수 있다.
        diskIO = Executors.newSingleThreadExecutor();
        networkIO = Executors.newFixedThreadPool(3);
        mainThread = new MainThreadExecutor();
    }

    public static AppExecutors get() {
        return INSTANCE;
    }

    /** DB와 파일. 넣은 순서대로 하나씩 실행된다. */
    public Executor diskIO() {
        return diskIO;
    }

    public Executor networkIO() {
        return networkIO;
    }

    /** 백그라운드에서 얻은 결과를 화면에 돌려줄 때 쓴다. */
    public Executor mainThread() {
        return mainThread;
    }

    private static class MainThreadExecutor implements Executor {
        private final Handler mainThreadHandler = new Handler(Looper.getMainLooper());

        @Override
        public void execute(@NonNull Runnable command) {
            mainThreadHandler.post(command);
        }
    }
}
