package com.example.myapplication.backup;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 노션 백업 규칙. 기사 하나가 노션 페이지 하나다.
 *
 * <p>새 기사는 페이지를 만들고, 바뀐 기사는 페이지 내용을 바꾼다. 노션에서 사용자가 고친 페이지는 덮어쓰지 않고
 * 새로 칠한 문장만 끝에 붙인다. 지난번과 같은 기사는 요청도 보내지 않는다.
 *
 * <p>실제 통신은 {@link Api}를 구현한 {@link NotionClient}가 한다. 덕분에 규칙만 따로 테스트할 수 있다.
 */
public final class NotionSync {
    private NotionSync() {
    }

    /** 노션에 하는 일. 글은 모두 마크다운이고, 페이지가 없으면 FileNotFoundException */
    public interface Api {
        /** 새 페이지 id */
        String create(String title, String markdown) throws IOException;

        String read(String pageId) throws IOException;

        /** 바꾼 뒤의 페이지 내용 */
        String replace(String pageId, String markdown) throws IOException;

        /** 덧붙인 뒤의 페이지 내용 */
        String append(String pageId, String markdown) throws IOException;
    }

    /** 이 기사만 실패한 경우 (다른 기사는 계속한다) */
    public static final class ItemException extends IOException {
        public ItemException(String message) {
            super(message);
        }
    }

    /** 로그인이나 권한처럼 사용자가 고쳐야 하는 오류 (메시지를 그대로 보여 준다) */
    public static final class SetupException extends IOException {
        public SetupException(String message) {
            super(message);
        }
    }

    /** 기사마다 지난번 백업 상태를 기억한다 */
    public interface States {
        State get(String key);

        void put(String key, State state);
    }

    /**
     * @param pushed 지난번에 앱이 보낸 내용의 해시
     * @param remote 그때 노션에 있던 내용의 해시 (지금과 다르면 사용자가 고친 것)
     * @param ids    지금까지 보낸 하이라이트
     */
    public record State(String pageId, String pushed, String remote, Set<Long> ids) {
        public String encode() {
            return pageId + "|" + pushed + "|" + remote + "|" + BackupFile.joinIds(ids);
        }

        /** 읽을 수 없으면 null */
        public static State decode(String s) {
            if (s == null) return null;
            String[] p = s.split("\\|", -1);
            return p.length == 4 ? new State(p[0], p[1], p[2], BackupFile.parseIds(p[3])) : null;
        }
    }

    public record Result(int added, int updated, int failed) {
    }

    public static Result sync(List<BackupItem> items, Api api, States states) throws IOException {
        int added = 0;
        int updated = 0;
        int failed = 0;
        for (BackupItem item : items) {
            State old = states.get(item.key());
            String content = BackupItem.hash(item.body());
            if (old != null && old.pushed().equals(content)) continue;
            try {
                if (old != null && update(item, old, content, api, states)) {
                    updated++;
                } else {
                    create(item, content, api, states);
                    added++;
                }
            } catch (ItemException e) {
                failed++;
            }
        }
        return new Result(added, updated, failed);
    }

    private static void create(BackupItem item, String content, Api api, States states) throws IOException {
        String id = api.create(item.title(), item.body());
        // 여기서 바로 기억해 둔다. 다음 요청이 실패해도 같은 페이지를 두 번 만들지 않는다.
        states.put(item.key(), new State(id, content, "", item.quotes().keySet()));
        states.put(item.key(), new State(id, content, BackupItem.hash(api.read(id)), item.quotes().keySet()));
    }

    /** false = 페이지가 지워졌다 (새로 만들 것) */
    private static boolean update(BackupItem item, State old, String content, Api api, States states) throws IOException {
        try {
            String id = old.pageId();
            boolean edited = !BackupItem.hash(api.read(id)).equals(old.remote());
            String remote = old.remote();
            if (!edited) {
                remote = BackupItem.hash(api.replace(id, item.body()));
            } else {
                String extra = BackupFile.newQuotes(item, old.ids());
                if (!extra.isEmpty()) api.append(id, extra);
            }
            // 사용자가 고친 페이지는 remote를 그대로 두어 다음에도 덮어쓰지 않는다
            Set<Long> ids = new LinkedHashSet<>(old.ids());
            ids.addAll(item.quotes().keySet());
            states.put(item.key(), new State(id, content, remote, ids));
            return true;
        } catch (FileNotFoundException e) {
            return false;
        }
    }
}
