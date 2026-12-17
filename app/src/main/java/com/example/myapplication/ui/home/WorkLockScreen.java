package com.example.myapplication.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.myapplication.R;
import com.example.myapplication.context.ContextEngine;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.data.Article;
import com.example.myapplication.viewmodel.InsightsViewModel;

import java.util.List;

/** 업무 중에 뉴스를 덮는 화면. 그동안 모인 토픽 수와 '휴식 시간' 버튼만 보여 준다. */
public class WorkLockScreen {

    private static final long SWAP_EVERY_MS = 4000;
    private static final long FADE_MS = 700;

    private final ViewGroup parent;
    private final InsightsViewModel insights;
    private final ContextStore contextStore;

    /** 잠겨 있지 않으면 null */
    @Nullable
    private View view;
    // 무엇을 기준으로 토픽을 셌는지. 세는 데 시간이 걸려서 둘 중 하나가 바뀌었을 때만 다시 센다.
    @Nullable
    private List<Article> countedArticles;
    private long countedFrom;

    public WorkLockScreen(ViewGroup parent, InsightsViewModel insights, ContextStore contextStore) {
        this.parent = parent;
        this.insights = insights;
        this.contextStore = contextStore;
    }

    /** @param loaded 저장된 기사를 읽었는지. 그 전에 세면 기사가 있어도 '없음'으로 나온다 */
    public void render(List<Article> articles, boolean loaded) {
        boolean locked = !contextStore.mode().newsOpen;
        if (!locked) {
            hide();
            return;
        }
        if (view == null) {
            show();
        }
        boolean changed = articles != countedArticles || contextStore.workStart() != countedFrom;
        if (loaded && changed) {
            countedArticles = articles;
            countedFrom = contextStore.workStart();
            countTopics(view);
        }
    }

    private void show() {
        view = LayoutInflater.from(parent.getContext()).inflate(R.layout.view_work_lock, parent, false);
        view.findViewById(R.id.lock_break).setOnClickListener(v -> ContextEngine.takeBreak(v.getContext()));
        parent.addView(view);
        swapSlimes(view, false);
    }

    private void hide() {
        if (view != null) {
            parent.removeView(view);
            view = null;
            countedArticles = null;
        }
    }

    /** 앱을 막 켰으면 형태소 분석기와 모델을 올리느라 몇 초 걸린다. 그동안은 레이아웃의 '확인 중'이 보인다. */
    private void countTopics(View target) {
        insights.countGatheredTopics(countedArticles, countedFrom, topics -> {
            TextView count = target.findViewById(R.id.lock_count);
            count.setText(topics > 0 ? "모인 토픽 " + topics + "개" : "모인 소식 없음");
        });
    }

    /** 일하는 슬라임과 기사 모으는 슬라임을 번갈아 보여 준다. 잠금이 풀리면 멈춘다. */
    private void swapSlimes(View target, boolean showWork) {
        target.postDelayed(() -> {
            if (view != target) {
                return;
            }
            fade(target.findViewById(R.id.lock_slime_work), showWork);
            fade(target.findViewById(R.id.lock_slime_compare), !showWork);
            swapSlimes(target, !showWork);
        }, SWAP_EVERY_MS);
    }

    private static void fade(View slime, boolean visible) {
        slime.animate().alpha(visible ? 1f : 0f).setDuration(FADE_MS).start();
    }
}
