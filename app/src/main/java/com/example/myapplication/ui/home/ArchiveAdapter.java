package com.example.myapplication.ui.home;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.ScrapWidgets;
import com.example.myapplication.ui.common.Ui;
import com.google.android.material.chip.ChipGroup;

import java.util.function.LongConsumer;

/**
 * 보관함 목록. 줄마다 생김새가 달라서 ViewHolder도 종류별로 있다.
 *
 * <p>레이아웃 id를 그대로 view type으로 쓴다. 종류 번호를 따로 정해 맞춰 두지 않아도 된다.
 */
class ArchiveAdapter extends ListAdapter<ArchiveRow, RecyclerView.ViewHolder> {

    private final Navigator navigator;
    private final LongConsumer onDeleteHighlight;

    /** @param onDeleteHighlight 지울 하이라이트의 id를 받는다 */
    ArchiveAdapter(Navigator navigator, LongConsumer onDeleteHighlight) {
        super(new RowDiff());
        this.navigator = navigator;
        this.onDeleteHighlight = onDeleteHighlight;
    }

    @Override
    public int getItemViewType(int position) {
        ArchiveRow row = getItem(position);
        if (row instanceof ArchiveRow.Scrap) {
            return R.layout.item_scrap_group;
        } else if (row instanceof ArchiveRow.Interests) {
            return R.layout.view_interest_card;
        } else if (row instanceof ArchiveRow.Heading) {
            return R.layout.item_archive_heading;
        }
        return R.layout.item_archive_empty;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(viewType, parent, false);
        if (viewType == R.layout.item_scrap_group) {
            return new ScrapViewHolder(view);
        } else if (viewType == R.layout.view_interest_card) {
            return new InterestsViewHolder(view);
        } else if (viewType == R.layout.item_archive_heading) {
            return new HeadingViewHolder(view);
        }
        return new RecyclerView.ViewHolder(view) {
        };
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ArchiveRow row = getItem(position);
        if (row instanceof ArchiveRow.Scrap scrap) {
            ((ScrapViewHolder) holder).bind(scrap, navigator, onDeleteHighlight);
        } else if (row instanceof ArchiveRow.Interests interests) {
            ((InterestsViewHolder) holder).bind(interests);
        } else if (row instanceof ArchiveRow.Heading heading) {
            ((HeadingViewHolder) holder).bind(heading);
        }
    }

    /** 기사 하나와 거기서 칠한 문장들 */
    private static class ScrapViewHolder extends RecyclerView.ViewHolder {

        private final View header;
        private final TextView category;
        private final TextView title;
        private final View delete;
        private final TextView meta;
        private final LinearLayout quotes;
        private final ViewGroup summary;

        ScrapViewHolder(@NonNull View itemView) {
            super(itemView);
            header = itemView.findViewById(R.id.group_header);
            category = itemView.findViewById(R.id.group_category);
            title = itemView.findViewById(R.id.group_title);
            delete = itemView.findViewById(R.id.group_delete);
            meta = itemView.findViewById(R.id.group_meta);
            quotes = itemView.findViewById(R.id.group_quotes);
            summary = itemView.findViewById(R.id.group_summary);
        }

        void bind(ArchiveRow.Scrap row, Navigator navigator, LongConsumer onDeleteHighlight) {
            Article article = row.group().article();
            Ui.bindCategoryTag(category, article.category());
            title.setText(article.title());
            meta.setText("하이라이트 " + row.group().highlights().size() + "개 · 최근 "
                    + Ui.timeAgo(row.group().latest()));
            header.setOnClickListener(v -> navigator.openArticle(article.id()));
            delete.setOnClickListener(v -> navigator.confirmRemoveBubble(article.id()));

            // 문장 수가 기사마다 달라서 비우고 다시 채운다. 한 기사에 칠한 문장은 몇 개 안 된다.
            quotes.removeAllViews();
            for (Highlight h : row.group().highlights()) {
                quotes.addView(ScrapWidgets.highlightRow(quotes, h, false,
                        () -> navigator.openReader(article.id(), h.id()),
                        () -> onDeleteHighlight.accept(h.id())));
            }
            summary.removeAllViews();
            summary.addView(ScrapWidgets.summaryBlock(summary, row.summary(), row.summarizing()));
        }
    }

    private static class InterestsViewHolder extends RecyclerView.ViewHolder {

        private final ChipGroup chips;

        InterestsViewHolder(@NonNull View itemView) {
            super(itemView);
            chips = itemView.findViewById(R.id.interest_keywords);
        }

        void bind(ArchiveRow.Interests row) {
            Context context = itemView.getContext();
            int container = Ui.themeColor(context, com.google.android.material.R.attr.colorSurface);
            int content = Ui.themeColor(context, com.google.android.material.R.attr.colorOnSurface);
            chips.removeAllViews();
            for (WeightedKeyword k : row.keywords()) {
                chips.addView(Ui.keywordChip(context, k.word(), k.weight(), container, content));
            }
        }
    }

    private static class HeadingViewHolder extends RecyclerView.ViewHolder {

        private final TextView text;
        private final View slime;

        HeadingViewHolder(@NonNull View itemView) {
            super(itemView);
            text = itemView.findViewById(R.id.heading_text);
            slime = itemView.findViewById(R.id.heading_slime);
        }

        void bind(ArchiveRow.Heading row) {
            text.setText(row.text());
            slime.setVisibility(row.slime() ? View.VISIBLE : View.GONE);
        }
    }

    private static class RowDiff extends DiffUtil.ItemCallback<ArchiveRow> {

        @Override
        public boolean areItemsTheSame(@NonNull ArchiveRow oldRow, @NonNull ArchiveRow newRow) {
            return oldRow.key().equals(newRow.key());
        }

        @Override
        public boolean areContentsTheSame(@NonNull ArchiveRow oldRow, @NonNull ArchiveRow newRow) {
            return oldRow.equals(newRow);
        }
    }
}
