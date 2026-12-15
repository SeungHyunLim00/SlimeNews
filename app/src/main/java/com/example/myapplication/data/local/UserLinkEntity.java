package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;

/**
 * 사용자가 직접 묶은 버블 두 개 (지도에서 버블을 다른 버블 위로 끌어다 놓으면 생긴다).
 * a, b 는 항상 사전순(a &lt; b)으로 저장해 같은 쌍이 두 번 들어가지 않게 한다.
 */
@Entity(tableName = "user_links", primaryKeys = {"a", "b"})
public class UserLinkEntity {
    @NonNull
    public String a = "";
    @NonNull
    public String b = "";
    public long createdAt;

    public static UserLinkEntity of(String x, String y) {
        UserLinkEntity e = new UserLinkEntity();
        boolean ordered = x.compareTo(y) < 0;
        e.a = ordered ? x : y;
        e.b = ordered ? y : x;
        e.createdAt = System.currentTimeMillis();
        return e;
    }
}
