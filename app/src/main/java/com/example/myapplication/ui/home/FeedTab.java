package com.example.myapplication.ui.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.example.myapplication.R;
import com.example.myapplication.context.ContextEngine;
import com.example.myapplication.context.ContextMode;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.Recommendation;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.data.refresh.RefreshState;
import com.example.myapplication.data.remote.NewsFeeds;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.RecommendationViews;
import com.example.myapplication.ui.common.SingleViewAdapter;
import com.example.myapplication.ui.common.SwipeRightToDismiss;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.ui.digest.DigestDialog;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * '최신 뉴스' 탭. 머리말(세션, 모은 소식, 추천, 필터) 아래에 최신 기사 카드가 이어진다.
 *
 * <p>{@link #render()}는 데이터가 바뀔 때마다 불린다. 머리말의 칩이나 추천 카드를 매번 새로 만들면
 * 가로로 넘겨 둔 위치가 풀리기 때문에, 내용을 요약한 key를 적어 두고 달라졌을 때만 다시 만든다.
 */
public class FeedTab {

    private static final int RECOMMENDATION_COUNT = 3;

    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;
    private final ContextStore contextStore;
    private final Navigator navigator;

    private final View root;
    private final SwipeRefreshLayout refreshLayout;
    private final ArticleListAdapter articleAdapter;
    private final TextView contextText;
    private final View digestCard;
    private final ImageView digestSlime;
    private final TextView digestTitle;
    private final ViewGroup recommendations;
    private final View errorCard;
    private final TextView errorText;
    private final ChipGroup sourceChips;
    private final ChipGroup categoryChips;

    /** 고른 언론사. 비어 있으면 전체 */
    private final Set<String> selectedSources = new HashSet<>();
    /** 고른 분야. null이면 전체 */
    @Nullable
    private Category selectedCategory = null;

    private String digestKey = "";
    private String recommendationsKey = "";
    private String sourcesKey = "";
    private String categoriesKey = "";

    public FeedTab(ViewGroup parent, ViewModelProvider models, Navigator navigator) {
        Context context = parent.getContext();
        LayoutInflater inflater = LayoutInflater.from(context);
        this.navigator = navigator;
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
        contextStore = new ContextStore(context);

        root = inflater.inflate(R.layout.tab_feed, parent, false);
        refreshLayout = root.findViewById(R.id.feed_refresh);
        refreshLayout.setOnRefreshListener(news::refreshNow);
        refreshLayout.setColorSchemeColors(Ui.themeColor(context, androidx.appcompat.R.attr.colorPrimary));

        RecyclerView list = root.findViewById(R.id.feed_list);
        // LayoutManager를 먼저 정해야 한다. 없으면 아래에서 머리말을 inflate할 때 LayoutParams를 못 만들어 죽는다.
        list.setLayoutManager(new LinearLayoutManager(context));
        View header = inflater.inflate(R.layout.item_feed_header, list, false);
        articleAdapter = new ArticleListAdapter(navigator);
        list.setAdapter(new ConcatAdapter(new SingleViewAdapter(header), articleAdapter));

        contextText = header.findViewById(R.id.feed_context);
        digestCard = header.findViewById(R.id.feed_digest);
        digestSlime = header.findViewById(R.id.feed_digest_slime);
        digestTitle = header.findViewById(R.id.feed_digest_title);
        recommendations = header.findViewById(R.id.feed_reco);
        errorCard = header.findViewById(R.id.feed_error);
        errorText = header.findViewById(R.id.feed_error_text);
        sourceChips = header.findViewById(R.id.feed_sources);
        categoryChips = header.findViewById(R.id.feed_filters);

        digestCard.setOnClickListener(v -> navigator.showDigest());
        digestCard.setOnTouchListener(new SwipeRightToDismiss(contextStore::hideDigestCard));
        header.findViewById(R.id.feed_error_retry).setOnClickListener(v -> news.refreshNow());
        blink(header.findViewById(R.id.live_dot));
    }

    private static void blink(View dot) {
        ObjectAnimator blink = ObjectAnimator.ofFloat(dot, View.ALPHA, 0.25f, 1f);
        blink.setDuration(800);
        blink.setRepeatMode(ValueAnimator.REVERSE);
        blink.setRepeatCount(ValueAnimator.INFINITE);
        blink.start();
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        List<Article> articles = feedArticles();
        renderRefreshState();
        renderContext();
        renderDigestCard();
        renderRecommendations();
        renderSourceChips(articles);
        renderCategoryChips(articles);
        articleAdapter.submitList(toItems(articles));
    }

    /** 다른 앱에서 공유로 가져온 글은 최신 뉴스가 아니라서 뺀다. 보관함과 버블 지도에는 나온다. */
    private List<Article> feedArticles() {
        List<Article> result = new ArrayList<>();
        for (Article a : news.getArticles()) {
            if (a.url().isEmpty() || NewsFeeds.isFeedSource(a.source())) {
                result.add(a);
            }
        }
        return result;
    }

    private List<FeedItem> toItems(List<Article> articles) {
        Map<String, Integer> highlightCounts = scraps.highlightCounts();
        Map<String, String> interests = interestWords();
        List<FeedItem> items = new ArrayList<>();
        for (Article a : articles) {
            boolean categoryMatches = selectedCategory == null || a.category() == selectedCategory;
            boolean sourceMatches = selectedSources.isEmpty() || selectedSources.contains(a.source());
            if (categoryMatches && sourceMatches) {
                int highlights = highlightCounts.getOrDefault(a.id(), 0);
                items.add(new FeedItem(a, news.isNew(a), highlights, findInterest(a, interests)));
            }
        }
        return items;
    }

    /** 내 관심 키워드. 소문자로 찾고 원래 쓰던 글자로 보여 준다. */
    private Map<String, String> interestWords() {
        Map<String, String> words = new HashMap<>();
        for (WeightedKeyword k : insights.getInsights().interestKeywords()) {
            words.put(k.word().toLowerCase(Locale.ROOT), k.word());
        }
        return words;
    }

    @Nullable
    private static String findInterest(Article article, Map<String, String> interests) {
        for (String keyword : article.keywords()) {
            String interest = interests.get(keyword.toLowerCase(Locale.ROOT));
            if (interest != null) {
                return interest;
            }
        }
        return null;
    }

    private void renderRefreshState() {
        RefreshState state = news.getRefreshState();
        refreshLayout.setRefreshing(state.isLoading() && state.byUser());
        errorCard.setVisibility(state.isError() ? View.VISIBLE : View.GONE);
        errorText.setText(state.error());
    }

    // 세션과 모은 소식

    private void renderContext() {
        ContextMode mode = contextStore.mode();
        if (mode == ContextMode.BREAK) {
            contextText.setText("휴식 시간  ·  다시 업무로");
            contextText.setOnClickListener(v -> ContextEngine.backToWork(v.getContext()));
        } else {
            contextText.setText("지금: " + mode.label);
            contextText.setOnClickListener(null);
            contextText.setClickable(false); // 리스너를 null로 바꿔도 눌리는 상태는 그대로 남는다
        }
    }

    /** 모은 소식 카드. 팝업을 닫아도 남아 있다가, 버블을 다 터뜨리거나 오른쪽으로 밀면 사라진다. */
    private void renderDigestCard() {
        int topics = DigestDialog.unpoppedCount(news, contextStore);
        boolean show = topics > 0 && !contextStore.isDigestCardHidden();
        String key = show ? contextStore.sessionKey() + "/" + topics : "";
        if (key.equals(digestKey)) {
            return;
        }
        digestKey = key;
        // 전에 밀어서 지운 카드라면 화면 밖에 투명하게 남아 있다.
        digestCard.animate().cancel();
        digestCard.setTranslationX(0f);
        digestCard.setAlpha(1f);
        digestCard.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            ContextMode mode = contextStore.mode();
            digestSlime.setImageResource(DigestDialog.slimeOf(mode));
            digestTitle.setText(mode.digestTitle() + "  ·  토픽 " + topics + "개");
        }
    }

    // 추천

    private void renderRecommendations() {
        StringBuilder key = new StringBuilder();
        for (Recommendation r : insights.getInsights().recommendations()) {
            key.append(r.article().id()).append(Math.round(r.score() * 100)).append(r.matchedKeywords()).append('|');
        }
        if (key.toString().equals(recommendationsKey)) {
            return;
        }
        recommendationsKey = key.toString();
        recommendations.removeAllViews();
        View section = RecommendationViews.section(
                recommendations, insights.getInsights(), navigator, RECOMMENDATION_COUNT);
        recommendations.setVisibility(section == null ? View.GONE : View.VISIBLE);
        if (section != null) {
            recommendations.addView(section);
        }
    }

    // 필터

    /** 언론사는 여러 곳을 함께 고를 수 있다. */
    private void renderSourceChips(List<Article> articles) {
        Set<String> sources = new TreeSet<>();
        for (Article a : articles) {
            sources.add(a.source());
        }
        selectedSources.retainAll(sources);
        String key = sources.toString() + selectedSources;
        if (key.equals(sourcesKey)) {
            return;
        }
        sourcesKey = key;

        sourceChips.removeAllViews();
        addChip(sourceChips, "전체 언론사", selectedSources.isEmpty(), selectedSources::clear);
        for (String source : sources) {
            addChip(sourceChips, source, selectedSources.contains(source), () -> {
                if (!selectedSources.remove(source)) {
                    selectedSources.add(source);
                }
            });
        }
    }

    /** 분야는 하나만 고른다. 고른 것을 다시 누르면 전체로 돌아간다. */
    private void renderCategoryChips(List<Article> articles) {
        Set<Category> categories = new TreeSet<>();
        for (Article a : articles) {
            categories.add(a.category());
        }
        if (selectedCategory != null && !categories.contains(selectedCategory)) {
            selectedCategory = null;
        }
        String key = categories.toString() + selectedCategory;
        if (key.equals(categoriesKey)) {
            return;
        }
        categoriesKey = key;

        categoryChips.removeAllViews();
        addChip(categoryChips, "전체 분야", selectedCategory == null, () -> selectedCategory = null);
        for (Category category : categories) {
            boolean selected = category == selectedCategory;
            addChip(categoryChips, category.label, selected, () -> selectedCategory = selected ? null : category);
        }
    }

    private void addChip(ChipGroup group, String text, boolean selected, Runnable onClick) {
        Chip chip = new Chip(group.getContext(), null, com.google.android.material.R.attr.chipStyle);
        chip.setText(text);
        chip.setCheckable(true);
        chip.setChecked(selected);
        chip.setOnClickListener(v -> {
            onClick.run();
            render();
        });
        group.addView(chip);
    }
}
