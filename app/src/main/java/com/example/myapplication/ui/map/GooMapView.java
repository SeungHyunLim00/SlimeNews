package com.example.myapplication.ui.map;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.os.Build;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.example.myapplication.R;

import java.util.List;

/**
 * 기사 버블이 끈적하게 붙었다 떨어지는 지도.
 *
 * <p>버블을 끌면 버블이, 빈 곳을 끌면 지도가 움직이고 두 손가락으로는 확대한다. {@link #setEditMode} 수정 모드에서는
 * 버블이 멈춰 서고, 다른 버블에 포개 놓으면 묶이고 멀리 떼어 놓으면 풀린다.
 *
 * <p>이 클래스는 터치를 받고 프레임마다 다시 그리게 하는 일만 한다. 버블의 자리는 {@link BubblePhysics}, 보고 있는
 * 위치는 {@link MapCamera}, 그리기는 {@link BubbleRenderer}에 있다.
 *
 * @attr ref R.styleable#GooMapView_gooGridColor
 * @attr ref R.styleable#GooMapView_gooLabelColor
 * @attr ref R.styleable#GooMapView_gooFadedLabelColor
 * @attr ref R.styleable#GooMapView_gooLabelTextSize
 * @attr ref R.styleable#GooMapView_gooSmallTextSize
 * @attr ref R.styleable#GooMapView_gooMinZoom
 * @attr ref R.styleable#GooMapView_gooMaxZoom
 */
public class GooMapView extends View {

    public interface OnNodeClickListener {
        void onNodeClick(String id);
    }

    public interface OnNodeLongClickListener {
        void onNodeLongClick(String id);
    }

    /** 수정 모드에서 버블을 다른 버블에 포개 놓았을 때 */
    public interface OnNodeDropListener {
        void onNodeDrop(String draggedId, String targetId);
    }

    /** 수정 모드에서 이어져 있던 버블을 멀리 떼어 놓았을 때 */
    public interface OnNodeDetachListener {
        void onNodeDetach(String draggedId, String partnerId);
    }

    public interface OnHudChangeListener {
        /** @param userAdjusted 사용자가 지도를 옮기거나 확대해서 '전체 보기' 버튼이 필요한지 */
        void onHudChanged(int fps, boolean userAdjusted);
    }

    private static final int DEF_STYLE_RES = R.style.Widget_SlimeNews_GooMap;

    private static final float DEFAULT_FRAME_SECONDS = 1f / 60f;
    /** 앱이 잠깐 버벅여도 한 프레임에 이보다 많이 움직이지 않는다. 안 그러면 버블이 튀어 나간다. */
    private static final float MAX_FRAME_SECONDS = 1f / 30f;
    private static final float FPS_WINDOW_SECONDS = 0.5f;
    private static final float TOUCH_SLOP_DP = 10f;
    /** 끌던 버블을 놓았을 때 던져지는 정도 */
    private static final float THROW_SPEED = 40f;

    private final BubblePhysics physics = new BubblePhysics();
    private final MapCamera camera;
    private final BubbleRenderer renderer;
    private final BubbleAccessibility accessibility;

    @Nullable
    private OnNodeClickListener clickListener;
    @Nullable
    private OnNodeLongClickListener longClickListener;
    @Nullable
    private OnNodeDropListener dropListener;
    @Nullable
    private OnNodeDetachListener detachListener;
    @Nullable
    private OnHudChangeListener hudListener;
    private boolean editMode = false;

    // 터치
    private final int touchSlop;
    /** 손가락 아래의 버블. 빈 곳을 눌렀으면 null */
    @Nullable
    private Bubble dragged;
    private int pointerId = MotionEvent.INVALID_POINTER_ID;
    private float lastX;
    private float lastY;
    private float movedDistance;
    /** 손가락이 충분히 움직였거나 하나 더 닿았다. 이제 탭이 아니다. */
    private boolean gesturing = false;
    private boolean longPressed = false;
    private final Runnable longPressCheck = this::onLongPress;

    // 이동과 확대는 바로 앞 순간과 비교해서 계산한다. 손가락 수가 바뀌면 비교할 값이 없어진다.
    private boolean hasPreviousPinch = false;
    private float previousCenterX;
    private float previousCenterY;
    private float previousSpan;

    // 프레임
    private boolean running = false;
    private long lastFrameNanos = 0L;
    private int fps = 0;
    private int framesInWindow = 0;
    private float secondsInWindow = 0f;
    private final Choreographer.FrameCallback frameCallback = this::onFrame;

    public GooMapView(@NonNull Context context) {
        this(context, null);
    }

    public GooMapView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public GooMapView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.GooMapView, defStyleAttr, DEF_STYLE_RES);
        camera = new MapCamera(getResources().getDisplayMetrics().density,
                a.getFloat(R.styleable.GooMapView_gooMinZoom, 1f),
                a.getFloat(R.styleable.GooMapView_gooMaxZoom, 1f));
        renderer = new BubbleRenderer(context, a);
        a.recycle();

        accessibility = new BubbleAccessibility(this, physics, camera, new BubbleAccessibility.Callback() {
            @Override
            public Bubble bubbleAt(float screenX, float screenY) {
                return GooMapView.this.bubbleAt(screenX, screenY);
            }

            @Override
            public void onClick(Bubble bubble) {
                notifyClick(bubble);
            }

            @Override
            public void onLongClick(Bubble bubble) {
                notifyLongClick(bubble);
            }
        });
        ViewCompat.setAccessibilityDelegate(this, accessibility);
        // ExploreByTouchHelper가 키보드로도 고를 수 있게 켜 두는데, 고른 버블을 표시해 주지 않으므로 도로 끈다.
        setFocusable(false);
    }

    public void setOnNodeClickListener(@Nullable OnNodeClickListener listener) {
        clickListener = listener;
    }

    public void setOnNodeLongClickListener(@Nullable OnNodeLongClickListener listener) {
        longClickListener = listener;
    }

    public void setOnNodeDropListener(@Nullable OnNodeDropListener listener) {
        dropListener = listener;
    }

    public void setOnNodeDetachListener(@Nullable OnNodeDetachListener listener) {
        detachListener = listener;
    }

    public void setOnHudChangeListener(@Nullable OnHudChangeListener listener) {
        hudListener = listener;
    }

    public void setEditMode(boolean editMode) {
        this.editMode = editMode;
        physics.stop();
    }

    public boolean isEditMode() {
        return editMode;
    }

    /** 버블과 연결을 바꾼다. 전부터 있던 버블은 자리를 지킨다. */
    public void setData(List<MapNodeSpec> nodes, List<MapEdge> edges) {
        physics.setData(nodes, edges);
        camera.setBubbleCount(nodes.size());
        physics.setSize(camera.worldWidth(), camera.worldHeight());
        accessibility.invalidateRoot();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        camera.setViewSize(w, h);
        physics.setSize(camera.worldWidth(), camera.worldHeight());
    }

    /** 지도 전체가 보이게 되돌린다. */
    public void fitAll() {
        camera.fitAll();
        notifyHud();
    }

    private void notifyHud() {
        if (hudListener != null) {
            hudListener.onHudChanged(fps, camera.isMoved());
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        renderer.draw(canvas, physics, camera);
    }

    // 프레임

    /** 다른 탭을 보거나 화면을 끄면 멈춘다. 켜 두면 보이지 않아도 배터리를 쓴다. */
    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible) {
            start();
        } else {
            stop();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void start() {
        if (!running) {
            running = true;
            lastFrameNanos = 0L;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        }
    }

    private void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
    }

    private void onFrame(long frameTimeNanos) {
        if (!running) {
            return;
        }
        float seconds = lastFrameNanos == 0L ? DEFAULT_FRAME_SECONDS
                : Math.max(0f, Math.min(MAX_FRAME_SECONDS, (frameTimeNanos - lastFrameNanos) / 1_000_000_000f));
        lastFrameNanos = frameTimeNanos;
        countFrame(seconds);
        physics.step(seconds, editMode);
        invalidate();
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    private void countFrame(float seconds) {
        framesInWindow++;
        secondsInWindow += seconds;
        if (secondsInWindow >= FPS_WINDOW_SECONDS) {
            fps = Math.round(framesInWindow / secondsInWindow);
            framesInWindow = 0;
            secondsInWindow = 0f;
            notifyHud();
        }
    }

    // 터치

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                onDown(event);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                // 두 번째 손가락이 닿으면 끌던 버블을 놓고 확대를 시작한다.
                letGo();
                gesturing = true;
                hasPreviousPinch = false;
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                hasPreviousPinch = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                onMove(event);
                return true;
            case MotionEvent.ACTION_UP:
                onUp();
                return true;
            case MotionEvent.ACTION_CANCEL:
                letGo();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void onDown(MotionEvent event) {
        pointerId = event.getPointerId(0);
        lastX = event.getX();
        lastY = event.getY();
        movedDistance = 0f;
        gesturing = false;
        longPressed = false;
        hasPreviousPinch = false;
        dragged = bubbleAt(lastX, lastY);
        if (dragged != null) {
            postDelayed(longPressCheck, ViewConfiguration.getLongPressTimeout());
        }
        getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void onMove(MotionEvent event) {
        int index = event.findPointerIndex(pointerId);
        boolean firstFingerDown = index >= 0;
        float x = event.getX(firstFingerDown ? index : 0);
        float y = event.getY(firstFingerDown ? index : 0);
        float dx = x - lastX;
        float dy = y - lastY;
        lastX = x;
        lastY = y;
        if (longPressed) {
            return;
        }
        if (!gesturing) {
            // 손가락은 가만히 대고 있어도 조금씩 흔들린다. 시스템이 정한 거리를 넘어야 끄는 것으로 본다.
            movedDistance += (float) Math.hypot(dx, dy);
            if (movedDistance < touchSlop) {
                return;
            }
            gesturing = true;
            removeCallbacks(longPressCheck);
            if (dragged != null) {
                dragged.held = true;
            }
        }
        if (dragged != null && firstFingerDown) {
            drag(dragged, camera.toWorld(dx), camera.toWorld(dy));
        } else {
            panAndZoom(event);
        }
    }

    private static void drag(Bubble bubble, float dx, float dy) {
        bubble.x += dx;
        bubble.y += dy;
        bubble.vx = dx * THROW_SPEED;
        bubble.vy = dy * THROW_SPEED;
    }

    /** 손가락들의 가운데가 움직인 만큼 옮기고, 가운데에서 벌어진 만큼 확대한다. */
    private void panAndZoom(MotionEvent event) {
        int count = event.getPointerCount();
        float centerX = 0f;
        float centerY = 0f;
        for (int i = 0; i < count; i++) {
            centerX += event.getX(i) / count;
            centerY += event.getY(i) / count;
        }
        float span = 0f;
        for (int i = 0; i < count; i++) {
            span += (float) Math.hypot(event.getX(i) - centerX, event.getY(i) - centerY) / count;
        }
        if (hasPreviousPinch) {
            boolean pinching = count > 1 && previousSpan > 0f && span > 0f;
            boolean wasMoved = camera.isMoved();
            camera.transform(centerX, centerY, centerX - previousCenterX, centerY - previousCenterY,
                    pinching ? span / previousSpan : 1f);
            if (!wasMoved) {
                notifyHud();
            }
        }
        previousCenterX = centerX;
        previousCenterY = centerY;
        previousSpan = span;
        hasPreviousPinch = true;
    }

    private void onUp() {
        Bubble released = dragged;
        letGo();
        if (released == null || longPressed) {
            return;
        }
        if (!gesturing) {
            performClick();
            notifyClick(released);
        } else if (editMode) {
            onDropped(released);
        }
    }

    private void onLongPress() {
        if (gesturing || dragged == null || longClickListener == null) {
            return;
        }
        longPressed = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        notifyLongClick(dragged);
    }

    private void letGo() {
        removeCallbacks(longPressCheck);
        if (dragged != null) {
            dragged.held = false;
            dragged = null;
        }
    }

    /** 포개 놓았으면 묶고, 아니면 멀어진 연결을 푼다. */
    private void onDropped(Bubble bubble) {
        Bubble target = physics.overlapping(bubble);
        if (target != null) {
            if (dropListener != null) {
                performConfirmHaptic();
                dropListener.onNodeDrop(bubble.id(), target.id());
            }
            return;
        }
        if (detachListener == null) {
            return;
        }
        for (String partnerId : physics.cutFarLinks(bubble)) {
            performConfirmHaptic();
            detachListener.onNodeDetach(bubble.id(), partnerId);
        }
    }

    private void performConfirmHaptic() {
        performHapticFeedback(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.LONG_PRESS);
    }

    @Nullable
    private Bubble bubbleAt(float screenX, float screenY) {
        return physics.bubbleAt(camera.toWorldX(screenX), camera.toWorldY(screenY), TOUCH_SLOP_DP / camera.zoom());
    }

    private void notifyClick(Bubble bubble) {
        if (clickListener != null) {
            clickListener.onNodeClick(bubble.id());
        }
    }

    private void notifyLongClick(Bubble bubble) {
        if (longClickListener != null) {
            longClickListener.onNodeLongClick(bubble.id());
        }
    }

    // 접근성

    @Override
    public boolean dispatchHoverEvent(MotionEvent event) {
        return accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    // 하는 일은 없지만 있어야 한다. onTouchEvent를 직접 처리하는 뷰가 이걸 재정의하지 않으면 lint가 경고한다.
    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
