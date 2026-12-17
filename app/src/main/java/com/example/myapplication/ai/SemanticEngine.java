package com.example.myapplication.ai;

import android.content.Context;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.data.local.EmbeddingDao;
import com.example.myapplication.data.local.EmbeddingEntity;
import com.example.myapplication.util.Texts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 밑줄 친 문장을 뜻으로 분석한다.
 *
 * <p>형태소 분석기로 명사 후보를 뽑고, EmbeddingGemma로 문장과 단어를 벡터로 바꿔 핵심 단어와 기사 사이의
 * 비슷한 정도를 구한다. 모델을 못 불러오면 형태소 분석만으로 하고, 분석기도 못 불러오면 null을 돌려준다.
 *
 * <p>형태소 분석기는 메모리를 250MB쯤 써서 {@link #NOUNS_IDLE_SECONDS}초 동안 쓰지 않으면 내리고, 필요할 때 다시
 * 올린다.
 *
 * <p>모델은 스레드 하나에서만 다뤄야 해서 모든 일을 전용 스레드에서 한다. 공개 메서드는 그 결과를 기다리므로 메인
 * 스레드에서 부르면 안 된다.
 *
 * <p>모델에는 기사 제목과 사용자가 밑줄 친 문장, 거기 나온 단어만 넣는다. 기사 본문은 넣지 않는다.
 */
public final class SemanticEngine implements AutoCloseable {

    private static final String TAG = "SemanticEngine";
    private static final int MEMORY_CACHE_SIZE = 512;
    private static final long NOUNS_IDLE_SECONDS = 120;

    public interface StatusListener {
        void onStatusChanged(SemanticStatus status);
    }

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
    private final Context app;
    private final EmbeddingDao dao;
    private final StatusListener listener;
    private volatile SemanticStatus status = SemanticStatus.LOADING;

    // 아래 필드는 executor 스레드에서만 만진다.
    @Nullable
    private KoreanNouns nouns;
    /** 한 번 못 올렸으면 다시 해도 안 된다 (사전 파일이 없거나 지원하지 않는 기기). */
    private boolean nounsFailed = false;
    @Nullable
    private ScheduledFuture<?> nounsRelease;
    @Nullable
    private GemmaEmbedder embedder;
    private final Map<String, float[]> memoryCache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
            return size() > MEMORY_CACHE_SIZE;
        }
    };

    /** @param useEmbedding false면 임베딩 모델을 메모리에 올리지 않고 키워드로만 분석한다 */
    public SemanticEngine(Context context, EmbeddingDao dao, boolean useEmbedding, StatusListener listener) {
        this.app = context.getApplicationContext();
        this.dao = dao;
        this.listener = listener;
        executor.execute(() -> {
            nouns();
            if (useEmbedding) loadEmbedder();
            dao.prune(System.currentTimeMillis() - 60L * 24 * 60 * 60 * 1000);
            updateStatus();
        });
    }

    /** 임베딩 모델을 켜고 끈다. 끄면 메모리에서도 내린다. 켜는 데는 몇 초 걸리고, 끝나면 listener를 부른다. */
    public void setUseEmbedding(boolean use) {
        status = SemanticStatus.LOADING;
        executor.execute(() -> {
            if (use && embedder == null) {
                loadEmbedder();
            } else if (!use && embedder != null) {
                embedder.close();
                embedder = null;
            }
            updateStatus();
        });
    }

    private void loadEmbedder() {
        try {
            long start = System.currentTimeMillis();
            embedder = new GemmaEmbedder(app);
            Log.i(TAG, "EmbeddingGemma ready in " + (System.currentTimeMillis() - start) + "ms");
            // PC(파이썬 LiteRT)에서 같은 문장으로 구한 값과 비교할 수 있게 로그를 남긴다.
            // (PC 기준: first4 = [-0.04591, 0.00144, -0.02247, -0.00705], cos = 0.7277)
            long t0 = System.currentTimeMillis();
            float[] a = embedder.embed(TextEmbedder.DOCUMENT_PREFIX + "한국은행이 기준금리를 동결했다");
            long t1 = System.currentTimeMillis();
            float[] b = embedder.embed(TextEmbedder.DOCUMENT_PREFIX + "주택담보대출 금리가 또 올랐다");
            Log.i(TAG, String.format(java.util.Locale.ROOT,
                    "selfcheck first4=[%.5f, %.5f, %.5f, %.5f] cos=%.4f embedMs=%d",
                    a[0], a[1], a[2], a[3], Vectors.dot(a, b), t1 - t0));
        } catch (Throwable t) {
            Log.w(TAG, "EmbeddingGemma load failed, keywords only", t);
        }
    }

    /** 형태소 분석기. 내려가 있으면 다시 올린다. 이 기기에서 쓸 수 없으면 null */
    @Nullable
    private KoreanNouns nouns() {
        if (nouns == null && !nounsFailed) {
            try {
                long start = System.currentTimeMillis();
                nouns = new KoreanNouns(app);
                Log.i(TAG, "Kiwi ready in " + (System.currentTimeMillis() - start) + "ms");
            } catch (Throwable t) {
                nounsFailed = true;
                Log.w(TAG, "Kiwi load failed", t);
            }
        }
        if (nounsRelease != null) nounsRelease.cancel(false);
        if (nouns != null && !executor.isShutdown()) {
            nounsRelease = executor.schedule(this::releaseNouns, NOUNS_IDLE_SECONDS, TimeUnit.SECONDS);
        }
        return nouns;
    }

    private void releaseNouns() {
        if (nouns != null) nouns.close();
        nouns = null;
    }

    private void updateStatus() {
        status = nounsFailed ? SemanticStatus.FAILED
                : embedder != null ? SemanticStatus.READY : SemanticStatus.NOUNS_ONLY;
        listener.onStatusChanged(status);
    }

    public SemanticStatus status() {
        return status;
    }

    /**
     * 이 엔진의 형태소 분석기로 작업 하나 하기 (분석기는 엔진 스레드 전용이라 그 스레드에서 돌린다).
     * 분석기를 못 불렀으면 null을 넘겨 준다. (블로킹, 메인 스레드 금지)
     */
    @Nullable
    public <T> T withNouns(java.util.function.Function<KoreanNouns, T> task) {
        return call(() -> task.apply(nouns()));
    }

    /** 형태소 분석기라도 있으면 분석할 수 있다 */
    public boolean canAnalyze() {
        return status == SemanticStatus.READY || status == SemanticStatus.NOUNS_ONLY;
    }

    /**
     * 한 기사 분석: 기사 벡터(제목 + 밑줄 평균) + 핵심 단어 6개 + 제목만의 핵심 단어(버블 제목용) + 명사 전부.
     * 제목은 항상 넣는다 (밑줄만으로는 주제가 드러나지 않아 버블이 따로 놀았다).
     * 밑줄이 없는 기사('버블에 추가'만 한 기사)는 제목만으로 분석한다.
     * (블로킹. 분석할 수 없으면 null)
     */
    @Nullable
    public ArticleSemantics analyze(String signature, String title, List<String> highlightTexts, CorpusIndex index) {
        return call(() -> {
            KoreanNouns analyzer = nouns();
            if (analyzer == null) return null;
            boolean hasTitle = !title.trim().isEmpty();
            // 기사 벡터 = 제목 벡터 50% + 밑줄 평균 50%.
            // (밑줄이 많으면 제목이 묻혀서 같은 주제(G20 등) 기사끼리도 이어지지 않았다)
            float[] titleVector = null;
            float[] articleVector = null;
            if (embedder != null) {
                if (hasTitle) titleVector = vector(TextEmbedder.DOCUMENT_PREFIX + title);
                List<float[]> highlightVectors = new ArrayList<>();
                for (String t : highlightTexts) highlightVectors.add(vector(TextEmbedder.DOCUMENT_PREFIX + t));
                List<float[]> parts = new ArrayList<>();
                if (titleVector != null) parts.add(titleVector);
                if (!highlightVectors.isEmpty()) parts.add(Vectors.meanNormalized(highlightVectors));
                if (!parts.isEmpty()) articleVector = Vectors.meanNormalized(parts);
            }
            long start = System.currentTimeMillis();
            List<Noun> titleNouns = analyzer.ofTitle(title);
            List<List<Noun>> quoteNouns = new ArrayList<>();
            for (String t : highlightTexts) quoteNouns.add(analyzer.of(t));
            List<Noun> all = NounCollector.combine(titleNouns, quoteNouns);
            List<WeightedKeyword> keywords = pickKeywords(all, articleVector, index, 6);
            // 버블 제목용: 제목만으로 고른 핵심 단어 (밑줄은 쓰지 않는다)
            List<WeightedKeyword> titleKeywords = pickKeywords(titleNouns, titleVector, index, 4);
            Log.d(TAG, "keywords " + keywords + " title " + titleKeywords + " ("
                    + (System.currentTimeMillis() - start) + "ms) ← " + Texts.take(title, 40));
            return new ArticleSemantics(signature, articleVector, keywords, titleKeywords, all);
        });
    }

    private List<WeightedKeyword> pickKeywords(List<Noun> candidates, @Nullable float[] documentVector,
                                               CorpusIndex index, int limit) {
        return SemanticKeywords.pick(candidates, index, documentVector, embedder != null ? word -> {
            try {
                return vector(TextEmbedder.QUERY_PREFIX + word);
            } catch (Exception e) {
                return null;
            }
        } : null, limit);
    }

    /** 벡터 계산 (메모리 → DB → 모델 순으로 찾아 같은 글은 한 번만 계산) */
    private float[] vector(String key) throws Exception {
        float[] v = memoryCache.get(key);
        if (v != null) return v;
        EmbeddingEntity saved = dao.load(key);
        if (saved != null) {
            v = Vectors.fromBytes(saved.vector);
        } else {
            v = embedder.embed(key);
            EmbeddingEntity e = new EmbeddingEntity();
            e.textKey = key;
            e.vector = Vectors.toBytes(v);
            e.createdAt = System.currentTimeMillis();
            dao.save(e);
        }
        memoryCache.put(key, v);
        return v;
    }

    @Nullable
    private <T> T call(Callable<T> task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("SemanticEngine 은 메인 스레드에서 호출 금지");
        }
        if (executor.isShutdown()) return null;
        try {
            return executor.submit(task).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            Log.w(TAG, "analysis failed", e);
            return null;
        }
    }

    @Override
    public void close() {
        executor.execute(() -> {
            if (embedder != null) embedder.close();
            embedder = null;
            if (nounsRelease != null) nounsRelease.cancel(false);
            releaseNouns();
        });
        executor.shutdown();
    }
}
