package com.example.myapplication.context;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.ai.KoreanNouns;
import com.example.myapplication.data.local.MapLabelEntity;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.NewsRepository;
import com.example.myapplication.data.local.ArticleEntity;
import com.example.myapplication.data.local.NewsDao;
import com.example.myapplication.data.local.NewsDatabase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

/**
 * 세션이 열리면 (출근길·휴식·퇴근길): 최신 뉴스를 받아 '모은 소식'을 고르고, 출근길·퇴근길이면 알림.
 * 비콘이 앱이 꺼진 상태에서 감지돼도 끝까지 하도록 WorkManager 로 돌린다.
 */
public class SessionWorker extends Worker {

    private static final String TAG = "SessionWorker";
    private static final String UNIQUE = "session_digest";

    public SessionWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /** 앱에서: 지금 세션의 모은 소식이 아직 없으면 만들기 */
    public static void enqueueNow(Context context) {
        enqueue(context);
    }

    static void enqueue(Context context) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SessionWorker.class).build();
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        ContextStore store = new ContextStore(context);
        ContextMode mode = store.mode();
        if (!mode.digest) return Result.success();
        String session = store.sessionKey();

        // 1) 최신 뉴스 받기 (실패해도 가지고 있는 기사로)
        try {
            NewsRepository.refreshNow(context);
        } catch (Exception e) {
            Log.w(TAG, "refresh failed", e);
        }
        if (!session.equals(store.sessionKey())) return Result.success(); // 그사이 세션이 바뀜

        // 2) 모은 소식 고르기
        long from;
        long to = System.currentTimeMillis();
        if (mode == ContextMode.COMMUTE_IN) {
            from = store.homeSince();
        } else {
            from = store.workStart();
            if (mode == ContextMode.COMMUTE_OUT && store.workEnd() > from) to = store.workEnd();
        }
        NewsDao dao = NewsDatabase.get(context).newsDao();
        List<Article> articles = loadArticles(dao);
        Map<String, String> fixedLabels = new HashMap<>();
        for (MapLabelEntity e : dao.allMapLabels()) fixedLabels.put(e.articleId, e.label);
        KoreanNouns nouns = null;
        try {
            nouns = new KoreanNouns(); // 버블 지도와 같은 형태소 분석 (사전을 읽느라 1~2초)
        } catch (Throwable t) {
            Log.w(TAG, "KOMORAN load failed", t);
        }
        List<Story> stories = DigestBuilder.build(articles, interestWords(dao, articles), from, to, nouns, fixedLabels);
        store.saveDigest(stories);
        int count = DigestBuilder.articleCount(stories);
        store.log(mode.digestTitle() + " " + count + "건 준비");

        // 3) 알림 (출근길·퇴근길만). 0개여도 보낸다: 퇴근 태그의 "정리하고 있어요…" 알림을 끝맺어야 하므로
        if (mode.notify) Notifier.session(context, mode, count, DigestBuilder.breakingCount(stories));
        return Result.success();
    }

    /** DB 의 모든 기사 (최신순). 화면(레포지터리)과 같게 예전 분류 태그는 걸러서, 잠금 화면과 같은 토픽이 나오게 한다 */
    static List<Article> loadArticles(NewsDao dao) {
        List<Article> list = new ArrayList<>();
        for (ArticleEntity e : dao.allArticles()) {
            Article a = e.toDomain();
            list.add(a.withKeywords(KeywordEngine.cleanKeywords(a.keywords())));
        }
        list.sort(Comparator.comparingLong(Article::publishedAt).reversed());
        return list;
    }

    /** 내 관심 키워드: 하이라이트한 기사들의 키워드 + 제목 단어 */
    static Set<String> interestWords(NewsDao dao, List<Article> articles) {
        Set<String> ids = new HashSet<>(dao.highlightedArticleIds());
        List<Article> highlighted = new ArrayList<>();
        for (Article a : articles) if (ids.contains(a.id())) highlighted.add(a);
        return DigestBuilder.interestWords(highlighted);
    }
}
