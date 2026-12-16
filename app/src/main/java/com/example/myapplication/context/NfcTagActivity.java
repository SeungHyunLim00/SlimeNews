package com.example.myapplication.context;

import android.app.Activity;
import android.os.Bundle;

/**
 * 화면 없이 NFC 태그만 처리하는 Activity.
 *
 * <p>slimenews://tag/ 주소가 적힌 태그를 대면 안드로이드는 반드시 Activity를 하나 띄운다. MainActivity가 뜨면
 * 출퇴근 때마다 앱이 열려 버리므로, 여기서 세션만 바꾸고 결과를 알림({@link Notifier#tagged})으로 보여 준 뒤 바로
 * 닫는다. 앱을 보고 있을 때 댄 태그는 MainActivity의 reader mode가 처리한다.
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
