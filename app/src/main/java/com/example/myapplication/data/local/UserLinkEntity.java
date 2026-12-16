package com.example.myapplication.data.local;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;

/**
 * 사용자가 정한 버블 두 개의 관계. 수정 모드에서 버블을 겹쳐 놓으면 묶이고, 이어진 버블을 떼어 놓으면 blocked가
 * true가 되어 AI가 다시 잇지 않는다.
 *
 * <p>a와 b는 항상 사전순으로 저장한다. 같은 쌍이 두 번 들어가지 않게 하려는 것이다.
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
