package com.example.myapplication.viewmodel;

import android.app.Application;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;

import com.example.myapplication.AppExecutors;
import com.example.myapplication.backup.ArchiveExporter;
import com.example.myapplication.backup.Backup;
import com.example.myapplication.backup.BackupWorker;
import com.example.myapplication.backup.NotionLoginServer;
import com.example.myapplication.backup.NotionSync;

import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

/** 보관함을 앱 밖으로 내보내는 일. 오래 걸려서 백그라운드로 넘기고 결과만 메인 스레드로 돌려준다. */
public class BackupViewModel extends AndroidViewModel {

    private static final String TAG = "BackupViewModel";
    /** 브라우저에서 이만큼 돌아오지 않으면 로그인을 그만둔다. */
    private static final long SCREEN_WAIT_MS = 10 * 60_000L;

    private final AppExecutors executors = AppExecutors.get();
    /** 브라우저의 답을 기다리는 로그인. 메인 스레드에서만 바꾼다. */
    @Nullable
    private NotionLoginServer notionLogin;
    /** 앱 화면이 보이는지. 노션 로그인 스레드가 기다리므로 screenLock으로 묶는다. */
    private final Object screenLock = new Object();
    private boolean screenShown;

    public BackupViewModel(@NonNull Application application) {
        super(application);
    }

    /** 보관함 전체를 .md 파일로 만든다. 저장하지 못하면 onReady가 null을 받는다. */
    public void exportArchive(Consumer<File> onReady) {
        executors.diskIO().execute(() -> {
            File file = null;
            try {
                file = ArchiveExporter.export(getApplication());
            } catch (IOException e) {
                Log.w(TAG, "export failed", e);
            }
            File result = file;
            executors.mainThread().execute(() -> onReady.accept(result));
        });
    }

    /** 정해 둔 파일과 노션에 지금 백업한다. onDone은 사용자에게 보여 줄 결과를 받는다. */
    public void backupNow(boolean toFile, boolean toNotion, Consumer<String> onDone) {
        executors.networkIO().execute(() -> {
            String message = Backup.run(getApplication(), toFile, toNotion).message();
            executors.mainThread().execute(() -> onDone.accept(message));
        });
    }

    /**
     * 노션 로그인을 시작한다.
     *
     * @param onReady 브라우저로 열 주소를 받는다. 준비하지 못했으면 null
     * @param onDone  로그인이 끝나면 결과를 받는다. 사용자가 브라우저를 그냥 닫으면 불리지 않는다
     */
    public void loginToNotion(Consumer<String> onReady, Consumer<String> onDone) {
        executors.networkIO().execute(() -> {
            NotionLoginServer server = null;
            try {
                server = Backup.startNotionLogin(getApplication());
            } catch (IOException e) {
                Log.w(TAG, "notion login not started", e);
            }
            NotionLoginServer ready = server;
            executors.mainThread().execute(() -> {
                if (ready != null) {
                    waitForNotion(ready, onDone);
                }
                onReady.accept(ready == null ? null : ready.loginUrl());
            });
        });
    }

    /** 로그인은 몇 분이 걸리기도 한다. networkIO에서 기다리면 뉴스를 못 받으므로 스레드를 따로 쓴다. */
    private void waitForNotion(NotionLoginServer server, Consumer<String> onDone) {
        if (notionLogin != null) {
            notionLogin.close(); // 전에 하다 만 로그인
        }
        notionLogin = server;
        new Thread(() -> {
            String message;
            try (server) {
                if (!Backup.finishNotionLogin(getApplication(), server, this::waitForScreen)) {
                    return;
                }
                BackupWorker.schedule(getApplication());
                message = "노션 연결 완료";
            } catch (NotionSync.SetupException e) {
                message = e.getMessage();
            } catch (IOException e) {
                Log.w(TAG, "notion login failed", e);
                message = "노션 연결 실패. 인터넷 연결 확인";
            }
            String result = message;
            executors.mainThread().execute(() -> onDone.accept(result));
        }, "notion-login").start();
    }

    /** MainActivity가 보이거나(onStart) 가려질 때(onStop) 알려 준다. */
    public void setScreenShown(boolean shown) {
        synchronized (screenLock) {
            screenShown = shown;
            screenLock.notifyAll();
        }
    }

    /** 앱 화면이 보일 때까지 기다린다. 시간 안에 돌아오지 않으면 false */
    private boolean waitForScreen() {
        long deadline = SystemClock.elapsedRealtime() + SCREEN_WAIT_MS;
        synchronized (screenLock) {
            while (!screenShown) {
                long left = deadline - SystemClock.elapsedRealtime();
                if (left <= 0) {
                    return false;
                }
                try {
                    screenLock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }
}
