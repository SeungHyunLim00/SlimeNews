package com.example.myapplication.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.util.Texts;

/** 기사 카드 한 장 */
class ArticleViewHolder extends RecyclerView.ViewHolder {

    private final View stripe;
    private final TextView category;
    private final View newBadge;
    private final TextView interest;
    private final TextView time;
    private final TextView title;
    private final TextView summary;
    private final TextView source;
    private final View pen;
    private final TextView highlights;

    private ArticleViewHolder(@NonNull View itemView) {
        super(itemView);
        stripe = itemView.findViewById(R.id.article_stripe);
        category = itemView.findViewById(R.id.article_category);
        newBadge = itemView.findViewById(R.id.article_new);
        interest = itemView.findViewById(R.id.article_interest);
        time = itemView.findViewById(R.id.article_time);
        title = itemView.findViewById(R.id.article_title);
        summary = itemView.findViewById(R.id.article_summary);
        source = itemView.findViewById(R.id.article_source);
        pen = itemView.findViewById(R.id.article_pen);
        highlights = itemView.findViewById(R.id.article_highlights);
    }

    static ArticleViewHolder create(ViewGroup parent) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_article, parent, false);
        return new ArticleViewHolder(view);
    }

    /** 카드는 재사용된다. 조건에 따라 보이는 것은 안 보일 때도 꼭 다시 정해야 앞 기사의 표시가 남지 않는다. */
    void bind(FeedItem item, Navigator navigator) {
        Article article = item.article();
        stripe.setBackgroundColor(article.category().color);
        Ui.bindCategoryTag(category, article.category());
        time.setText(Ui.timeAgo(article.publishedAt()));
        title.setText(article.title());
        source.setText(article.source());

        newBadge.setVisibility(visibleIf(item.isNew()));
        interest.setVisibility(visibleIf(item.interest() != null));
        interest.setText(item.interest() == null ? "" : "# " + item.interest());
        summary.setVisibility(visibleIf(!Texts.isBlank(article.summary())));
        summary.setText(article.summary());

        int visibility = visibleIf(item.highlightCount() > 0);
        pen.setVisibility(visibility);
        highlights.setVisibility(visibility);
        highlights.setText("하이라이트 " + item.highlightCount());

        itemView.setOnClickListener(v -> navigator.openArticle(article.id()));
    }

    private static int visibleIf(boolean visible) {
        return visible ? View.VISIBLE : View.GONE;
    }
}
