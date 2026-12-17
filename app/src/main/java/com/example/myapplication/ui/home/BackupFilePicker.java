package com.example.myapplication.ui.home;

import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument;
import androidx.annotation.Nullable;

import com.example.myapplication.backup.Backup;
import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.backup.BackupWorker;

/**
 * 하이라이트를 내보낼 .md 파일을 고르는 시스템 창. 내 파일이나 드라이브 어디든 고를 수 있다.
 *
 * <p>결과를 받으려면 Activity가 시작되기 전에 등록해야 하므로 Activity의 필드로 만들어 둔다.
 */
public class BackupFilePicker {

    private static final String TAG = "BackupFilePicker";
    private static final String DEFAULT_NAME = "SlimeNews_보관함.md";

    private final ComponentActivity activity;
    private final Runnable onFileReady;
    private final ActivityResultLauncher<String> launcher;

    /** @param onFileReady 파일을 고르고 나서 부른다. 고르지 않고 닫으면 부르지 않는다 */
    public BackupFilePicker(ComponentActivity activity, Runnable onFileReady) {
        this.activity = activity;
        this.onFileReady = onFileReady;
        launcher = activity.registerForActivityResult(new CreateDocument("text/markdown"), this::onPicked);
    }

    public void launch() {
        launcher.launch(DEFAULT_NAME);
    }

    private void onPicked(@Nullable Uri uri) {
        if (uri == null) {
            return; // 고르지 않고 닫았다
        }
        try {
            // 이 권한을 받아 두지 않으면 휴대폰을 껐다 켠 뒤로는 파일에 쓸 수 없다.
            activity.getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException e) {
            Toast.makeText(activity, "저장할 수 없는 위치. 다른 위치 선택", Toast.LENGTH_LONG).show();
            return;
        }
        Backup.forgetFileCopy(activity);
        new BackupStore(activity).setFile(uri, nameOf(uri));
        BackupWorker.schedule(activity);
        onFileReady.run();
    }

    private String nameOf(Uri uri) {
        ContentResolver resolver = activity.getContentResolver();
        String[] columns = {OpenableColumns.DISPLAY_NAME};
        try (Cursor cursor = resolver.query(uri, columns, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) {
                return cursor.getString(0);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "file name not available", e);
        }
        return DEFAULT_NAME;
    }
}
