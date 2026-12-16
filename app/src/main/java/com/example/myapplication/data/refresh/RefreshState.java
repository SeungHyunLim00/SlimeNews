package com.example.myapplication.data.refresh;

import androidx.annotation.Nullable;

/**
 * 새로고침이 지금 어떤 상태인지.
 *
 * @param byUser 사용자가 직접 당겨서 시작했는지. 저절로 도는 새로고침에는 빙글빙글 도는 표시를 띄우지 않는다
 * @param error  실패했을 때 보여 줄 말. 실패가 아니면 null
 */
public record RefreshState(boolean isLoading, boolean byUser, @Nullable String error) {

    public static final RefreshState IDLE = new RefreshState(false, false, null);

    public static RefreshState loading(boolean byUser) {
        return new RefreshState(true, byUser, null);
    }

    public static RefreshState failed(String error) {
        return new RefreshState(false, false, error);
    }

    public boolean isError() {
        return error != null;
    }
}
