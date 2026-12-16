package com.example.myapplication.context;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.myapplication.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 등록한 비콘(MAC)을 계속 찾는 포그라운드 서비스. 시스템 감지({@link BeaconWatcher})를 못 쓰는 휴대폰에서만 쓴다
 * (안드로이드 규칙상 알림 영역에 작은 표시가 생긴다: 최소 등급·무음).
 *
 * - 들어섬: 신호 세기(RSSI, 최근 값 평균)가 기준(기본 -75dBm)보다 강해지면
 * - 벗어남: 기준보다 5dBm 이상 약해지거나, N초(기본 20초) 동안 한 번도 안 잡히면
 * (기준 근처에서 들어섬/벗어남이 왔다 갔다 하지 않도록 5dBm 여유를 둔다)
 *
 * MAC 주소로 걸러서 찾기 때문에(ScanFilter) 화면이 꺼져 있어도 안드로이드가 스캔을 멈추지 않는다.
 */
@SuppressLint("MissingPermission") // 권한은 설정 화면에서 받은 뒤에만 서비스를 시작한다
public class BeaconService extends Service {

    private static final String TAG = "BeaconService";
    private static final String CHANNEL = "beacon";
    private static final int NOTIFICATION_ID = 2002;
    private static final int HYSTERESIS = 5;
    private static final long TICK_MS = 2_000L;

    /** 실시간 신호 세기 (MAC → 평균 RSSI). 설정 화면에서 문 앞 기준값을 맞출 때 본다 */
    private static final MutableLiveData<Map<String, Integer>> LIVE_RSSI = new MutableLiveData<>(Collections.emptyMap());

    public static LiveData<Map<String, Integer>> liveRssi() {
        return LIVE_RSSI;
    }

    /** 지금 '연결됨(들어섬)' 상태인 비콘 MAC */
    private static final MutableLiveData<java.util.Set<String>> INSIDE =
            new MutableLiveData<>(java.util.Collections.emptySet());

    public static LiveData<java.util.Set<String>> inside() {
        return INSIDE;
    }

    /** 비콘 하나의 상태 */
    private static final class Tracked {
        final Place place;
        final int threshold;
        float avg = Float.NaN;
        long lastSeen = 0L;
        boolean inside = false;

        Tracked(Place place, int threshold) {
            this.place = place;
            this.threshold = threshold;
        }
    }

    private final Map<String, Tracked> tracked = new HashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    @Nullable
    private BluetoothLeScanner scanner;
    private ContextStore store;

    public static void start(Context context) {
        ContextCompat.startForegroundService(context, new Intent(context, BeaconService.class));
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, BeaconService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        store = new ContextStore(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForegroundNotice();
        } catch (RuntimeException e) {
            // 권한이 빠졌거나(설정에서 끔) 백그라운드에서 시작이 막힌 경우
            store.log("비콘 찾기를 시작하지 못했어요. 상황 설정에서 다시 시작해 주세요");
            store.setMonitoring(false);
            stopSelf();
            return START_NOT_STICKY;
        }
        startScan();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, TICK_MS);
        return START_STICKY;
    }

    private void startForegroundNotice() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "현관 비콘 (상주 방식)", NotificationManager.IMPORTANCE_MIN));
        PendingIntent pi = PendingIntent.getActivity(this, 1, new Intent(this, ContextActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_bubbles)
                .setContentTitle("현관 비콘 확인 중")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setSilent(true)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE : 0;
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type);
    }

    private void startScan() {
        stopScan();
        tracked.clear();
        List<BeaconConfig> beacons = store.beacons();
        if (beacons.isEmpty()) return;
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            store.log("블루투스가 꺼져 있어 비콘을 찾을 수 없어요");
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) return;

        List<ScanFilter> filters = new ArrayList<>();
        for (BeaconConfig b : beacons) {
            String mac = b.mac().toUpperCase(java.util.Locale.ROOT);
            if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
                store.log("MAC 형식이 맞지 않아요: " + mac);
                continue;
            }
            tracked.put(mac, new Tracked(b.place(), b.threshold()));
            filters.add(new ScanFilter.Builder().setDeviceAddress(mac).build());
        }
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        try {
            scanner.startScan(filters, settings, callback);
            store.log("비콘 찾기 시작 (" + filters.size() + "개)");
        } catch (SecurityException e) {
            store.log("블루투스 권한이 없어 비콘을 찾을 수 없어요");
        }
    }

    private void stopScan() {
        if (scanner == null) return;
        try {
            scanner.stopScan(callback);
        } catch (SecurityException | IllegalStateException ignored) {
        }
        scanner = null;
    }

    private final ScanCallback callback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            String mac = result.getDevice().getAddress();
            int rssi = result.getRssi();
            handler.post(() -> onSeen(mac, rssi));
        }

        @Override
        public void onScanFailed(int errorCode) {
            Log.w(TAG, "scan failed " + errorCode);
            store.log("비콘 찾기 실패 (코드 " + errorCode + ")");
        }
    };

    private void onSeen(String mac, int rssi) {
        Tracked t = tracked.get(mac);
        if (t == null) return;
        t.avg = Float.isNaN(t.avg) ? rssi : t.avg * 0.7f + rssi * 0.3f; // 튀는 값을 누르는 평균
        t.lastSeen = System.currentTimeMillis();
        publishRssi();
        int threshold = t.threshold;
        if (!t.inside && t.avg >= threshold) {
            t.inside = true;
            publishRssi();
            ContextEngine.onBeacon(this, t.place, true);
        } else if (t.inside && t.avg < threshold - HYSTERESIS) {
            t.inside = false;
            publishRssi();
            ContextEngine.onBeacon(this, t.place, false);
        }
    }

    /** 한동안 안 잡히면 '벗어남' */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            long timeout = store.exitSeconds() * 1000L;
            for (Tracked t : tracked.values()) {
                if (t.inside && now - t.lastSeen > timeout) {
                    t.inside = false;
                    t.avg = Float.NaN;
                    ContextEngine.onBeacon(BeaconService.this, t.place, false);
                    publishRssi();
                }
            }
            handler.postDelayed(this, TICK_MS);
        }
    };

    private void publishRssi() {
        Map<String, Integer> map = new HashMap<>();
        for (Map.Entry<String, Tracked> e : tracked.entrySet()) {
            if (!Float.isNaN(e.getValue().avg)) map.put(e.getKey(), Math.round(e.getValue().avg));
        }
        LIVE_RSSI.setValue(map);
        java.util.Set<String> in = new java.util.HashSet<>();
        for (Map.Entry<String, Tracked> e : tracked.entrySet()) if (e.getValue().inside) in.add(e.getKey());
        INSIDE.setValue(in);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
        stopScan();
        LIVE_RSSI.setValue(Collections.emptyMap());
        INSIDE.setValue(java.util.Collections.emptySet());
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
