package com.example.myapplication;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import com.example.myapplication.backup.Backup;
import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.backup.BackupWorker;
import com.example.myapplication.context.ContextActivity;
import com.example.myapplication.context.ContextEngine;
import com.example.myapplication.context.ContextMode;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.context.NfcTags;
import com.example.myapplication.context.TagRole;
import com.example.myapplication.context.BeaconWatcher;
import com.example.myapplication.context.BreakingWorker;
import com.example.myapplication.context.SessionWorker;
import com.example.myapplication.ui.digest.DigestDialog;
import com.example.myapplication.ui.home.SettingsTab;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.NewsViewModel;
import com.example.myapplication.data.RefreshState;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.ui.home.ArchiveTab;
import com.example.myapplication.ui.home.FeedTab;
import com.example.myapplication.ui.home.MapTab;
import com.example.myapplication.ui.reader.ReaderScreen;
import com.example.myapplication.ui.scrap.ScrapScreen;
import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 앱의 유일한 화면(Activity) 관리
 *
 * 화면 구조
 * - 홈(버블 / 리스트 / 보관함 탭)
 * - 스크랩: 하이라이트가 있는 기사를 누르면 내가 칠한 문장만 모아 보여준다
 * - 원문 읽기(맨 위에 겹쳐 뜸): 언론사 페이지를 앱 안에서 띄우고, 고른 문장만 하이라이트로 저장
 */
public class MainActivity extends AppCompatActivity implements Navigator {

    // 상황 모드 (비콘·NFC). 근무 모드면 뉴스를 잠근다
    private ContextStore contextStore;
    @Nullable // 이 값이 null일 수 있음 -> nfc 없어도 앱은 돌아감.
    private View lockView;
    @Nullable
    private android.nfc.NfcAdapter nfc;
    private SettingsTab settingsTab;
    // 알림을 눌러 열린 속보 기사 (기사 목록이 준비되면 연다)
    @Nullable
    private String pendingArticleId;
    // 모은 소식 팝업에서 기사를 열었으면, 기사를 닫고 돌아왔을 때 팝업을 다시 띄움
    private boolean reopenDigest = false;
    // 세션 알림 누를 시 팝업을 띄워 달라는 요청
    private boolean digestRequested = false;
    private boolean digestShowing = false;
    /** 그동안 소식에서 기사를 열면서 숨겨 둔 팝업 (기사를 닫으면 다시 보여 준다) */
    @Nullable
    private DigestDialog parkedDigest;
    /** 잠금 화면 토픽 수를 마지막으로 센 기준 (기사 목록 + 업무 시작 시각) */
    @Nullable
    private String lockCountKey;
    //해당 기사는 요약 되었는지
    private String digestRequestedFor = "";

    //하이라이트가 있다면 복원
    private static final String KEY_TAB = "tab";
    //저장 기사 담기
    private static final String KEY_SCRAP = "scrap";
    private static final String KEY_READER = "reader";
    private static final String KEY_READER_FOCUS = "readerFocus";
    private static final long CHECK_INTERVAL_MS = 60_000;

    private NewsViewModel vm;

    private FrameLayout homeContent;
    private BottomNavigationView bottomNav;
    private FrameLayout scrapContainer;
    private FrameLayout readerContainer;
    private View emptyView;
    private MapTab mapTab;
    private FeedTab feedTab;
    private ArchiveTab archiveTab;

    // 현재 화면 상태 (화면 회전 시 저장·복원)
    private int tab = R.id.tab_map;
    @Nullable
    private String scrapArticleId;
    @Nullable
    private String readerArticleId;
    @Nullable
    private Long readerFocusId;

    /** 공유로 받은 글: DB 에 등록시 원문 열기 */
    @Nullable
    private String pendingShareId;

    @Nullable
    private ScrapScreen scrapScreen;
    @Nullable
    private ReaderScreen readerScreen;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** 화면이 보이는 동안에만 1분마다 확인하고, 마지막 업데이트 후 5분이 지났으면 RSS 를 새로 받기 */
    private final Runnable periodicRefresh = new Runnable() {
        @Override
        public void run() {
            vm.refreshIfStale();
            handler.postDelayed(this, CHECK_INTERVAL_MS);
        }
    };

    //뒤로 가기
    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (readerScreen != null) {
                if (!readerScreen.goBackInPage()) closeReader();
            } else if (scrapScreen != null) {
                closeScrap();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        DynamicColors.applyToActivityIfAvailable(this); // 안드로이드 12+ 배경화면 색 테마
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        vm = new ViewModelProvider(this).get(NewsViewModel.class);

        homeContent = findViewById(R.id.home_content);
        bottomNav = findViewById(R.id.bottom_nav);
        scrapContainer = findViewById(R.id.scrap_container);
        readerContainer = findViewById(R.id.reader_container);
        Ui.padForSystemBars(homeContent, true, false);

        // 세 탭과 '불러오는 중' 화면은 한 번만 만들고 보이기/숨기기만 바꾼다 (버블 배치 유지)
        mapTab = new MapTab(homeContent, vm, this);
        feedTab = new FeedTab(homeContent, vm, this);
        archiveTab = new ArchiveTab(this, homeContent, vm, this);
        emptyView = LayoutInflater.from(this).inflate(R.layout.view_empty_news, homeContent, false);
        emptyView.findViewById(R.id.empty_retry).setOnClickListener(v -> vm.refresh(true));
        emptyView.findViewById(R.id.empty_demo).setOnClickListener(v -> vm.loadDemoArticles());
        homeContent.addView(mapTab.getRoot());
        homeContent.addView(feedTab.getRoot());
        homeContent.addView(archiveTab.getRoot());
        settingsTab = new SettingsTab(this, homeContent, vm,
                () -> backupFilePicker.launch("SlimeNews_보관함.md"));
        homeContent.addView(settingsTab.getRoot());
        homeContent.addView(emptyView);

        if (savedInstanceState != null) {
            tab = savedInstanceState.getInt(KEY_TAB, R.id.tab_map);
            scrapArticleId = savedInstanceState.getString(KEY_SCRAP);
            readerArticleId = savedInstanceState.getString(KEY_READER);
            long focus = savedInstanceState.getLong(KEY_READER_FOCUS, -1);
            readerFocusId = focus >= 0 ? focus : null;
        }
        bottomNav.setSelectedItemId(tab);
        bottomNav.setOnItemSelectedListener(item -> {
            tab = item.getItemId();
            render();
            return true;
        });

        getOnBackPressedDispatcher().addCallback(this, backCallback);

        // ViewModel 의 데이터가 바뀔 때마다 화면을 다시 그린다
        vm.changes().observe(this, version -> render());

        // 상황 모드(비콘·NFC)가 바뀌어도 다시 그린다 (근무 모드 잠금, 업무 중 소식)
        contextStore = new ContextStore(this);
        nfc = android.nfc.NfcAdapter.getDefaultAdapter(this);
        ContextStore.changes().observe(this, version -> render());
        // 비콘 감지를 켜 둔 채 휴대폰을 다시 켰거나 앱이 정리됐으면 다시 등록
        BeaconWatcher.resumeIfNeeded(this);
        BreakingWorker.schedule(this);
        BackupStore.changes().observe(this, version -> render()); // 백업 설정·결과가 바뀌면 설정 탭을 다시 그린다
        BackupWorker.schedule(this);
        askNotificationPermission();

        if (savedInstanceState == null) {
            handleShareIntent(getIntent());
            handleContextIntent(getIntent());
        }
    }

    /** 백업할 .md 파일을 정하는 시스템 창 (내 파일·드라이브 등). 고른 파일에 계속 쓸 수 있게 권한을 받아 둔다 */
    private final androidx.activity.result.ActivityResultLauncher<String> backupFilePicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/markdown"),
                    this::onBackupFilePicked);

    private void onBackupFilePicked(@Nullable android.net.Uri uri) {
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException e) {
            Toast.makeText(this, "이 위치에는 계속 저장할 수 없어요. 다른 곳을 골라 주세요.", Toast.LENGTH_LONG).show();
            return;
        }
        Backup.forgetFileCopy(this);
        new BackupStore(this).setFile(uri, fileNameOf(uri));
        BackupWorker.schedule(this);
    }

    private String fileNameOf(android.net.Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException e) {
            android.util.Log.w("MainActivity", "file name not available", e);
        }
        return "SlimeNews_보관함.md";
    }

    /** 알림 권한 요청 창 (결과와 상관없이 앱은 동작한다. 거절하면 알림만 안 러) */
    private final androidx.activity.result.ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                    granted -> {
                    });

    /**
     * 안드로이드 13+ 는 알림 권한을 받아야 출퇴근·속보 알림이 뜬다.
     * (예전에는 상황 설정에서 비콘을 켤 때만 물어봐서, NFC 만 쓰면 알림이 안 떴다)
     */
    private void askNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return;
        if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    /** 앱이 이미 켜져 있을 때 다른 앱에서 공유한 경우 */
    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
        handleContextIntent(intent);
    }

    /**
     * 알림을 눌러 열린 경우: 출퇴근길 알림 → 모은 소식 팝업, 속보 알림 → 그 기사.
     * (NFC 태그는 화면 없는 NfcTagActivity 가 처리해서 앱이 강제로 열리지 않는다)
     */
    private void handleContextIntent(@Nullable Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra(ContextEngine.EXTRA_OPEN_DIGEST, false)) {
            intent.removeExtra(ContextEngine.EXTRA_OPEN_DIGEST);
            bottomNav.setSelectedItemId(R.id.tab_feed);
            digestRequested = true;
        }
        String article = intent.getStringExtra(ContextEngine.EXTRA_ARTICLE);
        if (article != null) {
            intent.removeExtra(ContextEngine.EXTRA_ARTICLE);
            pendingArticleId = article;
        }
    }

    /** 앱이 켜져 있는 동안 태그를 대면 (적힌 주소 또는 등록한 고유번호로) 모드를 바꾼다 */
    @Override
    protected void onResume() {
        super.onResume();
        if (nfc != null && nfc.isEnabled()) {
            nfc.enableReaderMode(this, tag -> {
                TagRole role = NfcTags.roleOf(tag, contextStore);
                if (role == null) return;
                ContextEngine.onTag(this, role);
                com.example.myapplication.context.Notifier.tagged(this, contextStore.mode()); // 토스트 대신 알림창에
            }, android.nfc.NfcAdapter.FLAG_READER_NFC_A | android.nfc.NfcAdapter.FLAG_READER_NFC_B
                    | android.nfc.NfcAdapter.FLAG_READER_NFC_F | android.nfc.NfcAdapter.FLAG_READER_NFC_V, null);
        }
    }

    @Override
    protected void onPause() {
        if (nfc != null) nfc.disableReaderMode(this);
        super.onPause();
    }

    /**
     * 세션에 맞춰 화면 바꾸기.
     * - 업무중: 뉴스 위에 잠금 화면 ("지금까지 토픽 N개 모였어요" + '휴식 시간' 버튼)
     * - 출근길·휴식·퇴근길: 모은 소식 팝업은 저절로 띄우지 않는다.
     *   알림을 누르거나 리스트 탭의 한 줄 카드를 눌렀을 때만 띄운다.
     */
    private void renderContext() {
        if (contextStore == null) return;
        ContextMode mode = contextStore.mode();

        boolean locked = !mode.newsOpen;
        ViewGroup root = findViewById(R.id.root);
        if (locked && lockView == null) {
            lockView = LayoutInflater.from(this).inflate(R.layout.view_work_lock, root, false);
            lockView.findViewById(R.id.lock_break).setOnClickListener(v -> ContextEngine.takeBreak(this));
            root.addView(lockView);
            startLockSlimes(lockView);
        } else if (!locked && lockView != null) {
            root.removeView(lockView);
            lockView = null;
        }
        if (lockView != null) {
            // 휴식·퇴근 때 '그동안 소식'에 나올 버블(토픽) 수와 같은 계산. 기사 목록이 바뀔 때만 다시 셈다
            String key = System.identityHashCode(vm.getArticles()) + "/" + contextStore.workStart();
            if (!key.equals(lockCountKey)) {
                lockCountKey = key;
                View lock = lockView;
                vm.countGatheredTopics(contextStore.workStart(), topics -> {
                    if (lockView != lock) return; // 그사이 잠금이 풀렸음
                    ((TextView) lock.findViewById(R.id.lock_count)).setText(topics > 0
                            ? "지금까지 토픽 " + topics + "개 모였어요" : "아직 모인 소식이 없어요");
                });
            }
        } else {
            lockCountKey = null;
        }

        // 속보 알림을 눌러 열린 기사
        if (pendingArticleId != null && vm.article(pendingArticleId) != null && !locked) {
            String id = pendingArticleId;
            pendingArticleId = null;
            openArticle(id);
            return;
        }

        if (!mode.digest || !vm.isDatabaseLoaded()) return;
        // 세션이 열렸는데 모은 소식이 없으면 (예: 예전 버전에서 넘어옴) 만들어 달라고 한 번 요청
        if (!contextStore.hasDigestForSession() && !digestRequestedFor.equals(contextStore.sessionKey())) {
            digestRequestedFor = contextStore.sessionKey();
            SessionWorker.enqueueNow(this);
            return;
        }
        if (digestShowing || readerScreen != null || scrapScreen != null) return;
        // 그동안 소식 → 기사 → 뒤로: 숨겨 둔 같은 팝업을 다시 보여 주고 그 버블을 터뜨린다
        if (parkedDigest != null) {
            DigestDialog d = parkedDigest;
            parkedDigest = null;
            d.resume();
            reopenDigest = false;
            digestShowing = true;
            root.postDelayed(this::watchDigestClosed, 500);
            return;
        }
        DigestDialog.finishIfDone(this, vm, contextStore);
        if (reopenDigest || digestRequested) {
            reopenDigest = false;
            digestRequested = false;
            if (DigestDialog.showIfNeeded(this, vm, contextStore, (digest, articleId) -> {
                digestShowing = false;
                parkedDigest = digest; // 기사를 닫으면 이 팝업으로 돌아온다
                reopenDigest = true;   // (화면이 다시 만들어져 parkedDigest 가 없어졌으면 새 팝업으로)
                openArticle(articleId);
            })) {
                digestShowing = true;
                // 팝업이 닫히면(✕·뒤로) 다시 그릴 수 있게
                root.postDelayed(this::watchDigestClosed, 500);
            }
        }
    }

    /** 잠금 화면의 두 슬라임을 4초마다 바꿔 보여 주기 (일하는 중 ↔ 기사 모으는 중) */
    private void startLockSlimes(View lock) {
        View work = lock.findViewById(R.id.lock_slime_work);
        View compare = lock.findViewById(R.id.lock_slime_compare);
        Runnable swap = new Runnable() {
            boolean showWork = false;

            @Override
            public void run() {
                if (lockView != lock) return; // 잠금 화면이 사라지면 멈춤
                work.animate().alpha(showWork ? 1f : 0f).setDuration(700).start();
                compare.animate().alpha(showWork ? 0f : 1f).setDuration(700).start();
                showWork = !showWork;
                lock.postDelayed(this, 4000);
            }
        };
        lock.postDelayed(swap, 4000);
    }

    /** 스와이프 해서 모은 소식 삭제  **/
    private void watchDigestClosed() {
        if (!digestShowing) return;
        if (contextStore.isDigestDismissed() || !DigestDialog.hasUnread(vm, contextStore)) {
            digestShowing = false;
            render();
            return;
        }
        findViewById(R.id.root).postDelayed(this::watchDigestClosed, 500);
    }

    /** 모은 소식 */
    @Override
    public void showDigest() {
        if (digestShowing) return;
        contextStore.reopenDigest(); // ✕ 로 닫았더라도 카드를 눌렀으면 다시 띄운다
        digestRequested = true;
        render();
    }

    /**
     * '공유 → SlimeNews': 공유된 글에서 웹 주소를 찾아 기사로 등록하고 원문 화면을 연다.
     * (앱마다 "제목\n주소" 또는 주소만 보내므로 글 안에서 http 주소를 찾는다)
     */
    private void handleShareIntent(@Nullable Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) text = "";
        Matcher m = Pattern.compile("https?://\\S+").matcher(text);
        if (!m.find()) {
            Toast.makeText(this, "공유한 내용에서 웹 주소를 찾지 못했어요", Toast.LENGTH_LONG).show();
            return;
        }
        String url = m.group();
        String title = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        if (title == null || title.trim().isEmpty()) title = text.replace(url, "").trim();
        if (title.isEmpty()) title = url; // 제목은 페이지가 열리면 채워진다
        intent.setAction(null); // 화면 회전 등으로 다시 처리하지 않도록

        vm.importSharedPage(url, title, id -> {
            pendingShareId = id;
            render();
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_TAB, tab);
        outState.putString(KEY_SCRAP, scrapArticleId);
        outState.putString(KEY_READER, readerArticleId);
        outState.putLong(KEY_READER_FOCUS, readerFocusId == null ? -1 : readerFocusId);
    }

    @Override
    protected void onStart() {
        super.onStart();
        handler.post(periodicRefresh);
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(periodicRefresh);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (readerScreen != null) readerScreen.destroy();
        if (parkedDigest != null) parkedDigest.dismiss();
        super.onDestroy();
    }

    // ───────────────────────── 그리기 ─────────────────────────

    private void render() {
        // 공유로 등록한 글이 목록에 나타나면 바로 원문을 연다
        if (pendingShareId != null && vm.article(pendingShareId) != null) {
            String id = pendingShareId;
            pendingShareId = null;
            openReader(id, null);
        }
        restoreScreensIfNeeded();
        renderHome();
        if (scrapScreen != null) {
            if (vm.article(scrapScreen.articleId) == null && vm.isDatabaseLoaded()) closeScrap();
            else scrapScreen.render();
        }
        if (readerScreen != null) readerScreen.render();
        backCallback.setEnabled(readerScreen != null || scrapScreen != null);
        renderContext();
    }

    private void renderHome() {
        boolean noArticles = vm.getArticles().isEmpty();
        boolean showEmpty = tab != R.id.tab_archive && tab != R.id.tab_settings && noArticles;
        emptyView.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        mapTab.getRoot().setVisibility(!showEmpty && tab == R.id.tab_map ? View.VISIBLE : View.GONE);
        feedTab.getRoot().setVisibility(!showEmpty && tab == R.id.tab_feed ? View.VISIBLE : View.GONE);
        archiveTab.getRoot().setVisibility(tab == R.id.tab_archive ? View.VISIBLE : View.GONE);
        settingsTab.getRoot().setVisibility(tab == R.id.tab_settings ? View.VISIBLE : View.GONE);

        // 리스트 탭을 보면 '새 기사' 표시를 지운다
        if (tab == R.id.tab_feed && vm.getUnseenNewCount() > 0) vm.clearUnseen();
        int unseen = vm.getUnseenNewCount();
        if (unseen > 0) {
            BadgeDrawable badge = bottomNav.getOrCreateBadge(R.id.tab_feed);
            badge.setNumber(unseen);
            badge.setVisible(true);
        } else {
            bottomNav.removeBadge(R.id.tab_feed);
        }

        if (showEmpty) renderEmpty();
        else if (tab == R.id.tab_map) mapTab.render();
        else if (tab == R.id.tab_feed) feedTab.render();
        if (tab == R.id.tab_archive) archiveTab.render();
        if (tab == R.id.tab_settings) settingsTab.render();
    }

    /** 첫 실행(기사 0개): 불러오는 중 / 실패 시 다시 시도 + 오프라인 데모 */
    private void renderEmpty() {
        RefreshState state = vm.getRefreshState();
        boolean error = state.isError();
        emptyView.findViewById(R.id.empty_progress).setVisibility(error ? View.GONE : View.VISIBLE);
        emptyView.findViewById(R.id.empty_icon).setVisibility(error ? View.VISIBLE : View.GONE);
        emptyView.findViewById(R.id.empty_retry).setVisibility(error ? View.VISIBLE : View.GONE);
        emptyView.findViewById(R.id.empty_demo).setVisibility(error ? View.VISIBLE : View.GONE);
        ((TextView) emptyView.findViewById(R.id.empty_text))
                .setText(error ? state.message : "언론사 RSS에서 최신 기사를 불러오는 중…");
    }

    /** 화면 회전·앱 재시작 뒤에 열려 있던 스크랩/원문 화면을 다시 만든다 (기사 데이터가 준비되면) */
    private void restoreScreensIfNeeded() {
        if (scrapArticleId != null && scrapScreen == null) {
            if (vm.article(scrapArticleId) != null) showScrap(scrapArticleId, false);
            else if (vm.isDatabaseLoaded()) scrapArticleId = null;
        }
        if (readerArticleId != null && readerScreen == null) {
            if (vm.article(readerArticleId) != null) showReader(readerArticleId, readerFocusId, false);
            else if (vm.isDatabaseLoaded()) readerArticleId = null;
        }
    }

    // ───────────────────────── 화면 이동 (Navigator) ─────────────────────────

    @Override
    public void openArticle(String articleId) {
        if (!vm.highlightsFor(articleId).isEmpty()) {
            vm.markRead(articleId);
            openScrap(articleId);
        } else {
            openReader(articleId, null);
        }
    }

    @Override
    public void openReader(String articleId, @Nullable Long focusHighlightId) {
        vm.markRead(articleId);
        showReader(articleId, focusHighlightId, true);
    }

    @Override
    public void openScrap(String articleId) {
        showScrap(articleId, true);
        if (readerScreen != null) closeReader(); // 원문에서 '스크랩·요약 보기'를 누른 경우
    }

    @Override
    public void showFeedTab() {
        bottomNav.setSelectedItemId(R.id.tab_feed);
    }

    @Override
    public void confirmRemoveBubble(String articleId) {
        Article article = vm.article(articleId);
        if (article == null) return;
        int count = vm.highlightsFor(articleId).size();
        new MaterialAlertDialogBuilder(this)
                .setTitle("버블을 지울까요?")
                .setMessage(count > 0 ? "하이라이트 " + count + "개도 함께 지워져요." : article.title())
                .setNegativeButton("취소", null)
                .setPositiveButton("삭제", (d, w) -> {
                    vm.removeFromMap(articleId);
                    if (scrapScreen != null && scrapScreen.articleId.equals(articleId)) closeScrap();
                })
                .show();
    }

    private void showScrap(String articleId, boolean animate) {
        if (vm.article(articleId) == null) return;
        if (scrapScreen != null) scrapContainer.removeAllViews();
        scrapArticleId = articleId;
        scrapScreen = new ScrapScreen(scrapContainer, vm, this, articleId, this::closeScrap);
        scrapContainer.addView(scrapScreen.getRoot());
        scrapScreen.render();
        scrapContainer.setVisibility(View.VISIBLE);
        if (animate) {
            View v = scrapScreen.getRoot();
            v.setAlpha(0f);
            v.setTranslationX(v.getResources().getDisplayMetrics().widthPixels / 4f);
            v.animate().alpha(1f).translationX(0f).setDuration(250).start();
        }
        backCallback.setEnabled(true);
    }

    private void closeScrap() {
        if (scrapScreen == null) return;
        View v = scrapScreen.getRoot();
        scrapScreen = null;
        scrapArticleId = null;
        v.animate().alpha(0f).translationX(v.getWidth() / 4f).setDuration(200).withEndAction(() -> {
            scrapContainer.removeView(v);
            if (scrapScreen == null) scrapContainer.setVisibility(View.GONE);
        }).start();
        backCallback.setEnabled(readerScreen != null);
        render(); // 그동안 소식에서 열었다면 팝업으로 돌아간다
    }

    private void showReader(String articleId, @Nullable Long focusId, boolean animate) {
        Article article = vm.article(articleId);
        if (article == null) return;
        // 다른 기사를 열면 WebView 를 새로 만든다
        if (readerScreen != null) {
            readerScreen.destroy();
            readerContainer.removeAllViews();
        }
        readerArticleId = articleId;
        readerFocusId = focusId;
        readerScreen = new ReaderScreen(readerContainer, vm, this, article, focusId, this::closeReader);
        readerContainer.addView(readerScreen.getRoot(), new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        readerContainer.setVisibility(View.VISIBLE);
        if (animate) {
            View v = readerScreen.getRoot();
            v.setAlpha(0f);
            v.setTranslationY(v.getResources().getDisplayMetrics().heightPixels / 3f);
            v.animate().alpha(1f).translationY(0f).setDuration(280).start();
        }
        backCallback.setEnabled(true);
    }

    private void closeReader() {
        if (readerScreen == null) return;
        ReaderScreen closing = readerScreen;
        View v = closing.getRoot();
        readerScreen = null;
        readerArticleId = null;
        readerFocusId = null;
        v.animate().alpha(0f).translationY(v.getHeight() / 3f).setDuration(220).withEndAction(() -> {
            closing.destroy();
            readerContainer.removeView(v);
            if (readerScreen == null) readerContainer.setVisibility(View.GONE);
        }).start();
        backCallback.setEnabled(scrapScreen != null);
        render(); // 그동안 소식에서 열었다면 팝업으로 돌아간다 (예전에는 다음 변화가 올 때까지 미뤄졌다)
    }
}
