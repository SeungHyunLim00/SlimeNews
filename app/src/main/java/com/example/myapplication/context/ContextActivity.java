package com.example.myapplication.context;

import android.Manifest;
import android.content.Context;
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
import com.google.android.material.slider.Slider;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * '상황 설정' 화면: 비콘 등록·신호 기준 맞추기, NFC 태그 만들기, 지금 모드, 시험용 가상 이벤트, 기록.
 * (레이아웃 파일 없이 코드로 만든다. 내일 실제 비콘·태그로 시험할 때 쓰는 화면)
 */
public class ContextActivity extends AppCompatActivity {

    private ContextStore store;
    private LinearLayout content;
    @Nullable
    private NfcAdapter nfc;
    /** 다음에 대는 태그에 할 일 (null 이면 태그를 읽어 모드만 바꾼다) */
    @Nullable
    private TagRole pendingWrite;
    @Nullable
    private TagRole pendingRegister;
    private TextView nfcStatus;
    private TextView rssiText;
    private TextView modeText;
    private TextView logText;
    private MaterialButton monitorButton;

    private final ActivityResultLauncher<String[]> permissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (hasScanPermissions()) startMonitoring();
                else Toast.makeText(this, "블루투스·위치 권한이 있어야 비콘을 찾을 수 있어요", Toast.LENGTH_LONG).show();
            });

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
        BeaconService.liveRssi().observe(this, map -> renderRssi(map));
        BeaconService.inside().observe(this, in -> {
            Map<String, Integer> live = BeaconService.liveRssi().getValue();
            renderRssi(live == null ? java.util.Collections.emptyMap() : live);
        });
    }

    // ───────────── 지금 상황 ─────────────

    private void buildModeSection() {
        heading("지금 상황");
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

    // ───────────── 비콘 ─────────────

    /** 화면에서 고치는 중인 비콘 한 줄 */
    private static final class BeaconRow {
        EditText mac;
        final List<Chip> placeChips = new ArrayList<>();
        Slider threshold;
        TextView rssi;
        View view;
    }

    private final List<BeaconRow> beaconRows = new ArrayList<>();
    private LinearLayout beaconBox;
    /** '고급'을 눌렀을 때만 보이는 것 (장소 고르기, 비콘 추가·삭제) */
    private final List<View> advancedViews = new ArrayList<>();
    private boolean advanced = false;
    /** 큰 글씨: 비콘 연결됨 · 집 안 / 비콘 끊김 · 집 밖 */
    private TextView doorStatus;

    private void buildBeaconSection() {
        heading("현관 비콘");
        caption("현관문에 붙인 비콘과 연결되면 '집 안', 끊기면 '집 밖'(출근길 세션 + 알림). "
                + "문 앞에서 '실시간 신호'를 보고, 그 값보다 5~10 낮게 기준을 맞추세요.");
        doorStatus = new TextView(this);
        doorStatus.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        doorStatus.setTypeface(doorStatus.getTypeface(), Typeface.BOLD);
        add(doorStatus, 8);

        beaconBox = new LinearLayout(this);
        beaconBox.setOrientation(LinearLayout.VERTICAL);
        add(beaconBox, 0);
        for (BeaconConfig b : store.beacons()) addBeaconRow(b);
        if (beaconRows.isEmpty()) {
            addBeaconRow(new BeaconConfig(ContextStore.DEFAULT_BEACON_MAC, Place.HOME_DOOR,
                    ContextStore.DEFAULT_RSSI_THRESHOLD));
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        MaterialButton addButton = button("비콘 추가", v -> {
            Place next = Place.values()[Math.min(beaconRows.size(), Place.values().length - 1)];
            addBeaconRow(new BeaconConfig("", next, ContextStore.DEFAULT_RSSI_THRESHOLD));
        });
        MaterialButton save = button("비콘 저장", v -> saveBeacons());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half.setMarginEnd(Ui.dp(this, 8));
        actions.addView(addButton, half);
        actions.addView(save, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        advancedViews.add(addButton);
        add(actions, 8);

        MaterialButton toggle = new MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        toggle.setText("고급: 장소 바꾸기 · 비콘 추가");
        toggle.setOnClickListener(v -> {
            advanced = !advanced;
            toggle.setText(advanced ? "고급 숨기기" : "고급: 장소 바꾸기 · 비콘 추가");
            applyAdvanced();
        });
        add(toggle, 0);
        applyAdvanced();

        TextView exitLabel = body("");
        add(exitLabel, 4);
        Slider exit = new Slider(this);
        exit.setValueFrom(5f);
        exit.setValueTo(60f);
        exit.setStepSize(5f);
        exit.setValue(clamp(store.exitSeconds(), 5, 60));
        Runnable showExit = () -> exitLabel.setText("벗어남 기준: " + (int) exit.getValue() + "초 동안 안 잡히면");
        showExit.run();
        exit.addOnChangeListener((s, value, fromUser) -> {
            showExit.run();
            if (fromUser) store.setExitSeconds((int) value);
        });
        add(exit, 0);

        rssiText = body("");
        add(rssiText, 8);

        monitorButton = button("", v -> {
            if (store.isMonitoring()) {
                store.setMonitoring(false);
                BeaconService.stop(this);
                store.log("비콘 찾기 중지");
            } else if (hasScanPermissions()) {
                startMonitoring();
            } else {
                permissionLauncher.launch(requiredPermissions());
            }
        });
        add(monitorButton, 8);
    }

    /** 비콘 한 줄: MAC · 장소 · 들어섬 기준 · 실시간 신호 · 삭제 */
    private void addBeaconRow(BeaconConfig config) {
        BeaconRow row = new BeaconRow();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        box.setPadding(pad, pad, pad, pad);
        box.setBackground(Ui.rounded(Ui.themeColor(this, com.google.android.material.R.attr.colorSurfaceContainer),
                Ui.dp(this, 12)));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = body("비콘 " + (beaconRows.size() + 1));
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton remove = new MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        remove.setText("삭제");
        remove.setOnClickListener(v -> {
            beaconRows.remove(row);
            beaconBox.removeView(row.view);
        });
        top.addView(remove);
        advancedViews.add(remove);
        box.addView(top);

        row.mac = new EditText(this);
        row.mac.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        row.mac.setHint("MAC 예: " + ContextStore.DEFAULT_BEACON_MAC);
        row.mac.setText(config.mac());
        box.addView(row.mac);

        ChipGroup places = new ChipGroup(this);
        places.setSingleSelection(true);
        places.setSelectionRequired(true);
        for (Place p : Place.values()) {
            Chip chip = new Chip(this);
            chip.setText(p.label);
            chip.setCheckable(true);
            chip.setChecked(p == config.place());
            chip.setTag(p);
            row.placeChips.add(chip);
            places.addView(chip);
        }
        box.addView(places);
        advancedViews.add(places);
        if (!advanced) places.setVisibility(View.GONE);
        if (!advanced) remove.setVisibility(View.GONE);

        TextView label = body("");
        box.addView(label);
        row.threshold = new Slider(this);
        row.threshold.setValueFrom(-100f);
        row.threshold.setValueTo(-40f);
        row.threshold.setStepSize(1f);
        row.threshold.setValue(clamp(config.threshold(), -100, -40));
        Runnable show = () -> label.setText("들어섬 기준: " + (int) row.threshold.getValue() + " dBm 보다 강하면");
        show.run();
        row.threshold.addOnChangeListener((s, value, fromUser) -> show.run());
        box.addView(row.threshold);

        row.rssi = body("");
        row.rssi.setTypeface(Typeface.MONOSPACE);
        box.addView(row.rssi);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        row.view = box;
        beaconRows.add(row);
        beaconBox.addView(box, lp);
        Map<String, Integer> live = BeaconService.liveRssi().getValue();
        renderRssi(live == null ? java.util.Collections.emptyMap() : live);
    }

    private void applyAdvanced() {
        for (View v : advancedViews) v.setVisibility(advanced ? View.VISIBLE : View.GONE);
    }

    private void saveBeacons() {
        List<BeaconConfig> list = new ArrayList<>();
        for (BeaconRow row : beaconRows) {
            String mac = row.mac.getText().toString().trim().toUpperCase(Locale.ROOT);
            if (mac.isEmpty()) continue;
            if (!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(mac)) {
                Toast.makeText(this, "MAC 형식이 맞지 않아요: " + mac + " (예: F0:F8:F2:04:52:C2)",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Place place = Place.OFFICE_DOOR;
            for (Chip c : row.placeChips) if (c.isChecked()) place = (Place) c.getTag();
            list.add(new BeaconConfig(mac, place, (int) row.threshold.getValue()));
        }
        store.setBeacons(list);
        StringBuilder sb = new StringBuilder("비콘 저장: ");
        for (BeaconConfig b : list) sb.append(b.place().label).append('(').append(b.threshold()).append(") ");
        store.log(sb.toString().trim());
        Toast.makeText(this, "비콘 " + list.size() + "개를 저장했어요", Toast.LENGTH_SHORT).show();
        if (store.isMonitoring()) BeaconService.start(this); // 새 설정으로 다시 찾기
    }

    private void startMonitoring() {
        store.setMonitoring(true);
        BeaconService.start(this);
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

    /** 비콘마다 실시간 신호 세기 + 현관 비콘 연결 상태 */
    private void renderRssi(Map<String, Integer> map) {
        if (doorStatus != null) {
            boolean connected = false;
            java.util.Set<String> in = BeaconService.inside().getValue();
            if (in != null) {
                for (BeaconConfig b : store.beacons()) {
                    if (b.place() == Place.HOME_DOOR && in.contains(b.mac().toUpperCase(Locale.ROOT))) connected = true;
                }
            }
            if (!store.isMonitoring()) doorStatus.setText("비콘 찾기 꺼짐");
            else doorStatus.setText(connected ? "비콘 연결됨 · 집 안" : "비콘 끊김 · 집 밖");
            doorStatus.setTextColor(Ui.themeColor(this, connected
                    ? androidx.appcompat.R.attr.colorPrimary
                    : com.google.android.material.R.attr.colorOnSurfaceVariant));
        }
        if (rssiText != null) {
            rssiText.setText(store.isMonitoring() ? "비콘 찾는 중 (앱을 닫아도 계속)" : "비콘 찾기가 꺼져 있어요");
        }
        for (BeaconRow row : beaconRows) {
            if (row.rssi == null) continue;
            String mac = row.mac.getText().toString().trim().toUpperCase(Locale.ROOT);
            Integer v = map.get(mac);
            String text;
            if (!store.isMonitoring()) text = "실시간 신호: 찾기 꺼짐";
            else if (v == null) text = "실시간 신호: 안 잡힘 (저장 후 다시 찾기)";
            else text = "실시간 신호: " + v + " dBm" + (v >= (int) row.threshold.getValue() ? "  ← 들어섬" : "");
            row.rssi.setText(text);
        }
    }

    // ───────────── NFC ─────────────

    private void buildNfcSection() {
        heading("NFC 태그");
        caption("버튼을 누른 뒤 태그를 휴대폰 뒷면(보통 가운데 위쪽)에 대세요. "
                + "태그에 slimenews:// 주소가 써져서, 앱이 꺼져 있어도 태그만 대면 앱이 열려요.");
        nfcStatus = body("");
        add(nfcStatus, 4);
        for (TagRole role : TagRole.values()) {
            add(button(role.label + " 쓰기", v -> {
                pendingWrite = role;
                pendingRegister = null;
                renderNfcStatus();
            }), 4);
        }
        add(button("쓸 수 없는 태그: 고유번호를 책상 태그로 등록", v -> {
            pendingRegister = TagRole.DESK;
            pendingWrite = null;
            renderNfcStatus();
        }), 4);
    }

    private void renderNfcStatus() {
        if (nfcStatus == null) return;
        if (nfc == null) nfcStatus.setText("이 기기에는 NFC 가 없어요");
        else if (!nfc.isEnabled()) nfcStatus.setText("NFC 가 꺼져 있어요. 설정 > 연결에서 켜 주세요");
        else if (pendingWrite != null) nfcStatus.setText("지금 태그를 대세요 → '" + pendingWrite.label + "'로 써요");
        else if (pendingRegister != null) nfcStatus.setText("지금 태그를 대세요 → 고유번호를 '" + pendingRegister.label + "'로 등록해요");
        else nfcStatus.setText("준비됨. 이 화면에서 태그를 대면 그 태그 역할대로 모드가 바뀌어요");
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderNfcStatus();
        refresh();
        if (nfc != null && nfc.isEnabled()) {
            nfc.enableReaderMode(this, this::onTag, NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                    | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V, null);
        }
    }

    @Override
    protected void onPause() {
        if (nfc != null) nfc.disableReaderMode(this);
        super.onPause();
    }

    /** 리더 모드 콜백 (백그라운드 스레드) */
    private void onTag(Tag tag) {
        TagRole write = pendingWrite;
        TagRole register = pendingRegister;
        String message;
        if (write != null) {
            String error = NfcTags.write(tag, write);
            message = error == null ? "'" + write.label + "'를 썼어요" : error;
            if (error == null) {
                pendingWrite = null;
                store.log("태그 쓰기: " + write.uri() + " (" + NfcTags.uid(tag) + ")");
            }
        } else if (register != null) {
            store.registerTag(NfcTags.uid(tag), register);
            pendingRegister = null;
            message = "고유번호 " + NfcTags.uid(tag) + " 를 '" + register.label + "'로 등록했어요";
        } else {
            TagRole role = NfcTags.roleOf(tag, store);
            if (role == null) {
                message = "모르는 태그예요 (" + NfcTags.uid(tag) + "). 위 버튼으로 쓰거나 등록해 주세요";
            } else {
                ContextEngine.onTag(this, role);
                message = role.label + " 인식";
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
        caption("시연: 현관 비콘과 연결 = 집 안, 끊김 = 집 밖(출근길 세션 + 알림)");
        ChipGroup demo = new ChipGroup(this);
        addSim(demo, "집 안 (비콘 연결됨)", () -> ContextEngine.onBeacon(this, Place.HOME_DOOR, true));
        addSim(demo, "집 밖 (비콘 끊김)", () -> ContextEngine.onBeacon(this, Place.HOME_DOOR, false));
        add(demo, 4);
        caption("기획안의 하루 흐름 전체 (회사·식당·책상 태그)");
        ChipGroup chips = new ChipGroup(this);
        addSim(chips, "① 집 현관 벗어남", () -> ContextEngine.onBeacon(this, Place.HOME_DOOR, false));
        addSim(chips, "② 회사 출입구 들어섬", () -> ContextEngine.onBeacon(this, Place.OFFICE_DOOR, true));
        addSim(chips, "③ 책상 태그 (근무 시작)", () -> ContextEngine.onTag(this, TagRole.WORK));
        addSim(chips, "④ 구내식당 들어섬", () -> ContextEngine.onBeacon(this, Place.CAFETERIA, true));
        addSim(chips, "④' 구내식당 벗어남", () -> ContextEngine.onBeacon(this, Place.CAFETERIA, false));
        addSim(chips, "⑤ 책상 태그 (퇴근)", () -> ContextEngine.onTag(this, TagRole.LEAVE));
        addSim(chips, "⑥ 회사 출입구 벗어남", () -> ContextEngine.onBeacon(this, Place.OFFICE_DOOR, false));
        addSim(chips, "⑦ 집 현관 들어섬", () -> ContextEngine.onBeacon(this, Place.HOME_DOOR, true));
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
        TextView h = heading(null);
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
        monitorButton.setText(store.isMonitoring() ? "비콘 찾기 중지" : "비콘 찾기 시작 (앱을 닫아도 계속)");
        List<String> lines = store.log();
        logText.setText(lines.isEmpty() ? "아직 기록이 없어요" : String.join("\n", lines));
        renderRssi(BeaconService.liveRssi().getValue() == null
                ? java.util.Collections.emptyMap() : BeaconService.liveRssi().getValue());
    }

    // ───────────── 작은 도우미 ─────────────

    private TextView heading(@Nullable String text) {
        TextView t = new TextView(this);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        if (text != null) {
            t.setText(text);
            add(t, 20);
        }
        return t;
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
        context.startActivity(new android.content.Intent(context, ContextActivity.class));
    }
}
