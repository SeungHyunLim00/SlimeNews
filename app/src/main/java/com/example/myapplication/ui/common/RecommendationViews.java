package com.example.myapplication.ui.common;

import android.content.Context;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.myapplication.R;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.NewsViewModel;
import com.example.myapplication.data.Recommendation;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.util.Texts;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;

/**
 * '나를 위한 추천' 영역 (보관함·리스트 탭에서 같이 사용).
 * 카드마다 "내 관심사 몇 % 일치"와 "왜 추천했는지(내가 밑줄 친 키워드와 그 기사)"를 보여줘
 * 내 하이라이트에서 나온 추천이라는 게 드러나게 한다.
 */
public final class RecommendationViews {
    private RecommendationViews() {
    }

    /** 제목 + 설명 + 가로로 넘기는 추천 카드들. 추천이 없으면 null */
    public static View section(ViewGroup parent, NewsViewModel vm, Navigator navigator, int limit) {
        Insights insights = vm.getInsights();
        List<Recommendation> recs = insights.recommendations();
        if (recs.isEmpty()) return null;
        Context c = parent.getContext();

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(c);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setText("✨ 나를 위한 추천");
        box.addView(title);

        // "내가 밑줄 친 #금리 #반도체 #환율 와 같은 이야기를 골랐어요"
        StringBuilder tags = new StringBuilder();
        List<WeightedKeyword> interests = insights.interestKeywords();
        for (int i = 0; i < Math.min(3, interests.size()); i++) {
            tags.append('#').append(interests.get(i).word()).append(' ');
        }
        TextView sub = new TextView(c);
        sub.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        sub.setTextColor(Ui.themeColor(c, com.google.android.material.R.attr.colorOnSurfaceVariant));
        sub.setText("내가 밑줄 친 " + tags + "이야기와 이어지는 기사를 골랐어요");
        sub.setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 8));
        box.addView(sub);

        HorizontalScrollView scroller = new HorizontalScrollView(c);
        scroller.setTag("reco");
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        scroller.addView(row);
        float total = insights.interestTotalWeight();
        for (int i = 0; i < Math.min(limit, recs.size()); i++) {
            row.addView(card(row, recs.get(i), total, vm, navigator));
        }
        box.addView(scroller);
        return box;
    }

    private static View card(ViewGroup parent, Recommendation r, float totalWeight, NewsViewModel vm,
                             Navigator navigator) {
        Context c = parent.getContext();
        View card = LayoutInflater.from(c).inflate(R.layout.item_recommendation, parent, false);
        Article a = r.article();
        int percent = Math.round(100 * Math.max(0f, Math.min(1f, r.score() / Math.max(totalWeight, 0.0001f))));

        TextView match = card.findViewById(R.id.reco_match);
        match.setText("★ 내 관심사 " + percent + "% 일치");
        match.setBackground(Ui.rounded(
                Ui.themeColor(c, com.google.android.material.R.attr.colorPrimaryContainer), Ui.dp(c, 100)));

        Ui.bindCategoryTag(card.findViewById(R.id.reco_category), a.category());
        ((TextView) card.findViewById(R.id.reco_title)).setText(a.title());
        ((TextView) card.findViewById(R.id.reco_reason)).setText(reason(r, vm));

        ChipGroup chips = card.findViewById(R.id.reco_keywords);
        int container = Ui.themeColor(c, com.google.android.material.R.attr.colorPrimaryContainer);
        int content = Ui.themeColor(c, com.google.android.material.R.attr.colorOnPrimaryContainer);
        for (int i = 0; i < Math.min(3, r.matchedKeywords().size()); i++) {
            chips.addView(Ui.keywordChip(c, r.matchedKeywords().get(i), 1f, container, content));
        }
        card.setOnClickListener(v -> navigator.openArticle(a.id()));
        return card;
    }

    /** 왜 추천했는지: 일치한 키워드를 내가 어느 기사에서 밑줄 쳤는지 찾아 알려준다 */
    static String reason(Recommendation r, NewsViewModel vm) {
        List<Highlight> recentFirst = new ArrayList<>(vm.getHighlights());
        java.util.Collections.reverse(recentFirst); // 최근에 칠한 것부터
        for (String k : r.matchedKeywords()) {
            for (Highlight h : recentFirst) {
                if (!Texts.containsIgnoreCase(h.text(), k)) continue;
                Article src = vm.article(h.articleId());
                if (src == null) continue;
                return "내가 밑줄 친 ‘" + k + "’ · 「" + Texts.take(src.title(), 18)
                        + (src.title().length() > 18 ? "…" : "") + "」";
            }
        }
        return r.matchedKeywords().isEmpty() ? "내 관심사와 비슷한 주제"
                : "내 관심 키워드 ‘" + r.matchedKeywords().get(0) + "’와 같은 주제";
    }
}
