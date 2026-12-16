package com.example.myapplication.ui.common;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.TextViewCompat;

import com.example.myapplication.R;
import com.example.myapplication.data.Category;

/** 여러 화면에서 같이 쓰는 작은 도우미 (dp 변환, 색, 분야 태그, 키워드 칩 등) */
public final class Ui {
    private Ui() {
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** 테마 색 읽기 (예: com.google.android.material.R.attr.colorPrimary) */
    public static int themeColor(Context context, @AttrRes int attr) {
        TypedArray a = context.obtainStyledAttributes(new int[]{attr});
        try {
            return a.getColor(0, 0xFF000000);
        } finally {
            a.recycle();
        }
    }

    /** 누르면 물결이 퍼지는 투명한 배경의 리소스 id */
    @DrawableRes
    public static int selectableBackground(Context context) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(androidx.appcompat.R.attr.selectableItemBackground, value, true);
        return value.resourceId;
    }

    public static int withAlpha(int color, float alpha) {
        return ColorUtils.setAlphaComponent(color, Math.round(255 * Math.max(0f, Math.min(1f, alpha))));
    }

    public static String timeAgo(long epochMillis) {
        long min = Math.max(0, System.currentTimeMillis() - epochMillis) / 60_000;
        if (min < 1) return "방금 전";
        if (min < 60) return min + "분 전";
        if (min < 60 * 24) return (min / 60) + "시간 전";
        return (min / (60 * 24)) + "일 전";
    }

    /** 동그라미 (점) 모양 그림 */
    public static GradientDrawable circle(int color, int sizePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        d.setSize(sizePx, sizePx);
        d.setBounds(0, 0, sizePx, sizePx);
        return d;
    }

    /** 둥근 사각형 배경 */
    public static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    /**
     * "● 경제"처럼 색 점 + 분야 이름이 든 알약.
     *
     * <p>점은 지도의 슬라임과 같은 색이라 범례로도 쓴다. 글자까지 그 색으로 쓰면 주황처럼 밝은 색은 읽기
     * 어려워서, 밝은 화면에서는 어둡게, 어두운 화면에서는 밝게 섞는다.
     */
    public static void bindCategoryTag(TextView view, Category category) {
        Context c = view.getContext();
        TextViewCompat.setTextAppearance(view, R.style.TextAppearance_SlimeNews_LabelMedium);
        view.setText(category.label);
        view.setTextColor(ColorUtils.blendARGB(category.color, isNight(c) ? Color.WHITE : Color.BLACK, 0.4f));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setCompoundDrawablesRelative(circle(category.color, dp(c, 7)), null, null, null);
        view.setCompoundDrawablePadding(dp(c, 5));
        view.setBackground(rounded(withAlpha(category.color, 0.14f), dp(c, 100)));
        view.setPadding(dp(c, 9), dp(c, 3), dp(c, 10), dp(c, 3));
    }

    public static TextView categoryTag(Context context, Category category) {
        TextView view = new TextView(context);
        bindCategoryTag(view, category);
        return view;
    }

    /** "키워드" 알약 모양 칩 (# 없이). emphasis(0~1)가 클수록 진하고 굵게 */
    public static TextView keywordChip(Context context, String word, float emphasis, int container, int content) {
        TextView view = new TextView(context);
        TextViewCompat.setTextAppearance(view, R.style.TextAppearance_SlimeNews_LabelMedium);
        view.setText(word);
        view.setTextColor(content);
        float e = Math.max(0f, Math.min(1f, emphasis));
        view.setTypeface(e > 0.6f ? Typeface.DEFAULT_BOLD : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setBackground(rounded(withAlpha(container, 0.55f + 0.45f * e), dp(context, 100)));
        view.setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4));
        return view;
    }

    public static TextView keywordChip(Context context, String word, float emphasis) {
        return keywordChip(context, word, emphasis,
                themeColor(context, com.google.android.material.R.attr.colorSecondaryContainer),
                themeColor(context, com.google.android.material.R.attr.colorOnSecondaryContainer));
    }

    /** 지금 어두운 화면인지 */
    private static boolean isNight(Context context) {
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 글자 크기 단위(sp) → 픽셀 */
    public static float sp(Context context, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, context.getResources().getDisplayMetrics());
    }

    /**
     * 화면 가장자리까지 그리는(edge-to-edge) 앱에서 상태바·내비게이션바에 가리지 않도록 안쪽 여백을 더한다.
     * 원래 XML에 적힌 padding은 유지한다.
     */
    public static void padForSystemBars(View view, boolean top, boolean bottom) {
        final int left = view.getPaddingLeft();
        final int topPad = view.getPaddingTop();
        final int right = view.getPaddingRight();
        final int bottomPad = view.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(left + bars.left,
                    topPad + (top ? bars.top : 0),
                    right + bars.right,
                    bottomPad + (bottom ? bars.bottom : 0));
            return insets;
        });
        // 아직 화면에 붙지 않은 뷰가 요청하면 그냥 무시된다. 붙을 때까지 기다렸다가 요청한다.
        if (view.isAttachedToWindow()) {
            ViewCompat.requestApplyInsets(view);
        } else {
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(@NonNull View v) {
                    v.removeOnAttachStateChangeListener(this);
                    ViewCompat.requestApplyInsets(v);
                }

                @Override
                public void onViewDetachedFromWindow(@NonNull View v) {
                }
            });
        }
    }
}
