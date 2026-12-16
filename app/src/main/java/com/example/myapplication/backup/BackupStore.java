package com.example.myapplication.backup;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** 백업 설정 (저장할 파일, 노션 연결, 주기, 마지막 결과). 노션 토큰은 휴대폰의 보안 키로 암호화해 둔다 */
public final class BackupStore {

    private static final String TAG = "BackupStore";
    private static final String PREFS = "backup";
    /** 구글 자동 백업에서 빼는 파일 (res/xml/backup_rules.xml, data_extraction_rules.xml) */
    private static final String PREFS_SECRET = "backup_secret";
    /** 기사마다 만든 노션 페이지 */
    private static final String PREFS_PAGES = "backup_notion_pages";

    private static final String KEY_AUTO = "auto";
    private static final String KEY_DAYS = "days";
    private static final String KEY_FILE = "file";
    private static final String KEY_FILE_NAME = "fileName";
    private static final String KEY_PARENT = "notionParent";
    private static final String KEY_PARENT_TITLE = "notionTitle";
    private static final String KEY_RESULT = "result";
    private static final String KEY_RESULT_AT = "resultAt";
    private static final String KEY_TOKEN = "notionToken";

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "slimenews_backup";
    private static final int IV_BYTES = 12;

    private static final MutableLiveData<Integer> CHANGES = new MutableLiveData<>(0);

    private final SharedPreferences prefs;
    private final SharedPreferences secret;
    private final SharedPreferences pages;

    public BackupStore(Context context) {
        Context app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        secret = app.getSharedPreferences(PREFS_SECRET, Context.MODE_PRIVATE);
        pages = app.getSharedPreferences(PREFS_PAGES, Context.MODE_PRIVATE);
    }

    /** 설정이나 백업 결과가 바뀔 때마다 값이 바뀐다 */
    public static LiveData<Integer> changes() {
        return CHANGES;
    }

    private static void notifyChanged() {
        CHANGES.postValue((int) (System.nanoTime() & 0x7FFFFFFF));
    }

    // ───────────── 주기 ─────────────

    public boolean isAuto() {
        return prefs.getBoolean(KEY_AUTO, false);
    }

    public void setAuto(boolean on) {
        prefs.edit().putBoolean(KEY_AUTO, on).apply();
        notifyChanged();
    }

    public int days() {
        return prefs.getInt(KEY_DAYS, 3);
    }

    public void setDays(int days) {
        prefs.edit().putInt(KEY_DAYS, days).apply();
        notifyChanged();
    }

    // ───────────── 파일 ─────────────

    @Nullable
    public Uri file() {
        String s = prefs.getString(KEY_FILE, null);
        return s == null ? null : Uri.parse(s);
    }

    public String fileName() {
        return prefs.getString(KEY_FILE_NAME, "");
    }

    /** uri = null 이면 파일 백업을 그만둔다 */
    public void setFile(@Nullable Uri uri, String name) {
        prefs.edit().putString(KEY_FILE, uri == null ? null : uri.toString()).putString(KEY_FILE_NAME, name).apply();
        notifyChanged();
    }

    // ───────────── 노션 ─────────────

    public boolean hasNotion() {
        return secret.contains(KEY_TOKEN) && prefs.contains(KEY_PARENT);
    }

    public String notionTitle() {
        return prefs.getString(KEY_PARENT_TITLE, "");
    }

    /** 연결되지 않았거나 토큰을 풀 수 없으면 (다른 휴대폰으로 옮긴 경우) null */
    @Nullable
    NotionClient notion() {
        String encrypted = secret.getString(KEY_TOKEN, null);
        String parent = prefs.getString(KEY_PARENT, null);
        if (encrypted == null || parent == null) return null;
        try {
            return new NotionClient(decrypt(encrypted), parent);
        } catch (GeneralSecurityException | java.io.IOException | RuntimeException e) {
            Log.w(TAG, "token cannot be decrypted", e);
            return null;
        }
    }

    public void connectNotion(String token, String parentId, String title)
            throws GeneralSecurityException, java.io.IOException {
        String encrypted = encrypt(token);
        // 다른 페이지로 바꿨으면 그 아래에 처음부터 다시 만든다
        if (!parentId.equals(prefs.getString(KEY_PARENT, parentId))) pages.edit().clear().apply();
        secret.edit().putString(KEY_TOKEN, encrypted).apply();
        prefs.edit().putString(KEY_PARENT, parentId).putString(KEY_PARENT_TITLE, title).apply();
        notifyChanged();
    }

    /** 토큰을 지운다. 만든 페이지 목록은 남겨, 같은 페이지로 다시 연결하면 이어서 쓴다 */
    public void disconnectNotion() {
        secret.edit().remove(KEY_TOKEN).apply();
        notifyChanged();
    }

    NotionSync.States notionPages() {
        return new NotionSync.States() {
            @Override
            public NotionSync.State get(String key) {
                return NotionSync.State.decode(pages.getString(key, null));
            }

            @Override
            public void put(String key, NotionSync.State state) {
                pages.edit().putString(key, state.encode()).apply();
            }
        };
    }

    // ───────────── 마지막 결과 ─────────────

    void setResult(String message) {
        prefs.edit().putString(KEY_RESULT, message).putLong(KEY_RESULT_AT, System.currentTimeMillis()).apply();
        notifyChanged();
    }

    public String result() {
        return prefs.getString(KEY_RESULT, "");
    }

    /** 0 = 아직 백업한 적 없음 */
    public long resultAt() {
        return prefs.getLong(KEY_RESULT_AT, 0);
    }

    // ───────────── 토큰 암호화 (Android Keystore, AES-GCM) ─────────────

    private static SecretKey key() throws GeneralSecurityException, java.io.IOException {
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        SecretKey saved = (SecretKey) store.getKey(KEY_ALIAS, null);
        if (saved != null) return saved;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    private static String encrypt(String plain) throws GeneralSecurityException, java.io.IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = cipher.getIV();
        byte[] data = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[iv.length + data.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(data, 0, all, iv.length, data.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private static String decrypt(String encrypted) throws GeneralSecurityException, java.io.IOException {
        byte[] all = Base64.decode(encrypted, Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, IV_BYTES));
        return new String(cipher.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
    }
}
