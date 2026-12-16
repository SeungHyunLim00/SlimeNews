package com.example.myapplication.ui.reader;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.HighlightColor;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.ScrapWidgets;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.util.ArticleUrls;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 기사 읽기 화면. 언론사 원문 페이지를 앱 안 브라우저(WebView)로 그대로 띄운다.
 * 글자를 길게 눌러 선택 → 메뉴의 "하이라이트" → 고른 문장만 앱에 저장.
 * 다시 열면 저장된 문장을 원문에서 찾아 형광펜을 복원하고, focusHighlightId 위치로 스크롤한다.
 */
public class ReaderScreen {

    private static String script; // assets/highlighter.js (한 번만 읽는다)

    private final Context context;
    /** 광고 가리기 (설정 탭에서 켜고 끔). 원문을 여는 순간의 설정을 쓴다 */
    private final boolean blockAds;
    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;
    private final Navigator navigator;
    public final String articleId;

    private final View root;
    private final MaterialToolbar toolbar;
    private final View notice;
    private final TextView noticeText;
    private final com.google.android.material.button.MaterialButton noticeAction;
    private final LinearProgressIndicator progress;
    private final ImageView penIcon;
    private final LinearLayout pens;
    private final com.google.android.material.button.MaterialButton showHighlights;
    private final HighlightWebView webView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private String currentUrl;
    /** 처음 도착한 페이지(리다이렉트 후) = 기사 페이지. 다른 링크로 이동하면 하이라이트를 저장하지 않는다 */
    @Nullable
    private String landedUrl = null;
    private boolean onArticlePage = false;
    /** 기사 페이지 로드가 끝난 횟수 (0 이면 아직 칠할 수 없음) */
    private int pageLoads = 0;
    private Set<Long> missing = Collections.emptySet();
    @Nullable
    private Long pendingFocus;
    private List<Highlight> lastSynced = null;
    /** 사용자가 누르지 않았는데 페이지가 스스로 다른 주소로 넘어가는 중인지 */
    private boolean autoRedirect = false;
    /** 사용자가 페이지를 만지기 시작했는지 (그 뒤의 자동 이동은 기사로 인정하지 않음) */
    private boolean userTouched = false;
    /** 공유로 가져온 글의 제목을 한 번 바꿨는지 */
    private boolean titleFixed = false;
    @Nullable
    private BottomSheetDialog sheet;
    @Nullable
    private View sheetView;

    @SuppressLint("SetJavaScriptEnabled") // 언론사 페이지 렌더링과 하이라이트 스크립트에 JS 필요
    public ReaderScreen(ViewGroup parent, ViewModelProvider models, Navigator navigator, Article article,
                        @Nullable Long focusHighlightId, Runnable onClose) {
        this.context = parent.getContext();
        this.blockAds = AdBlocker.isEnabled(context);
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
        this.navigator = navigator;
        this.articleId = article.id();
        this.pendingFocus = focusHighlightId;
        this.currentUrl = article.url();
        if (script == null) script = readAsset(context, "highlighter.js");

        root = LayoutInflater.from(context).inflate(R.layout.screen_reader, parent, false);
        toolbar = root.findViewById(R.id.reader_toolbar);
        notice = root.findViewById(R.id.reader_notice);
        noticeText = root.findViewById(R.id.reader_notice_text);
        noticeAction = root.findViewById(R.id.reader_notice_action);
        progress = root.findViewById(R.id.reader_progress);
        penIcon = root.findViewById(R.id.reader_pen_icon);
        pens = root.findViewById(R.id.reader_pens);
        showHighlights = root.findViewById(R.id.reader_show_highlights);

        Ui.padForSystemBars(toolbar, true, false);
        Ui.padForSystemBars(root.findViewById(R.id.reader_bottom), false, true);

        // 위쪽 바
        toolbar.setTitle(article.title());
        toolbar.setNavigationOnClickListener(v -> onClose.run());
        toolbar.getMenu().findItem(R.id.action_open_browser).setVisible(!article.isDemo());
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_pin) {
                Article current = news.article(articleId);
                boolean pin = current == null || current.pinnedAt() == 0L;
                insights.setPinned(articleId, pin);
                Snackbar.make(root, pin ? "메인 지도에 추가했어요" : "메인 지도에서 뺐어요", Snackbar.LENGTH_SHORT)
                        .setAnchorView(R.id.reader_bottom).show();
                return true;
            }
            if (item.getItemId() == R.id.action_open_browser) {
                try {
                    context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)));
                } catch (ActivityNotFoundException ignored) {
                    // 브라우저가 없는 기기
                }
                return true;
            }
            return false;
        });
        updateSubtitle(article);

        // 원문 WebView
        webView = new HighlightWebView(context);
        noticeAction.setOnClickListener(v -> {
            if (landedUrl != null) webView.loadUrl(landedUrl);
        });
        showHighlights.setOnClickListener(v -> openSheet());
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        webView.setOnHighlightRequested(this::captureSelection);
        // 칠한 문장을 탭하면 색 바꾸기 창 (터치 자체는 그대로 WebView 가 처리)
        android.view.GestureDetector tapDetector = new android.view.GestureDetector(context,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapUp(android.view.MotionEvent e) {
                        onPageTapped(e.getX(), e.getY());
                        return false;
                    }
                });
        webView.setOnTouchListener((v, e) -> {
            userTouched = true;
            tapDetector.onTouchEvent(e);
            return false; // 터치는 그대로 WebView 가 처리
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // 앱 설치 intent:// 같은 링크는 열지 않는다
                String scheme = request.getUrl().getScheme();
                if (!"http".equals(scheme) && !"https".equals(scheme)) return true;
                // 사용자가 누르지 않았는데 페이지가 스스로 넘어가는 경우 (예: 세계일보 www → m. 모바일 주소)
                if (request.isForMainFrame() && !request.hasGesture()) autoRedirect = true;
                return false;
            }

            /** 광고 가리기: 광고·추적 서버로 가는 요청은 빈 응답으로 막는다 (백그라운드 스레드) */
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (blockAds && !request.isForMainFrame()) {
                    android.webkit.WebResourceResponse empty = AdBlocker.intercept(request.getUrl());
                    if (empty != null) return empty;
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (url != null) {
                    currentUrl = url;
                    updateSubtitle(article);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url == null) return;
                if (blockAds) view.evaluateJavascript(AdBlocker.HIDE_SCRIPT, null); // 남은 광고 자리 숨기기
                if (landedUrl == null) {
                    landedUrl = url;
                } else if (autoRedirect && !userTouched && !sameDocument(url, landedUrl)) {
                    // 사이트가 스스로 넘긴 페이지(모바일 기사 주소 등)도 같은 기사로 본다
                    landedUrl = url;
                }
                autoRedirect = false;
                onArticlePage = sameDocument(url, landedUrl);
                if (onArticlePage) onArticlePageLoaded();
                render();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (url != null) {
                    currentUrl = url;
                    if (landedUrl != null) onArticlePage = sameDocument(url, landedUrl);
                    updateSubtitle(article);
                    render();
                }
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress < 100 ? View.VISIBLE : View.GONE);
            }

            /** 공유로 가져온 글은 제목 대신 주소가 들어 있다 → 페이지 제목으로 바꾼다 */
            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (titleFixed || !article.title().equals(article.url())) return;
                if (title == null || title.trim().isEmpty() || title.startsWith("http")) return;
                // 다른 페이지로 이동한 뒤의 제목은 쓰지 않는다 (처음 도착한 페이지 = 공유한 글)
                if (landedUrl != null && !onArticlePage) return;
                titleFixed = true;
                toolbar.setTitle(title.trim());
                news.updateTitle(articleId, title.trim());
            }
        });
        ((ViewGroup) root.findViewById(R.id.reader_web_holder)).addView(webView,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (article.isDemo() || article.url().trim().isEmpty()) {
            webView.loadDataWithBaseURL("https://demo.slimenews.local/" + Uri.encode(article.id()),
                    demoHtml(article), "text/html", "utf-8", null);
        } else {
            webView.loadUrl(article.url());
        }
        render();
    }

    public View getRoot() {
        return root;
    }

    /** 뒤로 가기: 원문 안에서 이전 페이지가 있으면 그리로 */
    public boolean goBackInPage() {
        if (webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return false;
    }

    // ───────────────────────── 하이라이트 ─────────────────────────

    /** 선택한 문장을 페이지 스크립트로 읽어 저장 */
    private void captureSelection() {
        if (!onArticlePage) return;
        HighlightColor pen = scraps.getPenColor();
        webView.evaluateJavascript(script + ";window.__slime.capture('" + pen.name() + "')", result -> {
            int tooLong = CapturedQuote.tooLongLength(result);
            if (tooLong > 0) {
                Snackbar.make(root, "하이라이트는 한 번에 " + Highlight.MAX_LENGTH + "자까지예요 (지금 " + tooLong
                                + "자). 핵심 문장만 골라 주세요.", Snackbar.LENGTH_LONG)
                        .setAnchorView(R.id.reader_bottom)
                        .show();
                return;
            }
            CapturedQuote q = CapturedQuote.parse(result);
            if (q != null) scraps.addHighlight(articleId, q.text(), q.prefix(), q.suffix(), pen, q.mergedIds());
        });
    }

    /** 저장된 하이라이트를 원문 페이지에 다시 칠한다 */
    private void sync() {
        List<Highlight> highlights = scraps.highlightsFor(articleId);
        lastSynced = highlights;
        JSONArray payload = new JSONArray();
        try {
            for (Highlight h : highlights) {
                payload.put(new JSONObject()
                        .put("id", h.id())
                        .put("text", h.text())
                        .put("prefix", h.prefix())
                        .put("suffix", h.suffix())
                        .put("color", h.color().name()));
            }
        } catch (JSONException e) {
            return;
        }
        webView.evaluateJavascript(script + ";window.__slime.sync(" + payload + ")", result -> {
            Set<Long> notFound = new HashSet<>();
            try {
                JSONArray arr = new JSONObject(result).getJSONArray("missing");
                for (int i = 0; i < arr.length(); i++) notFound.add(arr.getLong(i));
            } catch (JSONException | NullPointerException e) {
                notFound.clear();
            }
            missing = notFound;
            if (pendingFocus != null) {
                if (!missing.contains(pendingFocus)) {
                    webView.evaluateJavascript("window.__slime.focus(" + pendingFocus + ")", null);
                }
                pendingFocus = null;
            }
            render();
        });
    }

    @Nullable
    private android.widget.PopupWindow markPopup;

    /** 탭한 자리가 칠한 문장이면 그 문장 바로 위에 작은 색 고르기·삭제 막대를 띄운다 */
    private void onPageTapped(float x, float y) {
        if (!onArticlePage || pageLoads == 0) return;
        float density = webView.getResources().getDisplayMetrics().density;
        String js = "window.__slime && window.__slime.markAt(" + (x / density) + "," + (y / density) + ")";
        webView.evaluateJavascript(js, result -> {
            if (result == null || "null".equals(result)) return;
            try {
                JSONObject o = new JSONObject(result);
                showMarkPopup(o.getLong("id"), o.getDouble("top") * density, o.getDouble("bottom") * density, x);
            } catch (JSONException | NumberFormatException e) {
                // 하이라이트가 아닌 곳
            }
        });
    }

    /**
     * 색 점 3개 + 삭제 버튼 (아래 펜 고르기와 같은 크기).
     *
     * @param top    문장 줄의 위쪽 (WebView 안 픽셀)
     * @param bottom 문장 줄의 아래쪽
     * @param x      탭한 가로 위치
     */
    private void showMarkPopup(long highlightId, double top, double bottom, float x) {
        Highlight target = null;
        for (Highlight h : scraps.highlightsFor(articleId)) {
            if (h.id() == highlightId) target = h;
        }
        if (target == null) return;
        if (markPopup != null) markPopup.dismiss();

        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int padH = Ui.dp(context, 8);
        bar.setPadding(padH, Ui.dp(context, 6), padH, Ui.dp(context, 6));
        bar.setBackground(Ui.rounded(Ui.themeColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh),
                Ui.dp(context, 100)));
        bar.setElevation(Ui.dp(context, 6));

        android.widget.PopupWindow popup = new android.widget.PopupWindow(bar,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setElevation(Ui.dp(context, 6));

        int ring = Ui.withAlpha(Ui.themeColor(context, com.google.android.material.R.attr.colorOnSurface), 0.7f);
        for (HighlightColor c : HighlightColor.values()) {
            boolean selected = c == target.color();
            View dot = new View(context);
            GradientDrawable bg = Ui.circle(c.color, 0);
            if (selected) bg.setStroke(Ui.dp(context, 3), ring);
            dot.setBackground(bg);
            dot.setContentDescription(c.label + "으로 바꾸기");
            dot.setOnClickListener(v -> {
                if (!selected) scraps.setHighlightColor(highlightId, c);
                popup.dismiss();
            });
            int size = Ui.dp(context, 24);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0);
            bar.addView(dot, lp);
        }
        ImageView delete = new ImageView(context);
        delete.setImageResource(R.drawable.ic_delete);
        delete.setColorFilter(Ui.themeColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant));
        delete.setContentDescription("하이라이트 삭제");
        delete.setOnClickListener(v -> {
            scraps.removeHighlight(highlightId);
            popup.dismiss();
        });
        int iconSize = Ui.dp(context, 24);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(iconSize, iconSize);
        dlp.setMargins(Ui.dp(context, 8), 0, Ui.dp(context, 4), 0);
        bar.addView(delete, dlp);

        // 문장 위에 띄우되, 위쪽 공간이 모자라면 아래에
        bar.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = bar.getMeasuredWidth();
        int h = bar.getMeasuredHeight();
        int[] loc = new int[2];
        webView.getLocationInWindow(loc);
        int gap = Ui.dp(context, 8);
        int py = (int) (loc[1] + top) - h - gap;
        if (top - h - gap < 0) py = (int) (loc[1] + bottom) + gap;
        int px = (int) (loc[0] + x) - w / 2;
        px = Math.max(loc[0] + gap, Math.min(px, loc[0] + webView.getWidth() - w - gap));
        markPopup = popup;
        popup.showAtLocation(webView, android.view.Gravity.NO_GRAVITY, px, py);
    }

    private final Runnable resync = () -> {
        // 본문을 늦게 그리는 사이트를 위해 한 번 더 시도
        if (onArticlePage && !missing.isEmpty()) sync();
    };

    private void onArticlePageLoaded() {
        pageLoads++;
        sync();
        handler.removeCallbacks(resync);
        handler.postDelayed(resync, 1500);
    }

    // ───────────────────────── 화면 갱신 ─────────────────────────

    /** 데이터(하이라이트 목록 등)가 바뀔 때마다 호출된다 */
    public void render() {
        List<Highlight> highlights = scraps.highlightsFor(articleId);

        // 저장·삭제로 목록이 바뀌면 다시 칠한다
        if (pageLoads > 0 && onArticlePage && !highlights.equals(lastSynced)) sync();

        renderNotice(highlights.isEmpty());
        renderPinAction(highlights.isEmpty());
        renderPens();
        showHighlights.setText("하이라이트 " + highlights.size());
        showHighlights.setEnabled(!highlights.isEmpty());
        if (sheet != null && sheet.isShowing()) renderSheet(highlights);
    }

    /** '메인에 추가' 버튼: 밑줄이 있는 기사는 이미 버블이라 숨긴다 */
    private void renderPinAction(boolean noHighlights) {
        android.view.MenuItem item = toolbar.getMenu().findItem(R.id.action_pin);
        Article current = news.article(articleId);
        item.setVisible(noHighlights && current != null);
        if (current != null) item.setTitle(current.pinnedAt() > 0L ? "메인에서 빼기" : "메인에 추가");
    }

    private void updateSubtitle(Article article) {
        String host = Uri.parse(currentUrl).getHost();
        toolbar.setSubtitle(article.isDemo() ? "데모 기사" : article.source() + " · " + (host == null ? "" : host));
    }

    private void renderNotice(boolean noHighlights) {
        boolean articlePage = onArticlePage || landedUrl == null;
        String text = null;
        boolean action = false;
        if (!articlePage) {
            text = "기사 밖 페이지예요 (하이라이트 저장 안 됨)";
            action = true;
        } else if (!missing.isEmpty()) {
            text = "하이라이트 " + missing.size() + "개의 위치를 찾지 못했어요";
        } else if (noHighlights) {
            text = "문장을 길게 눌러 '하이라이트'";
        }
        notice.setVisibility(text == null ? View.GONE : View.VISIBLE);
        if (text != null) noticeText.setText(text);
        noticeAction.setVisibility(action ? View.VISIBLE : View.GONE);
    }

    /** 형광펜 색 고르기 (선택된 색은 크게 + 테두리) */
    private void renderPens() {
        HighlightColor current = scraps.getPenColor();
        penIcon.setColorFilter(current.color);
        pens.removeAllViews();
        int ring = Ui.withAlpha(Ui.themeColor(context, com.google.android.material.R.attr.colorOnSurface), 0.7f);
        for (HighlightColor c : HighlightColor.values()) {
            boolean selected = c == current;
            View dot = new View(context);
            GradientDrawable bg = Ui.circle(c.color, 0);
            if (selected) bg.setStroke(Ui.dp(context, 3), ring);
            dot.setBackground(bg);
            dot.setContentDescription(c.label + " 형광펜");
            dot.setOnClickListener(v -> {
                scraps.setPenColor(c);
                renderPens();
            });
            int size = Ui.dp(context, selected ? 30 : 24);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0);
            pens.addView(dot, lp);
        }
    }

    // ───────────────────────── 하이라이트 목록 (아래에서 올라오는 시트) ─────────────────────────

    private void openSheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        sheet = dialog;
        sheetView = LayoutInflater.from(context).inflate(R.layout.sheet_highlights, null, false);
        sheetView.findViewById(R.id.sheet_show_scrap).setOnClickListener(v -> {
            dialog.dismiss();
            navigator.openScrap(articleId);
        });
        dialog.setContentView(sheetView);
        renderSheet(scraps.highlightsFor(articleId));
        dialog.show();
    }

    private void renderSheet(List<Highlight> highlights) {
        if (sheetView == null) return;
        ((TextView) sheetView.findViewById(R.id.sheet_title)).setText("이 기사에서 칠한 문장 " + highlights.size() + "개");
        LinearLayout list = sheetView.findViewById(R.id.sheet_list);
        list.removeAllViews();
        for (Highlight h : highlights) {
            boolean notFound = missing.contains(h.id());
            View row = ScrapWidgets.highlightRow(list, h, notFound,
                    notFound ? null : () -> {
                        if (sheet != null) sheet.dismiss();
                        webView.evaluateJavascript("window.__slime && window.__slime.focus(" + h.id() + ")", null);
                    },
                    () -> scraps.removeHighlight(h.id()));
            row.setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 8));
            list.addView(row);
        }
    }

    /** 화면을 닫을 때 WebView 정리 (메모리 누수 방지) */
    public void destroy() {
        handler.removeCallbacksAndMessages(null);
        if (sheet != null) sheet.dismiss();
        webView.setOnHighlightRequested(null);
        webView.stopLoading();
        ViewGroup holder = (ViewGroup) webView.getParent();
        if (holder != null) holder.removeView(webView);
        webView.destroy();
    }

    // ───────────────────────── 도우미 ─────────────────────────

    /** 쿼리·해시를 뺀 주소가 같으면 같은 기사 페이지로 본다 */
    // 주소가 조금 달라도(쿼리·모바일 주소) 같은 기사면 true. 자세한 기준은 ArticleUrls
    private static boolean sameDocument(String a, @Nullable String b) {
        return ArticleUrls.sameDocument(a, b);
    }

    /** 오프라인 데모 기사는 앱이 가진 본문으로 간단한 페이지를 만들어 같은 방식으로 띄운다 */
    private static String demoHtml(Article article) {
        StringBuilder body = new StringBuilder();
        for (String p : article.paragraphs()) body.append("<p>").append(Html.escapeHtml(p)).append("</p>");
        String template = """
                <!doctype html><html lang="ko"><head>
                <meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                  body{font-family:sans-serif;line-height:1.8;font-size:17px;margin:20px;color:#1c1b1f}
                  h1{font-size:22px;line-height:1.4} .meta{color:#777;font-size:13px} p{margin:0 0 18px}
                  @media (prefers-color-scheme: dark){body{background:#141218;color:#e6e0e9}}
                </style></head><body>
                <h1>%s</h1><div class="meta">오프라인 데모용 가상 기사</div>
                %s
                </body></html>
                """;
        return String.format(java.util.Locale.ROOT, template, Html.escapeHtml(article.title()), body);
    }

    private static String readAsset(Context context, String name) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(context.getAssets().open(name), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append('\n');
        } catch (IOException e) {
            throw new IllegalStateException("assets/" + name + " 을 읽지 못했어요", e);
        }
        return sb.toString();
    }
}
