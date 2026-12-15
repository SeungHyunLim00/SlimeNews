package com.example.myapplication.context;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.NewsViewModel;
import com.example.myapplication.data.Recommendation;
import com.example.myapplication.data.remote.NewsFeeds;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * '업무 중 소식': 근무 모드였던 동안(근무 시작 태그 ~ 퇴근 태그) 나온 기사 중 볼 만한 것.
 * 내 관심사(하이라이트에서 나온 추천 점수)가 높은 기사 먼저, 그다음 최신순.
 * 퇴근 태그를 찍을 때 미리 골라 저장해 두고(퇴근길 브리핑), 점심 세션에서는 지금까지 것을 바로 보여 준다.
 */
public final class WorkDigest {
    private WorkDigest() {
    }

    public static final int SIZE = 5;

    public static List<Article> build(NewsViewModel vm, long from, long to) {
        if (from <= 0 || to <= from) return new ArrayList<>();
        Map<String, Article> inWindow = new HashMap<>();
        for (Article a : vm.getArticles()) {
            if (!NewsFeeds.isFeedSource(a.source())) continue; // 공유로 가져온 글은 빼고
            if (a.publishedAt() >= from && a.publishedAt() <= to) inWindow.put(a.id(), a);
        }
        Set<String> picked = new LinkedHashSet<>();
        for (Recommendation r : vm.getInsights().recommendations()) {
            if (picked.size() >= SIZE) break;
            if (inWindow.containsKey(r.article().id())) picked.add(r.article().id());
        }
        for (Article a : vm.getArticles()) { // 최신순
            if (picked.size() >= SIZE) break;
            if (inWindow.containsKey(a.id())) picked.add(a.id());
        }
        List<Article> result = new ArrayList<>();
        for (String id : picked) result.add(inWindow.get(id));
        return result;
    }

    /** 저장해 둔 id → 기사 (지워진 기사는 빼고) */
    public static List<Article> saved(NewsViewModel vm, ContextStore store) {
        List<Article> result = new ArrayList<>();
        for (String id : store.digestIds()) {
            Article a = vm.article(id);
            if (a != null) result.add(a);
        }
        return result;
    }

    /** 지금 리스트 맨 위에 보여 줄 업무 중 소식 (없으면 빈 목록) */
    public static List<Article> forNow(NewsViewModel vm, ContextStore store) {
        ContextMode mode = store.mode();
        if (mode == ContextMode.LUNCH) return build(vm, store.workStart(), System.currentTimeMillis());
        if (mode == ContextMode.LEAVING || mode == ContextMode.COMMUTE_OUT) return saved(vm, store);
        return new ArrayList<>();
    }
}
