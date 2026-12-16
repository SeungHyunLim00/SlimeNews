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
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** '버블' 탭: 기사 관계 맵 */
public class MapTab {

    private final View root;
    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;
    private final GooMapView map;
    private final View newPill;
    private final TextView newPillText;
    private final TextView fpsText;
    private final View fitButton;
    private final ChipGroup legend;
    private final View emptyNotice;
    private final TextView emptyText;
    private final TextView title;
    private final MaterialButtonToggleGroup periodToggle;
    private final com.google.android.material.button.MaterialButton editButton;
    private final boolean debuggable;
    private String legendKey = "";
    private int bubbleCount = 0;

    public MapTab(ViewGroup parent, ViewModelProvider models, Navigator navigator) {
        Context context = parent.getContext();
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
        root = LayoutInflater.from(context).inflate(R.layout.tab_map, parent, false);
        map = root.findViewById(R.id.goo_map);
        newPill = root.findViewById(R.id.new_pill);
        newPillText = root.findViewById(R.id.new_pill_text);
        fpsText = root.findViewById(R.id.map_fps);
        fitButton = root.findViewById(R.id.map_fit);
        legend = root.findViewById(R.id.map_legend);
        emptyNotice = root.findViewById(R.id.map_empty);
        emptyText = root.findViewById(R.id.map_empty_text);
        title = root.findViewById(R.id.map_title);
        root.findViewById(R.id.map_empty_go_feed).setOnClickListener(v -> navigator.showFeedTab());

        // 기간 필터 (오늘 / 이번 주)
        periodToggle = root.findViewById(R.id.map_period);
        periodToggle.check(insights.getMapPeriod() == MapPeriod.TODAY ? R.id.period_today : R.id.period_week);
        periodToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            insights.setMapPeriod(checkedId == R.id.period_today ? MapPeriod.TODAY : MapPeriod.WEEK);
        });
        debuggable = (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;

        map.setOnNodeClickListener(id -> {
            if (map.isEditMode()) editTitles(id);
            else navigator.openArticle(id);
        });
        map.setOnNodeLongClickListener(navigator::confirmRemoveBubble); // 길게 누르면 삭제

        // 수정 모드: 버블이 멈추고, 겹쳐 놓으면 묶고(저장) 묶은 버블에게서 떼어 놓으면 푼다. 탭하면 제목 편집
        editButton = root.findViewById(R.id.map_edit);
        editButton.setOnClickListener(v -> setEditMode(!map.isEditMode()));
        map.setOnNodeDropListener(insights::linkBubbles);
        map.setOnNodeDetachListener(insights::unlinkBubbles);
        // FPS 는 0.5초마다 바뀌므로 이 작은 표시만 따로 갱신한다
        map.setOnHudChangeListener((fps, userAdjusted) -> {
            if (debuggable) {
                fpsText.setVisibility(View.VISIBLE);
                fpsText.setText(fps + "fps · 버블 " + bubbleCount + "개");
            }
            fitButton.setVisibility(userAdjusted ? View.VISIBLE : View.GONE);
        });
        fitButton.setOnClickListener(v -> map.fitAll());
        newPill.setOnClickListener(v -> navigator.showFeedTab());
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        Insights result = insights.getInsights();
        Map<String, Integer> counts = scraps.highlightCounts();

        List<MapNodeSpec> nodes = new ArrayList<>();
        for (Article a : result.mapArticles()) {
            Integer c = counts.get(a.id());
            int count = c == null ? 0 : c;
            boolean pinnedOnly = count == 0; // 밑줄 없이 '버블에 추가'만 한 기사
            String label = result.mapLabels().get(a.id());
            nodes.add(new MapNodeSpec(
                    a.id(),
                    label != null ? label : a.shortTitle(),
                    a.category().color,
                    pinnedOnly ? 26f : 34f + 6f * Math.min(count, 3), // 밑줄이 없으면 작고 흐리게
                    false,  // 버블은 이미 읽은 기사라 '새 기사' 표시가 필요 없다
                    false,  // 추천은 보관함·리스트에서 보여준다
                    count,
                    pinnedOnly));
        }
        List<MapEdge> edges = new ArrayList<>();
        for (Relation r : result.mapRelations()) {
            edges.add(new MapEdge(r.a(), r.b(), r.strength())); // 사용자가 묶은 쌍은 strength 4 (가장 단단히)
        }
        bubbleCount = nodes.size();
        map.setData(nodes, edges);

        MapPeriod period = insights.getMapPeriod();
        title.setText(period == MapPeriod.TODAY ? "오늘의 뉴스 지도" : "이번 주 뉴스 지도");
        emptyNotice.setVisibility(nodes.isEmpty() ? View.VISIBLE : View.GONE);
        emptyText.setText(period.label + " 버블이 없어요");

        int unseen = news.getUnseenCount();
        newPillText.setText("새 기사 " + unseen + "건 도착 · 보기");
        setPillVisible(unseen > 0);

        // 범례: 지도에 있는 분야만 (순서는 enum 순서)
        Set<Category> categories = new TreeSet<>();
        for (Article a : result.mapArticles()) categories.add(a.category());
        String key = categories.toString();
        if (!key.equals(legendKey)) {
            legendKey = key;
            legend.removeAllViews();
            for (Category c : categories) legend.addView(Ui.categoryTag(root.getContext(), c));
        }
    }

    /** 수정 모드에서 버블을 탭하면: 기사 제목과 버블 제목을 직접 고친다 */
    private void editTitles(String articleId) {
        Article article = news.article(articleId);
        if (article == null) return;
        Context c = root.getContext();
        String currentLabel = insights.getInsights().mapLabels().get(articleId);
        if (currentLabel == null) currentLabel = article.shortTitle();

        android.widget.LinearLayout box = new android.widget.LinearLayout(c);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Ui.dp(c, 20);
        box.setPadding(pad, Ui.dp(c, 8), pad, 0);
        TextInputEditText titleInput = field(box, "기사 제목", article.title(), 0);
        TextInputEditText labelInput = field(box, "버블 제목", currentLabel.replace('\n', ' '),
                com.example.myapplication.ai.KeywordEngine.LABEL_MAX);

        new MaterialAlertDialogBuilder(c)
                .setTitle("제목 편집")
                .setView(box)
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", (d, w) -> {
                    String title = text(titleInput);
                    String label = text(labelInput);
                    if (!title.isEmpty() && !title.equals(article.title())) news.updateTitle(articleId, title);
                    if (!label.isEmpty()) insights.renameBubble(articleId, label);
                })
                .show();
    }

    private static TextInputEditText field(android.widget.LinearLayout box, String hint, String value, int maxLength) {
        Context c = box.getContext();
        TextInputLayout layout = new TextInputLayout(c);
        layout.setHint(hint);
        TextInputEditText input = new TextInputEditText(layout.getContext());
        input.setText(value);
        if (maxLength > 0) {
            layout.setCounterEnabled(true);
            layout.setCounterMaxLength(maxLength);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLength)});
            input.setSingleLine(true);
        }
        layout.addView(input);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(c, 8);
        box.addView(layout, lp);
        return input;
    }

    private static String text(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString().trim();
    }

    /** 수정 ↔ 일반 보기 전환 */
    private void setEditMode(boolean on) {
        map.setEditMode(on);
        editButton.setText(on ? "완료" : "수정");
    }

    /** '새 기사 도착' 알약을 위에서 살짝 내려오며 나타나게 */
    private void setPillVisible(boolean show) {
        boolean shown = newPill.getVisibility() == View.VISIBLE;
        if (show == shown) return;
        if (show) {
            newPill.setVisibility(View.VISIBLE);
            newPill.setAlpha(0f);
            newPill.setTranslationY(-Ui.dp(root.getContext(), 24));
            newPill.animate().alpha(1f).translationY(0f).setDuration(250).start();
        } else {
            newPill.animate().alpha(0f).setDuration(200)
                    .withEndAction(() -> newPill.setVisibility(View.GONE)).start();
        }
    }
}
