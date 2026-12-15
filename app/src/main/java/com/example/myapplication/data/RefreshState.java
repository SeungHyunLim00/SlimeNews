package com.example.myapplication.data;

/**
 * 뉴스 새로고침 상태.
 * - IDLE: 쉬는 중
 * - LOADING: 받아오는 중 (userInitiated = 사용자가 당겨서 새로고침했는지)
 * - ERROR: 실패 (message 표시)
 */
public final class RefreshState {

    public enum Kind { IDLE, LOADING, ERROR }

    public static final RefreshState IDLE = new RefreshState(Kind.IDLE, false, "");

    public final Kind kind;
    public final boolean userInitiated;
    public final String message;

    private RefreshState(Kind kind, boolean userInitiated, String message) {
        this.kind = kind;
        this.userInitiated = userInitiated;
        this.message = message;
    }

    public static RefreshState loading(boolean userInitiated) {
        return new RefreshState(Kind.LOADING, userInitiated, "");
    }

    public static RefreshState error(String message) {
        return new RefreshState(Kind.ERROR, false, message);
    }

    public boolean isLoading() {
        return kind == Kind.LOADING;
    }

    public boolean isError() {
        return kind == Kind.ERROR;
    }
}
