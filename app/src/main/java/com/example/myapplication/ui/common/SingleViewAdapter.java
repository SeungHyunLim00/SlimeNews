package com.example.myapplication.ui.common;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/** 미리 만들어 둔 뷰 하나만 보여 준다. ConcatAdapter 앞에 붙이면 목록과 함께 스크롤되는 머리말이 된다. */
public class SingleViewAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private final View view;

    public SingleViewAdapter(View view) {
        this.view = view;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        // 목록이 ViewHolder를 새로 달라고 할 수도 있다. 뷰는 하나뿐이니 전에 붙은 곳에서 떼어 낸다.
        if (view.getParent() instanceof ViewGroup oldParent) {
            oldParent.removeView(view);
        }
        return new RecyclerView.ViewHolder(view) {
        };
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        // 내용은 뷰를 만든 쪽에서 바꾼다.
    }

    @Override
    public int getItemCount() {
        return 1;
    }
}
