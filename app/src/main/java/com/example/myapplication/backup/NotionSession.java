package com.example.myapplication.backup;

import java.io.IOException;

/** 저장해 둔 노션 로그인. 토큰이 끝나 가면 새로 받아 저장한다. {@link Backup}의 잠금 안에서만 쓴다. */
final class NotionSession {

    /** 토큰이 요청 도중에 끝나지 않도록 미리 바꾼다. */
    private static final long REFRESH_BEFORE_MS = 10 * 60_000L;

    private final BackupStore store;
    private NotionLogin.Grant grant;

    NotionSession(BackupStore store, NotionLogin.Grant grant) {
        this.store = store;
        this.grant = grant;
    }

    String accessToken() throws IOException {
        if (grant.expiresAt() - REFRESH_BEFORE_MS < System.currentTimeMillis()) {
            refresh();
        }
        return grant.accessToken();
    }

    void refresh() throws IOException {
        try {
            grant = NotionLogin.refresh(grant);
        } catch (NotionSync.SetupException e) {
            store.forgetNotionLogin(); // 한 번 거절된 로그인은 되살아나지 않는다
            throw e;
        }
        store.updateNotionGrant(grant);
    }
}
