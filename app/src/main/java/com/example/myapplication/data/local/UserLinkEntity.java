package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;

/**
 * 사용자가 직접 정한 버블 두 개의 관계.
 * - blocked = false: 묶음 (수정 모드에서 버블을 다른 버블 위로 끌어다 놓으면 생긴다)
 * - blocked = true: 끊음 (수정 모드에서 이어진 버블을 떼어 놓으면 생긴다. AI 가 다시 잇지 않는다)
 * a, b 는 항상 사전순(a &lt; b)으로 저장해 같은 쌍이 두 번 들어가지 않게 한다.
 */
@Entity(tableName = "user_links", primaryKeys = {"a", "b"})
public class UserLinkEntity {
    @NonNull
    public String a = "";
    @NonNull
    public String b = "";
    public long createdAt;
    /** v9: true 면 '이 두 버블은 잇지 않기' */
    @ColumnInfo(defaultValue = "0")
    public boolean blocked;

    public static UserLinkEntity of(String x, String y, boolean blocked) {
        UserLinkEntity e = new UserLinkEntity();
        boolean ordered = x.compareTo(y) < 0;
        e.a = ordered ? x : y;
        e.b = ordered ? y : x;
        e.createdAt = System.currentTimeMillis();
        e.blocked = blocked;
        return e;
    }
}
