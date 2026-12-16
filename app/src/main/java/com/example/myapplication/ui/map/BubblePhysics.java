package com.example.myapplication.ui.map;

import androidx.annotation.Nullable;

import com.example.myapplication.ai.Grouping;
import com.example.myapplication.data.Relation;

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
 * 버블이 어디에 있을지 계산한다. 화면을 몰라도 돌아가서 단위 테스트로 확인할 수 있다.
 *
 * <p>버블마다 받는 힘을 더해 속도를 바꾸고, 속도만큼 자리를 옮기는 일을 프레임마다 되풀이한다. 힘은 네 가지다.
 * 가운데로 모으는 힘, 같은 그룹끼리 모으는 힘, 서로 밀어내는 힘, 이어진 버블을 당기는 용수철.
 *
 * <p>아래 숫자들은 공식에서 나온 값이 아니라 눈으로 보면서 맞춘 값이다.
 */
final class BubblePhysics {

    /** 이어진 두 버블이 반지름 합의 이 배수보다 멀어지면 다리가 끊긴다. */
    static final float BRIDGE_REACH = 1.8f;

    private static final float CENTER_PULL = 0.6f;
    /**
     * 그룹 중심으로 당기는 세기. 이 힘이 없으면 다른 그룹의 버블이 사이에 끼었을 때 밀어내는 힘과 비겨서,
     * 같은 그룹인데도 떨어진 채 멈춘다.
     */
    private static final float GROUP_PULL = 1.0f;
    private static final float DRIFT = 5f;

    private static final float REPULSION_LINKED = 200_000f;
    private static final float REPULSION_SAME_GROUP = 1_500_000f;
    private static final float REPULSION_OTHER_GROUP = 2_600_000f;

    /** 버블 사이에 남길 간격 */
    private static final float GAP_LINKED = 2f;
    private static final float GAP_SAME_GROUP = 14f;
    private static final float GAP_OTHER_GROUP = 46f;

    private static final float MAX_SPEED = 700f;
    private static final float FRICTION = 3.5f;
    private static final float WALL_MARGIN = 4f;
    private static final float WALL_BOUNCE = 0.3f;

    /** 이만큼 겹쳐야 포갠 것으로 본다. 1이면 살짝만 닿아도 묶여 버린다. */
    private static final float OVERLAP = 0.7f;

    /** 그룹 색을 정할 때 진한 버블은 흐린 버블의 세 배로 친다. */
    private static final int VOTE_HIGHLIGHTED = 3;
    private static final int VOTE_FADED = 1;

    private static final float GOLDEN_ANGLE = 2.39996f;

    private final Map<String, Bubble> bubbleById = new LinkedHashMap<>();
    private final List<Bubble> bubbles = new ArrayList<>();
    private List<MapEdge> edges = Collections.emptyList();
    /** 그룹마다 x의 합, y의 합, 개수. 프레임마다 새로 만들지 않으려고 필드로 둔다. */
    private final Map<String, float[]> groupSums = new HashMap<>();

    // 새 버블을 놓는 각도에 쓴다. 켤 때마다 배치가 크게 달라지지 않도록 씨앗값을 고정한다.
    private final Random random = new Random(7);
    private int spiralIndex = 0;
    private float width = 0f;
    private float height = 0f;
    private float time = 0f;

    List<Bubble> bubbles() {
        return bubbles;
    }

    /** 같은 그룹 안의 연결만 들어 있다. */
    List<MapEdge> edges() {
        return edges;
    }

    @Nullable
    Bubble bubble(String id) {
        return bubbleById.get(id);
    }

    float time() {
        return time;
    }

    void setSize(float width, float height) {
        this.width = width;
        this.height = height;
    }

    /** 버블과 연결을 바꾼다. 전부터 있던 버블은 자리를 지키고 새 버블만 나타난다. */
    void setData(List<MapNodeSpec> specs, List<MapEdge> newEdges) {
        Set<String> ids = new HashSet<>();
        for (MapNodeSpec spec : specs) {
            ids.add(spec.id());
        }
        bubbleById.keySet().retainAll(ids);
        for (MapNodeSpec spec : specs) {
            Bubble existing = bubbleById.get(spec.id());
            if (existing == null) {
                bubbleById.put(spec.id(), new Bubble(spec, (float) (Math.random() * 2 * Math.PI)));
            } else {
                existing.spec = spec;
            }
        }
        bubbles.clear();
        bubbles.addAll(bubbleById.values());
        regroup(newEdges);
    }

    // 그룹

    /**
     * 그룹을 다시 나눈다. 데이터가 바뀔 때만 하므로 버블을 끌고 다녀도 그룹과 색은 그대로다.
     *
     * <p>그룹 사이를 잇는 약한 연결은 여기서 버려진다. 남겨 두면 약한 연결이 사슬처럼 이어져 주제가 다른
     * 기사까지 한 덩어리가 된다.
     */
    private void regroup(List<MapEdge> allEdges) {
        List<Grouping.Link> links = new ArrayList<>();
        for (MapEdge e : allEdges) {
            if (bubbleById.containsKey(e.a()) && bubbleById.containsKey(e.b())) {
                links.add(new Grouping.Link(e.a(), e.b(), e.strength()));
            }
        }
        Grouping.Result groups = Grouping.group(
                new ArrayList<>(bubbleById.keySet()), links, Grouping.MAX_GROUP, Relation.USER);

        for (Bubble b : bubbles) {
            b.group = groups.groupOf(b.id());
            b.groupSize = groups.sizeOf(b.id());
            b.links.clear();
        }
        edges = new ArrayList<>();
        for (Grouping.Link link : groups.kept()) {
            edges.add(new MapEdge(link.a(), link.b(), link.strength()));
            bubbleById.get(link.a()).links.put(link.b(), link.strength());
            bubbleById.get(link.b()).links.put(link.a(), link.strength());
        }
        updateGroupColors();
    }

    /** 그룹 배경은 그룹 안에 가장 많은 분야의 색으로 칠한다. */
    private void updateGroupColors() {
        Map<String, Map<Integer, Integer>> votesByGroup = new HashMap<>();
        for (Bubble b : bubbles) {
            votesByGroup.computeIfAbsent(b.group, g -> new LinkedHashMap<>())
                    .merge(b.spec.color(), b.spec.faded() ? VOTE_FADED : VOTE_HIGHLIGHTED, Integer::sum);
        }
        for (Bubble b : bubbles) {
            int mostVotes = 0;
            for (Map.Entry<Integer, Integer> vote : votesByGroup.get(b.group).entrySet()) {
                if (vote.getValue() > mostVotes) {
                    mostVotes = vote.getValue();
                    b.groupColor = vote.getKey();
                }
            }
        }
    }

    // 한 프레임

    /**
     * dt초만큼 움직인다.
     *
     * @param frozen 수정 모드. 크기가 바뀌고 나타나는 것은 그대로 두고 자리만 고정한다
     */
    void step(float dt, boolean frozen) {
        time += dt;
        if (width <= 0f || height <= 0f) {
            return; // 아직 화면 크기를 모른다
        }
        placeNewBubbles();
        for (Bubble b : bubbles) {
            b.radius += (b.spec.radiusDp() - b.radius) * Math.min(1f, dt * 5f);
            b.appear = Math.min(1f, b.appear + dt * 1.8f);
        }
        if (frozen) {
            stop();
            return;
        }
        pullToCenter();
        pullToGroup();
        pushAndPullPairs();
        move(dt);
    }

    /** 모든 버블을 그 자리에 세운다. */
    void stop() {
        for (Bubble b : bubbles) {
            b.vx = 0f;
            b.vy = 0f;
        }
    }

    private void pullToCenter() {
        // 세로로 긴 화면에서는 위아래로 당기는 힘을 줄여서 버블이 화면 모양대로 퍼지게 한다.
        float aspect = clamp(width / height, 0.45f, 1f);
        for (Bubble b : bubbles) {
            float driftX = (float) Math.sin(time * 0.6f + b.phase()) * DRIFT;
            float driftY = (float) Math.cos(time * 0.5f + b.phase() * 1.3f) * DRIFT;
            b.ax = (width / 2f - b.x) * CENTER_PULL + driftX;
            b.ay = (height / 2f - b.y) * CENTER_PULL * aspect * 0.7f + driftY;
        }
    }

    private void pullToGroup() {
        groupSums.clear();
        for (Bubble b : bubbles) {
            if (b.groupSize >= 2) {
                float[] sum = groupSums.computeIfAbsent(b.group, g -> new float[3]);
                sum[0] += b.x;
                sum[1] += b.y;
                sum[2] += 1f;
            }
        }
        for (Bubble b : bubbles) {
            if (b.groupSize >= 2) {
                float[] sum = groupSums.get(b.group);
                b.ax += (sum[0] / sum[2] - b.x) * GROUP_PULL;
                b.ay += (sum[1] / sum[2] - b.y) * GROUP_PULL;
            }
        }
    }

    /** 모든 쌍을 한 번씩 본다. 버블이 두 배가 되면 네 배 느려지므로 이 안에서는 객체를 만들지 않는다. */
    private void pushAndPullPairs() {
        for (int i = 0; i < bubbles.size(); i++) {
            Bubble a = bubbles.get(i);
            for (int j = i + 1; j < bubbles.size(); j++) {
                Bubble b = bubbles.get(j);
                float dx = b.x - a.x;
                float dy = b.y - a.y;
                if (dx * dx + dy * dy < 0.01f) {
                    // 같은 자리에 있으면 어느 쪽으로 밀지 정할 수 없다. 조금 어긋난 것으로 친다.
                    dx = 0.1f + random.nextFloat() * 0.1f;
                    dy = 0.1f;
                }
                float distance = (float) Math.sqrt(dx * dx + dy * dy);
                float force = forceBetween(a, b, distance);
                float fx = dx / distance * force;
                float fy = dy / distance * force;
                a.ax += fx;
                a.ay += fy;
                b.ax -= fx;
                b.ay -= fy;
            }
        }
    }

    /** @return 양수면 서로 당기고 음수면 밀어낸다 */
    private static float forceBetween(Bubble a, Bubble b, float distance) {
        int strength = a.links.getOrDefault(b.id(), 0);
        boolean linked = strength > 0;
        boolean sameGroup = a.group.equals(b.group);
        float radii = a.radius + b.radius;

        float repulsion = linked ? REPULSION_LINKED : sameGroup ? REPULSION_SAME_GROUP : REPULSION_OTHER_GROUP;
        float force = -repulsion / Math.max(distance * distance, 900f);

        float gap = linked ? GAP_LINKED : sameGroup ? GAP_SAME_GROUP : GAP_OTHER_GROUP;
        float tooClose = radii + gap - distance;
        if (tooClose > 0f) {
            force -= tooClose * (sameGroup ? 90f : 140f);
        }
        if (linked) {
            // 거의 맞닿을 만큼(반지름 합의 1.06~1.15배) 당겨야 한 덩어리로 보인다.
            float restLength = radii * (1.18f - 0.03f * strength);
            force += (distance - restLength) * (2.0f + 1.2f * strength);
        }
        return force;
    }

    private void move(float dt) {
        float damping = (float) Math.exp(-FRICTION * dt);
        for (Bubble b : bubbles) {
            if (!b.held) {
                b.vx = clamp((b.vx + b.ax * dt) * damping, -MAX_SPEED, MAX_SPEED);
                b.vy = clamp((b.vy + b.ay * dt) * damping, -MAX_SPEED, MAX_SPEED);
                b.x += b.vx * dt;
                b.y += b.vy * dt;
            }
            keepInside(b);
        }
    }

    private void keepInside(Bubble b) {
        float margin = b.radius + WALL_MARGIN;
        if (width > 2 * margin) {
            if (b.x < margin) {
                b.x = margin;
                b.vx = Math.abs(b.vx) * WALL_BOUNCE;
            } else if (b.x > width - margin) {
                b.x = width - margin;
                b.vx = -Math.abs(b.vx) * WALL_BOUNCE;
            }
        }
        if (height > 2 * margin) {
            if (b.y < margin) {
                b.y = margin;
                b.vy = Math.abs(b.vy) * WALL_BOUNCE;
            } else if (b.y > height - margin) {
                b.y = height - margin;
                b.vy = -Math.abs(b.vy) * WALL_BOUNCE;
            }
        }
    }

    // 처음 자리

    private void placeNewBubbles() {
        boolean firstTime = true;
        for (Bubble b : bubbles) {
            firstTime &= !b.placed;
        }
        for (Bubble b : bubbles) {
            if (b.placed) {
                continue;
            }
            Bubble neighbor = firstTime ? null : placedNeighborOf(b);
            if (neighbor != null) {
                placeNextTo(b, neighbor);
            } else {
                placeOnSpiral(b);
            }
            b.radius = b.spec.radiusDp();
            b.placed = true;
        }
    }

    @Nullable
    private Bubble placedNeighborOf(Bubble b) {
        for (String id : b.links.keySet()) {
            Bubble other = bubbleById.get(id);
            if (other != null && other.placed) {
                return other;
            }
        }
        return null;
    }

    private void placeNextTo(Bubble b, Bubble neighbor) {
        float angle = random.nextFloat() * 2f * (float) Math.PI;
        float distance = neighbor.radius + b.spec.radiusDp() + 10f;
        b.x = neighbor.x + (float) Math.cos(angle) * distance;
        b.y = neighbor.y + (float) Math.sin(angle) * distance;
        b.appear = 0f;
    }

    /** 해바라기 씨처럼 황금각으로 돌려 놓으면 몇 개든 고르게 퍼진다. 뒤에 놓는 것일수록 늦게 나타난다. */
    private void placeOnSpiral(Bubble b) {
        int i = spiralIndex++;
        float angle = i * GOLDEN_ANGLE;
        float distance = 34f * (float) Math.sqrt(i);
        b.x = width / 2f + (float) Math.cos(angle) * distance;
        b.y = height / 2f + (float) Math.sin(angle) * distance * 1.3f;
        b.appear = -0.04f * Math.min(i, 25);
    }

    // 손으로 만지기

    /** @param slop 버블을 이만큼 벗어나도 누른 것으로 친다 */
    @Nullable
    Bubble bubbleAt(float x, float y, float slop) {
        Bubble nearest = null;
        float nearestDistance = Float.MAX_VALUE;
        for (Bubble b : bubbles) {
            float distance = (float) Math.hypot(b.x - x, b.y - y);
            if (b.placed && distance < nearestDistance) {
                nearestDistance = distance;
                nearest = b;
            }
        }
        return nearest != null && nearestDistance <= nearest.radius + slop ? nearest : null;
    }

    /** moving과 가장 많이 포개진 버블. 없으면 null */
    @Nullable
    Bubble overlapping(Bubble moving) {
        Bubble nearest = null;
        float nearestDistance = Float.MAX_VALUE;
        for (Bubble b : bubbles) {
            if (b == moving || !b.placed) {
                continue;
            }
            float distance = b.distanceTo(moving);
            if (distance < (b.radius + moving.radius) * OVERLAP && distance < nearestDistance) {
                nearestDistance = distance;
                nearest = b;
            }
        }
        return nearest;
    }

    /**
     * 다리가 끊길 만큼 멀리 떨어진 연결을 지운다. AI가 이은 것과 사용자가 묶은 것을 가리지 않는다.
     *
     * @return 연결이 끊긴 상대 버블의 id
     */
    List<String> cutFarLinks(Bubble moving) {
        List<String> cut = new ArrayList<>();
        for (String id : moving.links.keySet()) {
            Bubble partner = bubbleById.get(id);
            if (partner != null && isBridgeBroken(moving, partner)) {
                cut.add(id);
            }
        }
        if (!cut.isEmpty()) {
            List<MapEdge> remaining = new ArrayList<>();
            for (MapEdge e : edges) {
                boolean isCut = (e.a().equals(moving.id()) && cut.contains(e.b()))
                        || (e.b().equals(moving.id()) && cut.contains(e.a()));
                if (!isCut) {
                    remaining.add(e);
                }
            }
            regroup(remaining);
        }
        return cut;
    }

    private static boolean isBridgeBroken(Bubble a, Bubble b) {
        return a.distanceTo(b) > (a.radius + b.radius) * BRIDGE_REACH;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
