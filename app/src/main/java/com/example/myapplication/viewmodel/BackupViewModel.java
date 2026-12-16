package com.example.myapplication.viewmodel;

import android.app.Application;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.lifecycle.AndroidViewModel;

import com.example.myapplication.AppExecutors;
import com.example.myapplication.backup.ArchiveExporter;
import com.example.myapplication.backup.Backup;
import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.backup.NotionClient;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.function.Consumer;

/** 보관함을 앱 밖으로 내보내는 일. 오래 걸려서 백그라운드로 넘기고 결과만 메인 스레드로 돌려준다. */
public class BackupViewModel extends AndroidViewModel {

    private static final String TAG = "BackupViewModel";

    private final AppExecutors executors = AppExecutors.get();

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

    /** 토큰과 페이지가 실제로 열리는지 확인한 다음 저장한다. 성공하면 onDone이 null을 받는다. */
    public void connectNotion(String token, String pageLink, Consumer<String> onDone) {
        executors.networkIO().execute(() -> {
            String error = tryConnectNotion(token, pageLink);
            executors.mainThread().execute(() -> onDone.accept(error));
        });
    }

    /** @return 사용자에게 보여 줄 오류. 성공하면 null */
    @WorkerThread
    @Nullable
    private String tryConnectNotion(String token, String pageLink) {
        String pageId = NotionClient.pageIdOf(pageLink);
        if (pageId == null) {
            return "페이지 링크가 아니에요. 노션 페이지에서 '링크 복사'한 주소를 붙여 넣어 주세요.";
        }
        try {
            String title = new NotionClient(token, pageId).parentTitle();
            new BackupStore(getApplication()).connectNotion(token, pageId, title);
            return null;
        } catch (NotionClient.SetupException e) {
            return e.getMessage();
        } catch (IOException e) {
            return "노션에 연결하지 못했어요. 인터넷 연결을 확인해 주세요.";
        } catch (GeneralSecurityException | RuntimeException e) {
            Log.w(TAG, "notion connect failed", e);
            return "토큰을 저장하지 못했어요.";
        }
    }
}
