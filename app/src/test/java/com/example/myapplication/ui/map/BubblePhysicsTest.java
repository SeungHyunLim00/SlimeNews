package com.example.myapplication.ui.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.data.Relation;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Bubble과 BubblePhysics가 패키지 안에서만 보여서 테스트도 같은 패키지에 둔다. */
public class BubblePhysicsTest {

    private static final float WIDTH = 360f;
    private static final float HEIGHT = 600f;
    private static final float FRAME = 1f / 60f;
    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;

    private final BubblePhysics physics = new BubblePhysics();

    @Before
    public void setUp() {
        physics.setSize(WIDTH, HEIGHT);
    }

    @Test
    public void linkedBubblesStickTogether() {
        physics.setData(Arrays.asList(red("a"), red("b")), Collections.singletonList(new MapEdge("a", "b", 2)));
        run(8f);
        assertTrue(gapRatio("a", "b") < BubblePhysics.BRIDGE_REACH);
    }

    @Test
    public void unrelatedBubblesKeepDistance() {
        physics.setData(Arrays.asList(red("a"), red("b")), Collections.emptyList());
        run(8f);
        assertTrue(gapRatio("a", "b") > 1.2f);
    }

    @Test
    public void bubblesStayInsideMap() {
        List<MapNodeSpec> specs = Arrays.asList(red("a"), red("b"), red("c"), red("d"), red("e"), red("f"));
        physics.setData(specs, Collections.emptyList());
        physics.bubbles().get(0).vx = 5000f;
        run(5f);
        for (Bubble b : physics.bubbles()) {
            assertTrue(b.id() + " x=" + b.x, b.x >= b.radius && b.x <= WIDTH - b.radius);
            assertTrue(b.id() + " y=" + b.y, b.y >= b.radius && b.y <= HEIGHT - b.radius);
        }
    }

    @Test
    public void frozenBubblesDoNotMove() {
        physics.setData(Arrays.asList(red("a"), red("b")), Collections.emptyList());
        run(1f);
        Bubble a = physics.bubble("a");
        float x = a.x;
        float y = a.y;
        for (int i = 0; i < 60; i++) {
            physics.step(FRAME, true);
        }
        assertEquals(x, a.x, 0f);
        assertEquals(y, a.y, 0f);
    }

    @Test
    public void newDataKeepsPositionOfExistingBubbles() {
        physics.setData(Collections.singletonList(red("a")), Collections.emptyList());
        run(2f);
        Bubble a = physics.bubble("a");
        physics.setData(Arrays.asList(red("a"), red("b")), Collections.emptyList());
        assertSame(a, physics.bubble("a"));
        assertTrue(a.placed);
    }

    @Test
    public void pullingApartCutsLink() {
        physics.setData(Arrays.asList(red("a"), red("b")),
                Collections.singletonList(new MapEdge("a", "b", Relation.USER)));
        run(3f);
        Bubble a = physics.bubble("a");
        assertTrue(physics.cutFarLinks(a).isEmpty());

        a.x = physics.bubble("b").x + 300f;
        assertEquals(Collections.singletonList("b"), physics.cutFarLinks(a));
        assertTrue(physics.edges().isEmpty());
        assertTrue(a.links.isEmpty());
        assertNotEquals(a.group, physics.bubble("b").group);
    }

    @Test
    public void findsBubbleUnderFinger() {
        physics.setData(Collections.singletonList(red("a")), Collections.emptyList());
        run(1f);
        Bubble a = physics.bubble("a");
        assertSame(a, physics.bubbleAt(a.x + a.radius + 5f, a.y, 10f));
        assertNull(physics.bubbleAt(a.x + a.radius + 15f, a.y, 10f));
    }

    @Test
    public void groupTakesMostCommonColor() {
        List<MapNodeSpec> specs = Arrays.asList(
                new MapNodeSpec("a", "a", BLUE, 26f, 0, true),
                new MapNodeSpec("b", "b", BLUE, 26f, 0, true),
                red("c"));
        physics.setData(specs, Arrays.asList(new MapEdge("a", "b", 3), new MapEdge("b", "c", 3)));
        // 흐린 파랑 두 개(2표)보다 진한 빨강 하나(3표)가 많다.
        assertEquals(RED, physics.bubble("a").groupColor);
        assertEquals(3, physics.bubble("a").groupSize);
    }

    private static MapNodeSpec red(String id) {
        return new MapNodeSpec(id, id, RED, 40f, 1, false);
    }

    private void run(float seconds) {
        for (float t = 0f; t < seconds; t += FRAME) {
            physics.step(FRAME, false);
        }
    }

    /** 1이면 맞닿아 있고, 클수록 떨어져 있다. */
    private float gapRatio(String first, String second) {
        Bubble a = physics.bubble(first);
        Bubble b = physics.bubble(second);
        return a.distanceTo(b) / (a.radius + b.radius);
    }
}
