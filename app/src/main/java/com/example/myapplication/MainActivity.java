package com.example.myapplication;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.backup.BackupWorker;
import com.example.myapplication.context.BeaconWatcher;
import com.example.myapplication.context.BreakingWorker;
import com.example.myapplication.context.ContextEngine;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.context.NfcTags;
import com.example.myapplication.context.Notifier;
import com.example.myapplication.context.TagRole;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.refresh.RefreshState;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.ui.digest.DigestController;
import com.example.myapplication.ui.home.ArchiveTab;
import com.example.myapplication.ui.home.BackupFilePicker;
import com.example.myapplication.ui.home.FeedTab;
import com.example.myapplication.ui.home.MapTab;
import com.example.myapplication.ui.home.SettingsTab;
import com.example.myapplication.ui.home.WorkLockScreen;
import com.example.myapplication.ui.reader.ReaderScreen;
import com.example.myapplication.ui.scrap.ScrapScreen;
import com.example.myapplication.util.Texts;
import com.example.myapplication.viewmodel.BackupViewModel;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 앱의 하나뿐인 Activity. 화면을 겹쳐 놓고 무엇을 보일지 정한다.
 *
 * <p>아래부터 홈(내 슬라임, 최신 뉴스, 보관함, 설정 탭), 스크랩, 원문 순으로 쌓인다. 업무 중에는 맨 위를 잠금 화면이
 * 덮는다. 데이터가 바뀌면 어디가 바뀌었든 {@link #render()}를 부르고, 각 화면이 알아서 달라진 곳만 고친다.
 */
public class MainActivity extends AppCompatActivity implements Navigator {

    // 화면을 돌리거나 시스템이 앱을 정리했다 되살릴 때 저장해 두는 값
    private static final String KEY_TAB = "tab";
    private static final String KEY_SCRAP = "scrap";
    private static final String KEY_READER = "reader";
    private static final String KEY_READER_FOCUS = "readerFocus";

    private static final Pattern WEB_LINK = Pattern.compile("https?://\\S+");

    // 결과를 받는 창은 Activity가 시작되기 전에 등록해야 해서 필드에서 바로 만든다.
    private final BackupFilePicker backupFilePicker = new BackupFilePicker(this, this::exportToPickedFile);
    private final ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new RequestPermission(), granted -> {
                // 거절해도 알림만 안 뜰 뿐 앱은 그대로 쓸 수 있다
            });

    private ViewModelProvider models;
    private NewsViewModel news;
    private ScrapViewModel scraps;
    private InsightsViewModel insights;
    private ContextStore contextStore;
    /** NFC가 없는 휴대폰이면 null */
    @Nullable
    private NfcAdapter nfc;

    private BottomNavigationView bottomNav;
    private MapTab mapTab;
    private FeedTab feedTab;
    private ArchiveTab archiveTab;
    private SettingsTab settingsTab;
    private View emptyView;
    private FrameLayout scrapContainer;
    private FrameLayout readerContainer;
    private WorkLockScreen workLock;
    private DigestController digest;

    private int tab = R.id.tab_map;
    // id는 열려 있어야 할 화면, screen은 실제로 만든 화면. 되살아난 직후에는 기사를 아직 못 읽어서 id만 있다.
    @Nullable
    private String scrapArticleId;
    @Nullable
    private ScrapScreen scrapScreen;
    @Nullable
    private String readerArticleId;
    @Nullable
    private Long readerFocusId;
    @Nullable
    private ReaderScreen readerScreen;

    /** 공유로 받아 등록한 기사. 목록에 나타나면 연다. */
    @Nullable
    private String pendingShareId;
    /** 속보 알림을 눌러 열 기사. 업무 중이면 잠금이 풀린 뒤에 연다. */
    @Nullable
    private String pendingBreakingId;

    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (readerScreen != null) {
                if (!readerScreen.goBackInPage()) {
                    closeReader();
                }
            } else if (scrapScreen != null) {
                closeScrap();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        models = new ViewModelProvider(this);
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
        contextStore = new ContextStore(this);
        nfc = NfcAdapter.getDefaultAdapter(this);

        setupScreens();
        if (savedInstanceState != null) {
            restoreState(savedInstanceState);
        }
        setupBottomNav();
        getOnBackPressedDispatcher().addCallback(this, backCallback);

        news.changes().observe(this, version -> render());
        scraps.changes().observe(this, version -> render());
        insights.changes().observe(this, version -> render());
        ContextStore.changes().observe(this, version -> render());
        BackupStore.changes().observe(this, version -> render());

        // 휴대폰을 다시 켰거나 앱이 정리됐으면 예약이 풀려 있을 수 있다. 이미 걸려 있으면 그대로 둔다.
        BeaconWatcher.resumeIfNeeded(this);
        BreakingWorker.schedule(this);
        BackupWorker.schedule(this);
        askNotificationPermission();

        if (savedInstanceState == null) {
            handleIntent(getIntent());
        }
    }

    private void setupScreens() {
        FrameLayout homeContent = findViewById(R.id.home_content);
        scrapContainer = findViewById(R.id.scrap_container);
        readerContainer = findViewById(R.id.reader_container);
        Ui.padForSystemBars(homeContent, true, false);

        // 탭은 처음에 다 만들어 두고 보이기만 바꾼다. 다시 만들면 버블 자리와 스크롤 위치가 사라진다.
        mapTab = new MapTab(homeContent, models, this);
        feedTab = new FeedTab(homeContent, models, this);
        archiveTab = new ArchiveTab(this, homeContent, models, this);
        settingsTab = new SettingsTab(this, homeContent, models, backupFilePicker::launch);
        emptyView = LayoutInflater.from(this).inflate(R.layout.view_empty_news, homeContent, false);
        emptyView.findViewById(R.id.empty_retry).setOnClickListener(v -> news.refreshNow());
        emptyView.findViewById(R.id.empty_demo).setOnClickListener(v -> news.loadDemoArticles());
        homeContent.addView(mapTab.getRoot());
        homeContent.addView(feedTab.getRoot());
        homeContent.addView(archiveTab.getRoot());
        homeContent.addView(settingsTab.getRoot());
        homeContent.addView(emptyView);

        workLock = new WorkLockScreen(findViewById(R.id.root), insights, contextStore);
        digest = new DigestController(this, news, contextStore, this::openArticle, this::render);
    }

    private void setupBottomNav() {
        bottomNav = findViewById(R.id.bottom_nav);
        bottomNav.setSelectedItemId(tab);
        bottomNav.setOnItemSelectedListener(item -> {
            tab = item.getItemId();
            render();
            return true;
        });
    }

    private void restoreState(Bundle state) {
        tab = state.getInt(KEY_TAB, R.id.tab_map);
        scrapArticleId = state.getString(KEY_SCRAP);
        readerArticleId = state.getString(KEY_READER);
        long focus = state.getLong(KEY_READER_FOCUS, -1);
        readerFocusId = focus >= 0 ? focus : null;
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
        news.startAutoRefresh();
        // 노션 로그인은 앱이 보일 때만 인터넷을 쓸 수 있어서 기다린다
        models.get(BackupViewModel.class).setScreenShown(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 앱이 앞에 있는 동안에는 태그를 직접 읽는다. 안 그러면 태그를 댈 때마다 시스템이 새 화면을 띄운다.
        if (nfc != null && nfc.isEnabled()) {
            nfc.enableReaderMode(this, this::onTagDiscovered,
                    NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                            | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V, null);
        }
    }

    @Override
    protected void onPause() {
        if (nfc != null) {
            nfc.disableReaderMode(this);
        }
        super.onPause();
    }

    @Override
    protected void onStop() {
        news.stopAutoRefresh();
        models.get(BackupViewModel.class).setScreenShown(false);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (readerScreen != null) {
            readerScreen.destroy();
        }
        digest.destroy();
        super.onDestroy();
    }

    /** 메인 스레드가 아닌 곳에서 불린다. */
    private void onTagDiscovered(Tag tag) {
        TagRole role = NfcTags.roleOf(tag, contextStore);
        if (role != null) {
            ContextEngine.onTag(this, role);
            Notifier.tagged(this, contextStore.mode());
        }
    }

    /** 안드로이드 13부터는 허락을 받아야 출퇴근 알림과 속보 알림이 뜬다. */
    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        String permission = Manifest.permission.POST_NOTIFICATIONS;
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(permission);
        }
    }

    // 다른 앱의 공유와 알림

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        render();
    }

    /** 한 번 처리한 내용은 intent에서 지운다. 화면이 다시 만들어질 때 같은 intent가 또 오기 때문이다. */
    private void handleIntent(@Nullable Intent intent) {
        if (intent == null) {
            return;
        }
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            importShared(intent);
        }
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            intent.setAction(null);
            bottomNav.setSelectedItemId(R.id.tab_settings); // 노션에 로그인하고 돌아왔다. 결과는 토스트로 뜬다.
        }
        if (intent.getBooleanExtra(ContextEngine.EXTRA_OPEN_DIGEST, false)) {
            intent.removeExtra(ContextEngine.EXTRA_OPEN_DIGEST);
            digest.request();
            showFeedTab();
        }
        String breakingId = intent.getStringExtra(ContextEngine.EXTRA_ARTICLE);
        if (breakingId != null) {
            intent.removeExtra(ContextEngine.EXTRA_ARTICLE);
            pendingBreakingId = breakingId;
        }
    }

    private void exportToPickedFile() {
        settingsTab.exportToFile();
    }

    /** '공유 → SlimeNews'. 앱마다 "제목\n주소"로 보내기도 하고 주소만 보내기도 해서 글에서 주소를 찾는다. */
    private void importShared(Intent intent) {
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) {
            text = "";
        }
        Matcher link = WEB_LINK.matcher(text);
        if (!link.find()) {
            Toast.makeText(this, "공유한 내용에 웹 주소 없음", Toast.LENGTH_LONG).show();
            return;
        }
        String url = link.group();
        String title = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        if (title == null || Texts.isBlank(title)) {
            title = text.replace(url, "").trim();
        }
        if (title.isEmpty()) {
            title = url; // 원문이 열리면 페이지 제목으로 바뀐다
        }
        intent.setAction(null);
        news.importSharedPage(url, title, id -> {
            pendingShareId = id;
            render();
        });
    }

    // 그리기

    private void render() {
        openSharedIfReady();
        restoreScreensIfReady();
        renderHome();
        if (scrapScreen != null) {
            boolean deleted = news.isLoaded() && news.article(scrapScreen.articleId) == null;
            if (deleted) {
                closeScrap();
            } else {
                scrapScreen.render();
            }
        }
        if (readerScreen != null) {
            readerScreen.render();
        }
        backCallback.setEnabled(readerScreen != null || scrapScreen != null);

        workLock.render(news.getArticles(), news.isLoaded());
        if (openBreakingIfReady()) {
            return; // 기사를 열면서 render가 다시 불린다
        }
        digest.render(readerScreen != null || scrapScreen != null);
    }

    private void renderHome() {
        boolean noArticles = news.getArticles().isEmpty();
        boolean needsArticles = tab == R.id.tab_map || tab == R.id.tab_feed;
        boolean showEmpty = needsArticles && noArticles;
        showTab(emptyView, showEmpty);
        showTab(mapTab.getRoot(), tab == R.id.tab_map && !showEmpty);
        showTab(feedTab.getRoot(), tab == R.id.tab_feed && !showEmpty);
        showTab(archiveTab.getRoot(), tab == R.id.tab_archive);
        showTab(settingsTab.getRoot(), tab == R.id.tab_settings);

        if (tab == R.id.tab_feed) {
            news.clearUnseen();
        }
        renderUnseenBadge();

        // 보이는 탭만 그린다. 나머지는 탭을 누를 때 그린다.
        if (showEmpty) {
            renderEmpty();
        } else if (tab == R.id.tab_map) {
            mapTab.render();
        } else if (tab == R.id.tab_feed) {
            feedTab.render();
        } else if (tab == R.id.tab_archive) {
            archiveTab.render();
        } else if (tab == R.id.tab_settings) {
            settingsTab.render();
        }
    }

    private void renderUnseenBadge() {
        int unseen = news.getUnseenCount();
        if (unseen == 0) {
            bottomNav.removeBadge(R.id.tab_feed);
            return;
        }
        BadgeDrawable badge = bottomNav.getOrCreateBadge(R.id.tab_feed);
        badge.setNumber(unseen);
        badge.setVisible(true);
    }

    /** 처음 켜서 기사가 하나도 없을 때. 받지 못하면 '다시 시도'와 함께 지어낸 기사로 둘러보는 버튼이 나온다. */
    private void renderEmpty() {
        RefreshState state = news.getRefreshState();
        setVisible(emptyView.findViewById(R.id.empty_progress), !state.isError());
        setVisible(emptyView.findViewById(R.id.empty_icon), state.isError());
        setVisible(emptyView.findViewById(R.id.empty_retry), state.isError());
        setVisible(emptyView.findViewById(R.id.empty_demo), state.isError());
        TextView text = emptyView.findViewById(R.id.empty_text);
        text.setText(state.isError() ? state.error() : "언론사 RSS에서 최신 기사를 불러오는 중…");
    }

    /** 탭을 바꾸면 새 탭이 살짝 올라오며 나타난다. render는 자주 불리므로 이미 보이는 탭은 건드리지 않는다. */
    private static void showTab(View view, boolean visible) {
        boolean shown = view.getVisibility() == View.VISIBLE;
        if (visible == shown) {
            return;
        }
        view.animate().cancel();
        setVisible(view, visible);
        if (visible) {
            view.setAlpha(0f);
            view.setTranslationY(Ui.dp(view.getContext(), 12));
            view.animate().alpha(1f).translationY(0f).setDuration(200).start();
        }
    }

    private static void setVisible(View view, boolean visible) {
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void openSharedIfReady() {
        if (pendingShareId != null && news.article(pendingShareId) != null) {
            String id = pendingShareId;
            pendingShareId = null; // openReader가 다시 render를 부르므로 먼저 비운다
            openReader(id, null);
        }
    }

    /** @return 기사를 열었으면 true */
    private boolean openBreakingIfReady() {
        boolean ready = pendingBreakingId != null && contextStore.mode().newsOpen
                && news.article(pendingBreakingId) != null;
        if (ready) {
            String id = pendingBreakingId;
            pendingBreakingId = null;
            openArticle(id);
        }
        return ready;
    }

    /** 화면을 돌리기 전에 열려 있던 스크랩과 원문을 다시 연다. 그사이 지워진 기사면 그만둔다. */
    private void restoreScreensIfReady() {
        if (scrapArticleId != null && scrapScreen == null) {
            if (news.article(scrapArticleId) != null) {
                showScrap(scrapArticleId, false);
            } else if (news.isLoaded()) {
                scrapArticleId = null;
            }
        }
        if (readerArticleId != null && readerScreen == null) {
            if (news.article(readerArticleId) != null) {
                showReader(readerArticleId, readerFocusId, false);
            } else if (news.isLoaded()) {
                readerArticleId = null;
            }
        }
    }

    // Navigator

    @Override
    public void openArticle(String articleId) {
        if (scraps.highlightsFor(articleId).isEmpty()) {
            openReader(articleId, null);
        } else {
            news.markRead(articleId);
            openScrap(articleId);
        }
    }

    @Override
    public void openReader(String articleId, @Nullable Long focusHighlightId) {
        news.markRead(articleId);
        showReader(articleId, focusHighlightId, true);
    }

    @Override
    public void openScrap(String articleId) {
        showScrap(articleId, true);
        closeReader(); // 원문에서 '스크랩·요약 보기'를 눌러 왔을 수도 있다
    }

    @Override
    public void showFeedTab() {
        bottomNav.setSelectedItemId(R.id.tab_feed);
    }

    @Override
    public void showDigest() {
        if (!digest.isShowing()) {
            contextStore.reopenDigest();
            digest.request();
            render();
        }
    }

    @Override
    public void confirmRemoveBubble(String articleId) {
        Article article = news.article(articleId);
        if (article == null) {
            return;
        }
        int count = scraps.highlightsFor(articleId).size();
        new MaterialAlertDialogBuilder(this)
                .setTitle("슬라임 삭제")
                .setMessage(count > 0 ? "하이라이트 " + count + "개도 함께 삭제" : article.title())
                .setNegativeButton("취소", null)
                .setPositiveButton("삭제", (dialog, which) -> {
                    insights.removeBubble(articleId);
                    if (scrapScreen != null && scrapScreen.articleId.equals(articleId)) {
                        closeScrap();
                    }
                })
                .show();
    }

    // 스크랩과 원문 화면

    private void showScrap(String articleId, boolean animate) {
        if (news.article(articleId) == null) {
            return;
        }
        scrapContainer.removeAllViews();
        scrapArticleId = articleId;
        scrapScreen = new ScrapScreen(scrapContainer, models, this, articleId, this::closeScrap);
        scrapScreen.render();
        View view = scrapScreen.getRoot();
        scrapContainer.addView(view);
        scrapContainer.setVisibility(View.VISIBLE);
        if (animate) {
            view.setAlpha(0f);
            view.setTranslationX(getResources().getDisplayMetrics().widthPixels / 4f);
            view.animate().alpha(1f).translationX(0f).setDuration(250).start();
        }
        backCallback.setEnabled(true);
    }

    private void closeScrap() {
        if (scrapScreen == null) {
            return;
        }
        View view = scrapScreen.getRoot();
        scrapScreen = null;
        scrapArticleId = null;
        view.animate().alpha(0f).translationX(view.getWidth() / 4f).setDuration(200).withEndAction(() -> {
            scrapContainer.removeView(view);
            if (scrapScreen == null) {
                scrapContainer.setVisibility(View.GONE);
            }
        }).start();
        render(); // 모은 소식에서 연 기사였으면 팝업이 다시 뜬다
    }

    private void showReader(String articleId, @Nullable Long focusId, boolean animate) {
        Article article = news.article(articleId);
        if (article == null) {
            return;
        }
        if (readerScreen != null) {
            readerScreen.destroy(); // WebView는 직접 정리하지 않으면 뒤에서 계속 돈다
        }
        readerContainer.removeAllViews();
        readerArticleId = articleId;
        readerFocusId = focusId;
        readerScreen = new ReaderScreen(readerContainer, models, this, article, focusId, this::closeReader);
        View view = readerScreen.getRoot();
        readerContainer.addView(view, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        readerContainer.setVisibility(View.VISIBLE);
        if (animate) {
            view.setAlpha(0f);
            view.setTranslationY(getResources().getDisplayMetrics().heightPixels / 3f);
            view.animate().alpha(1f).translationY(0f).setDuration(280).start();
        }
        backCallback.setEnabled(true);
    }

    private void closeReader() {
        if (readerScreen == null) {
            return;
        }
        ReaderScreen closing = readerScreen;
        View view = closing.getRoot();
        readerScreen = null;
        readerArticleId = null;
        readerFocusId = null;
        view.animate().alpha(0f).translationY(view.getHeight() / 3f).setDuration(220).withEndAction(() -> {
            closing.destroy();
            readerContainer.removeView(view);
            if (readerScreen == null) {
                readerContainer.setVisibility(View.GONE);
            }
        }).start();
        render(); // 모은 소식에서 연 기사였으면 팝업이 다시 뜬다
    }
}
