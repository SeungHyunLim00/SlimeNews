package com.example.myapplication.ui.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.NewsViewModel;
import com.example.myapplication.data.Recommendation;
import com.example.myapplication.ui.Navigator;
import com.google.android.material.chip.ChipGroup;

import java.util.List;

/**
 * '나를 위한 추천' 영역 (리스트 탭 맨 위).
 * 제목 줄을 누르면 접고 펼 수 있다 (상태는 SharedPreferences 에 기억).
 * 카드에는 분야·제목과 내 관심 키워드 태그만 보여 준다.
 */
public final class RecommendationViews {
    private RecommendationViews() {
    }

    private static final String PREFS = "ui";
    private static final String KEY_COLLAPSED = "reco_collapsed";

    /** 제목(누르면 접기/펼치기) + 가로로 넘기는 추천 카드들. 추천이 없으면 null */
    public static View section(ViewGroup parent, NewsViewModel vm, Navigator navigator, int limit) {
        Insights insights = vm.getInsights();
        List<Recommendation> recs = insights.recommendations();
        if (recs.isEmpty()) return null;
        Context c = parent.getContext();
        SharedPreferences prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(c);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(c);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setText("나를 위한 추천");
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView toggle = new TextView(c);
        toggle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        toggle.setTextColor(Ui.themeColor(c, androidx.appcompat.R.attr.colorPrimary));
        titleRow.addView(toggle);
        titleRow.setPadding(0, 0, 0, Ui.dp(c, 8));
        box.addView(titleRow);

        HorizontalScrollView scroller = new HorizontalScrollView(c);
        scroller.setTag("reco");
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        scroller.addView(row);
        for (int i = 0; i < Math.min(limit, recs.size()); i++) {
            row.addView(card(row, recs.get(i), navigator));
        }
        box.addView(scroller);

        // 접기 / 펼치기 (다음에 열어도 기억)
        boolean[] collapsed = {prefs.getBoolean(KEY_COLLAPSED, false)};
        Runnable apply = () -> {
            scroller.setVisibility(collapsed[0] ? View.GONE : View.VISIBLE);
            toggle.setText(collapsed[0] ? "펼치기" : "접기");
        };
        apply.run();
        titleRow.setOnClickListener(v -> {
            collapsed[0] = !collapsed[0];
            prefs.edit().putBoolean(KEY_COLLAPSED, collapsed[0]).apply();
            apply.run();
        });

        // 손가락 든 슬라임이 가끔(3분마다) 오른쪽 벽에서 반쯤 빼꼼 나왔다 들어간다
        android.widget.FrameLayout outer = new android.widget.FrameLayout(c);
        outer.addView(box);
        android.widget.ImageView slime = new android.widget.ImageView(c);
        slime.setImageResource(R.drawable.slime_recommend_side);
        slime.setContentDescription("추천 슬라임");
        android.widget.FrameLayout.LayoutParams slp = new android.widget.FrameLayout.LayoutParams(
                Ui.dp(c, 76), Ui.dp(c, 76), Gravity.END | Gravity.BOTTOM);
        slp.bottomMargin = Ui.dp(c, 4);
        outer.addView(slime, slp);
        slime.setVisibility(View.INVISIBLE);
        // 누르면 말랑하게 눌렸다가 튕긴다
        slime.setOnClickListener(v -> v.animate().scaleX(1.15f).scaleY(0.88f).setDuration(120)
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start()).start());
        Runnable peek = new Runnable() {
            @Override
            public void run() {
                if (!outer.isAttachedToWindow()) return; // 화면에서 사라지면 멈춤
                if (outer.isShown()) peekOnce(slime);
                outer.postDelayed(this, PEEK_EVERY_MS);
            }
        };
        outer.postDelayed(peek, FIRST_PEEK_MS);
        return outer;
    }

    private static final long FIRST_PEEK_MS = 3_000L;
    private static final long PEEK_EVERY_MS = 3 * 60_000L;

    /**
     * 오른쪽 벽 뒤에서 몸을 반쯤 내밀었다(옆으로 누운 슬라임), 살짝 들어갔다 나왔다 하고, 잠시 뒤 다시 숨는다.
     * (슬라임 그림은 반시계로 90도 돌려 바닥이 오른쪽 벽에 붙어 있다)
     */
    private static void peekOnce(View slime) {
        float w = slime.getWidth() > 0 ? slime.getWidth() : 200f;
        float hidden = w * 1.05f;   // 벽 뒤로 완전히 숨음
        float peek = w * 0.42f;     // 반쯤(58%) 내밈
        float shy = w * 0.55f;      // 살짝 들어감
        slime.animate().cancel();
        slime.setTranslationX(hidden);
        slime.setVisibility(View.VISIBLE);
        slime.animate().translationX(peek).setStartDelay(0).setDuration(560)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f))
                .withEndAction(() -> bob(slime, peek, shy, hidden, 2))
                .start();
    }

    /** 살짝 들어갔다 나오기를 times 번 하고 숨는다 */
    private static void bob(View slime, float peek, float shy, float hidden, int times) {
        if (times <= 0) {
            slime.animate().translationX(hidden).setStartDelay(1800).setDuration(420)
                    .setInterpolator(new android.view.animation.AnticipateInterpolator(1.1f))
                    .withEndAction(() -> slime.setVisibility(View.INVISIBLE))
                    .start();
            return;
        }
        slime.animate().translationX(shy).setStartDelay(700).setDuration(260)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> slime.animate().translationX(peek).setStartDelay(150).setDuration(320)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2f))
                        .withEndAction(() -> bob(slime, peek, shy, hidden, times - 1))
                        .start())
                .start();
    }

    private static View card(ViewGroup parent, Recommendation r, Navigator navigator) {
        Context c = parent.getContext();
        View card = LayoutInflater.from(c).inflate(R.layout.item_recommendation, parent, false);
        Article a = r.article();

        Ui.bindCategoryTag(card.findViewById(R.id.reco_category), a.category());
        ((TextView) card.findViewById(R.id.reco_title)).setText(a.title());

        ChipGroup chips = card.findViewById(R.id.reco_keywords);
        int container = Ui.themeColor(c, com.google.android.material.R.attr.colorPrimaryContainer);
        int content = Ui.themeColor(c, com.google.android.material.R.attr.colorOnPrimaryContainer);
        for (int i = 0; i < Math.min(3, r.matchedKeywords().size()); i++) {
            chips.addView(Ui.keywordChip(c, r.matchedKeywords().get(i), 1f, container, content));
        }
        card.setOnClickListener(v -> navigator.openArticle(a.id()));
        return card;
    }
}
