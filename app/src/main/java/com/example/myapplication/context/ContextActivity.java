package com.example.myapplication.context;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.myapplication.ui.common.Ui;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * '상황 설정' 화면 (설정 탭에서 연다): 현관 비콘, NFC 책상 태그, 지금 세션, 시험용 가상 이벤트, 기록.
 * 레이아웃 파일 없이 코드로 만든다.
 */
@SuppressLint("MissingPermission") // 미리보기 스캔은 권한을 확인한 뒤에만
public class ContextActivity extends AppCompatActivity {

    private ContextStore store;
    private LinearLayout content;
    @Nullable
    private NfcAdapter nfc;
    /** 다음에 대는 태그에 할 일 (null 이면 태그를 읽어 세션만 바꾼다) */
    @Nullable
    private TagRole pendingWrite;
    private boolean pendingRegister;
    private TextView nfcStatus;
    private TextView modeText;
    private TextView doorStatus;
    private TextView rssiText;
    private TextView scanModeText;
    private TextView logText;
    private EditText macInput;
    private Slider threshold;
    private MaterialButton monitorButton;

    // 이 화면이 열려 있는 동안만 도는 '실시간 신호' 미리보기 스캔
    @Nullable
    private BluetoothLeScanner previewScanner;
    @Nullable
    private Integer previewRssi;

    private final ActivityResultLauncher<String[]> permissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (!hasScanPermissions()) {
                    Toast.makeText(this, "블루투스·위치 권한이 있어야 비콘을 찾을 수 있어요", Toast.LENGTH_LONG).show();
                    return;
                }
                askBackgroundLocationThenStart();
            });

    private final ActivityResultLauncher<String> backgroundLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> startMonitoring());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        store = new ContextStore(this);
        nfc = NfcAdapter.getDefaultAdapter(this);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.themeColor(this, com.google.android.material.R.attr.colorSurface));
        MaterialToolbar toolbar = new MaterialToolbar(this);
        toolbar.setTitle("상황 설정 · 비콘과 NFC");
        toolbar.setNavigationIcon(com.example.myapplication.R.drawable.ic_back);
        toolbar.setNavigationOnClickListener(v -> finish());
        Ui.padForSystemBars(toolbar, true, false);
        page.addView(toolbar);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, 0, pad, Ui.dp(this, 48));
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        Ui.padForSystemBars(scroll, false, true);
        setContentView(page);

        buildModeSection();
        buildBeaconSection();
        buildNfcSection();
        buildSimulateSection();
        buildLogSection();

        ContextStore.changes().observe(this, v -> refresh());
    }

    // ───────────── 지금 세션 ─────────────

    private void buildModeSection() {
        heading("지금 세션");
        modeText = body("");
        modeText.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        add(modeText, 4);
        caption("시험할 때 직접 바꿀 수도 있어요");
        ChipGroup chips = new ChipGroup(this);
        for (ContextMode m : ContextMode.values()) {
            Chip chip = new Chip(this);
            chip.setText(m.label);
            chip.setOnClickListener(v -> ContextEngine.setManually(this, m));
            chips.addView(chip);
        }
        add(chips, 4);
    }

    // ───────────── 현관 비콘 ─────────────

    private void buildBeaconSection() {
        heading("현관 비콘");
        caption("현관문에 붙인 비콘과 연결되면 '집 안', 끊기면 '집 밖'(출근길).");
        doorStatus = new TextView(this);
        doorStatus.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        doorStatus.setTypeface(doorStatus.getTypeface(), Typeface.BOLD);
        add(doorStatus, 8);
        rssiText = body("");
        rssiText.setTypeface(Typeface.MONOSPACE);
        add(rssiText, 2);

        BeaconConfig current = store.beacons().isEmpty()
                ? new BeaconConfig(ContextStore.DEFAULT_BEACON_MAC, Place.HOME_DOOR, ContextStore.DEFAULT_RSSI_THRESHOLD)
                : store.beacons().get(0);
        macInput = new EditText(this);
        macInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        macInput.setHint("MAC 예: " + ContextStore.DEFAULT_BEACON_MAC);
        macInput.setText(current.mac());
        add(macInput, 8);

        TextView thresholdLabel = body("");
        add(thresholdLabel, 8);
        threshold = new Slider(this);
        threshold.setValueFrom(-100f);
        threshold.setValueTo(-40f);
        threshold.setStepSize(1f);
        threshold.setValue(clamp(current.threshold(), -100, -40));
        Runnable showThreshold = () -> thresholdLabel.setText("연결 기준: " + (int) threshold.getValue()
                + " dBm 보다 강하면 (상주 알림 방식에서만 써요)");
        showThreshold.run();
        threshold.addOnChangeListener((s, value, fromUser) -> showThreshold.run());
        add(threshold, 0);

        TextView exitLabel = body("");
        add(exitLabel, 4);
        Slider exit = new Slider(this);
        exit.setValueFrom(5f);
        exit.setValueTo(60f);
        exit.setStepSize(5f);
        exit.setValue(clamp(store.exitSeconds(), 5, 60));
        Runnable showExit = () -> exitLabel.setText("끊김 기준: " + (int) exit.getValue() + "초 동안 안 잡히면 (상주 알림 방식)");
        showExit.run();
        exit.addOnChangeListener((s, value, fromUser) -> {
            showExit.run();
            if (fromUser) store.setExitSeconds((int) value);
        });
        add(exit, 0);

        add(button("비콘 저장", v -> saveBeacon()), 4);

        scanModeText = body("");
        scanModeText.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        add(scanModeText, 8);
        monitorButton = button("", v -> {
            if (store.isMonitoring()) BeaconWatcher.stop(this);
            else if (hasScanPermissions()) askBackgroundLocationThenStart();
            else permissionLauncher.launch(requiredPermissions());
        });
        add(monitorButton, 4);
    }

    private void saveBeacon() {
        String mac = macInput.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
            Toast.makeText(this, "MAC 형식이 맞지 않아요 (예: F0:F8:F2:04:52:C2)", Toast.LENGTH_LONG).show();
            return;
        }
        saveBeaconSilently();
        store.log("현관 비콘 저장: " + mac + " (기준 " + (int) threshold.getValue() + ")");
        Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show();
        if (store.isMonitoring()) BeaconWatcher.start(this); // 새 설정으로 다시
        restartPreview();
    }

    private void saveBeaconSilently() {
        String mac = macInput.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!BluetoothAdapter.checkBluetoothAddress(mac)) return;
        List<BeaconConfig> list = new ArrayList<>();
        list.add(new BeaconConfig(mac, Place.HOME_DOOR, (int) threshold.getValue()));
        store.setBeacons(list);
    }

    /** 앱을 닫아도 알림 없이 감지하려면 위치 '항상 허용'이 필요해서 한 번 물어본다 */
    private void askBackgroundLocationThenStart() {
        if (BeaconWatcher.hasBackgroundLocation(this)) {
            startMonitoring();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("위치를 '항상 허용'으로 바꿔 주세요")
                .setMessage("앱을 닫아 둬도 현관 비콘을 알아채려면 필요해요.\n"
                        + "안 바꾸면 알림 영역에 '현관 비콘 확인 중'이 작게 떠 있는 방식으로 동작해요.")
                .setPositiveButton("바꾸러 가기", (d, w) ->
                        backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                .setNegativeButton("이대로 쓸게요", (d, w) -> startMonitoring())
                .show();
    }

    private void startMonitoring() {
        saveBeaconSilently();
        BeaconWatcher.start(this);
        restartPreview();
    }

    /** 안드로이드 12+ 은 블루투스 스캔 권한, 그 전에는 위치 권한. 비콘 신호를 받으려면 위치도 필요하다 */
    private String[] requiredPermissions() {
        List<String> list = new ArrayList<>();
        list.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN);
            list.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        return list.toArray(new String[0]);
    }

    private boolean hasScanPermissions() {
        for (String p : requiredPermissions()) {
            if (p.equals(Manifest.permission.POST_NOTIFICATIONS)) continue; // 알림은 없어도 동작
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    // ── 실시간 신호 미리보기 (이 화면이 열려 있을 때만) ──

    private void startPreview() {
        if (previewScanner != null || !hasScanPermissions()) return;
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || !adapter.isEnabled()) return;
        String mac = macInput.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!BluetoothAdapter.checkBluetoothAddress(mac)) return;
        previewScanner = adapter.getBluetoothLeScanner();
        if (previewScanner == null) return;
        try {
            previewScanner.startScan(
                    Collections.singletonList(new ScanFilter.Builder().setDeviceAddress(mac).build()),
                    new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                    previewCallback);
        } catch (RuntimeException e) {
            previewScanner = null;
        }
    }

    private void stopPreview() {
        if (previewScanner == null) return;
        try {
            previewScanner.stopScan(previewCallback);
        } catch (RuntimeException ignored) {
        }
        previewScanner = null;
    }

    private void restartPreview() {
        stopPreview();
        previewRssi = null;
        startPreview();
        renderBeacon();
    }

    private final ScanCallback previewCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            int rssi = result.getRssi();
            runOnUiThread(() -> {
                previewRssi = previewRssi == null ? rssi : Math.round(previewRssi * 0.7f + rssi * 0.3f);
                renderBeacon();
            });
        }
    };

    private void renderBeacon() {
        if (doorStatus == null) return;
        boolean on = store.isMonitoring();
        boolean inside = store.isBeaconInside();
        doorStatus.setText(!on ? "비콘 감지 꺼짐" : inside ? "비콘 연결됨 · 집 안" : "비콘 끊김 · 집 밖");
        doorStatus.setTextColor(Ui.themeColor(this, on && inside
                ? androidx.appcompat.R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOnSurfaceVariant));
        if (!hasScanPermissions()) rssiText.setText("실시간 신호: 권한이 필요해요 (아래 '감지 시작')");
        else if (previewRssi == null) rssiText.setText("실시간 신호: 안 잡힘");
        else rssiText.setText("실시간 신호: " + previewRssi + " dBm");
        String mode = store.scanMode();
        scanModeText.setText(!on ? "감지 방식: 꺼짐"
                : BeaconWatcher.MODE_SYSTEM.equals(mode) ? "감지 방식: 시스템 감지 (알림 없음)"
                : "감지 방식: 상주 알림 방식 (이 휴대폰은 시스템 감지를 못 쓰거나, 위치가 '항상 허용'이 아니에요)");
        monitorButton.setText(on ? "비콘 감지 중지" : "비콘 감지 시작 (앱을 닫아도 계속)");
    }

    // ───────────── NFC ─────────────

    private void buildNfcSection() {
        heading("NFC 책상 태그");
        caption("버튼을 누른 뒤 태그를 휴대폰 뒷면에 1~2초 대세요. 태그에 원래 다른 내용이 있어도 덮어써요. "
                + "써 두면 앱이 꺼져 있어도 태그만 대면 앱이 열려요.");
        nfcStatus = body("");
        add(nfcStatus, 4);
        for (TagRole role : TagRole.values()) {
            add(button(role.label + " 쓰기", v -> {
                pendingWrite = role;
                pendingRegister = false;
                renderNfcStatus();
            }), 4);
        }
        add(button("쓸 수 없는 태그: 고유번호를 책상 태그로 등록", v -> {
            pendingRegister = true;
            pendingWrite = null;
            renderNfcStatus();
        }), 4);
    }

    private void renderNfcStatus() {
        if (nfcStatus == null) return;
        if (nfc == null) nfcStatus.setText("이 기기에는 NFC 가 없어요");
        else if (!nfc.isEnabled()) nfcStatus.setText("NFC 가 꺼져 있어요. 설정 > 연결에서 켜 주세요");
        else if (pendingWrite != null) nfcStatus.setText("지금 태그를 대세요 → '" + pendingWrite.label + "'로 써요");
        else if (pendingRegister) nfcStatus.setText("지금 태그를 대세요 → 고유번호를 책상 태그로 등록해요");
        else nfcStatus.setText("준비됨. 이 화면에서 태그를 대면 그 태그대로 세션이 바뀌어요");
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderNfcStatus();
        refresh();
        startPreview();
        if (nfc != null && nfc.isEnabled()) {
            nfc.enableReaderMode(this, this::onTag, NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                    | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V, null);
        }
    }

    @Override
    protected void onPause() {
        stopPreview();
        if (nfc != null) nfc.disableReaderMode(this);
        super.onPause();
    }

    /** 리더 모드 콜백 (백그라운드 스레드) */
    private void onTag(Tag tag) {
        TagRole write = pendingWrite;
        String message;
        if (write != null) {
            String error = NfcTags.write(tag, write);
            message = error == null ? "'" + write.label + "'를 썼어요" : error;
            if (error == null) {
                pendingWrite = null;
                store.log("태그 쓰기: " + write.uri() + " (" + NfcTags.uid(tag) + ")");
            }
        } else if (pendingRegister) {
            store.registerTag(NfcTags.uid(tag), TagRole.DESK);
            pendingRegister = false;
            message = "고유번호 " + NfcTags.uid(tag) + " 를 책상 태그로 등록했어요";
        } else {
            TagRole role = NfcTags.roleOf(tag, store);
            if (role == null) {
                message = "모르는 태그예요 (" + NfcTags.uid(tag) + "). 위 버튼으로 쓰거나 등록해 주세요";
            } else {
                ContextEngine.onTag(this, role);
                message = role.label + " → " + store.mode().label;
            }
        }
        runOnUiThread(() -> {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            renderNfcStatus();
        });
    }

    // ───────────── 가상 이벤트 (비콘·태그 없이 시험) ─────────────

    private void buildSimulateSection() {
        heading("가상 이벤트로 시험하기");
        caption("비콘·태그 없이 하루 흐름을 눌러 볼 수 있어요");
        ChipGroup chips = new ChipGroup(this);
        addSim(chips, "① 집 밖 (비콘 끊김)", () -> ContextEngine.onBeacon(this, Place.HOME_DOOR, false));
        addSim(chips, "② 책상 태그 (업무 시작)", () -> ContextEngine.onTag(this, TagRole.DESK));
        addSim(chips, "③ 휴식 시간", () -> ContextEngine.takeBreak(this));
        addSim(chips, "③' 다시 업무로", () -> ContextEngine.backToWork(this));
        addSim(chips, "④ 책상 태그 (퇴근)", () -> ContextEngine.onTag(this, TagRole.DESK));
        addSim(chips, "⑤ 집 안 (비콘 연결됨)", () -> ContextEngine.onBeacon(this, Place.HOME_DOOR, true));
        add(chips, 4);
    }

    private void addSim(ChipGroup group, String label, Runnable action) {
        Chip chip = new Chip(this);
        chip.setText(label);
        chip.setOnClickListener(v -> action.run());
        group.addView(chip);
    }

    // ───────────── 기록 ─────────────

    private void buildLogSection() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView h = new TextView(this);
        h.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        h.setTypeface(h.getTypeface(), Typeface.BOLD);
        h.setText("기록");
        row.addView(h, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton clear = new MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        clear.setText("지우기");
        clear.setOnClickListener(v -> store.clearLog());
        row.addView(clear);
        add(row, 20);
        logText = body("");
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setTextSize(11f);
        add(logText, 4);
    }

    private void refresh() {
        if (modeText == null) return;
        ContextMode mode = store.mode();
        String since = store.modeSince() > 0
                ? new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(store.modeSince())) + "부터" : "";
        modeText.setText(mode.label + "  " + since);
        List<String> lines = store.log();
        logText.setText(lines.isEmpty() ? "아직 기록이 없어요" : String.join("\n", lines));
        renderBeacon();
    }

    // ───────────── 작은 도우미 ─────────────

    private void heading(String text) {
        TextView t = new TextView(this);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setText(text);
        add(t, 20);
    }

    private TextView body(String text) {
        TextView t = new TextView(this);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        t.setText(text);
        return t;
    }

    private void caption(String text) {
        TextView t = new TextView(this);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        t.setTextColor(Ui.themeColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant));
        t.setText(text);
        add(t, 4);
    }

    private MaterialButton button(String text, View.OnClickListener onClick) {
        MaterialButton b = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setOnClickListener(onClick);
        return b;
    }

    private void add(View view, int marginTopDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, marginTopDp);
        content.addView(view, lp);
    }

    private static float clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /** 다른 화면에서 이 화면 열기 */
    public static void open(Context context) {
        context.startActivity(new Intent(context, ContextActivity.class));
    }
}
