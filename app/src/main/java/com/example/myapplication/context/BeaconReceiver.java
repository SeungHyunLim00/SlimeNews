package com.example.myapplication.context;

import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;

/**
 * 시스템 감지({@link BeaconWatcher})가 보내는 알림: 현관 비콘이 보이기 시작함(FIRST_MATCH) / 안 보임(MATCH_LOST).
 * 앱이 꺼져 있어도 안드로이드가 이 리시버를 깨워 준다.
 */
public class BeaconReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!BeaconWatcher.ACTION_SCAN.equals(intent.getAction())) return;
        int error = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, 0);
        if (error != 0) {
            new ContextStore(context).log("시스템 비콘 감지 오류 (코드 " + error + ")");
            return;
        }
        int type = intent.getIntExtra(BluetoothLeScanner.EXTRA_CALLBACK_TYPE, -1);
        ArrayList<ScanResult> results = intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT);
        if (results == null || results.isEmpty()) return;
        boolean lost = (type & ScanSettings.CALLBACK_TYPE_MATCH_LOST) != 0;
        ContextEngine.onBeacon(context, Place.HOME_DOOR, !lost);
    }
}
