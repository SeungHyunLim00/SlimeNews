package com.example.myapplication.ui.home;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.MapPeriod;
import com.example.myapplication.data.Relation;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.ui.map.GooMapView;
import com.example.myapplication.ui.map.MapEdge;
import com.example.myapplication.ui.map.MapNodeSpec;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** '내 슬라임' 탭. 하이라이트했거나 버블에 추가한 기사를 {@link GooMapView}에 올린다. */
public class MapTab {

    private static final float RADIUS_FADED = 26f;
    private static final float RADIUS_BASE = 34f;
    /** 하이라이트가 하나 늘 때마다 커지는 크기. 세 개까지만 센다. */
    private static final float RADIUS_PER_HIGHLIGHT = 6f;
    private static final int MAX_COUNTED_HIGHLIGHTS = 3;

    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;

    private final View root;
    private final GooMapView map;
    private final TextView title;
    private final MaterialButton editButton;
    private final View fitButton;
    private final TextView fpsText;
    private final ChipGroup legend;
    private final View emptyNotice;
    private final TextView emptyText;
    private final View newPill;
    private final TextView newPillText;

    private String legendKey = "";
    private int bubbleCount = 0;

    public MapTab(ViewGroup parent, ViewModelProvider models, Navigator navigator) {
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);

        root = LayoutInflater.from(parent.getContext()).inflate(R.layout.tab_map, parent, false);
        map = root.findViewById(R.id.goo_map);
        title = root.findViewById(R.id.map_title);
        editButton = root.findViewById(R.id.map_edit);
        fitButton = root.findViewById(R.id.map_fit);
        fpsText = root.findViewById(R.id.map_fps);
        legend = root.findViewById(R.id.map_legend);
        emptyNotice = root.findViewById(R.id.map_empty);
        emptyText = root.findViewById(R.id.map_empty_text);
        newPill = root.findViewById(R.id.new_pill);
        newPillText = root.findViewById(R.id.new_pill_text);

        setupPeriod();
        setupMap(navigator);
        newPill.setOnClickListener(v -> navigator.showFeedTab());
        root.findViewById(R.id.map_empty_go_feed).setOnClickListener(v -> navigator.showFeedTab());
    }

    private void setupPeriod() {
        MaterialButtonToggleGroup toggle = root.findViewById(R.id.map_period);
        toggle.check(insights.getMapPeriod() == MapPeriod.TODAY ? R.id.period_today : R.id.period_week);
        toggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            // 하나를 고르면 꺼지는 버튼과 켜지는 버튼에 대해 두 번 불린다.
            if (isChecked) {
                insights.setMapPeriod(checkedId == R.id.period_today ? MapPeriod.TODAY : MapPeriod.WEEK);
            }
        });
    }

    private void setupMap(Navigator navigator) {
        map.setOnNodeClickListener(id -> {
            if (map.isEditMode()) {
                editTitles(id);
            } else {
                navigator.openArticle(id);
            }
        });
        map.setOnNodeLongClickListener(navigator::confirmRemoveBubble);
        map.setOnNodeDropListener(insights::linkBubbles);
        map.setOnNodeDetachListener(insights::unlinkBubbles);

        Context context = root.getContext();
        boolean debuggable = (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        fpsText.setVisibility(debuggable ? View.VISIBLE : View.GONE);
        map.setOnHudChangeListener((fps, userAdjusted) -> {
            fpsText.setText(fps + "fps · 슬라임 " + bubbleCount + "개");
            fitButton.setVisibility(userAdjusted ? View.VISIBLE : View.GONE);
        });
        fitButton.setOnClickListener(v -> map.fitAll());
        editButton.setOnClickListener(v -> {
            map.setEditMode(!map.isEditMode());
            editButton.setText(map.isEditMode() ? "완료" : "수정");
            editButton.setIconResource(map.isEditMode() ? R.drawable.ic_check : R.drawable.ic_pen);
        });
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        Insights result = insights.getInsights();
        List<MapNodeSpec> nodes = toNodes(result);
        bubbleCount = nodes.size();
        map.setData(nodes, toEdges(result));

        MapPeriod period = insights.getMapPeriod();
        title.setText(period == MapPeriod.TODAY ? "오늘의 뉴스 지도" : "이번 주 뉴스 지도");
        emptyNotice.setVisibility(nodes.isEmpty() ? View.VISIBLE : View.GONE);
        emptyText.setText(period.label + " 슬라임 없음");

        renderLegend(result.mapArticles());
        renderNewPill();
    }

    private List<MapNodeSpec> toNodes(Insights result) {
        Map<String, Integer> highlightCounts = scraps.highlightCounts();
        List<MapNodeSpec> nodes = new ArrayList<>();
        for (Article a : result.mapArticles()) {
            int highlights = highlightCounts.getOrDefault(a.id(), 0);
            boolean pinnedOnly = highlights == 0;
            float radius = pinnedOnly ? RADIUS_FADED
                    : RADIUS_BASE + RADIUS_PER_HIGHLIGHT * Math.min(highlights, MAX_COUNTED_HIGHLIGHTS);
            nodes.add(new MapNodeSpec(
                    a.id(), labelOf(a, result), a.category().color, radius, highlights, pinnedOnly));
        }
        return nodes;
    }

    private static List<MapEdge> toEdges(Insights result) {
        List<MapEdge> edges = new ArrayList<>();
        for (Relation r : result.mapRelations()) {
            edges.add(new MapEdge(r.a(), r.b(), r.strength()));
        }
        return edges;
    }

    private static String labelOf(Article article, Insights result) {
        return result.mapLabels().getOrDefault(article.id(), article.shortTitle());
    }

    /** 지도에 있는 분야만 색 점과 함께 보여 준다. */
    private void renderLegend(List<Article> mapArticles) {
        Set<Category> categories = new TreeSet<>();
        for (Article a : mapArticles) {
            categories.add(a.category());
        }
        if (categories.toString().equals(legendKey)) {
            return;
        }
        legendKey = categories.toString();
        legend.removeAllViews();
        for (Category c : categories) {
            legend.addView(Ui.categoryTag(root.getContext(), c));
        }
    }

    /** '새 기사 도착' 알약. 위에서 살짝 내려오며 나타난다. */
    private void renderNewPill() {
        int unseen = news.getUnseenCount();
        newPillText.setText("새 기사 " + unseen + "건 도착 · 보기");
        boolean show = unseen > 0;
        boolean shown = newPill.getVisibility() == View.VISIBLE;
        if (show && !shown) {
            newPill.setVisibility(View.VISIBLE);
            newPill.setAlpha(0f);
            newPill.setTranslationY(-Ui.dp(root.getContext(), 24));
            newPill.animate().alpha(1f).translationY(0f).setDuration(250).start();
        } else if (!show && shown) {
            newPill.animate().alpha(0f).setDuration(200)
                    .withEndAction(() -> newPill.setVisibility(View.GONE)).start();
        }
    }

    private void editTitles(String articleId) {
        Article article = news.article(articleId);
        if (article == null) {
            return;
        }
        String label = labelOf(article, insights.getInsights());
        EditTitlesDialog.show(root.getContext(), article.title(), label, (newTitle, newLabel) -> {
            if (!newTitle.isEmpty() && !newTitle.equals(article.title())) {
                news.updateTitle(articleId, newTitle);
            }
            if (!newLabel.isEmpty()) {
                insights.renameBubble(articleId, newLabel);
            }
        });
    }
}
