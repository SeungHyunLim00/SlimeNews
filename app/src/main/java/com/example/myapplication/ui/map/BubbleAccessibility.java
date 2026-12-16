package com.example.myapplication.ui.map;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import java.util.List;

/**
 * 화면을 읽어 주는 TalkBack에 버블을 하나씩 알려 준다.
 *
 * <p>버블은 캔버스에 그린 그림이라 시스템이 보기에는 커다란 뷰 하나뿐이다. 이 클래스가 버블마다 가상의 뷰가 있는
 * 것처럼 알려 주어서, 손가락으로 훑으면 제목을 읽고 두 번 탭하면 기사가 열린다.
 */
class BubbleAccessibility extends ExploreByTouchHelper {

    interface Callback {
        @Nullable
        Bubble bubbleAt(float screenX, float screenY);

        void onClick(Bubble bubble);

        void onLongClick(Bubble bubble);
    }

    private final BubblePhysics physics;
    private final MapCamera camera;
    private final Callback callback;

    BubbleAccessibility(@NonNull View host, BubblePhysics physics, MapCamera camera, Callback callback) {
        super(host);
        this.physics = physics;
        this.camera = camera;
        this.callback = callback;
    }

    // 가상 뷰의 번호는 목록에서의 순서다. 목록이 바뀌면 지도가 invalidateRoot를 불러 처음부터 다시 읽게 한다.

    @Override
    protected int getVirtualViewAt(float x, float y) {
        Bubble bubble = callback.bubbleAt(x, y);
        return bubble == null ? HOST_ID : physics.bubbles().indexOf(bubble);
    }

    @Override
    protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {
        for (int i = 0; i < physics.bubbles().size(); i++) {
            Bubble b = physics.bubbles().get(i);
            if (b.placed && camera.isVisible(b, 0f)) {
                virtualViewIds.add(i);
            }
        }
    }

    @Override
    protected void onPopulateNodeForVirtualView(int virtualViewId, @NonNull AccessibilityNodeInfoCompat node) {
        Bubble b = bubbleOf(virtualViewId);
        if (b == null) {
            // 그사이 지워진 버블. 글과 위치가 비어 있으면 ExploreByTouchHelper가 예외를 던진다.
            node.setContentDescription("");
            node.setBoundsInParent(new Rect(0, 0, 1, 1));
            return;
        }
        node.setContentDescription(describe(b.spec));
        node.setBoundsInParent(boundsOf(b));
        node.addAction(AccessibilityActionCompat.ACTION_CLICK);
        node.addAction(AccessibilityActionCompat.ACTION_LONG_CLICK);
    }

    private static String describe(MapNodeSpec spec) {
        String label = spec.label().replace('\n', ' ');
        return spec.highlightCount() > 0 ? label + ", 하이라이트 " + spec.highlightCount() + "개" : label;
    }

    private Rect boundsOf(Bubble b) {
        float x = camera.toScreenX(b.x);
        float y = camera.toScreenY(b.y);
        float r = camera.toScreen(b.radius);
        return new Rect((int) (x - r), (int) (y - r), (int) (x + r), (int) (y + r));
    }

    @Override
    protected boolean onPerformActionForVirtualView(int virtualViewId, int action, @Nullable Bundle arguments) {
        Bubble b = bubbleOf(virtualViewId);
        if (b == null) {
            return false;
        }
        if (action == AccessibilityNodeInfoCompat.ACTION_CLICK) {
            callback.onClick(b);
            return true;
        } else if (action == AccessibilityNodeInfoCompat.ACTION_LONG_CLICK) {
            callback.onLongClick(b);
            return true;
        }
        return false;
    }

    @Nullable
    private Bubble bubbleOf(int virtualViewId) {
        boolean exists = virtualViewId >= 0 && virtualViewId < physics.bubbles().size();
        return exists ? physics.bubbles().get(virtualViewId) : null;
    }
}
