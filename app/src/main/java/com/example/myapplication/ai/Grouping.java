package com.example.myapplication.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 연결(관계)로 기사들을 그룹(덩어리)으로 나누기. 버블 지도와 '모은 소식'이 똑같이 쓴다.
 *
 * - 강한 연결부터 차례로 묶는다
 * - 혼자인 기사는 아무 그룹에나 붙을 수 있다
 * - 이미 2개 이상인 그룹끼리는 강한 연결(세기 {@link #STRONG} 이상, 사용자가 직접 묶은 것 포함)이 있을 때만 합친다
 * - 한 그룹은 최대 maxGroup 개 (직접 묶은 것은 예외)
 * 그룹 사이를 잇던 약한 연결은 버린다 (A-B, B-C, C-D 처럼 사슬로 이어져 주제가 섞이는 것을 막는다).
 */
public final class Grouping {
    private Grouping() {
    }

    public static final int STRONG = 3;
    /** 한 그룹에 넣는 기사 수. 더 많으면 버블이 한 덩어리로 뭉개져 읽기 어렵다. */
    public static final int MAX_GROUP = 6;

    /** 연결 하나 (strength: 1~3 = AI, userStrength 이상 = 사용자가 직접 묶음) */
    public record Link(String a, String b, int strength) {
    }

    /**
     * @param group 기사 id → 그룹 대표 id
     * @param size  그룹 대표 id → 그룹 크기
     * @param kept  남긴 연결 (같은 그룹 안의 연결만)
     */
    public record Result(Map<String, String> group, Map<String, Integer> size, List<Link> kept) {
        public String groupOf(String id) {
            String g = group.get(id);
            return g != null ? g : id;
        }

        public int sizeOf(String id) {
            return size.getOrDefault(groupOf(id), 1);
        }
    }

    public static Result group(List<String> ids, List<Link> links, int maxGroup, int userStrength) {
        Map<String, String> parent = new HashMap<>();
        Map<String, Integer> size = new HashMap<>();
        for (String id : ids) size.put(id, 1);
        List<Link> sorted = new ArrayList<>(links);
        sorted.sort((x, y) -> Integer.compare(y.strength(), x.strength()));
        List<Link> kept = new ArrayList<>();
        for (Link l : sorted) {
            if (!size.containsKey(l.a()) && !parent.containsKey(l.a())) continue;
            if (!size.containsKey(l.b()) && !parent.containsKey(l.b())) continue;
            String ra = find(parent, l.a());
            String rb = find(parent, l.b());
            if (ra.equals(rb)) {
                kept.add(l);
                continue;
            }
            int sa = size.getOrDefault(ra, 1);
            int sb = size.getOrDefault(rb, 1);
            boolean user = l.strength() >= userStrength;
            boolean canJoin = user || ((sa == 1 || sb == 1 || l.strength() >= STRONG) && sa + sb <= maxGroup);
            if (!canJoin) continue;
            parent.put(ra, rb);
            size.put(rb, sa + sb);
            kept.add(l);
        }
        Map<String, String> group = new HashMap<>();
        for (String id : ids) group.put(id, find(parent, id));
        return new Result(group, size, kept);
    }

    private static String find(Map<String, String> parent, String id) {
        String root = id;
        while (parent.containsKey(root)) root = parent.get(root);
        String cur = id;
        while (!cur.equals(root)) {
            String next = parent.get(cur);
            parent.put(cur, root);
            cur = next;
        }
        return root;
    }
}
