package com.example.myapplication.context;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 세션·비콘·NFC·알림 설정을 SharedPreferences 에 보관한다 (작은 설정값이라 Room 대신).
 * 비콘 감지(백그라운드)와 화면이 같이 쓰므로 바뀔 때마다 {@link #changes()} 로 알린다.
 */
public final class ContextStore {

    /** 기획안에 적힌 비콘 MAC (현관 비콘) */
    public static final String DEFAULT_BEACON_MAC = "F0:F8:F2:04:52:C2";
    /** 이 세기(dBm)보다 강하게 잡히면 '연결됨' (숫자가 클수록 가까움. -60 은 가까이, -90 은 멀리) */
    public static final int DEFAULT_RSSI_THRESHOLD = -75;
    /** 이 시간(초) 동안 한 번도 안 잡히면 '끊김' */
    public static final int DEFAULT_EXIT_SECONDS = 10;
    /** 집에 들어온 시각을 모를 때 '밤새 소식'은 최근 이만큼 */
    private static final long DEFAULT_OVERNIGHT_MS = 12L * 60 * 60 * 1000;

    private static final String PREFS = "context";
    private static final String KEY_MODE = "mode";
    private static final String KEY_MODE_SINCE = "mode_since";
    private static final String KEY_HOME_SINCE = "home_since";
    private static final String KEY_WORK_START = "work_start";
    private static final String KEY_WORK_END = "work_end";
    private static final String KEY_BEACONS = "beacons";
    private static final String KEY_TAGS = "tags";
    private static final String KEY_EXIT = "exit_seconds";
    private static final String KEY_LOG = "log";
    private static final String KEY_MONITORING = "monitoring";
    private static final String KEY_SCAN_MODE = "scan_mode";
    private static final String KEY_INSIDE = "beacon_inside";
    // 모은 소식 (세션마다 새로)
    private static final String KEY_DIGEST_SESSION = "digest_session";
    private static final String KEY_DIGEST_STORIES = "digest_stories";
    private static final String KEY_DIGEST_READ = "digest_read";
    private static final String KEY_DIGEST_DISMISSED = "digest_dismissed";
    private static final String KEY_DIGEST_SHOWN = "digest_shown";
    private static final String KEY_DIGEST_CARD_HIDDEN = "digest_card_hidden";
    // 속보 알림
    private static final String KEY_BREAKING = "breaking_alerts";
    private static final String KEY_BREAKING_SENT = "breaking_sent";
    private static final String KEY_BREAKING_DAY = "breaking_day";
    private static final int LOG_SIZE = 40;

    private static final MutableLiveData<Integer> CHANGES = new MutableLiveData<>(0);

    private final SharedPreferences prefs;

    public ContextStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(KEY_BEACONS)) {
            prefs.edit().putString(KEY_BEACONS,
                    new BeaconConfig(DEFAULT_BEACON_MAC, Place.HOME_DOOR, DEFAULT_RSSI_THRESHOLD).encode()).apply();
        }
    }

    /** 세션·설정이 바뀌면 값이 바뀐다 (어느 스레드에서 바뀌어도 메인 스레드로 전달) */
    public static LiveData<Integer> changes() {
        return CHANGES;
    }

    static void notifyChanged() {
        Integer v = CHANGES.getValue();
        CHANGES.postValue(v == null ? 1 : v + 1);
    }

    // ── 세션 ──

    public ContextMode mode() {
        return ContextMode.fromName(prefs.getString(KEY_MODE, ContextMode.HOME.name()));
    }

    public long modeSince() {
        return prefs.getLong(KEY_MODE_SINCE, 0L);
    }

    void setMode(ContextMode mode, String reason) {
        ContextMode before = mode();
        long now = System.currentTimeMillis();
        SharedPreferences.Editor e = prefs.edit()
                .putString(KEY_MODE, mode.name())
                .putLong(KEY_MODE_SINCE, now);
        if (mode == ContextMode.HOME) e.putLong(KEY_HOME_SINCE, now);
        e.apply();
        log(before.label + " → " + mode.label + " (" + reason + ")");
    }

    /** 이 세션을 구분하는 값 (세션이 바뀌면 모은 소식도 새로) */
    public String sessionKey() {
        return mode().name() + "@" + modeSince();
    }

    /** '밤새 소식'의 시작 = 집에 들어온 시각 */
    public long homeSince() {
        long t = prefs.getLong(KEY_HOME_SINCE, 0L);
        return t > 0 ? t : System.currentTimeMillis() - DEFAULT_OVERNIGHT_MS;
    }

    // ── 업무 시간 ──

    public long workStart() {
        return prefs.getLong(KEY_WORK_START, 0L);
    }

    public long workEnd() {
        return prefs.getLong(KEY_WORK_END, 0L);
    }

    void setWorkStart(long time) {
        prefs.edit().putLong(KEY_WORK_START, time).putLong(KEY_WORK_END, 0L).apply();
    }

    void setWorkEnd(long time) {
        prefs.edit().putLong(KEY_WORK_END, time).apply();
    }

    // ── 모은 소식 (밤새 소식 / 그동안 소식) ──

    /** 지금 세션의 모은 소식 (아직 안 만들었으면 빈 목록) */
    public List<Story> digest() {
        if (!sessionKey().equals(prefs.getString(KEY_DIGEST_SESSION, ""))) return Collections.emptyList();
        return Story.fromJson(prefs.getString(KEY_DIGEST_STORIES, ""));
    }

    public boolean hasDigestForSession() {
        return sessionKey().equals(prefs.getString(KEY_DIGEST_SESSION, ""));
    }

    void saveDigest(List<Story> stories) {
        prefs.edit()
                .putString(KEY_DIGEST_SESSION, sessionKey())
                .putString(KEY_DIGEST_STORIES, Story.toJson(stories))
                .remove(KEY_DIGEST_READ)
                .putBoolean(KEY_DIGEST_DISMISSED, false)
                .putBoolean(KEY_DIGEST_SHOWN, false)
                .putBoolean(KEY_DIGEST_CARD_HIDDEN, false)
                .apply();
        notifyChanged();
    }

    /** 팝업에서 읽은(터뜨린) 기사 */
    public Set<String> digestRead() {
        return new HashSet<>(prefs.getStringSet(KEY_DIGEST_READ, Collections.emptySet()));
    }

    public void markDigestRead(String articleId) {
        Set<String> read = digestRead();
        read.add(articleId);
        prefs.edit().putStringSet(KEY_DIGEST_READ, read).apply();
        notifyChanged();
    }

    /** ✕ 로 닫았거나 다 읽어서 이번 세션에는 팝업을 저절로 다시 띄우지 않는다 (리스트 탭 한 줄 카드는 남는다) */
    public boolean isDigestDismissed() {
        return prefs.getBoolean(KEY_DIGEST_DISMISSED, false);
    }

    public void dismissDigest() {
        prefs.edit().putBoolean(KEY_DIGEST_DISMISSED, true).apply();
        notifyChanged();
    }

    /** 리스트 탭 카드를 눌러 팝업을 다시 열 때: ✕ 로 닫은 상태를 푼다 */
    public void reopenDigest() {
        prefs.edit().putBoolean(KEY_DIGEST_DISMISSED, false).apply();
        notifyChanged();
    }

    /** 리스트 탭의 '모은 소식' 한 줄 카드를 오른쪽으로 밀어 지웠는지 (세션이 바뀌면 다시 나온다) */
    public boolean isDigestCardHidden() {
        return prefs.getBoolean(KEY_DIGEST_CARD_HIDDEN, false);
    }

    public void hideDigestCard() {
        prefs.edit()
                .putBoolean(KEY_DIGEST_CARD_HIDDEN, true)
                .putBoolean(KEY_DIGEST_DISMISSED, true) // 카드를 지웠으면 팝업도 다시 안 띄운다
                .apply();
        notifyChanged();
    }

    /** 이번 세션에 팝업을 이미 저절로 한 번 띄웠는지 */
    public boolean wasDigestAutoShown() {
        return prefs.getBoolean(KEY_DIGEST_SHOWN, false);
    }

    public void markDigestAutoShown() {
        prefs.edit().putBoolean(KEY_DIGEST_SHOWN, true).apply();
    }

    // ── 속보 알림 ──

    /** 속보 알림 받기 (기본 켜짐, 업무중에는 보내지 않는다) */
    public boolean breakingAlerts() {
        return prefs.getBoolean(KEY_BREAKING, true);
    }

    public void setBreakingAlerts(boolean on) {
        prefs.edit().putBoolean(KEY_BREAKING, on).apply();
        notifyChanged();
    }

    /** 이미 알린 속보인지 */
    boolean wasBreakingSent(String articleId) {
        return prefs.getStringSet(KEY_BREAKING_SENT, Collections.emptySet()).contains(articleId);
    }

    /** 오늘 보낸 속보 알림 수 */
    int breakingSentToday() {
        String today = new SimpleDateFormat("yyyyMMdd", Locale.KOREA).format(new Date());
        String saved = prefs.getString(KEY_BREAKING_DAY, "");
        if (!saved.startsWith(today + ":")) return 0;
        try {
            return Integer.parseInt(saved.substring(today.length() + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    void markBreakingSent(String articleId) {
        Set<String> sent = new HashSet<>(prefs.getStringSet(KEY_BREAKING_SENT, Collections.emptySet()));
        sent.add(articleId);
        if (sent.size() > 200) sent.clear(); // 오래된 기록은 정리
        sent.add(articleId);
        String today = new SimpleDateFormat("yyyyMMdd", Locale.KOREA).format(new Date());
        prefs.edit()
                .putStringSet(KEY_BREAKING_SENT, sent)
                .putString(KEY_BREAKING_DAY, today + ":" + (breakingSentToday() + 1))
                .apply();
    }

    // ── 비콘 ──

    public List<BeaconConfig> beacons() {
        List<BeaconConfig> list = new ArrayList<>();
        for (String entry : prefs.getString(KEY_BEACONS, "").split(";")) {
            if (entry.isEmpty()) continue;
            BeaconConfig b = BeaconConfig.decode(entry);
            if (b != null) list.add(b);
        }
        return list;
    }

    public void setBeacons(List<BeaconConfig> beacons) {
        List<String> parts = new ArrayList<>();
        for (BeaconConfig b : beacons) parts.add(b.encode());
        prefs.edit().putString(KEY_BEACONS, String.join(";", parts)).apply();
        notifyChanged();
    }

    public int exitSeconds() {
        return prefs.getInt(KEY_EXIT, DEFAULT_EXIT_SECONDS);
    }

    public void setExitSeconds(int seconds) {
        prefs.edit().putInt(KEY_EXIT, seconds).apply();
        notifyChanged();
    }

    public boolean isMonitoring() {
        return prefs.getBoolean(KEY_MONITORING, false);
    }

    public void setMonitoring(boolean on) {
        prefs.edit().putBoolean(KEY_MONITORING, on).apply();
        notifyChanged();
    }

    /** 지금 쓰는 비콘 감지 방식 ('system' = 알림 없이 시스템이 감지, 'service' = 상주 알림 방식) */
    public String scanMode() {
        return prefs.getString(KEY_SCAN_MODE, "");
    }

    void setScanMode(String mode) {
        prefs.edit().putString(KEY_SCAN_MODE, mode).apply();
        notifyChanged();
    }

    /** 현관 비콘과 연결된 상태인지 (마지막으로 감지한 상태) */
    public boolean isBeaconInside() {
        return prefs.getBoolean(KEY_INSIDE, false);
    }

    void setBeaconInside(boolean inside) {
        prefs.edit().putBoolean(KEY_INSIDE, inside).apply();
        notifyChanged();
    }

    // ── NFC 태그 (글을 쓸 수 없는 태그는 고유번호로 등록) ──

    public Map<String, TagRole> tags() {
        Map<String, TagRole> map = new LinkedHashMap<>();
        for (String entry : prefs.getString(KEY_TAGS, "").split(";")) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            TagRole role = TagRole.fromName(entry.substring(eq + 1));
            if (role != null) map.put(entry.substring(0, eq), role);
        }
        return map;
    }

    public void registerTag(String uid, TagRole role) {
        Map<String, TagRole> map = tags();
        map.put(uid, role);
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, TagRole> e : map.entrySet()) parts.add(e.getKey() + "=" + e.getValue().name());
        prefs.edit().putString(KEY_TAGS, String.join(";", parts)).apply();
        log("태그 등록: " + uid + " → " + role.label);
    }

    // ── 기록 (실제 비콘·태그로 시험할 때 무슨 일이 있었는지 보기) ──

    public void log(String message) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(new Date());
        List<String> lines = new ArrayList<>(log());
        lines.add(0, time + "  " + message);
        if (lines.size() > LOG_SIZE) lines = lines.subList(0, LOG_SIZE);
        prefs.edit().putString(KEY_LOG, String.join("\n", lines)).apply();
        notifyChanged();
    }

    public List<String> log() {
        String s = prefs.getString(KEY_LOG, "");
        if (s.isEmpty()) return Collections.emptyList();
        return Arrays.asList(s.split("\n"));
    }

    public void clearLog() {
        prefs.edit().remove(KEY_LOG).apply();
        notifyChanged();
    }
}
