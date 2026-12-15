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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 상황 모드·비콘·NFC 설정을 SharedPreferences 에 보관한다 (작은 설정값이라 Room 대신).
 * 서비스(비콘 감지)와 화면이 같이 쓰므로 바뀔 때마다 {@link #changes()} 로 알린다.
 */
public final class ContextStore {

    /** 기획안에 적힌 비콘 MAC (처음 실행할 때 '집 현관'으로 등록해 둔다: 시연은 현관 비콘 하나로) */
    public static final String DEFAULT_BEACON_MAC = "F0:F8:F2:04:52:C2";
    /** 이 세기(dBm)보다 강하게 잡히면 '들어섬' (숫자가 클수록 가까움. -60 은 가까이, -90 은 멀리) */
    public static final int DEFAULT_RSSI_THRESHOLD = -75;
    /** 이 시간(초) 동안 한 번도 안 잡히면 '벗어남' */
    public static final int DEFAULT_EXIT_SECONDS = 10;

    private static final String PREFS = "context";
    private static final String KEY_MODE = "mode";
    private static final String KEY_MODE_SINCE = "mode_since";
    private static final String KEY_MODE_BEFORE_LUNCH = "mode_before_lunch";
    private static final String KEY_WORK_START = "work_start";
    private static final String KEY_WORK_END = "work_end";
    private static final String KEY_DIGEST = "digest_ids";
    private static final String KEY_BEACONS = "beacons";
    private static final String KEY_TAGS = "tags";
    private static final String KEY_EXIT = "exit_seconds";
    private static final String KEY_LOG = "log";
    private static final String KEY_UNLOCKED = "unlocked_once";
    private static final String KEY_MONITORING = "monitoring";
    private static final int LOG_SIZE = 40;

    private static final MutableLiveData<Integer> CHANGES = new MutableLiveData<>(0);

    private final SharedPreferences prefs;

    public ContextStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String homeDefault = new BeaconConfig(DEFAULT_BEACON_MAC, Place.HOME_DOOR, DEFAULT_RSSI_THRESHOLD).encode();
        if (!prefs.contains(KEY_BEACONS)) {
            prefs.edit().putString(KEY_BEACONS, homeDefault).apply();
        } else if (!prefs.getBoolean("demo_home_door", false)) {
            // 예전 기본값(회사 출입구)을 그대로 쓰고 있었다면 시연용 '집 현관'으로 바꾼다
            String old = prefs.getString(KEY_BEACONS, "");
            if (old.equals(DEFAULT_BEACON_MAC + "=" + Place.OFFICE_DOOR.name())
                    || old.equals(DEFAULT_BEACON_MAC + "=" + Place.OFFICE_DOOR.name() + "=" + DEFAULT_RSSI_THRESHOLD)) {
                prefs.edit().putString(KEY_BEACONS, homeDefault).apply();
            }
        }
        prefs.edit().putBoolean("demo_home_door", true).apply();
    }

    /** 모드·설정이 바뀌면 값이 바뀐다 (어느 스레드에서 바뀌어도 메인 스레드로 전달) */
    public static LiveData<Integer> changes() {
        return CHANGES;
    }

    private static void notifyChanged() {
        Integer v = CHANGES.getValue();
        CHANGES.postValue(v == null ? 1 : v + 1);
    }

    // ── 모드 ──

    public ContextMode mode() {
        return ContextMode.fromName(prefs.getString(KEY_MODE, ContextMode.HOME.name()));
    }

    public long modeSince() {
        return prefs.getLong(KEY_MODE_SINCE, 0L);
    }

    void setMode(ContextMode mode, String reason) {
        ContextMode before = mode();
        SharedPreferences.Editor e = prefs.edit()
                .putString(KEY_MODE, mode.name())
                .putLong(KEY_MODE_SINCE, System.currentTimeMillis())
                .putBoolean(KEY_UNLOCKED, false);
        if (mode == ContextMode.LUNCH && before != ContextMode.LUNCH) e.putString(KEY_MODE_BEFORE_LUNCH, before.name());
        e.apply();
        log(before.label + " → " + mode.label + " (" + reason + ")");
    }

    ContextMode modeBeforeLunch() {
        return ContextMode.fromName(prefs.getString(KEY_MODE_BEFORE_LUNCH, ContextMode.WORK.name()));
    }

    /** 근무 모드에서 '그래도 열기'를 눌렀는지 (모드가 바뀌면 다시 잠긴다) */
    public boolean isUnlockedOnce() {
        return prefs.getBoolean(KEY_UNLOCKED, false);
    }

    public void unlockOnce() {
        prefs.edit().putBoolean(KEY_UNLOCKED, true).apply();
        notifyChanged();
    }

    // ── 근무 시간 · 업무 중 소식 ──

    public long workStart() {
        return prefs.getLong(KEY_WORK_START, 0L);
    }

    public long workEnd() {
        return prefs.getLong(KEY_WORK_END, 0L);
    }

    void setWorkStart(long time) {
        prefs.edit().putLong(KEY_WORK_START, time).putLong(KEY_WORK_END, 0L).remove(KEY_DIGEST).apply();
    }

    void setWorkEnd(long time) {
        prefs.edit().putLong(KEY_WORK_END, time).apply();
    }

    /** 퇴근 태그 때 미리 저장한 '업무 중 소식' 기사 id (없으면 빈 목록) */
    public List<String> digestIds() {
        String s = prefs.getString(KEY_DIGEST, "");
        if (s.isEmpty()) return Collections.emptyList();
        return Arrays.asList(s.split("\n"));
    }

    public void saveDigest(List<String> ids) {
        prefs.edit().putString(KEY_DIGEST, String.join("\n", ids)).apply();
        notifyChanged();
    }

    // ── 비콘 목록 (여러 개: 집 현관·회사 출입구·구내식당에 하나씩) ──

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

    // ── 기록 (내일 실제 비콘·태그로 시험할 때 무슨 일이 있었는지 보기) ──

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
