package com.example.myapplication.ui.home;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.example.myapplication.context.BreakingWorker;
import com.example.myapplication.context.ContextActivity;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.ui.common.Ui;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

/** '설정' 탭: 속보 알림 켜기/끄기, 상황 설정(현관 비콘·NFC 책상 태그) */
public class SettingsTab {

    private final ScrollView root;
    private final ContextStore store;
    private final MaterialSwitch breaking;
    private final TextView sessionText;

    public SettingsTab(ViewGroup parent) {
        Context c = parent.getContext();
        store = new ContextStore(c);
        root = new ScrollView(c);
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(c, 16);
        content.setPadding(pad, pad, pad, pad);
        root.addView(content);

        TextView title = new TextView(c);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setText("설정");
        content.addView(title);

        android.widget.ImageView logo = new android.widget.ImageView(c);
        logo.setImageResource(com.example.myapplication.R.drawable.slime_logo_full);
        logo.setContentDescription("SlimeNews");
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(c, 140), Ui.dp(c, 126));
        llp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        llp.topMargin = Ui.dp(c, 16);
        content.addView(logo, llp);

        // 알림
        content.addView(section(c, "알림"), lp(c, 20));
        breaking = new MaterialSwitch(c);
        breaking.setText("속보 알림 받기");
        breaking.setChecked(store.breakingAlerts());
        breaking.setOnCheckedChangeListener((b, on) -> {
            store.setBreakingAlerts(on);
            BreakingWorker.schedule(c);
        });
        content.addView(breaking, lp(c, 4));
        content.addView(caption(c, "정말 큰 소식만, 하루 세 번까지 보내요. 업무중에는 보내지 않아요."), lp(c, 0));
        content.addView(caption(c, "출근길·퇴근길 알림은 하루 한 번씩만 와요."), lp(c, 8));

        // 원문 화면
        content.addView(section(c, "원문 보기"), lp(c, 24));
        MaterialSwitch ads = new MaterialSwitch(c);
        ads.setText("광고 가리기");
        ads.setChecked(com.example.myapplication.ui.reader.AdBlocker.isEnabled(c));
        ads.setOnCheckedChangeListener((b, on) -> com.example.myapplication.ui.reader.AdBlocker.setEnabled(c, on));
        content.addView(ads, lp(c, 4));
        content.addView(caption(c, "언론사 페이지의 광고 배너와 추천 광고를 숨겨요. 기사가 이상하게 보이면 꺼 주세요."), lp(c, 0));

        // 상황 (세션)
        content.addView(section(c, "출퇴근 세션"), lp(c, 24));
        sessionText = caption(c, "");
        content.addView(sessionText, lp(c, 4));
        MaterialButton open = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        open.setText("상황 설정 (현관 비콘 · NFC 책상 태그)");
        open.setOnClickListener(v -> ContextActivity.open(c));
        content.addView(open, lp(c, 8));
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        breaking.setChecked(store.breakingAlerts());
        sessionText.setText("지금: " + store.mode().label + (store.isMonitoring() ? " · 현관 비콘 감지 켜짐" : " · 현관 비콘 감지 꺼짐"));
    }

    private static TextView section(Context c, String text) {
        TextView t = new TextView(c);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setText(text);
        return t;
    }

    private static TextView caption(Context c, String text) {
        TextView t = new TextView(c);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        t.setTextColor(Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurfaceVariant));
        t.setText(text);
        return t;
    }

    private static LinearLayout.LayoutParams lp(Context c, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(c, topDp);
        return p;
    }
}
