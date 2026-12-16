package com.example.myapplication.ui.map;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

import com.example.myapplication.R;
import com.example.myapplication.ui.common.Ui;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 버블 지도를 그린다. 아래부터 격자, 그림자, 그룹 배경, 다리, 버블 순이다.
 *
 * <p>1초에 60번 불리므로 Paint와 글자 배치는 한 번 만들어 계속 쓴다. 다리의 그라데이션만은 두 버블의 자리가
 * 바뀔 때마다 달라져서 매번 새로 만든다.
 */
final class BubbleRenderer {

    private static final int SHADOW_COLOR = 0x1A000000;
    private static final int GLOSS_COLOR = 0x2EFFFFFF;
    private static final int LABEL_SHADOW_COLOR = 0x40000000;
    private static final int BADGE_COLOR = 0xFFFFFFFF;

    private static final float GRID_STEP_DP = 22f;
    private static final float MIN_GRID_STEP_DP = 8f;
    private static final float FADED_ALPHA = 0.28f;
    private static final int GROUP_ALPHA = 0x3A;
    /** 이보다 작게 축소하면 글자를 읽을 수 없어서 그리지 않는다. */
    private static final float MIN_LABEL_ZOOM = 0.45f;
    private static final int MAX_CACHED_LABELS = 256;

    private final float density;
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint groupPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint fadedLabelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint badgePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path bridgePath = new Path();
    private final Map<String, StaticLayout> labelCache = new HashMap<>();
    private float[] gridPoints = new float[0];

    /** @param a {@code R.styleable.GooMapView}로 읽은 속성. 다 읽은 뒤 부른 쪽에서 recycle한다 */
    BubbleRenderer(Context context, TypedArray a) {
        density = context.getResources().getDisplayMetrics().density;

        gridPaint.setColor(a.getColor(R.styleable.GooMapView_gooGridColor, 0));
        gridPaint.setStrokeCap(Paint.Cap.ROUND); // 점을 동그랗게 찍는다
        gridPaint.setStrokeWidth(2.4f * density);

        labelPaint.setColor(a.getColor(R.styleable.GooMapView_gooLabelColor, 0));
        labelPaint.setTextSize(a.getDimension(R.styleable.GooMapView_gooLabelTextSize, 0f));
        labelPaint.setFakeBoldText(true);
        labelPaint.setShadowLayer(4f, 0f, 1f, LABEL_SHADOW_COLOR);

        float smallTextSize = a.getDimension(R.styleable.GooMapView_gooSmallTextSize, 0f);
        fadedLabelPaint.setColor(a.getColor(R.styleable.GooMapView_gooFadedLabelColor, 0));
        fadedLabelPaint.setTextSize(smallTextSize);
        badgePaint.setTextSize(smallTextSize);
        badgePaint.setFakeBoldText(true);
        badgePaint.setTextAlign(Paint.Align.CENTER);

        groupPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    void draw(Canvas canvas, BubblePhysics physics, MapCamera camera) {
        drawGrid(canvas, camera);

        canvas.save();
        canvas.translate(camera.panX(), camera.panY());
        canvas.scale(camera.zoom(), camera.zoom());
        // 여기부터는 zoom을 신경 쓰지 않고 지도 좌표에 density만 곱해서 그린다.
        drawShadows(canvas, physics, camera);
        drawGroups(canvas, physics);
        drawBridges(canvas, physics, camera);
        drawBubbles(canvas, physics, camera);
        canvas.restore();
    }

    /** 지도를 옮기면 같이 움직이는 점. 화면에 보이는 만큼만 찍는다. */
    private void drawGrid(Canvas canvas, MapCamera camera) {
        int width = canvas.getWidth();
        int height = canvas.getHeight();
        float step = Math.max(GRID_STEP_DP * density * camera.zoom(), MIN_GRID_STEP_DP * density);
        int columns = (int) (width / step) + 2;
        int rows = (int) (height / step) + 2;
        if (gridPoints.length < columns * rows * 2) {
            gridPoints = new float[columns * rows * 2];
        }
        int count = 0;
        for (float y = firstGridLine(camera.panY(), step); y < height; y += step) {
            for (float x = firstGridLine(camera.panX(), step); x < width; x += step) {
                if (count + 2 <= gridPoints.length) {
                    gridPoints[count++] = x;
                    gridPoints[count++] = y;
                }
            }
        }
        canvas.drawPoints(gridPoints, 0, count, gridPaint);
    }

    /** pan이 음수여도 0 이상 step 미만이 나오게 한다. */
    private static float firstGridLine(float pan, float step) {
        return ((pan % step) + step) % step;
    }

    private void drawShadows(Canvas canvas, BubblePhysics physics, MapCamera camera) {
        fill.setColor(SHADOW_COLOR);
        for (Bubble b : physics.bubbles()) {
            float r = b.drawRadius(physics.time()) * density;
            if (b.placed && !b.spec.faded() && r > 0.5f && camera.isVisible(b, 8f)) {
                canvas.drawCircle(b.x * density, (b.y + 4f) * density, r * 1.02f, fill);
            }
        }
    }

    /**
     * 같은 그룹 뒤에 반투명한 덩어리를 깐다. 원과 선을 하나씩 반투명하게 그리면 겹친 곳만 진해지므로,
     * 따로 마련한 레이어에 불투명하게 다 그린 다음 레이어째 반투명하게 합친다.
     */
    private void drawGroups(Canvas canvas, BubblePhysics physics) {
        if (!hasGroup(physics.bubbles())) {
            return; // 레이어는 화면 크기만큼 메모리를 쓰므로 필요할 때만 만든다
        }
        float time = physics.time();
        int layer = canvas.saveLayerAlpha(null, GROUP_ALPHA);

        groupPaint.setStyle(Paint.Style.FILL);
        for (Bubble b : physics.bubbles()) {
            float r = b.drawRadius(time);
            if (b.placed && b.groupSize >= 2 && r >= 1f) {
                groupPaint.setColor(b.groupColor);
                canvas.drawCircle(b.x * density, b.y * density, r * density * 1.3f, groupPaint);
            }
        }

        groupPaint.setStyle(Paint.Style.STROKE);
        for (MapEdge e : physics.edges()) {
            Bubble a = physics.bubble(e.a());
            Bubble b = physics.bubble(e.b());
            if (a == null || b == null || !a.placed || !b.placed) {
                continue;
            }
            float ra = a.drawRadius(time);
            float rb = b.drawRadius(time);
            if (ra >= 1f && rb >= 1f && a.distanceTo(b) < (ra + rb) * BubblePhysics.BRIDGE_REACH) {
                groupPaint.setColor(a.groupColor);
                groupPaint.setStrokeWidth(Math.min(ra, rb) * density * 1.7f);
                canvas.drawLine(a.x * density, a.y * density, b.x * density, b.y * density, groupPaint);
            }
        }
        canvas.restoreToCount(layer);
    }

    private static boolean hasGroup(List<Bubble> bubbles) {
        for (Bubble b : bubbles) {
            if (b.groupSize >= 2 && b.placed) {
                return true;
            }
        }
        return false;
    }

    private void drawBridges(Canvas canvas, BubblePhysics physics, MapCamera camera) {
        for (MapEdge e : physics.edges()) {
            Bubble a = physics.bubble(e.a());
            Bubble b = physics.bubble(e.b());
            if (a == null || b == null || !a.placed || !b.placed) {
                continue;
            }
            // 버블은 화면 밖에 있어도 다리는 걸쳐 보일 수 있어서 여유를 크게 둔다.
            if (camera.isVisible(a, 300f) || camera.isVisible(b, 300f)) {
                drawBridge(canvas, a, b, e.strength(), physics.time());
            }
        }
    }

    private void drawBridge(Canvas canvas, Bubble a, Bubble b, int strength, float time) {
        float ra = a.drawRadius(time) * density;
        float rb = b.drawRadius(time) * density;
        float distance = a.distanceTo(b) * density;
        float reach = (ra + rb) * BubblePhysics.BRIDGE_REACH;
        if (ra < 2f || rb < 2f || distance < 1f || distance >= reach) {
            return;
        }
        float stretch = clamp((ra + rb) * 1.1f / distance, 0.25f, 1f); // 멀수록 가늘게
        float snap = clamp((reach - distance) / (reach * 0.25f), 0f, 1f); // 끊어지기 직전에는 더 가늘게
        float appeared = Math.min(a.appeared(), b.appeared());
        float neck = Math.min(ra, rb) * (0.08f + 0.05f * strength) * stretch * snap * appeared;

        float ax = a.x * density;
        float ay = a.y * density;
        float bx = b.x * density;
        float by = b.y * density;
        if (!GooBridge.build(bridgePath, ax, ay, ra, bx, by, rb, neck)) {
            return;
        }
        // 색은 버블 가장자리에서 가장자리까지만 변하게 한다. 중심부터 변하면 이음매에서 색이 어긋난다.
        float ux = (bx - ax) / distance;
        float uy = (by - ay) / distance;
        float startOffset = Math.min(ra, distance * 0.45f);
        float endOffset = Math.min(rb, distance * 0.45f);
        fill.setColor(0xFFFFFFFF);
        fill.setShader(new LinearGradient(
                ax + ux * startOffset, ay + uy * startOffset, bx - ux * endOffset, by - uy * endOffset,
                colorOf(a), colorOf(b), Shader.TileMode.CLAMP));
        canvas.drawPath(bridgePath, fill);
        fill.setShader(null);
    }

    private void drawBubbles(Canvas canvas, BubblePhysics physics, MapCamera camera) {
        boolean showText = camera.zoom() >= MIN_LABEL_ZOOM;
        for (Bubble b : physics.bubbles()) {
            float r = b.drawRadius(physics.time()) * density;
            if (!b.placed || r <= 0.5f || !camera.isVisible(b, 24f)) {
                continue;
            }
            float cx = b.x * density;
            float cy = b.y * density;
            fill.setColor(colorOf(b));
            canvas.drawCircle(cx, cy, r, fill);
            if (!b.spec.faded()) {
                fill.setColor(GLOSS_COLOR); // 왼쪽 위의 물방울 광택
                canvas.drawCircle(cx - r * 0.30f, cy - r * 0.34f, r * 0.42f, fill);
            }
            if (showText) {
                drawLabel(canvas, b, cx, cy, r);
                if (b.spec.highlightCount() > 0) {
                    drawBadge(canvas, b.spec, cx + r * 0.70f, cy + r * 0.70f);
                }
            }
        }
    }

    /** 글자 배치는 원래 크기로 한 번만 하고, 버블이 커졌다 작아지는 만큼은 캔버스를 늘이고 줄인다. */
    private void drawLabel(Canvas canvas, Bubble b, float cx, float cy, float r) {
        float fullRadius = b.spec.radiusDp() * density;
        StaticLayout label = layoutOf(b.spec.label(), Math.max(1, (int) (fullRadius * 1.8f)), b.spec.faded());
        float scale = clamp(r / fullRadius, 0f, 1.2f);
        canvas.save();
        canvas.scale(scale, scale, cx, cy);
        canvas.translate(cx - label.getWidth() / 2f, cy - label.getHeight() / 2f);
        label.draw(canvas);
        canvas.restore();
    }

    private StaticLayout layoutOf(String text, int width, boolean faded) {
        String key = (faded ? "f" : "n") + width + "|" + text;
        StaticLayout cached = labelCache.get(key);
        if (cached != null) {
            return cached;
        }
        if (labelCache.size() >= MAX_CACHED_LABELS) {
            labelCache.clear();
        }
        TextPaint paint = faded ? fadedLabelPaint : labelPaint;
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(3)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setIncludePad(false)
                .build();
        labelCache.put(key, layout);
        return layout;
    }

    /** 오른쪽 아래의 하이라이트 개수 */
    private void drawBadge(Canvas canvas, MapNodeSpec spec, float x, float y) {
        fill.setColor(BADGE_COLOR);
        canvas.drawCircle(x, y, 10 * density, fill);
        badgePaint.setColor(spec.color());
        // drawText의 y는 글자의 밑줄 자리다. 글자 높이의 절반만큼 내려야 가운데로 온다.
        float baseline = y - (badgePaint.ascent() + badgePaint.descent()) / 2f;
        canvas.drawText(String.valueOf(spec.highlightCount()), x, baseline, badgePaint);
    }

    private static int colorOf(Bubble b) {
        return b.spec.faded() ? Ui.withAlpha(b.spec.color(), FADED_ALPHA) : b.spec.color();
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
