package com.example.myapplication.backup;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.WorkerThread;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapExport;
import com.example.myapplication.data.ScrapGroup;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.local.ArticleEntity;
import com.example.myapplication.data.local.HighlightEntity;
import com.example.myapplication.data.local.NewsDao;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.data.local.SummaryEntity;
import com.example.myapplication.util.Texts;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 보관함 백업 실행: 정해 둔 .md 파일과 노션에 바뀐 것만 반영한다.
 * 내보내는 내용은 공유와 같다 (칠한 문장·제목·출처·링크·AI 요약만, 기사 본문은 없음).
 */
public final class Backup {
    private Backup() {
    }

    private static final String TAG = "Backup";
    /** 자동 백업과 '지금 백업' 이 겹쳐 같은 노션 페이지를 두 번 만들지 않게 */
    private static final Object LOCK = new Object();

    /**
     * @param message   사용자에게 보여 줄 결과
     * @param needsUser 사용자가 설정을 고쳐야 하는 실패 (토큰 만료, 파일 없음)
     * @param retry     인터넷 문제 등 잠시 뒤 다시 하면 될 실패
     */
    public record Result(String message, boolean needsUser, boolean retry) {
    }

    @WorkerThread
    public static Result run(Context context, boolean toFile, boolean toNotion) {
        synchronized (LOCK) {
            BackupStore store = new BackupStore(context);
            List<ScrapExport.Entry> entries = load(NewsDatabase.get(context).newsDao());
            Result result;
            if (entries.isEmpty()) {
                result = new Result("아직 하이라이트가 없어요", false, false);
            } else {
                List<String> messages = new ArrayList<>();
                boolean needsUser = false;
                boolean retry = false;
                if (toFile && store.file() != null) {
                    Result r = writeFile(context, store.file(), entries);
                    messages.add(r.message());
                    needsUser = r.needsUser();
                }
                if (toNotion && store.hasNotion()) {
                    Result r = syncNotion(store, entries);
                    messages.add(r.message());
                    needsUser |= r.needsUser();
                    retry = r.retry();
                }
                if (messages.isEmpty()) return new Result("백업할 파일이나 노션을 먼저 정해 주세요", false, false);
                result = new Result(String.join("\n", messages), needsUser, retry);
            }
            store.setResult(result.message());
            return result;
        }
    }

    private static List<ScrapExport.Entry> load(NewsDao dao) {
        Map<String, Article> articles = new HashMap<>();
        for (ArticleEntity e : dao.allArticles()) articles.put(e.id, e.toDomain());
        Map<String, ScrapSummary> summaries = new HashMap<>();
        for (SummaryEntity e : dao.allSummaries()) summaries.put(e.articleId, e.toDomain());
        List<Highlight> highlights = new ArrayList<>();
        for (HighlightEntity e : dao.allHighlights()) highlights.add(e.toDomain());

        List<ScrapExport.Entry> entries = new ArrayList<>();
        for (ScrapGroup g : ScrapGroup.of(highlights, articles::get)) {
            entries.add(new ScrapExport.Entry(g.article(), g.highlights(), summaries.get(g.article().id())));
        }
        return entries;
    }

    private static List<BackupItem> items(List<ScrapExport.Entry> entries) {
        List<BackupItem> items = new ArrayList<>();
        for (ScrapExport.Entry e : entries) items.add(BackupItem.of(e, ZoneId.systemDefault()));
        return items;
    }

    // ───────────── 파일 ─────────────

    private static Result writeFile(Context context, Uri uri, List<ScrapExport.Entry> entries) {
        File copy = new File(context.getFilesDir(), "backup_last.md");
        try {
            String existing = read(context, uri);
            // 지난번에 쓰다가 끊겨 파일이 비었으면 앱이 가진 사본에서 이어 쓴다
            if (Texts.isBlank(existing) && copy.isFile()) {
                existing = new String(Files.readAllBytes(copy.toPath()), StandardCharsets.UTF_8);
            }
            int highlights = 0;
            for (ScrapExport.Entry e : entries) highlights += e.highlights().size();
            String header = "# SlimeNews 보관함\n\n- 마지막 백업: "
                    + Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
                    + "\n- 앱 보관함: 기사 " + entries.size() + "개 · 하이라이트 " + highlights + "개\n";

            BackupFile.Result merged = BackupFile.merge(existing, header, items(entries));
            byte[] bytes = merged.text().getBytes(StandardCharsets.UTF_8);
            Files.write(copy.toPath(), bytes);
            try (OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new FileNotFoundException(uri.toString());
                out.write(bytes);
            }
            return new Result("파일: " + counts(merged.added(), merged.updated()), false, false);
        } catch (IOException | RuntimeException e) { // 파일이 지워졌거나 접근 권한이 사라지면 제공 앱마다 다른 예외를 낸다
            Log.w(TAG, "file backup failed", e);
            return new Result("파일: 열 수 없어요. 백업 파일을 다시 골라 주세요.", true, false);
        }
    }

    /** 백업 파일을 새로 고르면 이전 파일의 사본은 버린다 */
    public static void forgetFileCopy(Context context) {
        File copy = new File(context.getFilesDir(), "backup_last.md");
        if (copy.isFile() && !copy.delete()) Log.w(TAG, "copy not deleted");
    }

    private static String read(Context context, Uri uri) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new FileNotFoundException(uri.toString());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ───────────── 노션 ─────────────

    private static Result syncNotion(BackupStore store, List<ScrapExport.Entry> entries) {
        NotionClient client = store.notion();
        if (client == null) return new Result("노션: 연결이 풀렸어요. 다시 연결해 주세요.", true, false);
        try {
            NotionSync.Result r = NotionSync.sync(items(entries), client, store.notionPages());
            return new Result("노션: " + counts(r.added(), r.updated())
                    + (r.failed() > 0 ? ", 실패 " + r.failed() + "개" : ""), false, false);
        } catch (NotionClient.SetupException e) {
            return new Result("노션: " + e.getMessage(), true, false);
        } catch (IOException e) {
            Log.w(TAG, "notion backup failed", e);
            return new Result("노션: 연결이 끊겼어요. 다음에 이어서 저장할게요.", false, true);
        }
    }

    private static String counts(int added, int updated) {
        if (added == 0 && updated == 0) return "바뀐 기사가 없어요";
        List<String> parts = new ArrayList<>();
        if (added > 0) parts.add("기사 " + added + "개 추가");
        if (updated > 0) parts.add(updated + "개 수정");
        return String.join(", ", parts);
    }
}
