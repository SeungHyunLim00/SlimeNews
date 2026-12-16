package com.example.myapplication.context;

import android.app.Activity;
import android.os.Bundle;

/**
 * 화면 없이 NFC 태그만 처리하는 Activity.
 * slimenews://tag/... 가 적힌 태그를 대면 안드로이드는 반드시 Activity 하나를 띄우는데,
 * 예전에는 MainActivity 가 떠서 출퇴근 때마다 앱이 강제로 열렸다.
 * 이제는 여기서 세션만 바꾸고, 결과는 알림창에 띄운 뒤 바로 닫는다 ({@link Notifier#tagged}).
 * (앱을 보고 있을 때 태그를 대면 MainActivity 의 reader mode 가 대신 처리한다)
 */
public class NfcTagActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TagRole role = NfcTags.roleOf(getIntent());
        if (role != null) {
            ContextEngine.onTag(this, role);
            Notifier.tagged(this, new ContextStore(this).mode());
        }
        finish(); // Theme.NoDisplay: onResume 전에 끝내야 한다
    }
}
