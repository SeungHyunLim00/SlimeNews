package com.example.myapplication.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 서로 이어진 기사를 덩어리로 나눈다. 버블 지도와 '모은 소식'이 같이 쓴다.
 *
 * <p>강한 연결부터 차례로 묶는다. 혼자인 기사는 아무 데나 붙을 수 있지만, 이미 둘 이상인 덩어리끼리는
 * {@link #STRONG} 이상으로 이어져야 합친다. 그러지 않으면 A-B, B-C, C-D처럼 사슬로 이어져 주제가 섞인다.
 * 덩어리 사이에 남은 약한 연결은 버린다.
 *
 * <p>사용자가 직접 묶은 연결에는 크기 제한이 없다.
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
     * @param group 기사 id별 그룹 대표 id
     * @param size  그룹 대표 id별 그룹 크기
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
