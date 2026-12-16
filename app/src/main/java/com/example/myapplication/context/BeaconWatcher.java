package com.example.myapplication.context;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 현관 비콘 감지 켜기/끄기.
 *
 * 1순위 '시스템 감지': 안드로이드에 "이 MAC 이 보이면 / 안 보이면 알려 줘"라고 등록만 해 둔다
 *    (PendingIntent 스캔 + FIRST_MATCH·MATCH_LOST). 상주 알림이 없고 배터리도 덜 쓴다.
 *    → {@link BeaconReceiver} 가 연결됨/끊김을 받는다.
 * 2순위 '상주 알림 방식': 휴대폰이 '안 보임' 알림을 지원하지 않거나 위치 '항상 허용'이 없으면
 *    {@link BeaconService} 가 직접 찾는다 (알림 영역에 작게 표시됨).
 */
@SuppressLint("MissingPermission") // 권한은 상황 설정 화면에서 받은 뒤에만 켠다
public final class BeaconWatcher {
    private BeaconWatcher() {
    }

    static final String ACTION_SCAN = "com.example.myapplication.BEACON_SCAN";
    public static final String MODE_SYSTEM = "system";
    public static final String MODE_SERVICE = "service";

    public static void start(Context context) {
        ContextStore store = new ContextStore(context);
        store.setMonitoring(true);
        stopSystemScan(context);
        if (startSystemScan(context, store)) {
            BeaconService.stop(context);
            store.setScanMode(MODE_SYSTEM);
            store.log("비콘 감지 시작 (시스템 감지 · 알림 없음)");
        } else {
            BeaconService.start(context);
            store.setScanMode(MODE_SERVICE);
            store.log("비콘 감지 시작 (상주 알림 방식)");
        }
    }

    public static void stop(Context context) {
        ContextStore store = new ContextStore(context);
        stopSystemScan(context);
        BeaconService.stop(context);
        store.setMonitoring(false);
        store.log("비콘 감지 중지");
    }

    /** 앱을 열 때: 감지를 켜 둔 상태면 다시 등록 (휴대폰을 껐다 켜면 등록이 풀린다) */
    public static void resumeIfNeeded(Context context) {
        if (new ContextStore(context).isMonitoring()) start(context);
    }

    /** 앱을 닫아도 시스템 감지가 동작하려면 위치 '항상 허용'이 필요하다 (안드로이드 10+) */
    public static boolean hasBackgroundLocation(Context context) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean startSystemScan(Context context, ContextStore store) {
        if (!hasBackgroundLocation(context)) return false;
        BluetoothLeScanner scanner = scanner(context);
        BluetoothAdapter adapter = adapter(context);
        if (scanner == null || adapter == null || !adapter.isOffloadedFilteringSupported()) return false;

        List<ScanFilter> filters = new ArrayList<>();
        for (BeaconConfig b : store.beacons()) {
            String mac = b.mac().toUpperCase(Locale.ROOT);
            if (BluetoothAdapter.checkBluetoothAddress(mac)) {
                filters.add(new ScanFilter.Builder().setDeviceAddress(mac).build());
            }
        }
        if (filters.isEmpty()) return false;
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_FIRST_MATCH | ScanSettings.CALLBACK_TYPE_MATCH_LOST)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT)
                .build();
        try {
            int result = scanner.startScan(filters, settings, pendingIntent(context));
            return result == 0;
        } catch (RuntimeException e) { // 지원하지 않는 설정(IllegalArgumentException)·권한 없음 등
            return false;
        }
    }

    private static void stopSystemScan(Context context) {
        BluetoothLeScanner scanner = scanner(context);
        if (scanner == null) return;
        try {
            scanner.stopScan(pendingIntent(context));
        } catch (RuntimeException ignored) {
        }
    }

    private static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, BeaconReceiver.class).setAction(ACTION_SCAN);
        // 스캔 결과를 extra 로 채워 넣어야 해서 MUTABLE
        return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
    }

    @Nullable
    private static BluetoothAdapter adapter(Context context) {
        BluetoothManager bm = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        return adapter != null && adapter.isEnabled() ? adapter : null;
    }

    @Nullable
    private static BluetoothLeScanner scanner(Context context) {
        BluetoothAdapter adapter = adapter(context);
        return adapter == null ? null : adapter.getBluetoothLeScanner();
    }
}
