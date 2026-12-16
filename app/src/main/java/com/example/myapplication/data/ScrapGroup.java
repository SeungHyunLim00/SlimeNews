package com.example.myapplication.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 기사 하나와 거기서 칠한 문장들. 보관함 화면과 내보내기가 같은 묶음·순서를 쓴다.
 *
 * @param highlights 칠한 순서대로
 * @param latest     마지막으로 칠한 시각
 */
public record ScrapGroup(Article article, List<Highlight> highlights, long latest) {

    /**
     * 하이라이트를 기사별로 묶는다 (최근에 칠한 기사가 앞으로).
     *
     * @param highlights  칠한 순서대로 정렬된 목록
     * @param articleById 기사 찾기. null 을 돌려주면 (이미 지워진 기사) 건너뛴다
     */
    public static List<ScrapGroup> of(List<Highlight> highlights, Function<String, Article> articleById) {
        Map<String, List<Highlight>> byArticle = new LinkedHashMap<>();
        for (Highlight h : highlights) {
            byArticle.computeIfAbsent(h.articleId(), k -> new ArrayList<>()).add(h);
        }
        List<ScrapGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<Highlight>> e : byArticle.entrySet()) {
            Article a = articleById.apply(e.getKey());
            if (a == null) continue;
            long latest = 0;
            for (Highlight h : e.getValue()) latest = Math.max(latest, h.createdAt());
            groups.add(new ScrapGroup(a, e.getValue(), latest));
        }
        groups.sort(Comparator.comparingLong(ScrapGroup::latest).reversed());
        return groups;
    }
}
