package com.example.myapplication.ui.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.example.myapplication.R;
import com.example.myapplication.context.ContextEngine;
import com.example.myapplication.context.ContextMode;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Category;
import com.example.myapplication.data.refresh.RefreshState;
import com.example.myapplication.data.remote.NewsFeeds;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.RecommendationViews;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.ui.digest.DigestDialog;
import com.example.myapplication.util.Texts;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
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
    record FeedItem(Article article, boolean isNew, int highlightCount, @Nullable String interest) {
    }

    private final View root;
    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;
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

    public FeedTab(ViewGroup parent, ViewModelProvider models, Navigator navigator) {
        Context context = parent.getContext();
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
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
        digestCard.setOnClickListener(v -> navigator.showDigest());
        digestCard.setOnTouchListener(new SwipeRightToDismiss(contextStore::hideDigestCard));
        header.findViewById(R.id.feed_error_retry).setOnClickListener(v -> news.refreshNow());

        // LIVE 점 깜빡임
        ObjectAnimator blink = ObjectAnimator.ofFloat(header.findViewById(R.id.live_dot), View.ALPHA, 0.25f, 1f);
        blink.setDuration(800);
        blink.setRepeatMode(ValueAnimator.REVERSE);
        blink.setRepeatCount(ValueAnimator.INFINITE);
        blink.start();

        articleAdapter = new ArticleAdapter(navigator);
        list.setAdapter(new ConcatAdapter(new HeaderAdapter(header), articleAdapter));

        refreshLayout.setOnRefreshListener(() -> news.refreshNow());
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        // 다른 앱에서 공유로 직접 가져온 글은 최신 뉴스에 넣지 않는다 (보관함·버블 지도에만)
        List<Article> articles = new ArrayList<>();
        for (Article a : news.getArticles()) {
            if (a.url().isEmpty() || NewsFeeds.isFeedSource(a.source())) articles.add(a);
        }
        RefreshState state = news.getRefreshState();
        refreshLayout.setRefreshing(state.isLoading() && state.byUser());

        errorCard.setVisibility(state.isError() ? View.VISIBLE : View.GONE);
        errorText.setText(state.error());

        renderContext();
        renderFilters(articles);
        renderSources(articles);
        renderRecommendations();

        Map<String, Integer> counts = scraps.highlightCounts();
        // 내 관심 키워드(최대 8개, 소문자 → 보여 줄 단어). 기사 키워드와 정확히 같을 때만 표시한다
        Map<String, String> interests = new java.util.HashMap<>();
        for (com.example.myapplication.data.WeightedKeyword k : insights.getInsights().interestKeywords()) {
            interests.put(k.word().toLowerCase(java.util.Locale.ROOT), k.word());
        }
        List<FeedItem> items = new ArrayList<>();
        for (Article a : articles) { // DB 가 최신순으로 정렬해 준다
            if (filter != null && a.category() != filter) continue;
            if (!selectedSources.isEmpty() && !selectedSources.contains(a.source())) continue;
            Integer c = counts.get(a.id());
            String interest = null;
            for (String kw : a.keywords()) {
                interest = interests.get(kw.toLowerCase(java.util.Locale.ROOT));
                if (interest != null) break;
            }
            items.add(new FeedItem(a, news.isNew(a), c == null ? 0 : c, interest));
        }
        articleAdapter.submitList(items);
    }

    /**
     * 지금 세션 한 줄 (휴식 중이면 '다시 업무로' 버튼) + 모은 소식 한 줄 카드.
     * 팝업을 ✕ 로 닫아도 카드는 남고(누르면 팝업 다시 열기), 오른쪽으로 밀거나 버블을 다 터뜨리면 사라진다.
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

        int left = DigestDialog.unpoppedCount(news, contextStore);
        boolean show = left > 0 && !contextStore.isDigestCardHidden();
        String key = show ? contextStore.sessionKey() + "/" + left : "";
        if (key.equals(digestKey)) return;
        digestKey = key;
        digestList.removeAllViews();
        digestCard.animate().cancel();
        digestCard.setTranslationX(0f); // 밀다 만 카드를 제자리로
        digestCard.setAlpha(1f);
        digestCard.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        Context c = digestList.getContext();
        LinearLayout row = new LinearLayout(c);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        android.widget.ImageView slime = new android.widget.ImageView(c);
        slime.setImageResource(mode == ContextMode.COMMUTE_IN ? R.drawable.slime_sleep
                : mode == ContextMode.BREAK ? R.drawable.slime_lunch : R.drawable.slime_happy);
        slime.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 30));
        slp.setMarginEnd(Ui.dp(c, 8));
        row.addView(slime, slp);
        TextView title = new TextView(c);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setText(mode.digestTitle() + "  ·  토픽 " + left + "개");
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView hint = new TextView(c);
        hint.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelSmall);
        hint.setAlpha(0.6f);
        hint.setText("밀어서 지우기 →");
        row.addView(hint);
        digestList.addView(row);
    }

    /**
     * 카드를 오른쪽으로 밀면 따라오다가, 너비의 35% 넘게(또는 빠르게) 밀고 놓으면 밖으로 나가며 지워진다.
     * 가로로 밀기 시작하면 목록이 위아래로 스크롤되지 않게 막고, 살짝 누른 건 그대로 클릭으로 둔다.
     */
    private static final class SwipeRightToDismiss implements View.OnTouchListener {
        private final Runnable onDismiss;
        private float downX, downY;
        private boolean dragging;
        @Nullable
        private VelocityTracker velocity;

        SwipeRightToDismiss(Runnable onDismiss) {
            this.onDismiss = onDismiss;
        }

        @SuppressLint("ClickableViewAccessibility") // 클릭은 살짝 눌렀을 때 View 가 직접 처리한다
        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    dragging = false;
                    v.animate().cancel();
                    if (velocity != null) velocity.recycle();
                    velocity = VelocityTracker.obtain();
                    velocity.addMovement(e);
                    return false; // 눌림 표시·클릭은 View 가 그대로
                case MotionEvent.ACTION_MOVE: {
                    if (velocity != null) velocity.addMovement(e);
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    int slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
                    if (!dragging && dx > slop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true;
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        v.setPressed(false);
                        v.cancelLongPress();
                    }
                    if (!dragging) return false;
                    float tx = Math.max(0f, dx);
                    v.setTranslationX(tx);
                    v.setAlpha(1f - 0.7f * Math.min(1f, tx / Math.max(1, v.getWidth())));
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!dragging) return false;
                    dragging = false;
                    float vx = 0f;
                    if (velocity != null) {
                        velocity.addMovement(e);
                        velocity.computeCurrentVelocity(1000);
                        vx = velocity.getXVelocity();
                        velocity.recycle();
                        velocity = null;
                    }
                    float tx = v.getTranslationX();
                    float flingSpeed = 1000f * v.getResources().getDisplayMetrics().density;
                    boolean gone = e.getActionMasked() == MotionEvent.ACTION_UP
                            && (tx > v.getWidth() * 0.35f || (vx > flingSpeed && tx > 0f));
                    if (gone) {
                        v.animate().translationX(v.getWidth()).alpha(0f).setDuration(180)
                                .withEndAction(onDismiss).start();
                    } else {
                        v.animate().translationX(0f).alpha(1f).setDuration(180).start();
                    }
                    return true;
                }
                default:
                    return false;
            }
        }
    }

    /** 맨 위 '나를 위한 추천' 3개. 추천이 바뀔 때만 다시 만든다 (가로 스크롤 위치 유지) */
    private void renderRecommendations() {
        StringBuilder key = new StringBuilder();
        for (com.example.myapplication.data.Recommendation r : insights.getInsights().recommendations()) {
            key.append(r.article().id()).append(Math.round(r.score() * 100)).append(r.matchedKeywords()).append('|');
        }
        if (key.toString().equals(recoKey)) return;
        recoKey = key.toString();
        recoBox.removeAllViews();
        View section = RecommendationViews.section(recoBox, insights.getInsights(), navigator, 3);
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
        final TextView category, newBadge, interest, time, title, summary, source, highlights;
        final View pen;

        ArticleHolder(View v) {
            super(v);
            stripe = v.findViewById(R.id.article_stripe);
            category = v.findViewById(R.id.article_category);
            newBadge = v.findViewById(R.id.article_new);
            interest = v.findViewById(R.id.article_interest);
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
            interest.setVisibility(item.interest() != null ? View.VISIBLE : View.GONE);
            interest.setText(item.interest() != null ? "# " + item.interest() : "");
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
