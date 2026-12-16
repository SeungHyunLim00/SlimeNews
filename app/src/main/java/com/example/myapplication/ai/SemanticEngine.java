package com.example.myapplication.ai;

import android.content.Context;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.data.local.EmbeddingEntity;
import com.example.myapplication.data.local.NewsDao;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 밑줄 친 문장을 '뜻'으로 분석하는 엔진.
 * - 형태소 분석기(KOMORAN)로 명사 후보를 뽑고
 * - EmbeddingGemma 로 문장·단어를 벡터로 바꿔 핵심 단어를 고르고(버블 제목), 기사끼리의 유사도(버블 연결)를 잰다.
 *
 * 모델은 스레드 하나에서만 다뤄야 하므로 모든 작업을 자기 전용 스레드(executor)에서 한다.
 * 공개 메서드는 결과를 기다리므로(블로킹) 메인 스레드가 아닌 백그라운드 스레드에서 불러야 한다.
 * 모델을 못 불러오면 형태소 분석 + TF-IDF 만으로, 분석기도 못 불러오면 null 을 돌려줘 예전 방식으로 동작한다.
 *
 * 개인정보·저작권: 모델에 넣는 것은 사용자가 밑줄 친 문장과 그 안의 단어뿐이다 (기사 본문은 넣지 않음).
 */
public final class SemanticEngine implements AutoCloseable {

    private static final String TAG = "SemanticEngine";
    private static final int MEMORY_CACHE_SIZE = 512;

    public interface StatusListener {
        void onStatusChanged(SemanticStatus status);
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final NewsDao dao;
    private volatile SemanticStatus status = SemanticStatus.LOADING;

    // ── 아래는 executor 스레드 전용 ──
    @Nullable
    private KoreanNouns nouns;
    @Nullable
    private GemmaEmbedder embedder;
    private final Map<String, float[]> memoryCache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
            return size() > MEMORY_CACHE_SIZE;
        }
    };

    public SemanticEngine(Context context, NewsDao dao, StatusListener listener) {
        this.dao = dao;
        Context app = context.getApplicationContext();
        executor.execute(() -> {
            try {
                nouns = new KoreanNouns();
            } catch (Throwable t) {
                Log.w(TAG, "KOMORAN load failed", t);
            }
            try {
                long start = System.currentTimeMillis();
                embedder = new GemmaEmbedder(app);
                Log.i(TAG, "EmbeddingGemma ready in " + (System.currentTimeMillis() - start) + "ms");
                // 자체 점검: PC(파이썬 LiteRT)에서 같은 문장으로 구한 값과 비교할 수 있게 로그로 남긴다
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
            dao.pruneEmbeddings(System.currentTimeMillis() - 60L * 24 * 60 * 60 * 1000);
            status = embedder != null && nouns != null ? SemanticStatus.READY
                    : nouns != null ? SemanticStatus.NOUNS_ONLY : SemanticStatus.FAILED;
            listener.onStatusChanged(status);
        });
    }

    public SemanticStatus status() {
        return status;
    }

    /**
     * 이 엔진의 형태소 분석기로 작업 하나 하기 (분석기는 엔진 스레드 전용이라 그 스레드에서 돌린다).
     * 분석기를 못 불렀으면 null 을 넘겨 준다. (블로킹, 메인 스레드 금지)
     */
    @Nullable
    public <T> T withNouns(java.util.function.Function<KoreanNouns, T> task) {
        return call(() -> task.apply(nouns));
    }

    /** 형태소 분석기라도 있으면 분석할 수 있다 */
    public boolean canAnalyze() {
        return status == SemanticStatus.READY || status == SemanticStatus.NOUNS_ONLY;
    }

    /**
     * 한 기사 분석: 기사 벡터(제목 + 밑줄 평균) + 핵심 단어 6개 + 제목만의 핵심 단어(버블 제목용).
     * 제목은 항상 넣는다 (밑줄만으로는 주제가 드러나지 않아 버블이 따로 놀았다).
     * 밑줄이 없는 기사('버블에 추가'만 한 기사)는 제목만으로 분석한다.
     * (블로킹. 분석할 수 없으면 null)
     */
    @Nullable
    public ArticleSemantics analyze(String signature, String title, List<String> highlightTexts, CorpusIndex index) {
        return call(() -> {
            if (nouns == null) return null;
            List<String> texts = new ArrayList<>();
            boolean hasTitle = !title.trim().isEmpty();
            if (hasTitle) texts.add(title);
            texts.addAll(highlightTexts);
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
            String joined = String.join(" ", texts);
            long start = System.currentTimeMillis();
            List<WeightedKeyword> keywords = pickKeywords(joined, articleVector, index, 6, embedder != null);
            // 버블 제목용: 제목만으로 고른 핵심 단어 (밑줄은 쓰지 않는다)
            List<WeightedKeyword> titleKeywords = hasTitle
                    ? pickKeywords(title, titleVector, index, 4, titleVector != null)
                    : new ArrayList<>();
            Log.d(TAG, "keywords " + keywords + " title " + titleKeywords + " ("
                    + (System.currentTimeMillis() - start) + "ms) ← "
                    + (joined.length() > 40 ? joined.substring(0, 40) + "…" : joined));
            return new ArticleSemantics(signature, articleVector, keywords, titleKeywords);
        });
    }

    /**
     * 글에서 핵심 단어 고르기 (블로킹. 분석할 수 없으면 null).
     *
     * @param useEmbedding false 면 형태소 분석 + TF-IDF 만 (기사 제목처럼 AI 에 넣지 않을 글)
     */
    @Nullable
    public List<WeightedKeyword> keywords(String text, CorpusIndex index, int limit, boolean useEmbedding) {
        return call(() -> {
            if (nouns == null) return null;
            boolean embed = useEmbedding && embedder != null;
            float[] doc = embed ? vector(TextEmbedder.DOCUMENT_PREFIX + text) : null;
            return pickKeywords(text, doc, index, limit, embed);
        });
    }

    private List<WeightedKeyword> pickKeywords(String text, @Nullable float[] documentVector, CorpusIndex index,
                                               int limit, boolean embed) {
        Map<String, Integer> candidates = nouns.candidates(text);
        return SemanticKeywords.pick(candidates, index, documentVector, embed ? word -> {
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
        EmbeddingEntity saved = dao.embedding(key);
        if (saved != null) {
            v = Vectors.fromBytes(saved.vector);
        } else {
            v = embedder.embed(key);
            EmbeddingEntity e = new EmbeddingEntity();
            e.textKey = key;
            e.vector = Vectors.toBytes(v);
            e.createdAt = System.currentTimeMillis();
            dao.putEmbedding(e);
        }
        memoryCache.put(key, v);
        return v;
    }

    @Nullable
    private <T> T call(Callable<T> task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("SemanticEngine 은 메인 스레드에서 부르면 안 돼요");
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
        });
        executor.shutdown();
    }
}
