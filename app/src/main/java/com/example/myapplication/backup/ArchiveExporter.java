package com.example.myapplication.backup;

import android.content.Context;

import androidx.annotation.WorkerThread;

import com.example.myapplication.data.NewsReader;
import com.example.myapplication.data.ScrapExport;
import com.example.myapplication.data.local.NewsDatabase;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;

/** 보관함 전체를 공유용 .md 파일 하나로 만든다. */
public final class ArchiveExporter {

    private ArchiveExporter() {
    }

    /**
     * 파일은 캐시 폴더에 둔다. 공유가 끝나면 필요 없는 파일이라 저장 공간이 모자랄 때 시스템이 지워도 된다.
     * 이 폴더는 res/xml/file_paths.xml에도 적혀 있어서 이름을 바꾸면 공유가 안 된다.
     */
    @WorkerThread
    public static File export(Context context) throws IOException {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        String markdown = ScrapExport.archiveMarkdown(NewsReader.scraps(NewsDatabase.get(context)), now, zone);

        File dir = new File(context.getCacheDir(), "export");
        Files.createDirectories(dir.toPath());
        File file = new File(dir, ScrapExport.fileName(now, zone));
        deleteOthers(dir, file);

        // 방금 공유한 앱이 같은 파일을 아직 읽고 있을 수 있다. 덮어쓰지 않고 새로 만들어 바꿔치기한다.
        File temp = new File(dir, file.getName() + ".tmp");
        Files.write(temp.toPath(), markdown.getBytes(StandardCharsets.UTF_8));
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return file;
    }

    private static void deleteOthers(File dir, File keep) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (!f.equals(keep)) {
                Files.deleteIfExists(f.toPath());
            }
        }
    }
}
