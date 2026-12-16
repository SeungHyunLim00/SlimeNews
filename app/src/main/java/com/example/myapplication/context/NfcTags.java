package com.example.myapplication.context;

import android.content.Intent;
import android.net.Uri;
import android.nfc.FormatException;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Parcelable;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Locale;

/** NFC 태그 읽기·쓰기 도우미 */
public final class NfcTags {
    private NfcTags() {
    }

    /** 태그 고유번호 (예: 04A1B2C3D4E5F6) */
    public static String uid(Tag tag) {
        StringBuilder sb = new StringBuilder();
        for (byte b : tag.getId()) sb.append(String.format(Locale.ROOT, "%02X", b));
        return sb.toString();
    }

    /** slimenews://tag/... 주소가 가리키는 역할 */
    @Nullable
    public static TagRole roleOf(@Nullable Uri uri) {
        if (uri == null || !TagRole.SCHEME.equals(uri.getScheme()) || !TagRole.HOST.equals(uri.getHost())) return null;
        return TagRole.fromPath(uri.getPath());
    }

    /** 앱이 꺼져 있을 때 태그로 앱이 열린 경우 (NDEF_DISCOVERED) */
    @Nullable
    public static TagRole roleOf(@Nullable Intent intent) {
        if (intent == null || !NfcAdapter.ACTION_NDEF_DISCOVERED.equals(intent.getAction())) return null;
        TagRole role = roleOf(intent.getData());
        if (role != null) return role;
        Parcelable[] raw = intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES);
        if (raw == null) return null;
        for (Parcelable p : raw) {
            role = roleOf((NdefMessage) p);
            if (role != null) return role;
        }
        return null;
    }

    @Nullable
    private static TagRole roleOf(@Nullable NdefMessage message) {
        if (message == null) return null;
        for (NdefRecord r : message.getRecords()) {
            TagRole role = roleOf(r.toUri());
            if (role != null) return role;
        }
        return null;
    }

    /** 앱이 켜져 있을 때 댄 태그. 적힌 주소가 없으면 등록해 둔 고유번호로 찾는다. */
    @Nullable
    public static TagRole roleOf(Tag tag, ContextStore store) {
        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            try {
                ndef.connect();
                TagRole role = roleOf(ndef.getNdefMessage());
                if (role != null) return role;
            } catch (IOException | FormatException ignored) {
                // 비어 있거나 읽을 수 없는 태그
            } finally {
                try {
                    ndef.close();
                } catch (IOException ignored) {
                }
            }
        }
        return store.tags().get(uid(tag));
    }

    /**
     * 태그에 slimenews://tag/... 주소를 쓴다 (블로킹: 리더 모드 콜백 스레드에서 부른다).
     *
     * @return 실패 이유 (성공하면 null)
     */
    @Nullable
    public static String write(Tag tag, TagRole role) {
        NdefMessage message = new NdefMessage(new NdefRecord[]{NdefRecord.createUri(role.uri())});
        try {
            Ndef ndef = Ndef.get(tag);
            if (ndef != null) {
                ndef.connect();
                try {
                    if (!ndef.isWritable()) return "쓰기 금지된 태그예요 (고유번호로 등록해 주세요)";
                    if (ndef.getMaxSize() < message.toByteArray().length) return "태그 용량이 부족해요";
                    ndef.writeNdefMessage(message);
                } finally {
                    ndef.close();
                }
                return null;
            }
            NdefFormatable formatable = NdefFormatable.get(tag);
            if (formatable != null) {
                formatable.connect();
                try {
                    formatable.format(message);
                } finally {
                    formatable.close();
                }
                return null;
            }
            return "NDEF 를 쓸 수 없는 태그예요 (고유번호로 등록해 주세요)";
        } catch (IOException | FormatException e) {
            return "쓰는 중에 태그가 떨어졌어요. 다시 대 주세요";
        }
    }
}
