package com.example.myapplication.ui.map;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.myapplication.ui.common.Ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * LiquidText 스타일의 "끈적한" 관계 맵.
 * - 한 손가락: 빈 곳을 끌면 지도 이동, 버블을 끌면 버블 이동 (연결이 늘어나다 툭 끊김)
 * - 두 손가락: 핀치로 확대/축소
 * - 탭: 기사 열기
 * - 길게 누르기: 삭제 확인 (OnNodeLongClickListener)
 * - 수정 모드(setEditMode): 버블이 멈춘다. 다른 버블 위에 겹쳐 놓으면 묶기, 묶은 버블에게서 떼어 놓으면 풀기
 *
 * 버블 위치는 간단한 물리 시뮬레이션(중심 인력 + 서로 밀어내기 + 관련 기사끼리 스프링)으로 매 프레임 계산한다.
 *
 * 좌표계
 * - 월드: 버블 위치·반지름 (dp). 버블이 많아지면 월드가 화면보다 넓어진다.
 * - 화면: 픽셀. screen = world × density × zoom + pan
 */
public class GooMapView extends View {

    public interface OnNodeClickListener {
        void onNodeClick(String id);
    }

    /** 버블을 길게 눌렀을 때 (삭제 등) */
    public interface OnNodeLongClickListener {
        void onNodeLongClick(String id);
    }

    /** 수정 모드에서 버블을 끌어다 다른 버블 위에 놓았을 때 (두 기사 묶기) */
    public interface OnNodeDropListener {
        void onNodeDrop(String draggedId, String targetId);
    }

    /** 수정 모드에서 직접 묶은 버블을 멀리 떼어 놓았을 때 (묶음 풀기) */
    public interface OnNodeDetachListener {
        void onNodeDetach(String draggedId, String partnerId);
    }

    /** MapEdge 의 strength 가 이 이상이면 사용자가 직접 묶은 연결 */
    public static final int USER_LINK_STRENGTH = 4;
    /**
     * 연결(끈적한 다리)이 보이는 최대 거리 = 두 반지름 합의 이 배수.
     * 이보다 멀어지면 다리가 툭 끊기고, 수정 모드에서 이만큼 떼어 놓으면 연결을 푼다.
     * (예전 3.2 배는 콧물처럼 길게 늘어나 떼어 놓아도 붙어 보였다)
     */
    private static final float BRIDGE_REACH = 1.8f;
    /** 묶인 덩어리 뒤에 깔리는 반투명 배경의 불투명도 (0~255) */
    private static final int GROUP_HALO_ALPHA = 0x3A;

    /** FPS·확대 상태가 바뀌면 알려준다 ('전체 보기' 버튼 표시용) */
    public interface OnHudChangeListener {
        void onHudChanged(int fps, boolean userAdjusted);
    }

    private static final float GRAVITY = 0.6f;
    private static final float REPULSION = 1_500_000f;
    private static final float REPULSION_LINKED = 200_000f;
    /** 다른 그룹끼리는 더 세게 밀어낸다 */
    private static final float REPULSION_OTHER_GROUP = 2_600_000f;
    /** 다른 그룹 버블 사이에 남길 최소 간격 (dp) */
    private static final float GROUP_GAP = 46f;
    /**
     * 같은 그룹 버블을 그룹 중심으로 끌어당기는 세기 (거리에 비례).
     * 연결 스프링만 있을 때는 다른 그룹 버블이 사이에 끼면 밀어내는 힘과 평형을 이뤄,
     * 같은 그룹인데도 떨어진 채 멈춰 있었다 (손으로 끌어야 모였다).
     */
    private static final float GROUP_PULL = 1.0f;
    /** 한 그룹(덩어리)의 최대 버블 수 */
    public static final int MAX_GROUP = 6;
    private static final float MAX_SPEED = 700f;
    private static final float MIN_ZOOM = 0.3f;
    private static final float MAX_ZOOM = 3f;
    private static final float BASE_SPREAD = 0.85f; // 원 위 접점 각도(rad)
    /** 읽기만 한 기사 버블의 투명도 */
    private static final float FADED_ALPHA = 0.28f;

    /** 버블 하나의 물리 상태 */
    static final class Body {
        MapNodeSpec spec;
        float x, y, vx, vy, ax, ay;
        float r;
        float appear = 0f;
        boolean placed = false;
        boolean pinned = false;
        final float phase = (float) (Math.random() * 2 * Math.PI);
        final Map<String, Integer> links = new HashMap<>();
        /** 이 버블이 속한 그룹(덩어리)의 대표 id. 혼자면 자기 id */
        String group = "";
        /** 그룹 안 버블 수 (1 = 혼자) */
        int groupSize = 1;
        /** 그룹 배경색 */
        int groupColor = 0;

        Body(MapNodeSpec spec) {
            this.spec = spec;
            this.r = spec.radiusDp();
        }

        String id() {
            return spec.id();
        }

        float appearClamped() {
            return Math.max(0f, Math.min(1f, appear));
        }

        /** 칠할 색 (읽기만 한 기사는 흐리게) */
        int fillColor() {
            return spec.faded() ? Ui.withAlpha(spec.color(), FADED_ALPHA) : spec.color();
        }

        float drawRadius(float t) {
            float a = appearClamped();
            if (a <= 0f) return 0f;
            return r * easeOutBack(a) * (1f + 0.025f * (float) Math.sin(t * 1.7f + phase));
        }
    }

    // ── 시뮬레이션 상태 ──
    private final LinkedHashMap<String, Body> bodies = new LinkedHashMap<>();
    private final List<Body> list = new ArrayList<>();
    private List<MapEdge> edges = Collections.emptyList();
    private float worldWidth = 0f, worldHeight = 0f;   // dp
    private float viewWidthDp = 0f, viewHeightDp = 0f;
    private float worldScale = 1f;
    private float time = 0f;
    private float zoom = 1f;
    private float panX = 0f, panY = 0f;                 // px
    private boolean userAdjusted = false;
    private int fps = 0;
    private int spiralIndex = 0;
    private final Random random = new Random(7);
    private int fpsFrames = 0;
    private float fpsTime = 0f;

    // ── 그리기 도구 ──
    private final float k; // density (dp → px)
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint fadedLabelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint badgePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash;
    private final List<Path> pathPool = new ArrayList<>();
    private final Map<String, StaticLayout> labelCache = new HashMap<>();
    private float[] gridPoints = new float[0];

    // ── 터치 상태 ──
    private final int touchSlop;
    @Nullable
    private Body dragged;
    private int primaryId = -1;
    private float downX, downY, lastX, lastY;
    private float moved = 0f;
    private boolean active = false;
    private boolean baselineValid = false;
    private float prevCx, prevCy, prevSpan;

    // ── 프레임 루프 ──
    private boolean running = false;
    private long lastFrameNanos = 0L;
    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) return;
            float dt = lastFrameNanos == 0L ? 1f / 60f
                    : Math.max(0f, Math.min(1f / 30f, (frameTimeNanos - lastFrameNanos) / 1_000_000_000f));
            lastFrameNanos = frameTimeNanos;
            step(dt);
            invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    @Nullable
    private OnNodeClickListener nodeClickListener;
    @Nullable
    private OnNodeLongClickListener nodeLongClickListener;
    @Nullable
    private OnNodeDropListener nodeDropListener;
    @Nullable
    private OnNodeDetachListener nodeDetachListener;
    private boolean editMode = false;
    /** 길게 누르기가 이미 처리됐는지 (손을 떼도 탭으로 처리하지 않음) */
    private boolean longPressed = false;
    private final Runnable longPressCheck = () -> {
        if (active || dragged == null || nodeLongClickListener == null) return;
        longPressed = true;
        dragged.pinned = false;
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        nodeLongClickListener.onNodeLongClick(dragged.id());
    };
    @Nullable
    private OnHudChangeListener hudListener;

    public GooMapView(Context context) {
        this(context, null);
    }

    public GooMapView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        k = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        int onSurface = Ui.themeColor(context, com.google.android.material.R.attr.colorOnSurface);
        gridPaint.setColor(Ui.withAlpha(onSurface, 0.07f));
        gridPaint.setStrokeCap(Paint.Cap.ROUND);
        gridPaint.setStrokeWidth(2.4f * k);

        stroke.setStyle(Paint.Style.STROKE);

        labelPaint.setColor(0xFFFFFFFF);
        labelPaint.setTextSize(Ui.sp(context, 11));
        labelPaint.setFakeBoldText(true);
        labelPaint.setShadowLayer(4f, 0f, 1f, 0x40000000);

        fadedLabelPaint.setTextSize(Ui.sp(context, 10));
        fadedLabelPaint.setColor(Ui.themeColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant));

        badgePaint.setTextSize(Ui.sp(context, 10));
        badgePaint.setFakeBoldText(true);
        badgePaint.setTextAlign(Paint.Align.CENTER);

        dash = new DashPathEffect(new float[]{6 * k, 5 * k}, 0f);
    }

    public void setOnNodeClickListener(@Nullable OnNodeClickListener listener) {
        nodeClickListener = listener;
    }

    public void setOnNodeLongClickListener(@Nullable OnNodeLongClickListener listener) {
        nodeLongClickListener = listener;
    }

    public void setOnNodeDropListener(@Nullable OnNodeDropListener listener) {
        nodeDropListener = listener;
    }

    public void setOnNodeDetachListener(@Nullable OnNodeDetachListener listener) {
        nodeDetachListener = listener;
    }

    /** 수정 모드: 버블이 멈추고, 겹쳐 놓으면 묶고 떼어 놓으면 푼다. 일반 모드: 물리 시뮬레이션으로 흘러다닌다 */
    public void setEditMode(boolean on) {
        if (editMode == on) return;
        editMode = on;
        for (Body b : list) {
            b.vx = 0f;
            b.vy = 0f;
        }
        invalidate();
    }

    public boolean isEditMode() {
        return editMode;
    }

    public void setOnHudChangeListener(@Nullable OnHudChangeListener listener) {
        hudListener = listener;
    }

    public int getFps() {
        return fps;
    }

    public boolean isUserAdjusted() {
        return userAdjusted;
    }

    private void notifyHud() {
        if (hudListener != null) hudListener.onHudChanged(fps, userAdjusted);
    }

    // ───────────────────────── 데이터 ─────────────────────────

    /** 버블·연결 목록을 바꾼다. 이미 있던 버블은 위치를 유지하고, 새 버블은 자연스럽게 생겨난다 */
    public void setData(List<MapNodeSpec> specs, List<MapEdge> newEdges) {
        Set<String> ids = new HashSet<>();
        for (MapNodeSpec s : specs) ids.add(s.id());
        bodies.keySet().retainAll(ids);
        for (MapNodeSpec s : specs) {
            Body existing = bodies.get(s.id());
            if (existing == null) bodies.put(s.id(), new Body(s));
            else existing.spec = s;
        }
        list.clear();
        list.addAll(bodies.values());
        edges = regroup(newEdges);
        // 버블 16개까지는 화면 크기, 그 이상은 면적이 버블 수에 비례하도록 월드를 넓힌다
        worldScale = Math.max(1f, Math.min(3f, (float) Math.sqrt(specs.size() / 16f)));
        updateWorldSize();
    }

    /**
     * 그룹(덩어리) 나누기. 데이터가 바뀔 때 한 번만 계산하므로 끌고 다녀도 그룹·색이 바뀌지 않는다.
     *
     * 예전에는 화면에서 '가까이 있는' 연결끼리 그룹을 묶어서, 버블을 다른 그룹 옆으로 끌면
     * 숨어 있던 약한 연결이 보이며 두 그룹이 한 덩어리로 섞이고 배경색도 바뀌었다.
     * 또 A-B, B-C, C-D 처럼 약한 연결이 사슬로 이어져 주제가 다른 기사까지 한 그룹이 됐다.
     *
     * 이제는 강한 연결부터 차례로 묶되,
     * - 혼자인 버블은 아무 그룹에나 붙을 수 있고
     * - 이미 2개 이상인 그룹끼리는 강한 연결(세기 3 이상, 직접 묶은 것 포함)이 있을 때만 합치고
     * - 한 그룹은 최대 {@link #MAX_GROUP} 개 (직접 묶은 것은 예외)
     * 그룹 사이를 잇던 약한 연결은 지도에서 뺀다 (그리지도, 당기지도 않음).
     */
    private List<MapEdge> regroup(List<MapEdge> all) {
        List<String> ids = new ArrayList<>();
        for (Body b : list) ids.add(b.id());
        List<com.example.myapplication.ai.Grouping.Link> links = new ArrayList<>();
        for (MapEdge e : all) {
            if (bodies.containsKey(e.a()) && bodies.containsKey(e.b())) {
                links.add(new com.example.myapplication.ai.Grouping.Link(e.a(), e.b(), e.strength()));
            }
        }
        com.example.myapplication.ai.Grouping.Result result =
                com.example.myapplication.ai.Grouping.group(ids, links, MAX_GROUP, USER_LINK_STRENGTH);
        List<MapEdge> kept = new ArrayList<>();
        for (com.example.myapplication.ai.Grouping.Link l : result.kept()) kept.add(new MapEdge(l.a(), l.b(), l.strength()));
        for (Body b : list) b.links.clear();
        for (MapEdge e : kept) {
            bodies.get(e.a()).links.put(e.b(), e.strength());
            bodies.get(e.b()).links.put(e.a(), e.strength());
        }
        // 그룹 배경색 = 그룹 안에서 가장 많은 분야 색 (진한 버블 3표, 흐린 버블 1표. 같으면 먼저 나온 것)
        Map<String, Map<Integer, Integer>> votes = new HashMap<>();
        for (Body b : list) {
            b.group = result.groupOf(b.id());
            b.groupSize = result.sizeOf(b.id());
            Map<Integer, Integer> v = votes.get(b.group);
            if (v == null) {
                v = new java.util.LinkedHashMap<>();
                votes.put(b.group, v);
            }
            v.merge(b.spec.color(), b.spec.faded() ? 1 : 3, Integer::sum);
        }
        for (Body b : list) {
            int best = b.spec.color();
            int bestVotes = -1;
            for (Map.Entry<Integer, Integer> c : votes.get(b.group).entrySet()) {
                if (c.getValue() > bestVotes) {
                    bestVotes = c.getValue();
                    best = c.getKey();
                }
            }
            b.groupColor = best;
        }
        return kept;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewWidthDp = w / k;
        viewHeightDp = h / k;
        updateWorldSize();
    }

    private void updateWorldSize() {
        worldWidth = viewWidthDp * worldScale;
        worldHeight = viewHeightDp * worldScale;
        if (!userAdjusted) fitAll();
    }

    /** 월드 전체가 화면에 들어오게 맞춘다 */
    public void fitAll() {
        zoom = 1f / worldScale;
        panX = 0f;
        panY = 0f;
        boolean changed = userAdjusted;
        userAdjusted = false;
        if (changed) notifyHud();
        invalidate();
    }

    /** 핀치/드래그 제스처 적용. (cx, cy) 를 중심으로 확대한다 */
    private void transform(float cx, float cy, float dx, float dy, float zoomChange) {
        float newZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * zoomChange));
        float ratio = newZoom / zoom;
        panX = cx - (cx - panX) * ratio + dx;
        panY = cy - (cy - panY) * ratio + dy;
        zoom = newZoom;
        if (!userAdjusted) {
            userAdjusted = true;
            notifyHud();
        }
    }

    // ───────────────────────── 물리 시뮬레이션 ─────────────────────────

    /** 그룹별 중심 계산용 (x 합, y 합, 개수). 매 프레임 새로 만들지 않고 다시 쓴다 */
    private final Map<String, float[]> groupCenters = new HashMap<>();

    private void step(float dt) {
        time += dt;
        fpsFrames++;
        fpsTime += dt;
        if (fpsTime >= 0.5f) {
            fps = Math.round(fpsFrames / fpsTime);
            fpsFrames = 0;
            fpsTime = 0f;
            notifyHud();
        }
        if (worldWidth <= 0f || worldHeight <= 0f) return;

        boolean initial = true;
        for (Body b : list) {
            if (b.placed) {
                initial = false;
                break;
            }
        }
        for (Body b : list) if (!b.placed) place(b, initial);

        // 수정 모드: 버블이 흘러다니지 않게 멈춘다 (손으로 끈 버블만 움직인다)
        if (editMode) {
            for (Body b : list) {
                b.r += (b.spec.radiusDp() - b.r) * Math.min(1f, dt * 5f);
                b.appear = Math.min(1f, b.appear + dt * 1.8f);
                b.vx = 0f;
                b.vy = 0f;
            }
            return;
        }

        float cx = worldWidth / 2f;
        float cy = worldHeight / 2f;
        float aspect = Math.max(0.45f, Math.min(1f, worldWidth / worldHeight));

        // 1) 반지름/등장 애니메이션 + 중심 인력 + 살짝 일렁이는 드리프트
        for (Body b : list) {
            b.r += (b.spec.radiusDp() - b.r) * Math.min(1f, dt * 5f);
            b.appear = Math.min(1f, b.appear + dt * 1.8f);
            b.ax = (cx - b.x) * GRAVITY + (float) Math.sin(time * 0.6f + b.phase) * 5f;
            b.ay = (cy - b.y) * GRAVITY * aspect * 0.7f + (float) Math.cos(time * 0.5f + b.phase * 1.3f) * 5f;
        }

        // 1-2) 같은 그룹은 그룹 중심으로 모인다 (직접 연결이 없는 버블끼리도).
        //      멀수록 세게 당겨서, 다른 그룹 버블이 사이에 끼어 있어도 돌아서 모인다.
        groupCenters.clear();
        for (Body b : list) {
            if (b.groupSize < 2) continue;
            float[] c = groupCenters.get(b.group);
            if (c == null) {
                c = new float[3];
                groupCenters.put(b.group, c);
            }
            c[0] += b.x;
            c[1] += b.y;
            c[2] += 1f;
        }
        for (Body b : list) {
            if (b.groupSize < 2) continue;
            float[] c = groupCenters.get(b.group);
            if (c == null || c[2] < 2f) continue;
            b.ax += (c[0] / c[2] - b.x) * GROUP_PULL;
            b.ay += (c[1] / c[2] - b.y) * GROUP_PULL;
        }

        // 2) 모든 쌍: 반발력 + 겹침 방지, 관련 기사끼리는 스프링  (O(n²): 버블 수가 성능을 좌우)
        for (int i = 0; i < list.size(); i++) {
            Body a = list.get(i);
            for (int j = i + 1; j < list.size(); j++) {
                Body b = list.get(j);
                float dx = b.x - a.x;
                float dy = b.y - a.y;
                float d2 = dx * dx + dy * dy;
                if (d2 < 0.01f) {
                    dx = 0.1f + random.nextFloat() * 0.1f;
                    dy = 0.1f;
                    d2 = dx * dx + dy * dy;
                }
                float d = (float) Math.sqrt(d2);
                float ux = dx / d;
                float uy = dy / d;
                Integer link = a.links.get(b.id());
                int s = link == null ? 0 : link;
                boolean sameGroup = a.group.equals(b.group);

                // 같은 그룹은 약하게, 다른 그룹(혼자인 버블 포함)은 강하게 밀어내 그룹 사이를 넓게 벌린다
                float repulsion = s > 0 ? REPULSION_LINKED : sameGroup ? REPULSION : REPULSION_OTHER_GROUP;
                float f = -repulsion / Math.max(d2, 900f);
                float minD = a.r + b.r + (s > 0 ? 2f : sameGroup ? 14f : GROUP_GAP);
                if (d < minD) f -= (minD - d) * (sameGroup ? 90f : 140f);
                if (s > 0) {
                    // 관련 기사끼리는 거의 맞닿게(원 두 개 크기의 1.05~1.15배) 붙여 한 덩어리처럼 보이게 한다
                    float rest = (a.r + b.r) * (1.18f - 0.03f * s);
                    f += (d - rest) * (2.0f + 1.2f * s);
                }
                a.ax += ux * f;
                a.ay += uy * f;
                b.ax -= ux * f;
                b.ay -= uy * f;
            }
        }

        // 3) 적분 + 벽
        float damping = (float) Math.exp(-3.5f * dt);
        for (Body b : list) {
            if (!b.pinned) {
                b.vx = clamp((b.vx + b.ax * dt) * damping, -MAX_SPEED, MAX_SPEED);
                b.vy = clamp((b.vy + b.ay * dt) * damping, -MAX_SPEED, MAX_SPEED);
                b.x += b.vx * dt;
                b.y += b.vy * dt;
            }
            float m = b.r + 4f;
            if (worldWidth > 2 * m) {
                if (b.x < m) {
                    b.x = m;
                    b.vx = Math.abs(b.vx) * 0.3f;
                } else if (b.x > worldWidth - m) {
                    b.x = worldWidth - m;
                    b.vx = -Math.abs(b.vx) * 0.3f;
                }
            }
            if (worldHeight > 2 * m) {
                if (b.y < m) {
                    b.y = m;
                    b.vy = Math.abs(b.vy) * 0.3f;
                } else if (b.y > worldHeight - m) {
                    b.y = worldHeight - m;
                    b.vy = -Math.abs(b.vy) * 0.3f;
                }
            }
        }
    }

    private void place(Body b, boolean initial) {
        Body anchor = null;
        if (!initial) {
            for (String id : b.links.keySet()) {
                Body other = bodies.get(id);
                if (other != null && other.placed) {
                    anchor = other;
                    break;
                }
            }
        }
        if (anchor != null) {
            // 새로 도착한 기사는 관련 기사 옆에서 "퐁" 하고 생겨난다
            float ang = random.nextFloat() * 2f * (float) Math.PI;
            float dist = anchor.r + b.spec.radiusDp() + 10f;
            b.x = anchor.x + (float) Math.cos(ang) * dist;
            b.y = anchor.y + (float) Math.sin(ang) * dist;
            b.appear = 0f;
        } else {
            int i = spiralIndex++;
            float ang = i * 2.39996f; // golden angle
            float rad = 34f * (float) Math.sqrt(i);
            b.x = worldWidth / 2f + (float) Math.cos(ang) * rad;
            b.y = worldHeight / 2f + (float) Math.sin(ang) * rad * 1.3f;
            b.appear = -0.04f * Math.min(i, 25); // 순서대로 톡톡 등장
        }
        b.r = b.spec.radiusDp();
        b.placed = true;
    }

    /** 묶기·풀기 성공 진동. CONFIRM 은 안드로이드 11(API 30)부터라 그 전 기기는 길게 누름 진동으로 */
    private void confirmHaptic() {
        performHapticFeedback(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                ? android.view.HapticFeedbackConstants.CONFIRM
                : android.view.HapticFeedbackConstants.LONG_PRESS);
    }

    /**
     * 수정 모드에서 버블을 놓았을 때.
     * - 다른 버블 위에 겹쳐 놓으면: 두 기사 묶기
     * - 아니면: 직접 묶어 둔 버블에게서 멀리 떼어 놓은 만큼 묶음 풀기
     */
    private void editDrop(Body moving) {
        Body target = dropTarget(moving);
        if (target != null) {
            if (nodeDropListener != null) {
                confirmHaptic();
                nodeDropListener.onNodeDrop(moving.id(), target.id());
            }
            return;
        }
        if (nodeDetachListener == null) return;
        // AI 가 이은 것이든 직접 묶은 것이든, 연결이 끊어질 만큼(BRIDGE_REACH) 떼어 놓으면 푼다
        for (Map.Entry<String, Integer> e : new ArrayList<>(moving.links.entrySet())) {
            Body partner = bodies.get(e.getKey());
            if (partner == null) continue;
            float d = (float) Math.hypot(partner.x - moving.x, partner.y - moving.y);
            if (d > (partner.r + moving.r) * BRIDGE_REACH) {
                confirmHaptic();
                moving.links.remove(partner.id());
                partner.links.remove(moving.id());
                nodeDetachListener.onNodeDetach(moving.id(), partner.id());
                List<MapEdge> left = new ArrayList<>();
                for (MapEdge edge : edges) {
                    boolean thisPair = (edge.a().equals(moving.id()) && edge.b().equals(partner.id()))
                            || (edge.b().equals(moving.id()) && edge.a().equals(partner.id()));
                    if (!thisPair) left.add(edge);
                }
                edges = regroup(left);
            }
        }
    }

    /** 끌고 있는 버블과 겹친 버블 (수정 모드에서는 버블이 서로 밀어내지 않아 쉽게 겹친다) */
    @Nullable
    private Body dropTarget(Body moving) {
        Body best = null;
        float bestD = Float.MAX_VALUE;
        for (Body b : list) {
            if (b == moving || !b.placed) continue;
            float d = (float) Math.hypot(b.x - moving.x, b.y - moving.y);
            if (d < (b.r + moving.r) * 0.7f && d < bestD) {
                bestD = d;
                best = b;
            }
        }
        return best;
    }

    /** 월드 좌표(dp)로 버블 찾기 */
    @Nullable
    private Body hit(float x, float y) {
        Body best = null;
        float bestD2 = Float.MAX_VALUE;
        for (Body b : list) {
            if (!b.placed) continue;
            float d2 = (b.x - x) * (b.x - x) + (b.y - y) * (b.y - y);
            if (d2 < bestD2) {
                bestD2 = d2;
                best = b;
            }
        }
        if (best == null) return null;
        return Math.sqrt(bestD2) <= best.r + 10f / zoom ? best : null;
    }

    private float toWorldX(float screenX) {
        return (screenX - panX) / (k * zoom);
    }

    private float toWorldY(float screenY) {
        return (screenY - panY) / (k * zoom);
    }

    // ───────────────────────── 프레임 루프 ─────────────────────────

    /** 화면에 보일 때만 시뮬레이션을 돌린다 (배터리 절약) */
    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible) start();
        else stop();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void start() {
        if (running) return;
        running = true;
        lastFrameNanos = 0L;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    private void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
    }

    // ───────────────────────── 터치 ─────────────────────────

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                primaryId = event.getPointerId(0);
                downX = lastX = event.getX();
                downY = lastY = event.getY();
                dragged = hit(toWorldX(downX), toWorldY(downY));
                moved = 0f;
                active = false; // 터치 슬롭을 넘기 전에는 탭일 수 있음
                baselineValid = false;
                longPressed = false;
                if (dragged != null) postDelayed(longPressCheck, ViewConfiguration.getLongPressTimeout());
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP: {
                // 두 번째 손가락이 닿으면 버블 드래그를 놓고 핀치 모드로
                if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
                    removeCallbacks(longPressCheck);
                    if (dragged != null) dragged.pinned = false;
                    dragged = null;
                    active = true;
                }
                baselineValid = false; // 손가락 수가 바뀌면 기준점을 다시 잡는다
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                int primaryIndex = event.findPointerIndex(primaryId);
                float px = primaryIndex >= 0 ? event.getX(primaryIndex) : event.getX(0);
                float py = primaryIndex >= 0 ? event.getY(primaryIndex) : event.getY(0);
                float pdx = px - lastX;
                float pdy = py - lastY;
                lastX = px;
                lastY = py;

                if (longPressed) return true;
                if (!active) {
                    moved += (float) Math.hypot(pdx, pdy);
                    if (moved < touchSlop) return true;
                    active = true;
                    removeCallbacks(longPressCheck);
                    if (dragged != null) dragged.pinned = true;
                }

                Body b = dragged;
                if (b != null && primaryIndex >= 0) {
                    float wdx = pdx / (k * zoom);
                    float wdy = pdy / (k * zoom);
                    b.x += wdx;
                    b.y += wdy;
                    // 놓았을 때 살짝 던져지도록 속도 기록
                    b.vx = wdx * 40f;
                    b.vy = wdy * 40f;
                } else {
                    pinchOrPan(event);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                removeCallbacks(longPressCheck);
                if (editMode && active && !longPressed && dragged != null) editDrop(dragged);
                if (!active && !longPressed && nodeClickListener != null) {
                    Body tapped = hit(toWorldX(downX), toWorldY(downY));
                    if (tapped != null) {
                        performClick();
                        nodeClickListener.onNodeClick(tapped.id());
                    }
                }
                release();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                release();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void release() {
        removeCallbacks(longPressCheck);
        if (dragged != null) dragged.pinned = false;
        dragged = null;
        primaryId = -1;
    }

    /** 모든 손가락의 중심 이동 = 이동, 손가락 사이 거리 변화 = 확대/축소 */
    private void pinchOrPan(MotionEvent event) {
        int n = event.getPointerCount();
        float sx = 0f, sy = 0f;
        for (int i = 0; i < n; i++) {
            sx += event.getX(i);
            sy += event.getY(i);
        }
        float cx = sx / n;
        float cy = sy / n;
        float span = 0f;
        for (int i = 0; i < n; i++) span += (float) Math.hypot(event.getX(i) - cx, event.getY(i) - cy);
        span /= n;

        if (baselineValid) {
            float zoomChange = (n > 1 && prevSpan > 0f && span > 0f) ? span / prevSpan : 1f;
            transform(cx, cy, cx - prevCx, cy - prevCy, zoomChange);
        }
        prevCx = cx;
        prevCy = cy;
        prevSpan = span;
        baselineValid = true;
    }

    // ───────────────────────── 그리기 ─────────────────────────

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        float t = time;

        // 0) 점 격자 배경 (지도를 따라 움직임)
        float gridStep = Math.max(22 * k * zoom, 8 * k);
        int cols = (int) (getWidth() / gridStep) + 2;
        int rows = (int) (getHeight() / gridStep) + 2;
        if (gridPoints.length < cols * rows * 2) gridPoints = new float[cols * rows * 2];
        int count = 0;
        float startX = ((panX % gridStep) + gridStep) % gridStep;
        for (float gy = ((panY % gridStep) + gridStep) % gridStep; gy < getHeight(); gy += gridStep) {
            for (float gx = startX; gx < getWidth(); gx += gridStep) {
                if (count + 2 > gridPoints.length) break;
                gridPoints[count++] = gx;
                gridPoints[count++] = gy;
            }
        }
        canvas.drawPoints(gridPoints, 0, count, gridPaint);

        // 화면에 보이는 월드 영역 (밖에 있는 버블은 그리지 않음)
        float viewLeft = -panX / (k * zoom);
        float viewTop = -panY / (k * zoom);
        float viewRight = viewLeft + getWidth() / (k * zoom);
        float viewBottom = viewTop + getHeight() / (k * zoom);

        canvas.save();
        canvas.translate(panX, panY);
        canvas.scale(zoom, zoom);

        // 1) 그림자
        float shadowOffset = 4 * k;
        fill.setShader(null);
        fill.setColor(0x1A000000);
        for (Body b : list) {
            if (b.spec.faded()) continue; // 흐린 버블은 그림자 없이 가볍게
            if (!b.placed || !visible(b, 8f, viewLeft, viewTop, viewRight, viewBottom)) continue;
            float r = b.drawRadius(t) * k;
            if (r <= 0.5f) continue;
            canvas.drawCircle(b.x * k, b.y * k + shadowOffset, r * 1.02f, fill);
        }

        // 2) 이어진 버블 덩어리 뒤에 반투명 배경 하나 (선 여러 개가 아니라 한 덩어리로 보이게)
        drawGroupHalos(canvas, t);

        // 3) 끈적한 메타볼 브리지
        int pi = 0;
        for (MapEdge e : edges) {
            Body a = bodies.get(e.a());
            Body b = bodies.get(e.b());
            if (a == null || b == null || !a.placed || !b.placed) continue;
            if (!visible(a, 300f, viewLeft, viewTop, viewRight, viewBottom)
                    && !visible(b, 300f, viewLeft, viewTop, viewRight, viewBottom)) continue;
            float ra = a.drawRadius(t) * k;
            float rb = b.drawRadius(t) * k;
            if (ra < 2f || rb < 2f) continue;
            float cax = a.x * k, cay = a.y * k;
            float cbx = b.x * k, cby = b.y * k;
            float dist = (float) Math.hypot(cbx - cax, cby - cay);
            float reach = (ra + rb) * BRIDGE_REACH;
            if (dist >= reach || dist < 1f) continue;

            float stretch = clamp((ra + rb) * 1.1f / dist, 0.25f, 1f);
            float snap = clamp((reach - dist) / (reach * 0.25f), 0f, 1f); // 끊어지기 직전엔 가늘게
            float grow = Math.min(a.appearClamped(), b.appearClamped());
            float neck = Math.min(ra, rb) * (0.08f + 0.05f * e.strength()) * stretch * snap * grow;

            if (pi >= pathPool.size()) pathPool.add(new Path());
            Path path = pathPool.get(pi++);
            if (gooBridge(path, cax, cay, ra, cbx, cby, rb, neck)) {
                float ux = (cbx - cax) / dist;
                float uy = (cby - cay) / dist;
                float sa = Math.min(ra, dist * 0.45f);
                float sb = Math.min(rb, dist * 0.45f);
                fill.setColor(0xFFFFFFFF);
                fill.setShader(new LinearGradient(
                        cax + ux * sa, cay + uy * sa, cbx - ux * sb, cby - uy * sb,
                        a.fillColor(), b.fillColor(), Shader.TileMode.CLAMP));
                canvas.drawPath(path, fill);
                fill.setShader(null);
            }
        }

        // 4) 버블
        boolean showLabels = zoom >= 0.45f; // 너무 작게 축소하면 글자는 생략
        for (Body b : list) {
            if (!b.placed || !visible(b, 24f, viewLeft, viewTop, viewRight, viewBottom)) continue;
            float r = b.drawRadius(t) * k;
            if (r <= 0.5f) continue;
            float cx = b.x * k;
            float cy = b.y * k;
            MapNodeSpec spec = b.spec;

            if (spec.recommended()) {
                float pulse = (t * 0.6f + b.phase) % 1f;
                stroke.setPathEffect(null);
                stroke.setStrokeWidth(2 * k);
                stroke.setColor(Ui.withAlpha(spec.color(), 0.55f * (1f - pulse)));
                canvas.drawCircle(cx, cy, r + 4 * k + pulse * 14 * k, stroke);
                stroke.setPathEffect(dash);
                stroke.setStrokeWidth(1.5f * k);
                stroke.setColor(spec.color());
                canvas.drawCircle(cx, cy, r + 5 * k, stroke);
                stroke.setPathEffect(null);
            }

            fill.setColor(b.fillColor());
            canvas.drawCircle(cx, cy, r, fill);
            if (!spec.faded()) {
                // 물방울 광택
                fill.setColor(0x2EFFFFFF);
                canvas.drawCircle(cx - r * 0.30f, cy - r * 0.34f, r * 0.42f, fill);
            }

            if (showLabels) {
                float baseR = spec.radiusDp() * k;
                StaticLayout label = labelLayout(spec.label(), Math.max(1, (int) (baseR * 1.8f)), spec.faded());
                float s = clamp(r / baseR, 0f, 1.2f);
                canvas.save();
                canvas.scale(s, s, cx, cy);
                canvas.translate(cx - label.getWidth() / 2f, cy - label.getHeight() / 2f);
                label.draw(canvas);
                canvas.restore();
            }

            // 새 기사 표시
            if (spec.isNew()) {
                float px = cx + r * 0.70f;
                float py = cy - r * 0.70f;
                fill.setColor(0xFFFFFFFF);
                canvas.drawCircle(px, py, 7 * k, fill);
                fill.setColor(0xFFFF3B30);
                canvas.drawCircle(px, py, 5 * k, fill);
            }
            // 하이라이트 개수 배지
            if (spec.highlightCount() > 0 && showLabels) {
                float px = cx + r * 0.70f;
                float py = cy + r * 0.70f;
                fill.setColor(0xFFFFFFFF);
                canvas.drawCircle(px, py, 10 * k, fill);
                badgePaint.setColor(spec.color());
                float baseline = py - (badgePaint.ascent() + badgePaint.descent()) / 2f;
                canvas.drawText(String.valueOf(spec.highlightCount()), px, baseline, badgePaint);
            }
        }
        canvas.restore();
    }

    private static boolean visible(Body b, float margin, float left, float top, float right, float bottom) {
        return b.x + b.r + margin >= left && b.x - b.r - margin <= right
                && b.y + b.r + margin >= top && b.y - b.r - margin <= bottom;
    }

    /** 버블 라벨 글자 배치 (최대 3줄, 가운데 정렬). 같은 라벨은 다시 계산하지 않도록 저장해 둔다 */
    private StaticLayout labelLayout(String text, int width, boolean faded) {
        String key = (faded ? "f" : "n") + width + "|" + text;
        StaticLayout layout = labelCache.get(key);
        if (layout == null) {
            if (labelCache.size() > 256) labelCache.clear();
            layout = StaticLayout.Builder.obtain(text, 0, text.length(), faded ? fadedLabelPaint : labelPaint, width)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(3)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setIncludePad(false)
                    .build();
            labelCache.put(key, layout);
        }
        return layout;
    }

    /**
     * 두 원 사이의 메타볼 "목" 모양 Path 를 만든다.
     * 각 원 위 접점에서 원의 접선 방향으로 핸들을 뻗는 cubic 곡선 두 개로 이루어져
     * 원과 이음새 없이(G1 연속) 이어지고, 가운데 목의 반폭이 neck 이 되도록 핸들 길이를 계산한다.
     */
    private static boolean gooBridge(Path path, float c1x, float c1y, float r1,
                                     float c2x, float c2y, float r2, float neck) {
        float dx = c2x - c1x;
        float dy = c2y - c1y;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < 1f || d <= Math.abs(r1 - r2)) return false;
        float ux = dx / d;
        float uy = dy / d;
        float nx = -uy;
        float ny = ux;

        // 가까울수록 접점을 옆으로 벌려 두 원이 녹아 붙은 것처럼
        float spread = Math.max(BASE_SPREAD, (float) Math.acos(clamp(0.9f * d / (r1 + r2), -1f, 1f)));
        float cs = (float) Math.cos(spread);
        float sn = (float) Math.sin(spread);
        float gap = d - (r1 + r2) * cs;
        if (gap <= 0f) return false;

        // 목 반폭 = (r1+r2)·sin/2 − ¾·k·cos  →  k 역산, 곡선이 꼬이지 않게 상한
        float kk = clamp(((r1 + r2) * sn / 2f - neck) * 4f / (3f * Math.max(cs, 0.05f)), 0f, gap / (2f * sn));

        float p1x = c1x + r1 * (cs * ux + sn * nx), p1y = c1y + r1 * (cs * uy + sn * ny);
        float p2x = c1x + r1 * (cs * ux - sn * nx), p2y = c1y + r1 * (cs * uy - sn * ny);
        float p3x = c2x + r2 * (-cs * ux + sn * nx), p3y = c2y + r2 * (-cs * uy + sn * ny);
        float p4x = c2x + r2 * (-cs * ux - sn * nx), p4y = c2y + r2 * (-cs * uy - sn * ny);

        path.reset();
        path.moveTo(p1x, p1y);
        path.cubicTo(
                p1x + (sn * ux - cs * nx) * kk, p1y + (sn * uy - cs * ny) * kk,
                p3x + (-sn * ux - cs * nx) * kk, p3y + (-sn * uy - cs * ny) * kk,
                p3x, p3y);
        path.lineTo(p4x, p4y);
        path.cubicTo(
                p4x + (-sn * ux + cs * nx) * kk, p4y + (-sn * uy + cs * ny) * kk,
                p2x + (sn * ux + cs * nx) * kk, p2y + (sn * uy + cs * ny) * kk,
                p2x, p2y);
        path.close();
        return true;
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float x = t - 1f;
        return 1f + c3 * x * x * x + c1 * x * x;
    }

    /**
     * 그룹(2개 이상) 뒤에 반투명한 덩어리 하나를 깐다.
     * 그룹과 색은 데이터가 바뀔 때 {@link #regroup} 에서 정해 두므로, 끌고 다녀도 다른 그룹과 섞이지 않는다.
     * 한 레이어에 불투명하게 그린 뒤 레이어 전체를 한 번에 반투명하게 합쳐, 겹친 곳이 진해지지 않는다.
     * (같은 그룹 안 연결은 다리가 보이는 거리 안에 있을 때만 굵은 선으로 잇는다)
     */
    private void drawGroupHalos(Canvas canvas, float t) {
        boolean any = false;
        for (Body b : list) {
            if (b.groupSize >= 2 && b.placed) {
                any = true;
                break;
            }
        }
        if (!any) return;
        int save = canvas.saveLayerAlpha(null, GROUP_HALO_ALPHA);
        haloPaint.setShader(null);
        haloPaint.setStyle(Paint.Style.FILL);
        for (Body m : list) {
            if (m.groupSize < 2 || !m.placed) continue;
            float r = m.drawRadius(t);
            if (r < 1f) continue;
            haloPaint.setColor(m.groupColor);
            canvas.drawCircle(m.x * k, m.y * k, r * k * 1.3f, haloPaint);
        }
        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeCap(Paint.Cap.ROUND);
        for (MapEdge e : edges) {
            Body a = bodies.get(e.a());
            Body b = bodies.get(e.b());
            if (a == null || b == null || !a.placed || !b.placed || !a.group.equals(b.group)) continue;
            float ra = a.drawRadius(t);
            float rb = b.drawRadius(t);
            if (ra < 1f || rb < 1f) continue;
            float d = (float) Math.hypot(b.x - a.x, b.y - a.y);
            if (d >= (ra + rb) * BRIDGE_REACH) continue;
            haloPaint.setColor(a.groupColor);
            haloPaint.setStrokeWidth(Math.min(ra, rb) * k * 1.7f);
            canvas.drawLine(a.x * k, a.y * k, b.x * k, b.y * k, haloPaint);
        }
        canvas.restoreToCount(save);
    }

    /** 합집합-찾기: 이 버블이 속한 덩어리의 대표 id */
    private static String find(Map<String, String> parent, String id) {
        String root = id;
        while (parent.containsKey(root)) root = parent.get(root);
        // 경로 압축
        String cur = id;
        while (!cur.equals(root)) {
            String next = parent.get(cur);
            parent.put(cur, root);
            cur = next;
        }
        return root;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
