package com.example.myapplication.backup;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.example.myapplication.data.NewsReader;
import com.example.myapplication.data.ScrapExport;
import com.example.myapplication.data.local.NewsDatabase;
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
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 보관함 백업. 정해 둔 .md 파일과 노션에 바뀐 기사만 반영한다.
 *
 * <p>나가는 내용은 공유와 같다. 칠한 문장, 제목, 출처, 링크, AI 요약만 있고 기사 본문은 없다.
 */
public final class Backup {
    private Backup() {
    }

    private static final String TAG = "Backup";
    private static final String NOTION_PARENT_TITLE = "SlimeNews 보관함";
    /** 자동 백업과 '지금 백업'이 겹치면 같은 노션 페이지가 두 번 생긴다. 노션 토큰도 동시에 두 번 바꾸면 안 된다. */
    private static final Object LOCK = new Object();

    /**
     * @param message   사용자에게 보여 줄 결과
     * @param needsUser 사용자가 설정을 고쳐야 하는 실패 (로그인 풀림, 파일 없음)
     * @param retry     인터넷 문제 등 잠시 뒤 다시 하면 될 실패
     */
    public record Result(String message, boolean needsUser, boolean retry) {
    }

    @WorkerThread
    public static Result run(Context context, boolean toFile, boolean toNotion) {
        synchronized (LOCK) {
            BackupStore store = new BackupStore(context);
            List<ScrapExport.Entry> entries = NewsReader.scraps(NewsDatabase.get(context));
            Result result;
            if (entries.isEmpty()) {
                result = new Result("하이라이트 없음", false, false);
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
                if (messages.isEmpty()) return new Result("백업할 파일이나 노션 설정 필요", false, false);
                result = new Result(String.join("\n", messages), needsUser, retry);
            }
            store.setResult(result.message());
            return result;
        }
    }

    private static List<BackupItem> items(List<ScrapExport.Entry> entries) {
        List<BackupItem> items = new ArrayList<>();
        for (ScrapExport.Entry e : entries) items.add(BackupItem.of(e, ZoneId.systemDefault()));
        return items;
    }

    // 파일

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
            return new Result("파일: 열기 실패. 백업 파일 다시 선택", true, false);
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

    // 노션

    private static Result syncNotion(BackupStore store, List<ScrapExport.Entry> entries) {
        NotionSession session = store.notionSession();
        if (session == null) return new Result("노션: 연결 해제됨. 다시 연결 필요", true, false);
        NotionClient client = new NotionClient(session, store.notionParent());
        try {
            NotionSync.Result r = NotionSync.sync(items(entries), client, store.notionPages());
            return new Result("노션: " + counts(r.added(), r.updated())
                    + (r.failed() > 0 ? ", 실패 " + r.failed() + "개" : ""), false, false);
        } catch (NotionSync.SetupException e) {
            return new Result("노션: " + e.getMessage(), true, false);
        } catch (IOException e) {
            Log.w(TAG, "notion backup failed", e);
            return new Result("노션: 저장 중단. 다음 백업 때 이어서 저장", false, true);
        }
    }

    /** 로그인을 시작한다. 연결된 적이 없으면 노션에 앱부터 등록한다. */
    @WorkerThread
    public static NotionLoginServer startNotionLogin(Context context) throws IOException {
        BackupStore store = new BackupStore(context);
        // 연결이 없을 때는 새로 등록한다. 노션이 예전 번호를 잊었으면 로그인 화면에서 막혀 앱이 알 길이 없다.
        String clientId = store.hasNotion() ? store.notionClientId() : null;
        if (clientId == null) {
            clientId = NotionLogin.register();
            store.setNotionClientId(clientId);
        }
        return new NotionLoginServer(clientId);
    }

    /**
     * 브라우저에서 허용을 누를 때까지 기다렸다가 로그인을 마치고, 기사를 담을 페이지를 정한다.
     *
     * @param waitForScreen 앱이 다시 화면에 보일 때까지 기다린다. 끝내 돌아오지 않으면 false
     * @return 사용자가 로그인하지 않고 그만뒀으면 false
     */
    @WorkerThread
    public static boolean finishNotionLogin(Context context, NotionLoginServer server, BooleanSupplier waitForScreen)
            throws IOException {
        NotionLogin.Callback callback = server.await();
        // 답이 올 때 앱은 아직 브라우저 뒤에 있다. 안드로이드 15부터는 화면에 안 보이는 앱이 인터넷을 쓰면
        // IOException이 나므로, 앱이 다시 보인 뒤에 노션에 접속한다.
        if (callback == null || !waitForScreen.getAsBoolean()) return false;
        synchronized (LOCK) {
            BackupStore store = new BackupStore(context);
            if ("access_denied".equals(callback.error())) {
                throw new NotionSync.SetupException("노션 연결 취소");
            }
            if (callback.error() != null || callback.code() == null) {
                throw new NotionSync.SetupException("노션 로그인 실패. 잠시 뒤 다시 시도");
            }
            try {
                store.startNotionGrant(NotionLogin.exchange(server.pending(), callback.code()));
            } catch (NotionSync.SetupException e) {
                store.forgetNotionLogin(); // 앱 번호가 거절됐을 수 있다. 다음 로그인 때 다시 등록한다.
                throw e;
            }

            NotionClient client = new NotionClient(store.notionSession(), null);
            if (!canOpen(client, store.notionParent())) {
                store.setNotionParent(client.createParent(NOTION_PARENT_TITLE), NOTION_PARENT_TITLE);
            }
            return true;
        }
    }

    /** 전에 쓰던 페이지를 지금 로그인한 계정으로 열 수 있으면 그 아래에 이어서 백업한다. */
    private static boolean canOpen(NotionClient client, @Nullable String pageId) throws IOException {
        if (pageId == null) return false;
        try {
            client.read(pageId);
            return true;
        } catch (FileNotFoundException | NotionSync.ItemException e) {
            return false;
        }
    }

    private static String counts(int added, int updated) {
        if (added == 0 && updated == 0) return "바뀐 기사 없음";
        List<String> parts = new ArrayList<>();
        if (added > 0) parts.add("기사 " + added + "개 추가");
        if (updated > 0) parts.add(updated + "개 수정");
        return String.join(", ", parts);
    }
}
