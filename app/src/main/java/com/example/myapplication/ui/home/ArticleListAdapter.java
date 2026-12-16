package com.example.myapplication.ui.home;

import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;

import com.example.myapplication.ui.Navigator;

/**
 * 기사 카드 목록.
 *
 * <p>submitList에 새 목록을 통째로 넘기면 ListAdapter가 백그라운드에서 전 목록과 비교해 바뀐 카드만
 * 다시 그린다.
 */
class ArticleListAdapter extends ListAdapter<FeedItem, ArticleViewHolder> {

    private final Navigator navigator;

    ArticleListAdapter(Navigator navigator) {
        super(new FeedItemDiff());
        this.navigator = navigator;
    }

    @NonNull
    @Override
    public ArticleViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return ArticleViewHolder.create(parent);
    }

    @Override
    public void onBindViewHolder(@NonNull ArticleViewHolder holder, int position) {
        holder.bind(getItem(position), navigator);
    }

    private static class FeedItemDiff extends DiffUtil.ItemCallback<FeedItem> {

        @Override
        public boolean areItemsTheSame(@NonNull FeedItem oldItem, @NonNull FeedItem newItem) {
            return oldItem.article().id().equals(newItem.article().id());
        }

        @Override
        public boolean areContentsTheSame(@NonNull FeedItem oldItem, @NonNull FeedItem newItem) {
            return oldItem.equals(newItem); // record라서 모든 값을 비교한다
        }
    }
}
