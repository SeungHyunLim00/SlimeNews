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

import com.example.myapplication.context.ContextActivity;
import com.example.myapplication.context.ContextEngine;
import com.example.myapplication.context.ContextMode;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.context.NfcTags;
import com.example.myapplication.context.TagRole;
import com.example.myapplication.context.WorkDigest;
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
 * 앱의 유일한 화면(Activity).
 *
 * 화면 구조
 * - 홈(버블 / 리스트 / 보관함 탭)
 * - 스크랩: 하이라이트가 있는 기사를 누르면 내가 칠한 문장만 모아 보여준다
 * - 원문 읽기(맨 위에 겹쳐 뜸): 언론사 페이지를 앱 안에서 띄우고, 고른 문장만 하이라이트로 저장
 */
public class MainActivity extends AppCompatActivity implements Navigator {

    /** 상황 모드 (비콘·NFC). 근무 모드면 뉴스를 잠근다 */
    private ContextStore contextStore;
    @Nullable
    private View lockView;
    @Nullable
    private android.nfc.NfcAdapter nfc;

    private static final String KEY_TAB = "tab";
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

    /** 공유로 받은 글: DB 에 등록되면 원문을 연다 */
    @Nullable
    private String pendingShareId;

    @Nullable
    private ScrapScreen scrapScreen;
    @Nullable
    private ReaderScreen readerScreen;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** 화면이 보이는 동안에만 1분마다 확인하고, 마지막 업데이트 후 5분이 지났으면 RSS 를 새로 받는다 */
    private final Runnable periodicRefresh = new Runnable() {
        @Override
        public void run() {
            vm.refreshIfStale();
            handler.postDelayed(this, CHECK_INTERVAL_MS);
        }
    };

    /** 뒤로 가기: 원문(안에서 이전 페이지 → 닫기) → 스크랩 닫기 → 앱 종료 순 */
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
        archiveTab = new ArchiveTab(homeContent, vm, this);
        emptyView = LayoutInflater.from(this).inflate(R.layout.view_empty_news, homeContent, false);
        emptyView.findViewById(R.id.empty_retry).setOnClickListener(v -> vm.refresh(true));
        emptyView.findViewById(R.id.empty_demo).setOnClickListener(v -> vm.loadDemoArticles());
        homeContent.addView(mapTab.getRoot());
        homeContent.addView(feedTab.getRoot());
        homeContent.addView(archiveTab.getRoot());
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
        // 비콘 찾기를 켜 둔 채 휴대폰을 다시 켰거나 앱이 정리됐으면 다시 시작
        if (contextStore.isMonitoring()) com.example.myapplication.context.BeaconService.start(this);

        if (savedInstanceState == null) {
            handleShareIntent(getIntent());
            handleContextIntent(getIntent());
        }
    }

    /** 앱이 이미 켜져 있을 때 다른 앱에서 공유한 경우 */
    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
        handleContextIntent(intent);
    }

    /** NFC 태그로 앱이 열렸거나(slimenews://tag/...) 세션 알림을 눌러 열린 경우 */
    private void handleContextIntent(@Nullable Intent intent) {
        if (intent == null) return;
        TagRole role = NfcTags.roleOf(intent);
        if (role != null) {
            ContextEngine.onTag(this, role);
            Toast.makeText(this, role.label + " → " + contextStore.mode().label, Toast.LENGTH_SHORT).show();
        }
        if (intent.getBooleanExtra(ContextEngine.EXTRA_OPEN_FEED, false)) {
            intent.removeExtra(ContextEngine.EXTRA_OPEN_FEED);
            bottomNav.setSelectedItemId(R.id.tab_feed);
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
                runOnUiThread(() -> Toast.makeText(this, role.label + " → " + contextStore.mode().label,
                        Toast.LENGTH_SHORT).show());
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
     * 근무 모드: 뉴스 화면 위에 잠금 화면을 덮는다 ('그래도 열기'를 누르면 이번 근무 동안은 열어 둔다).
     * 퇴근 태그를 찍은 순간(퇴근 준비)에는 업무 중 소식을 골라 저장해 둔다 (퇴근길 브리핑).
     */
    private void renderContext() {
        if (contextStore == null) return;
        ContextMode mode = contextStore.mode();
        if (mode == ContextMode.LEAVING && contextStore.digestIds().isEmpty() && vm.isDatabaseLoaded()) {
            List<String> ids = new ArrayList<>();
            for (Article a : WorkDigest.build(vm, contextStore.workStart(), contextStore.workEnd())) ids.add(a.id());
            if (!ids.isEmpty()) {
                contextStore.saveDigest(ids);
                contextStore.log("퇴근길 브리핑 저장: 업무 중 소식 " + ids.size() + "건");
            }
        }

        boolean locked = !mode.newsOpen && !contextStore.isUnlockedOnce();
        ViewGroup root = findViewById(R.id.root);
        if (locked && lockView == null) {
            lockView = LayoutInflater.from(this).inflate(R.layout.view_work_lock, root, false);
            lockView.findViewById(R.id.lock_open).setOnClickListener(v -> contextStore.unlockOnce());
            lockView.findViewById(R.id.lock_settings).setOnClickListener(v -> ContextActivity.open(this));
            root.addView(lockView);
        } else if (!locked && lockView != null) {
            root.removeView(lockView);
            lockView = null;
        }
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
        boolean showEmpty = tab != R.id.tab_archive && noArticles;
        emptyView.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        mapTab.getRoot().setVisibility(!showEmpty && tab == R.id.tab_map ? View.VISIBLE : View.GONE);
        feedTab.getRoot().setVisibility(!showEmpty && tab == R.id.tab_feed ? View.VISIBLE : View.GONE);
        archiveTab.getRoot().setVisibility(tab == R.id.tab_archive ? View.VISIBLE : View.GONE);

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
    }
}
