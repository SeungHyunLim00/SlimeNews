package com.example.myapplication.ui.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.NewsViewModel;
import com.example.myapplication.data.RefreshState;
import com.example.myapplication.data.remote.NewsFeeds;
import com.example.myapplication.context.ContextEngine;
import com.example.myapplication.context.DigestBuilder;
import com.example.myapplication.context.Story;
import com.example.myapplication.ui.digest.DigestDialog;
import com.example.myapplication.context.ContextMode;
import com.example.myapplication.context.ContextStore;
import android.widget.LinearLayout;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.RecommendationViews;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.util.Texts;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** '리스트' 탭: 최신 기사 목록 (아래로 당기면 새로고침, 분야 필터) */
public class FeedTab {

    /** 카드 한 장에 필요한 값. record 라서 내용이 같으면 equals 가 true → 바뀐 카드만 다시 그린다 */
    record FeedItem(Article article, boolean isNew, int highlightCount) {
    }

    private final View root;
    private final NewsViewModel vm;
    private final SwipeRefreshLayout refreshLayout;
    private final View header;
    private final View errorCard;
    private final TextView errorText;
    private final ChipGroup filters;
    private final ChipGroup sourceFilters;
    /** 체크한 언론사 (비어 있으면 전체) */
    private final Set<String> selectedSources = new HashSet<>();
    private String sourceKey = "";
    private final ViewGroup recoBox;
    private final TextView contextText;
    private final View digestCard;
    private final LinearLayout digestList;
    private final ContextStore contextStore;
    private String digestKey = "";
    private final Navigator navigator;
    private String recoKey = "";
    private final ArticleAdapter articleAdapter;
    @Nullable
    private Category filter = null;
    private String filterKey = "";

    public FeedTab(ViewGroup parent, NewsViewModel vm, Navigator navigator) {
        Context context = parent.getContext();
        this.vm = vm;
        root = LayoutInflater.from(context).inflate(R.layout.tab_feed, parent, false);
        refreshLayout = root.findViewById(R.id.feed_refresh);
        RecyclerView list = root.findViewById(R.id.feed_list);
        // 주의: 머리말을 list 안에 inflate 하기 전에 LayoutManager 를 먼저 정해야 한다 (없으면 앱이 죽음)
        list.setLayoutManager(new LinearLayoutManager(context));

        header = LayoutInflater.from(context).inflate(R.layout.item_feed_header, list, false);
        errorCard = header.findViewById(R.id.feed_error);
        errorText = header.findViewById(R.id.feed_error_text);
        filters = header.findViewById(R.id.feed_filters);
        sourceFilters = header.findViewById(R.id.feed_sources);
        recoBox = header.findViewById(R.id.feed_reco);
        contextText = header.findViewById(R.id.feed_context);
        digestCard = header.findViewById(R.id.feed_digest);
        digestList = header.findViewById(R.id.feed_digest_list);
        contextStore = new ContextStore(context);
        this.navigator = navigator;
        header.findViewById(R.id.feed_error_retry).setOnClickListener(v -> vm.refresh(true));

        // LIVE 점 깜빡임
        ObjectAnimator blink = ObjectAnimator.ofFloat(header.findViewById(R.id.live_dot), View.ALPHA, 0.25f, 1f);
        blink.setDuration(800);
        blink.setRepeatMode(ValueAnimator.REVERSE);
        blink.setRepeatCount(ValueAnimator.INFINITE);
        blink.start();

        articleAdapter = new ArticleAdapter(navigator);
        list.setAdapter(new ConcatAdapter(new HeaderAdapter(header), articleAdapter));

        refreshLayout.setOnRefreshListener(() -> vm.refresh(true));
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        // 다른 앱에서 공유로 직접 가져온 글은 최신 뉴스에 넣지 않는다 (보관함·버블 지도에만)
        List<Article> articles = new ArrayList<>();
        for (Article a : vm.getArticles()) {
            if (a.url().isEmpty() || NewsFeeds.isFeedSource(a.source())) articles.add(a);
        }
        RefreshState state = vm.getRefreshState();
        refreshLayout.setRefreshing(state.isLoading() && state.userInitiated);

        errorCard.setVisibility(state.isError() ? View.VISIBLE : View.GONE);
        errorText.setText(state.message);

        renderContext();
        renderFilters(articles);
        renderSources(articles);
        renderRecommendations();

        Map<String, Integer> counts = vm.highlightCounts();
        List<FeedItem> items = new ArrayList<>();
        for (Article a : articles) { // DB 가 최신순으로 정렬해 준다
            if (filter != null && a.category() != filter) continue;
            if (!selectedSources.isEmpty() && !selectedSources.contains(a.source())) continue;
            Integer c = counts.get(a.id());
            items.add(new FeedItem(a, vm.isNew(a), c == null ? 0 : c));
        }
        articleAdapter.submitList(items);
    }

    /**
     * 지금 세션 한 줄 (휴식 중이면 '다시 업무로' 버튼) + 모은 소식 카드 (팝업을 닫았어도 다시 열 수 있게).
     */
    private void renderContext() {
        ContextMode mode = contextStore.mode();
        if (mode == ContextMode.BREAK) {
            contextText.setText("휴식 시간  ·  다시 업무로");
            contextText.setOnClickListener(v -> ContextEngine.backToWork(v.getContext()));
        } else {
            contextText.setText("지금: " + mode.label);
            contextText.setOnClickListener(null);
            contextText.setClickable(false);
        }

        List<Story> stories = contextStore.digest();
        boolean show = mode.digest && !stories.isEmpty() && DigestDialog.hasUnread(vm, contextStore);
        String key = show ? contextStore.sessionKey() + stories.size() : "";
        if (key.equals(digestKey)) return;
        digestKey = key;
        digestList.removeAllViews();
        digestCard.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        Context c = digestList.getContext();
        LinearLayout top = new LinearLayout(c);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        android.widget.ImageView slime = new android.widget.ImageView(c);
        slime.setImageResource(mode == ContextMode.COMMUTE_IN ? R.drawable.slime_sleep
                : mode == ContextMode.BREAK ? R.drawable.slime_lunch : R.drawable.slime_happy);
        slime.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 40));
        slp.setMarginEnd(Ui.dp(c, 10));
        top.addView(slime, slp);
        TextView title = new TextView(c);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setText(mode.digestTitle() + " " + DigestBuilder.articleCount(stories) + "건");
        top.addView(title);
        digestList.addView(top);
        // 사건마다 알약 모양 칩 하나 (어디까지가 한 단어인지 보이게). 속보는 빨간 글씨
        ChipGroup words = new ChipGroup(c);
        words.setChipSpacingHorizontal(Ui.dp(c, 6));
        words.setChipSpacingVertical(Ui.dp(c, 6));
        int surface = Ui.themeColor(c, com.google.android.material.R.attr.colorSurface);
        int onSurface = Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurface);
        for (Story s : stories) {
            TextView chip = Ui.keywordChip(c, s.label(), 0.8f, surface, s.breaking() ? 0xFFE53935 : onSurface);
            words.addView(chip);
        }
        words.setPadding(0, Ui.dp(c, 8), 0, 0);
        digestList.addView(words);
        TextView go = new TextView(c);
        go.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        go.setText("버블 터뜨리러 가기");
        go.setPadding(0, Ui.dp(c, 8), 0, 0);
        digestList.addView(go);
        digestCard.setOnClickListener(v -> navigator.showDigest());
    }

    /** 맨 위 '나를 위한 추천' 3개. 추천이 바뀔 때만 다시 만든다 (가로 스크롤 위치 유지) */
    private void renderRecommendations() {
        StringBuilder key = new StringBuilder();
        for (com.example.myapplication.data.Recommendation r : vm.getInsights().recommendations()) {
            key.append(r.article().id()).append(Math.round(r.score() * 100)).append(r.matchedKeywords()).append('|');
        }
        if (key.toString().equals(recoKey)) return;
        recoKey = key.toString();
        recoBox.removeAllViews();
        View section = RecommendationViews.section(recoBox, vm, navigator, 3);
        recoBox.setVisibility(section == null ? View.GONE : View.VISIBLE);
        if (section != null) recoBox.addView(section);
    }

    /** 분야 필터 칩. 분야 목록이나 개수가 바뀔 때만 다시 만든다 */
    private void renderFilters(List<Article> articles) {
        Set<Category> categories = new TreeSet<>();
        for (Article a : articles) categories.add(a.category());
        if (filter != null && !categories.contains(filter)) filter = null;
        String key = categories.toString() + filter;
        if (key.equals(filterKey)) return;
        filterKey = key;

        filters.removeAllViews();
        Context c = filters.getContext();
        filters.addView(filterChip(c, "전체 분야", filter == null, () -> filter = null));
        for (Category cat : categories) {
            filters.addView(filterChip(c, cat.label, filter == cat, () -> filter = (filter == cat ? null : cat)));
        }
    }

    /** 언론사 칩 (여러 개 체크). 언론사 목록이 바뀔 때만 다시 만든다 */
    private void renderSources(List<Article> articles) {
        Set<String> sources = new TreeSet<>();
        for (Article a : articles) sources.add(a.source());
        selectedSources.retainAll(sources);
        String key = sources.toString() + selectedSources;
        if (key.equals(sourceKey)) return;
        sourceKey = key;

        sourceFilters.removeAllViews();
        Context c = sourceFilters.getContext();
        sourceFilters.addView(filterChip(c, "전체 언론사", selectedSources.isEmpty(), selectedSources::clear));
        for (String s : sources) {
            sourceFilters.addView(filterChip(c, s, selectedSources.contains(s), () -> {
                if (!selectedSources.remove(s)) selectedSources.add(s);
            }));
        }
    }

    private Chip filterChip(Context context, String text, boolean selected, Runnable onClick) {
        Chip chip = new Chip(context, null, com.google.android.material.R.attr.chipStyle);
        chip.setText(text);
        chip.setCheckable(true);
        chip.setChecked(selected);
        chip.setOnClickListener(v -> {
            onClick.run();
            render();
        });
        return chip;
    }

    // ───────────────────────── 어댑터 ─────────────────────────

    /** 맨 위 고정 머리말 하나만 보여주는 어댑터 */
    private static final class HeaderAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final View header;

        HeaderAdapter(View header) {
            this.header = header;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (header.getParent() instanceof ViewGroup p) p.removeView(header);
            return new RecyclerView.ViewHolder(header) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        }

        @Override
        public int getItemCount() {
            return 1;
        }

        @Override
        public int getItemViewType(int position) {
            return R.layout.item_feed_header;
        }
    }

    private static final DiffUtil.ItemCallback<FeedItem> DIFF = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(@NonNull FeedItem a, @NonNull FeedItem b) {
            return a.article().id().equals(b.article().id());
        }

        @Override
        public boolean areContentsTheSame(@NonNull FeedItem a, @NonNull FeedItem b) {
            return a.equals(b);
        }
    };

    private static final class ArticleAdapter extends ListAdapter<FeedItem, ArticleHolder> {
        private final Navigator navigator;

        ArticleAdapter(Navigator navigator) {
            super(DIFF);
            this.navigator = navigator;
        }

        @NonNull
        @Override
        public ArticleHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_article, parent, false);
            return new ArticleHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ArticleHolder holder, int position) {
            holder.bind(getItem(position), navigator);
        }

        @Override
        public int getItemViewType(int position) {
            return R.layout.item_article;
        }
    }

    private static final class ArticleHolder extends RecyclerView.ViewHolder {
        final View stripe;
        final TextView category, newBadge, time, title, summary, source, highlights;
        final View pen;

        ArticleHolder(View v) {
            super(v);
            stripe = v.findViewById(R.id.article_stripe);
            category = v.findViewById(R.id.article_category);
            newBadge = v.findViewById(R.id.article_new);
            time = v.findViewById(R.id.article_time);
            title = v.findViewById(R.id.article_title);
            summary = v.findViewById(R.id.article_summary);
            source = v.findViewById(R.id.article_source);
            highlights = v.findViewById(R.id.article_highlights);
            pen = v.findViewById(R.id.article_pen);
        }

        void bind(FeedItem item, Navigator navigator) {
            Article a = item.article();
            stripe.setBackgroundColor(a.category().color);
            Ui.bindCategoryTag(category, a.category());
            newBadge.setVisibility(item.isNew() ? View.VISIBLE : View.GONE);
            time.setText(Ui.timeAgo(a.publishedAt()));
            title.setText(a.title());
            summary.setVisibility(Texts.isBlank(a.summary()) ? View.GONE : View.VISIBLE);
            summary.setText(a.summary());
            source.setText(a.source());
            boolean hasHighlights = item.highlightCount() > 0;
            pen.setVisibility(hasHighlights ? View.VISIBLE : View.GONE);
            highlights.setVisibility(hasHighlights ? View.VISIBLE : View.GONE);
            highlights.setText("하이라이트 " + item.highlightCount());
            itemView.setOnClickListener(v -> navigator.openArticle(a.id()));
        }
    }
}
