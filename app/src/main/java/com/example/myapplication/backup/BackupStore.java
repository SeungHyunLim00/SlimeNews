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

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** 백업 설정. 저장할 파일, 노션 연결, 주기, 마지막 결과를 기억한다. 노션 로그인은 휴대폰의 보안 키로 암호화해 둔다. */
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
    private static final String KEY_GRANT = "notionGrant";
    private static final String KEY_CLIENT = "notionClient";
    /** 로그인 방식으로 바꾸기 전에 쓰던 토큰. 새로 로그인하거나 연결을 끊을 때 지운다. */
    private static final String KEY_OLD_TOKEN = "notionToken";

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

    // 주기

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

    // 파일

    @Nullable
    public Uri file() {
        String s = prefs.getString(KEY_FILE, null);
        return s == null ? null : Uri.parse(s);
    }

    public String fileName() {
        return prefs.getString(KEY_FILE_NAME, "");
    }

    /** uri = null이면 파일 백업을 그만둔다 */
    public void setFile(@Nullable Uri uri, String name) {
        prefs.edit().putString(KEY_FILE, uri == null ? null : uri.toString()).putString(KEY_FILE_NAME, name).apply();
        notifyChanged();
    }

    // 노션

    public boolean hasNotion() {
        return secret.contains(KEY_GRANT) && prefs.contains(KEY_PARENT);
    }

    public String notionTitle() {
        return prefs.getString(KEY_PARENT_TITLE, "");
    }

    /** 로그인하지 않았거나 저장된 로그인을 풀 수 없으면 (다른 휴대폰으로 옮긴 경우) null */
    @Nullable
    NotionSession notionSession() {
        JSONObject json = readSecret(KEY_GRANT);
        if (json == null) return null;
        return new NotionSession(this, new NotionLogin.Grant(json.optString("client"), json.optString("access"),
                json.optString("refresh"), json.optLong("expiresAt")));
    }

    /** 기사 페이지들을 담는 페이지. 연결을 끊어도 남아 있어서, 다시 로그인하면 이어서 쓴다. */
    @Nullable
    String notionParent() {
        return prefs.getString(KEY_PARENT, null);
    }

    void setNotionParent(String parentId, String title) {
        // 다른 페이지로 바뀌었으면 그 아래에 처음부터 다시 만든다
        if (!parentId.equals(notionParent())) pages.edit().clear().apply();
        prefs.edit().putString(KEY_PARENT, parentId).putString(KEY_PARENT_TITLE, title).apply();
        notifyChanged();
    }

    /** 새로 로그인했을 때 */
    void startNotionGrant(NotionLogin.Grant grant) throws IOException {
        saveGrant(grant);
        secret.edit().remove(KEY_OLD_TOKEN).apply();
        notifyChanged();
    }

    /** 토큰을 새로 받았을 때. 백업하는 사이에 사용자가 연결을 끊었으면 되살리지 않는다. */
    void updateNotionGrant(NotionLogin.Grant grant) throws IOException {
        if (!secret.contains(KEY_GRANT)) {
            throw new NotionSync.SetupException("연결을 끊었어요.");
        }
        saveGrant(grant);
    }

    private void saveGrant(NotionLogin.Grant grant) throws IOException {
        try {
            writeSecret(KEY_GRANT, new JSONObject()
                    .put("client", grant.clientId())
                    .put("access", grant.accessToken())
                    .put("refresh", grant.refreshToken())
                    .put("expiresAt", grant.expiresAt()));
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** 만든 페이지 목록은 남겨, 다시 로그인하면 이어서 쓴다. */
    public void forgetNotionLogin() {
        secret.edit().remove(KEY_GRANT).remove(KEY_CLIENT).remove(KEY_OLD_TOKEN).apply();
        notifyChanged();
    }

    /** 노션에 등록한 앱 번호. 아직 등록하지 않았으면 null */
    @Nullable
    String notionClientId() {
        return secret.getString(KEY_CLIENT, null);
    }

    void setNotionClientId(String clientId) {
        secret.edit().putString(KEY_CLIENT, clientId).apply();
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

    // 마지막 결과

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

    // 로그인 암호화 (Android Keystore, AES-GCM)

    @Nullable
    private JSONObject readSecret(String name) {
        String encrypted = secret.getString(name, null);
        if (encrypted == null) return null;
        try {
            return new JSONObject(decrypt(encrypted));
        } catch (GeneralSecurityException | IOException | JSONException | RuntimeException e) {
            Log.w(TAG, name + " cannot be decrypted", e);
            return null;
        }
    }

    /** 파일에 다 쓸 때까지 기다린다. 새 토큰을 잃어버리면 예전 토큰은 이미 못 쓰게 된 뒤라 다시 로그인해야 한다. */
    private void writeSecret(String name, JSONObject value) throws IOException {
        try {
            if (!secret.edit().putString(name, encrypt(value.toString())).commit()) {
                throw new IOException("로그인 정보를 저장하지 못했어요");
            }
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IOException("로그인 정보를 저장하지 못했어요", e);
        }
    }

    private static SecretKey key() throws GeneralSecurityException, IOException {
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

    private static String encrypt(String plain) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = cipher.getIV();
        byte[] data = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[iv.length + data.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(data, 0, all, iv.length, data.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private static String decrypt(String encrypted) throws GeneralSecurityException, IOException {
        byte[] all = Base64.decode(encrypted, Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, IV_BYTES));
        return new String(cipher.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
    }
}
