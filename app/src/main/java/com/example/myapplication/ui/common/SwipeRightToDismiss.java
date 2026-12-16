package com.example.myapplication.ui.common;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.Nullable;

/** 카드를 오른쪽으로 밀어서 지운다. 조금 밀다 놓으면 제자리로 돌아온다. */
public class SwipeRightToDismiss implements View.OnTouchListener {

    /** 너비의 이만큼 넘게 밀면 지운다. */
    private static final float DISMISS_FRACTION = 0.35f;
    /** 조금만 밀었어도 이보다 빠르면 지운다 (dp/초). */
    private static final float FLING_DP_PER_SECOND = 1000f;
    private static final long SETTLE_MS = 180;

    private final Runnable onDismiss;
    private float downX;
    private float downY;
    private boolean dragging;
    @Nullable
    private VelocityTracker velocity;

    public SwipeRightToDismiss(Runnable onDismiss) {
        this.onDismiss = onDismiss;
    }

    // 밀지 않고 누르기만 하면 false를 돌려주므로 클릭은 View가 평소처럼 처리한다.
    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                onDown(v, e);
                return false;
            case MotionEvent.ACTION_MOVE:
                return onMove(v, e);
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                return onRelease(v, e);
            default:
                return false;
        }
    }

    private void onDown(View v, MotionEvent e) {
        // 카드가 손가락을 따라 움직이므로 카드 기준 좌표는 못 쓴다. 화면 기준으로 잰다.
        downX = e.getRawX();
        downY = e.getRawY();
        dragging = false;
        v.animate().cancel();
        recycleVelocity();
        velocity = VelocityTracker.obtain();
        velocity.addMovement(e);
    }

    private boolean onMove(View v, MotionEvent e) {
        if (velocity != null) {
            velocity.addMovement(e);
        }
        float dx = e.getRawX() - downX;
        float dy = e.getRawY() - downY;
        int slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
        if (!dragging && dx > slop && Math.abs(dx) > Math.abs(dy)) {
            dragging = true;
            // 지금부터는 목록이 이 손가락으로 스크롤하지 못하게 한다.
            v.getParent().requestDisallowInterceptTouchEvent(true);
            v.setPressed(false);
            v.cancelLongPress();
        }
        if (!dragging) {
            return false;
        }
        float offset = Math.max(0f, dx);
        v.setTranslationX(offset);
        v.setAlpha(1f - 0.7f * Math.min(1f, offset / Math.max(1, v.getWidth())));
        return true;
    }

    private boolean onRelease(View v, MotionEvent e) {
        float speed = releaseSpeed(e);
        if (!dragging) {
            return false;
        }
        dragging = false;

        float offset = v.getTranslationX();
        float flingSpeed = FLING_DP_PER_SECOND * v.getResources().getDisplayMetrics().density;
        boolean farEnough = offset > v.getWidth() * DISMISS_FRACTION;
        boolean fastEnough = speed > flingSpeed && offset > 0f;
        if (e.getActionMasked() == MotionEvent.ACTION_UP && (farEnough || fastEnough)) {
            v.animate().translationX(v.getWidth()).alpha(0f).setDuration(SETTLE_MS).withEndAction(onDismiss).start();
        } else {
            v.animate().translationX(0f).alpha(1f).setDuration(SETTLE_MS).start();
        }
        return true;
    }

    private float releaseSpeed(MotionEvent e) {
        if (velocity == null) {
            return 0f;
        }
        velocity.addMovement(e);
        velocity.computeCurrentVelocity(1000);
        float speed = velocity.getXVelocity();
        recycleVelocity();
        return speed;
    }

    private void recycleVelocity() {
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
    }
}
