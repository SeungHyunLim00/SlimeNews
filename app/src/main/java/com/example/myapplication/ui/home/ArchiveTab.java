package com.example.myapplication.ui.home;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.NewsViewModel;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.ScrapWidgets;
import com.example.myapplication.ui.common.Ui;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** '보관함' 탭: 검색, 관심 키워드, 최근 메모와 스크랩 */
public class ArchiveTab {

    private final View root;
    private final LinearLayout content;
    private final NewsViewModel vm;
    private final Navigator navigator;
    private final TextView sub;
    private final View searchBox;
    /** 검색어 (소문자, 비어 있으면 전체) */
    private String query = "";

    public ArchiveTab(ViewGroup parent, NewsViewModel vm, Navigator navigator) {
        this.vm = vm;
        this.navigator = navigator;
        root = LayoutInflater.from(parent.getContext()).inflate(R.layout.tab_archive, parent, false);
        content = root.findViewById(R.id.archive_content);
        sub = root.findViewById(R.id.archive_sub);
        searchBox = root.findViewById(R.id.archive_search_box);
        android.widget.EditText search = root.findViewById(R.id.archive_search);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                query = s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                render();
            }
        });
    }

    public View getRoot() {
        return root;
    }

    /** 기사별로 묶은 하이라이트 (최근에 칠한 기사가 위로) */
    private record Group(Article article, List<Highlight> highlights, long latest) {
    }

    public void render() {
        Context c = content.getContext();
        Map<String, List<Highlight>> byArticle = new LinkedHashMap<>();
        for (Highlight h : vm.getHighlights()) { // 칠한 순서대로 정렬돼 있다
            List<Highlight> list = byArticle.get(h.articleId());
            if (list == null) {
                list = new ArrayList<>();
                byArticle.put(h.articleId(), list);
            }
            list.add(h);
        }
        List<Group> groups = new ArrayList<>();
        for (Map.Entry<String, List<Highlight>> e : byArticle.entrySet()) {
            Article a = vm.article(e.getKey());
            if (a == null) continue;
            long latest = 0;
            for (Highlight h : e.getValue()) latest = Math.max(latest, h.createdAt());
            groups.add(new Group(a, e.getValue(), latest));
        }
        groups.sort(Comparator.comparingLong(Group::latest).reversed());

        content.removeAllViews();
        sub.setText("기사 " + groups.size() + "개 · 하이라이트 " + vm.getHighlights().size() + "개");
        searchBox.setVisibility(groups.isEmpty() ? View.GONE : View.VISIBLE);

        if (groups.isEmpty()) {
            add(emptyView(c), 14);
            return;
        }

        // 검색 중에는 관심 키워드 카드는 숨기고 결과만
        if (query.isEmpty()) {
            Insights insights = vm.getInsights();
            add(interestCard(insights.interestKeywords()), 14);
        }

        List<Group> shown = new ArrayList<>();
        for (Group g : groups) if (matches(g)) shown.add(g);
        String heading = query.isEmpty() ? "최근 메모와 스크랩" : "검색 결과 " + shown.size() + "개";
        add(text(c, heading, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium, true, 0), 18);

        for (Group g : shown) add(groupCard(g), 14);
    }

    /** 검색: 기사 제목·칠한 문장·요약 키워드 중 하나라도 검색어를 담고 있으면 */
    private boolean matches(Group g) {
        if (query.isEmpty()) return true;
        if (g.article().title().toLowerCase(java.util.Locale.ROOT).contains(query)) return true;
        for (Highlight h : g.highlights()) {
            if (h.text().toLowerCase(java.util.Locale.ROOT).contains(query)) return true;
        }
        com.example.myapplication.data.ScrapSummary s = vm.summaryOf(g.article().id());
        if (s != null) {
            for (WeightedKeyword k : s.keywords()) {
                if (k.word().toLowerCase(java.util.Locale.ROOT).contains(query)) return true;
            }
        }
        return false;
    }

    private void add(View view, int marginTopDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(content.getContext(), marginTopDp);
        content.addView(view, lp);
    }

    private static TextView text(Context c, String s, int appearance, boolean bold, int color) {
        TextView t = new TextView(c);
        t.setTextAppearance(appearance);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        if (color != 0) t.setTextColor(color);
        t.setText(s);
        return t;
    }

    private View emptyView(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, Ui.dp(c, 48), 0, Ui.dp(c, 48));
        ImageView icon = new ImageView(c);
        icon.setImageResource(R.drawable.ic_bookmark);
        icon.setColorFilter(Ui.themeColor(c, com.google.android.material.R.attr.colorOutline));
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)));
        TextView msg = text(c, "아직 하이라이트가 없어요",
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, false,
                Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurfaceVariant));
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, Ui.dp(c, 12), 0, 0);
        box.addView(msg);
        return box;
    }

    private View interestCard(List<WeightedKeyword> keywords) {
        Context c = content.getContext();
        View card = LayoutInflater.from(c).inflate(R.layout.view_interest_card, content, false);
        ChipGroup chips = card.findViewById(R.id.interest_keywords);
        int surface = Ui.themeColor(c, com.google.android.material.R.attr.colorSurface);
        int onSurface = Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurface);
        for (WeightedKeyword k : keywords) {
            chips.addView(Ui.keywordChip(c, k.word(), k.weight(), surface, onSurface));
        }
        return card;
    }

    private View groupCard(Group g) {
        Context c = content.getContext();
        Article article = g.article();
        View card = LayoutInflater.from(c).inflate(R.layout.item_scrap_group, content, false);
        Ui.bindCategoryTag(card.findViewById(R.id.group_category), article.category());
        ((TextView) card.findViewById(R.id.group_title)).setText(article.title());
        card.findViewById(R.id.group_header).setOnClickListener(v -> navigator.openArticle(article.id()));
        card.findViewById(R.id.group_delete).setOnClickListener(v -> navigator.confirmRemoveBubble(article.id()));
        ((TextView) card.findViewById(R.id.group_meta)).setText(
                "하이라이트 " + g.highlights().size() + "개 · 최근 " + Ui.timeAgo(g.latest()));

        LinearLayout quotes = card.findViewById(R.id.group_quotes);
        for (Highlight h : g.highlights()) {
            quotes.addView(ScrapWidgets.highlightRow(quotes, h, false,
                    () -> navigator.openReader(article.id(), h.id()),
                    () -> vm.removeHighlight(h.id())));
        }
        ViewGroup summary = card.findViewById(R.id.group_summary);
        summary.addView(ScrapWidgets.summaryBlock(summary, vm.summaryOf(article.id()),
                vm.isSummarizing(article.id())));
        return card;
    }
}
