package com.example.myapplication.ui.home;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.myapplication.R;
import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapGroup;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.ScrapWidgets;
import com.example.myapplication.ui.common.ShareSheet;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.viewmodel.BackupViewModel;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * '보관함' 탭: 검색, 관심 키워드, 최근 메모와 스크랩.
 * 스크랩 카드가 많아질 수 있으므로 RecyclerView(ListAdapter)로 그린다:
 * 화면에 보이는 카드만 만들어 재사용하고, DiffUtil 이 바뀐 카드만 다시 그린다.
 */
public class ArchiveTab {

    private final Activity activity;
    private final View root;
    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;
    private final BackupViewModel backup;
    private final TextView sub;
    private final TextView aiStatus;
    private final View searchBox;
    private final MaterialButton export;
    private final ArchiveAdapter adapter;
    /** 검색어 (소문자, 비어 있으면 전체) */
    private String query = "";

    public ArchiveTab(Activity activity, ViewGroup parent, ViewModelProvider models, Navigator navigator) {
        this.activity = activity;
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
        backup = models.get(BackupViewModel.class);
        Context context = parent.getContext();
        root = LayoutInflater.from(context).inflate(R.layout.tab_archive, parent, false);
        sub = root.findViewById(R.id.archive_sub);
        aiStatus = root.findViewById(R.id.archive_ai);
        searchBox = root.findViewById(R.id.archive_search_box);
        export = root.findViewById(R.id.archive_export);
        export.setOnClickListener(v -> showExportMenu());
        RecyclerView list = root.findViewById(R.id.archive_list);
        list.setLayoutManager(new LinearLayoutManager(context));
        adapter = new ArchiveAdapter(scraps, navigator);
        list.setAdapter(adapter);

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
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
    }

    public View getRoot() {
        return root;
    }

    /** 노션 앱에 파일을 공유하면 첨부파일로 붙으므로, 페이지로 넣으려면 노션 API 로 보낸다 */
    private void showExportMenu() {
        PopupMenu menu = new PopupMenu(activity, export);
        menu.getMenu().add(0, 1, 0, ".md 파일로 공유");
        menu.getMenu().add(0, 2, 1, "노션에 페이지로 저장");
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) export();
            else if (new BackupStore(activity).hasNotion()) saveToNotion();
            else NotionConnectDialog.show(activity, backup, this::saveToNotion);
            return true;
        });
        menu.show();
    }

    private void saveToNotion() {
        export.setEnabled(false);
        Toast.makeText(activity, "노션에 저장하는 중이에요…", Toast.LENGTH_SHORT).show();
        backup.backupNow(false, true, message -> {
            export.setEnabled(true);
            if (root.isAttachedToWindow()) Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        });
    }

    /** 보관함 전체(검색 중이어도)를 .md 파일로 만들어 공유 시트를 띄운다 */
    private void export() {
        export.setEnabled(false); // 만드는 동안 두 번 누르지 않게
        backup.exportArchive(file -> {
            export.setEnabled(true);
            if (!root.isAttachedToWindow()) return; // 그사이 화면이 다시 만들어졌음
            if (file == null) {
                Toast.makeText(root.getContext(), "파일을 만들지 못했어요. 저장 공간을 확인해 주세요.", Toast.LENGTH_LONG).show();
            } else {
                ShareSheet.markdownFile(root.getContext(), file);
            }
        });
    }

    // ── 목록 한 줄의 종류. record 라서 내용이 같으면 equals 가 true → DiffUtil 이 바뀐 줄만 다시 그린다 ──

    private interface Row {
        String key();

        /** 모든 줄은 record 라서 내용 비교 equals 가 자동으로 만들어진다 (DiffUtil 이 쓴다) */
        @Override
        boolean equals(Object other);
    }

    private record EmptyRow() implements Row {
        public String key() {
            return "empty";
        }
    }

    private record InterestRow(List<WeightedKeyword> keywords) implements Row {
        public String key() {
            return "interest";
        }
    }

    private record HeadingRow(String text) implements Row {
        public String key() {
            return "heading";
        }
    }

    private record GroupRow(ScrapGroup group, @Nullable ScrapSummary summary, boolean summarizing) implements Row {
        public String key() {
            return "group:" + group.article().id();
        }
    }

    public void render() {
        List<ScrapGroup> groups = ScrapGroup.of(scraps.getHighlights(), news::article);

        sub.setText("기사 " + groups.size() + "개 · 하이라이트 " + scraps.getHighlights().size() + "개");
        searchBox.setVisibility(groups.isEmpty() ? View.GONE : View.VISIBLE);
        export.setVisibility(groups.isEmpty() ? View.GONE : View.VISIBLE);
        // 어떤 기기 안 AI 가 요약·키워드를 만드는지 (사용자가 칠한 문장만 넣는다)
        com.example.myapplication.ai.AiEngineState ai = insights.getAiEngineState();
        aiStatus.setText("요약: " + ai.label + " — " + ai.description + "\n" + insights.getSemanticStatus().label);

        List<Row> rows = new ArrayList<>();
        if (groups.isEmpty()) {
            rows.add(new EmptyRow());
        } else {
            // 검색 중에는 관심 키워드 카드는 숨기고 결과만
            if (query.isEmpty()) rows.add(new InterestRow(insights.getInsights().interestKeywords()));
            List<GroupRow> shown = new ArrayList<>();
            for (ScrapGroup g : groups) {
                if (matches(g)) {
                    String id = g.article().id();
                    shown.add(new GroupRow(g, insights.summaryOf(id), insights.isSummarizing(id)));
                }
            }
            rows.add(new HeadingRow(query.isEmpty() ? "최근 메모와 스크랩" : "검색 결과 " + shown.size() + "개"));
            rows.addAll(shown);
        }
        adapter.submitList(rows);
    }

    /** 검색: 기사 제목·칠한 문장·요약 키워드 중 하나라도 검색어를 담고 있으면 */
    private boolean matches(ScrapGroup g) {
        if (query.isEmpty()) return true;
        if (g.article().title().toLowerCase(Locale.ROOT).contains(query)) return true;
        for (Highlight h : g.highlights()) {
            if (h.text().toLowerCase(Locale.ROOT).contains(query)) return true;
        }
        ScrapSummary s = insights.summaryOf(g.article().id());
        if (s != null) {
            for (WeightedKeyword k : s.keywords()) {
                if (k.word().toLowerCase(Locale.ROOT).contains(query)) return true;
            }
        }
        return false;
    }

    // ───────────────────────── 어댑터 ─────────────────────────

    private static final int TYPE_EMPTY = 0;
    private static final int TYPE_INTEREST = 1;
    private static final int TYPE_HEADING = 2;
    private static final int TYPE_GROUP = 3;

    private static final DiffUtil.ItemCallback<Row> DIFF = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(@NonNull Row a, @NonNull Row b) {
            return a.key().equals(b.key());
        }

        @Override
        public boolean areContentsTheSame(@NonNull Row a, @NonNull Row b) {
            return a.equals(b);
        }
    };

    private static final class ArchiveAdapter extends ListAdapter<Row, RecyclerView.ViewHolder> {
        private final ScrapViewModel scraps;
        private final Navigator navigator;

        ArchiveAdapter(ScrapViewModel scraps, Navigator navigator) {
            super(DIFF);
            this.scraps = scraps;
            this.navigator = navigator;
        }

        @Override
        public int getItemViewType(int position) {
            Row r = getItem(position);
            if (r instanceof GroupRow) return TYPE_GROUP;
            if (r instanceof HeadingRow) return TYPE_HEADING;
            if (r instanceof InterestRow) return TYPE_INTEREST;
            return TYPE_EMPTY;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context c = parent.getContext();
            LayoutInflater inflater = LayoutInflater.from(c);
            View v = switch (viewType) {
                case TYPE_GROUP -> inflater.inflate(R.layout.item_scrap_group, parent, false);
                case TYPE_INTEREST -> inflater.inflate(R.layout.view_interest_card, parent, false);
                case TYPE_HEADING -> heading(c);
                default -> emptyView(c);
            };
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(c, viewType == TYPE_HEADING ? 18 : 14);
            v.setLayoutParams(lp);
            return new RecyclerView.ViewHolder(v) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Row r = getItem(position);
            View v = holder.itemView;
            if (r instanceof GroupRow g) bindGroup(v, g);
            else if (r instanceof InterestRow i) bindInterest(v, i.keywords());
            else if (r instanceof HeadingRow h) ((TextView) v).setText(h.text());
        }

        private void bindGroup(View card, GroupRow row) {
            Article article = row.group().article();
            Ui.bindCategoryTag(card.findViewById(R.id.group_category), article.category());
            ((TextView) card.findViewById(R.id.group_title)).setText(article.title());
            card.findViewById(R.id.group_header).setOnClickListener(x -> navigator.openArticle(article.id()));
            card.findViewById(R.id.group_delete).setOnClickListener(x -> navigator.confirmRemoveBubble(article.id()));
            ((TextView) card.findViewById(R.id.group_meta)).setText(
                    "하이라이트 " + row.group().highlights().size() + "개 · 최근 " + Ui.timeAgo(row.group().latest()));

            // 재사용된 카드이므로 안쪽 문장 줄은 비우고 다시 채운다 (한 기사의 문장 수는 많지 않다)
            LinearLayout quotes = card.findViewById(R.id.group_quotes);
            quotes.removeAllViews();
            for (Highlight h : row.group().highlights()) {
                quotes.addView(ScrapWidgets.highlightRow(quotes, h, false,
                        () -> navigator.openReader(article.id(), h.id()),
                        () -> scraps.removeHighlight(h.id())));
            }
            ViewGroup summary = card.findViewById(R.id.group_summary);
            summary.removeAllViews();
            summary.addView(ScrapWidgets.summaryBlock(summary, row.summary(), row.summarizing()));
        }

        private static void bindInterest(View card, List<WeightedKeyword> keywords) {
            Context c = card.getContext();
            ChipGroup chips = card.findViewById(R.id.interest_keywords);
            chips.removeAllViews();
            int surface = Ui.themeColor(c, com.google.android.material.R.attr.colorSurface);
            int onSurface = Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurface);
            for (WeightedKeyword k : keywords) {
                chips.addView(Ui.keywordChip(c, k.word(), k.weight(), surface, onSurface));
            }
        }

        private static TextView heading(Context c) {
            TextView t = new TextView(c);
            t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
            t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
            return t;
        }

        private static View emptyView(Context c) {
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(0, Ui.dp(c, 48), 0, Ui.dp(c, 48));
            ImageView icon = new ImageView(c);
            icon.setImageResource(R.drawable.slime_thinking);
            box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 180), Ui.dp(c, 128)));
            TextView msg = new TextView(c);
            msg.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            msg.setTextColor(Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurfaceVariant));
            msg.setText("아직 하이라이트가 없어요\n기사를 읽다가 마음에 드는 문장에 밑줄을 그어 보세요");
            msg.setGravity(Gravity.CENTER);
            msg.setPadding(0, Ui.dp(c, 12), 0, 0);
            box.addView(msg);
            return box;
        }
    }
}
