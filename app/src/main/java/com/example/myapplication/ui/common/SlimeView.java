package com.example.myapplication.ui.common;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/**
 * 움직이는 슬라임. 화면에 보이는 동안에만 움직여서 배터리를 아낀다.
 *
 * <p>그림은 이름이 같은 WebP가 두 벌 있다. 움직이는 WebP는 안드로이드 9부터 읽을 수 있어서 drawable-nodpi-v28에
 * 두고, 그 아래 버전은 drawable-nodpi의 멈춘 그림을 쓴다.
 */
public class SlimeView extends AppCompatImageView {

    @DrawableRes
    private int shownRes = 0;

    public SlimeView(@NonNull Context context) {
        this(context, null);
    }

    public SlimeView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    /** 같은 그림을 다시 넣으면 무시한다. 목록이 갱신될 때마다 처음 장면으로 돌아가면 뚝뚝 끊겨 보인다. */
    @Override
    public void setImageResource(@DrawableRes int resId) {
        if (resId == shownRes) {
            return;
        }
        shownRes = resId;
        super.setImageResource(resId);
        animateIfVisible(isShown());
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        animateIfVisible(isVisible);
    }

    private void animateIfVisible(boolean visible) {
        Drawable drawable = getDrawable();
        if (!(drawable instanceof Animatable)) {
            return;
        }
        // 휴대폰 설정에서 애니메이션을 꺼 둔 사람에게는 멈춘 그림으로 보여 준다.
        if (visible && ValueAnimator.areAnimatorsEnabled()) {
            ((Animatable) drawable).start();
        } else {
            ((Animatable) drawable).stop();
        }
    }
}
