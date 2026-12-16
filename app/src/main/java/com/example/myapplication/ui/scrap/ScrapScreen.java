package com.example.myapplication.ui.scrap;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapExport;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.ScrapWidgets;
import com.example.myapplication.ui.common.ShareSheet;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;

import java.time.ZoneId;
import java.util.List;

/**
 * 칠한 문장만 모아 보는 화면. 하이라이트가 있는 기사를 홈에서 누르면 열린다.
 *
 * <p>문장을 누르면 원문의 그 위치로 가고, 아래 버튼을 누르면 원문을 처음부터 읽는다.
 */
public class ScrapScreen {

    private static final int MENU_DELETE = 1;
    private static final int MENU_SHARE = 2;

    private final View root;
    private final LinearLayout content;
    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;
    private final Navigator navigator;
    private final MenuItem shareItem;
    public final String articleId;

    public ScrapScreen(ViewGroup parent, ViewModelProvider models, Navigator navigator, String articleId, Runnable onBack) {
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
        this.navigator = navigator;
        this.articleId = articleId;
        root = LayoutInflater.from(parent.getContext()).inflate(R.layout.screen_scrap, parent, false);
        content = root.findViewById(R.id.scrap_content);

        MaterialToolbar toolbar = root.findViewById(R.id.scrap_toolbar);
        toolbar.setNavigationOnClickListener(v -> onBack.run());
        // 오른쪽 위: 공유 = 칠한 문장을 글로 보내기, 휴지통 = 버블(이 기사) 삭제
        shareItem = toolbar.getMenu().add(0, MENU_SHARE, 0, "공유").setIcon(R.drawable.ic_share);
        shareItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        toolbar.getMenu().add(0, MENU_DELETE, 1, "슬라임 삭제").setIcon(R.drawable.ic_delete)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == MENU_SHARE) share();
            else navigator.confirmRemoveBubble(articleId);
            return true;
        });
        root.findViewById(R.id.scrap_open_original).setOnClickListener(v -> navigator.openReader(articleId, null));

        Ui.padForSystemBars(toolbar, true, false);
        Ui.padForSystemBars(root.findViewById(R.id.scrap_bottom), false, true);
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        Article article = news.article(articleId);
        if (article == null) return;
        Context c = content.getContext();
        List<Highlight> highlights = scraps.highlightsFor(articleId);
        shareItem.setVisible(!highlights.isEmpty());
        content.removeAllViews();

        // 머리말: 분야 · 제목 · 출처
        content.addView(Ui.categoryTag(c, article.category()));
        TextView title = new TextView(c);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setText(article.title());
        add(title, 8);
        TextView meta = new TextView(c);
        meta.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium);
        meta.setTextColor(Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurfaceVariant));
        meta.setText(article.source() + " · " + Ui.timeAgo(article.publishedAt()) + " · 하이라이트 " + highlights.size() + "개");
        add(meta, 6);

        if (highlights.isEmpty()) {
            TextView empty = new TextView(c);
            empty.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            empty.setTextColor(Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurfaceVariant));
            empty.setText("칠한 문장이 없어요");
            add(empty, 12);
            return;
        }

        // 칠한 문장 카드
        MaterialCardView card = new MaterialCardView(c, null, com.google.android.material.R.attr.materialCardViewFilledStyle);
        card.setCardBackgroundColor(Ui.themeColor(c, com.google.android.material.R.attr.colorSurfaceContainerLow));
        LinearLayout quotes = new LinearLayout(c);
        quotes.setOrientation(LinearLayout.VERTICAL);
        quotes.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10));
        for (Highlight h : highlights) {
            quotes.addView(ScrapWidgets.highlightRow(quotes, h, false,
                    () -> navigator.openReader(articleId, h.id()),
                    () -> scraps.removeHighlight(h.id())));
        }
        card.addView(quotes);
        add(card, 12);

        add(ScrapWidgets.summaryBlock(content, insights.summaryOf(articleId), insights.isSummarizing(articleId)), 16);
    }

    /** 칠한 문장과 원문 링크, AI 요약을 메신저 등으로 보낸다 (기사 본문은 넣지 않는다) */
    private void share() {
        Article article = news.article(articleId);
        List<Highlight> highlights = scraps.highlightsFor(articleId);
        if (article == null || highlights.isEmpty()) return;
        String text = ScrapExport.shareText(
                new ScrapExport.Entry(article, highlights, insights.summaryOf(articleId)), ZoneId.systemDefault());
        ShareSheet.text(root.getContext(), article.title(), text);
    }

    private void add(View view, int marginTopDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(content.getContext(), marginTopDp);
        content.addView(view, lp);
    }
}
