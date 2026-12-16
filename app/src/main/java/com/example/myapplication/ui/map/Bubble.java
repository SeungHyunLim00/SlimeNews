package com.example.myapplication.ui.map;

import java.util.HashMap;
import java.util.Map;

/** 움직이는 버블 하나. 길이 단위는 모두 dp다. 위치는 {@link BubblePhysics}가 정한다. */
final class Bubble {

    private static final float WOBBLE = 0.025f;

    /** 무엇을 그릴지. 하이라이트를 더 칠하거나 제목을 고치면 새것으로 바뀐다. */
    MapNodeSpec spec;

    float x;
    float y;
    float vx;
    float vy;
    float ax;
    float ay;
    /** 지금 반지름. spec의 반지름을 향해 조금씩 따라간다. */
    float radius;

    /** 처음 자리를 정했는지. 지도 크기를 알아야 정할 수 있어서 만들자마자는 false다. */
    boolean placed = false;
    /** 사용자가 손으로 잡고 있는지. 잡고 있는 동안에는 힘을 받지 않는다. */
    boolean held = false;
    /** 나타나는 정도. 0보다 작으면 아직 차례를 기다리는 중이고 1이면 다 나타났다. */
    float appear = 0f;
    /** 버블마다 다르게 흔들리게 하는 값 */
    private final float phase;

    /** 이어진 버블의 id와 연결 세기 */
    final Map<String, Integer> links = new HashMap<>();
    /** 속한 그룹의 대표 id. 혼자면 자기 id */
    String group;
    int groupSize = 1;
    int groupColor;

    Bubble(MapNodeSpec spec, float phase) {
        this.spec = spec;
        this.phase = phase;
        radius = spec.radiusDp();
        group = spec.id();
        groupColor = spec.color();
    }

    String id() {
        return spec.id();
    }

    float phase() {
        return phase;
    }

    float appeared() {
        return Math.max(0f, Math.min(1f, appear));
    }

    /** 화면에 그릴 반지름. 나타날 때는 살짝 넘쳤다 돌아오고, 그 뒤에는 숨 쉬듯 조금씩 커졌다 작아진다. */
    float drawRadius(float time) {
        float a = appeared();
        if (a <= 0f) {
            return 0f;
        }
        return radius * easeOutBack(a) * (1f + WOBBLE * (float) Math.sin(time * 1.7f + phase));
    }

    float distanceTo(Bubble other) {
        return (float) Math.hypot(other.x - x, other.y - y);
    }

    private static float easeOutBack(float t) {
        float overshoot = 1.70158f;
        float x = t - 1f;
        return 1f + (overshoot + 1f) * x * x * x + overshoot * x * x;
    }
}
