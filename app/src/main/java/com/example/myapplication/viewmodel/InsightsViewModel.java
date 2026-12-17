package com.example.myapplication.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.example.myapplication.AppExecutors;
import com.example.myapplication.ai.AiEngineState;
import com.example.myapplication.ai.AiSettings;
import com.example.myapplication.ai.ArticleSemantics;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.GeminiNanoScrapSummarizer;
import com.example.myapplication.ai.KeywordEngine;
import com.example.myapplication.ai.LightweightScrapSummarizer;
import com.example.myapplication.ai.SemanticEngine;
import com.example.myapplication.ai.SemanticStatus;
import com.example.myapplication.context.DigestBuilder;
import com.example.myapplication.context.Story;
import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.Insights;
import com.example.myapplication.data.LinkRule;
import com.example.myapplication.data.MapPeriod;
import com.example.myapplication.data.NewsRepository;
import com.example.myapplication.data.Relation;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.SummaryEngine;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.data.local.NewsDatabase;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * 기사와 하이라이트로 앱이 계산해 내는 것들: 버블 지도, 관심 키워드, 추천, AI 요약.
 *
 * <p>순서는 이렇다. 먼저 기사마다 핵심 단어와 벡터를 구하고({@link #analyzeArticles}), 그 결과를 모아
 * 지도와 추천을 만든다({@link #recompute}). 둘 다 느려서 백그라운드에서 돌고, 끝날 때마다 화면에 알린다.
 */
public class InsightsViewModel extends AndroidViewModel {

    private final NewsRepository repository;
    private final AppExecutors executors = AppExecutors.get();
    private final MutableLiveData<Integer> changes = new MutableLiveData<>(0);

    private final AiSettings aiSettings;
    // 모델이 메모리를 많이 써서 이 ViewModel이 사라질 때 같이 닫는다.
    private final SemanticEngine semanticEngine;
    private final GeminiNanoScrapSummarizer geminiNano;
    private final AutoSummarizer autoSummarizer;
    private final ExecutorService computeExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService analysisExecutor = Executors.newSingleThreadExecutor();
    private boolean cleared = false;

    // DB에서 온 값
    private List<Article> articles = Collections.emptyList();
    private List<Highlight> highlights = Collections.emptyList();
    private Map<String, ScrapSummary> summaries = Collections.emptyMap();
    private List<Relation> userLinks = Collections.emptyList();
    private Map<String, String> bubbleLabels = Collections.emptyMap();
    private boolean highlightsLoaded = false;
    private boolean summariesLoaded = false;

    // 계산한 값
    private Insights insights = Insights.EMPTY;
    private final Map<String, ArticleSemantics> semantics = new HashMap<>();
    private final Set<String> analyzing = new HashSet<>();
    private MapPeriod mapPeriod = MapPeriod.TODAY;
    private SemanticStatus semanticStatus = SemanticStatus.LOADING;
    private AiEngineState aiEngineState = AiEngineState.CHECKING;
    /** 설정에서 Gemini Nano로 바꾼 뒤 모델이 준비되기를 기다리는 중. 준비되면 경량 요약을 다시 만든다 */
    private boolean resummarizeWhenReady = false;

    /** 계산을 시킬 때마다 1씩 는다. 끝났을 때 번호가 다르면 그사이 값이 또 바뀐 것이라 결과를 버린다. */
    private final AtomicInteger generation = new AtomicInteger();
    // 아래 둘은 computeExecutor에서만 만진다.
    private List<Article> indexedArticles = null;
    private CorpusIndex index = CorpusIndex.EMPTY;

    private final Observer<List<Article>> articlesObserver = list -> {
        articles = list;
        onScrapsChanged();
    };
    private final Observer<List<Highlight>> highlightsObserver = list -> {
        highlights = list;
        highlightsLoaded = true;
        onScrapsChanged();
    };
    private final Observer<Map<String, ScrapSummary>> summariesObserver = map -> {
        summaries = map;
        summariesLoaded = true;
        updateSummaries();
        notifyChanged();
    };
    private final Observer<Map<String, String>> labelsObserver = map -> {
        bubbleLabels = map;
        recompute();
    };
    private final Observer<List<Relation>> linksObserver = list -> {
        userLinks = list;
        recompute();
    };
    private final Observer<AiEngineState> aiStateObserver = state -> {
        aiEngineState = state;
        if (state == AiEngineState.READY && resummarizeWhenReady) {
            resummarizeWhenReady = false;
            resummarize(SummaryEngine.LIGHTWEIGHT);
        }
        notifyChanged();
    };

    public InsightsViewModel(@NonNull Application application) {
        super(application);
        repository = NewsRepository.get(application);
        aiSettings = new AiSettings(application);
        semanticEngine = new SemanticEngine(application, NewsDatabase.get(application).embeddingDao(),
                aiSettings.usesEmbedding(), status -> onMainThread(() -> onSemanticStatus(status)));
        geminiNano = new GeminiNanoScrapSummarizer(new LightweightScrapSummarizer(
                (title, quotes, idx) -> {
                    ArticleSemantics analyzed = semanticEngine.analyze("", title, quotes, idx);
                    return analyzed == null ? null : analyzed.keywords();
                }));
        geminiNano.setEnabled(aiSettings.summaryEngine() == SummaryEngine.GEMINI_NANO);
        autoSummarizer = new AutoSummarizer(geminiNano, repository, () -> insights.index(), this::notifyChanged);

        repository.getArticles().observeForever(articlesObserver);
        repository.getHighlights().observeForever(highlightsObserver);
        repository.getSummaries().observeForever(summariesObserver);
        repository.getBubbleLabels().observeForever(labelsObserver);
        repository.getUserLinks().observeForever(linksObserver);
        geminiNano.getState().observeForever(aiStateObserver);
        executors.networkIO().execute(geminiNano::refreshStatus);
    }

    @Override
    protected void onCleared() {
        cleared = true;
        repository.getArticles().removeObserver(articlesObserver);
        repository.getHighlights().removeObserver(highlightsObserver);
        repository.getSummaries().removeObserver(summariesObserver);
        repository.getBubbleLabels().removeObserver(labelsObserver);
        repository.getUserLinks().removeObserver(linksObserver);
        geminiNano.getState().removeObserver(aiStateObserver);
        computeExecutor.shutdownNow();
        analysisExecutor.shutdownNow();
        autoSummarizer.close();
        semanticEngine.close();
        geminiNano.close();
    }

    /** 백그라운드에서 얻은 결과를 메인 스레드로 넘긴다. 그사이 ViewModel이 사라졌으면 버린다. */
    private void onMainThread(Runnable action) {
        executors.mainThread().execute(() -> {
            if (!cleared) {
                action.run();
            }
        });
    }

    public LiveData<Integer> changes() {
        return changes;
    }

    private void notifyChanged() {
        changes.setValue(changes.getValue() + 1);
    }

    private void onScrapsChanged() {
        recompute();
        updateSummaries();
        analyzeArticles();
        notifyChanged();
    }

    private void onSemanticStatus(SemanticStatus status) {
        semanticStatus = status;
        // 모델이 바뀌면 그 전에 분석해 둔 것은 기준이 달라서 처음부터 다시 한다.
        semantics.clear();
        analyzeArticles();
        renewOldKeywords();
        notifyChanged();
    }

    // 지도, 관심 키워드, 추천

    public Insights getInsights() {
        return insights;
    }

    public SemanticStatus getSemanticStatus() {
        return semanticStatus;
    }

    public MapPeriod getMapPeriod() {
        return mapPeriod;
    }

    public void setMapPeriod(MapPeriod period) {
        if (period == mapPeriod) {
            return;
        }
        mapPeriod = period;
        recompute();
        notifyChanged();
    }

    private void recompute() {
        int requested = generation.incrementAndGet();
        // 계산하는 동안 필드가 바뀔 수 있으니 지금 값을 붙잡아 둔다.
        List<Article> a = articles;
        List<Highlight> h = highlights;
        List<Relation> links = userLinks;
        Map<String, String> labels = bubbleLabels;
        Map<String, ArticleSemantics> s = new HashMap<>(semantics);
        MapPeriod period = mapPeriod;
        LinkRule rule = LinkRule.of(aiSettings.linkLevel());

        computeExecutor.execute(() -> {
            if (requested != generation.get()) {
                return;
            }
            // 색인은 모든 기사를 단어로 쪼개야 해서 제일 오래 걸린다. 기사가 그대로면 다시 만들지 않는다.
            if (a != indexedArticles) {
                index = CorpusIndex.of(a);
                indexedArticles = a;
            }
            Insights result = Insights.compute(a, h, s, links, labels, rule, index, period,
                    System.currentTimeMillis(), ZoneId.systemDefault());
            onMainThread(() -> {
                if (requested == generation.get()) {
                    setInsights(result);
                }
            });
        });
    }

    private void setInsights(Insights result) {
        boolean firstIndex = insights.index() == CorpusIndex.EMPTY && result.index() != CorpusIndex.EMPTY;
        insights = result;
        if (firstIndex) {
            analyzeArticles();
            renewOldKeywords();
        }
        notifyChanged();
    }

    /**
     * 버블이 될 기사의 핵심 단어와 벡터를 구한다. 하이라이트가 있으면 제목과 칠한 문장으로,
     * '버블에 추가'만 했으면 제목으로 분석한다.
     */
    private void analyzeArticles() {
        if (!semanticEngine.canAnalyze() || !highlightsLoaded || articles.isEmpty()) {
            return;
        }
        Map<String, List<Highlight>> highlightsById = new HashMap<>();
        for (Highlight h : highlights) {
            highlightsById.computeIfAbsent(h.articleId(), k -> new ArrayList<>()).add(h);
        }
        Set<String> onMap = new HashSet<>();
        for (Article a : articles) {
            List<Highlight> mine = highlightsById.getOrDefault(a.id(), Collections.emptyList());
            if (!mine.isEmpty() || a.pinnedAt() > 0L) {
                onMap.add(a.id());
                analyze(a, mine);
            }
        }
        semantics.keySet().retainAll(onMap);
    }

    private void analyze(Article article, List<Highlight> mine) {
        CorpusIndex currentIndex = insights.index();
        // 무엇으로 분석했는지 적어 두는 표. 제목, 하이라이트, 색인, 모델 중 하나라도 달라지면 다시 분석한다.
        String signature = AutoSummarizer.idsOf(mine) + (currentIndex == CorpusIndex.EMPTY ? "e" : "i")
                + article.title().hashCode() + semanticStatus;
        ArticleSemantics current = semantics.get(article.id());
        boolean upToDate = current != null && current.signature().equals(signature);
        if (upToDate || !analyzing.add(article.id() + signature)) {
            return;
        }
        List<String> quotes = new ArrayList<>();
        for (Highlight h : mine) {
            quotes.add(h.text());
        }
        analysisExecutor.execute(() -> {
            ArticleSemantics result = semanticEngine.analyze(signature, article.title(), quotes, currentIndex);
            onMainThread(() -> {
                analyzing.remove(article.id() + signature);
                if (result != null) {
                    semantics.put(article.id(), result);
                    saveLabelOnce(article, result, currentIndex);
                    recompute();
                }
            });
        });
    }

    /** 버블 제목을 정해 저장한다. 색인이 준비되기 전에는 단어 점수가 달라서 엉뚱한 제목이 굳어 버린다. */
    private void saveLabelOnce(Article article, ArticleSemantics analyzed, CorpusIndex currentIndex) {
        if (currentIndex == CorpusIndex.EMPTY || analyzed.titleKeywords().isEmpty()
                || bubbleLabels.containsKey(article.id())) {
            return;
        }
        repository.saveBubbleLabel(article.id(), Insights.labelFor(article, analyzed, currentIndex));
    }

    // 버블 고치기

    public void setPinned(String articleId, boolean pinned) {
        repository.setPinned(articleId, pinned);
    }

    /** 버블을 지운다. 그 기사의 하이라이트와 요약도 함께 지워진다. */
    public void removeBubble(String articleId) {
        repository.removeBubble(articleId);
    }

    public void linkBubbles(String a, String b) {
        repository.linkBubbles(a, b);
    }

    public void unlinkBubbles(String a, String b) {
        repository.unlinkBubbles(a, b);
    }

    public void renameBubble(String articleId, String label) {
        repository.renameBubble(articleId, label);
    }

    // AI 요약

    private void updateSummaries() {
        if (highlightsLoaded && summariesLoaded && !articles.isEmpty()) {
            autoSummarizer.update(articles, highlights, summaries);
        }
    }

    /** 이 기기에서 Gemini Nano를 쓸 수 있는지. 설정에서 무엇을 골랐는지와는 상관없다. */
    public AiEngineState getAiEngineState() {
        return aiEngineState;
    }

    /** 지금 요약에 쓰는 모델의 이름 */
    public String summaryModelLabel() {
        return aiSettings.summaryEngine() == SummaryEngine.LIGHTWEIGHT
                ? SummaryEngine.LIGHTWEIGHT.label : aiEngineState.label;
    }

    public boolean isSummarizing(String articleId) {
        return autoSummarizer.isRunning(articleId);
    }

    /** 저장된 요약. 하이라이트 없이 버블에만 추가한 기사는 요약할 문장이 없어서 제목으로 대신한다. */
    @Nullable
    public ScrapSummary summaryOf(String articleId) {
        ScrapSummary saved = summaries.get(articleId);
        if (saved != null) {
            return saved;
        }
        Article article = article(articleId);
        if (article == null || article.pinnedAt() == 0L || hasHighlight(articleId)) {
            return null;
        }
        ArticleSemantics analyzed = semantics.get(articleId);
        List<WeightedKeyword> keywords = analyzed != null ? analyzed.keywords()
                : KeywordEngine.extractKeywords(article.title(), insights.index(), 5);
        return new ScrapSummary(articleId, article.title(), Collections.singletonList(article.title()), keywords,
                SummaryEngine.LIGHTWEIGHT);
    }

    @Nullable
    private Article article(String id) {
        for (Article a : articles) {
            if (a.id().equals(id)) {
                return a;
            }
        }
        return null;
    }

    private boolean hasHighlight(String articleId) {
        for (Highlight h : highlights) {
            if (h.articleId().equals(articleId)) {
                return true;
            }
        }
        return false;
    }

    // 설정의 AI 항목

    public SummaryEngine getSummaryEngine() {
        return aiSettings.summaryEngine();
    }

    /** 요약 모델을 바꾸고, 다른 모델이 만든 요약은 다시 만든다. */
    public void setSummaryEngine(SummaryEngine engine) {
        if (engine == aiSettings.summaryEngine()) {
            return;
        }
        aiSettings.setSummaryEngine(engine);
        boolean nano = engine == SummaryEngine.GEMINI_NANO;
        geminiNano.setEnabled(nano);
        // 지원하지 않는 기기에서 Gemini Nano를 고르면 영영 준비되지 않는다. 그때는 있던 경량 요약을 그대로 둔다.
        resummarizeWhenReady = nano;
        if (nano) {
            executors.networkIO().execute(geminiNano::prepare);
        } else {
            resummarize(SummaryEngine.GEMINI_NANO);
        }
        notifyChanged();
    }

    /** 이 엔진이 만든 요약을 지운다. 지워지면 요약이 없는 기사가 되어 {@link AutoSummarizer}가 다시 만든다. */
    private void resummarize(SummaryEngine madeBy) {
        autoSummarizer.forgetAttempts();
        repository.deleteSummariesBy(madeBy);
    }

    /** 키워드 뽑는 방법이 바뀐 뒤 처음 켰으면, 저장해 둔 경량 요약을 지워 새 방법으로 다시 만든다. */
    private void renewOldKeywords() {
        boolean ready = semanticEngine.canAnalyze() && insights.index() != CorpusIndex.EMPTY;
        if (ready && aiSettings.hasOldKeywords()) {
            aiSettings.markKeywordsRenewed();
            resummarize(SummaryEngine.LIGHTWEIGHT);
        }
    }

    public boolean usesEmbedding() {
        return aiSettings.usesEmbedding();
    }

    public void setUsesEmbedding(boolean use) {
        if (use == aiSettings.usesEmbedding()) {
            return;
        }
        aiSettings.setUsesEmbedding(use);
        semanticStatus = SemanticStatus.LOADING;
        semanticEngine.setUseEmbedding(use);
        notifyChanged();
    }

    /** 슬라임 연결성 지수 (0~100) */
    public int getLinkLevel() {
        return aiSettings.linkLevel();
    }

    public void setLinkLevel(int level) {
        if (level == aiSettings.linkLevel()) {
            return;
        }
        aiSettings.setLinkLevel(level);
        recompute();
    }

    // 업무 중 잠금 화면

    /**
     * from부터 지금까지 쌓인 토픽 수를 센다. 쉬는 시간에 뜨는 '그동안 소식'의 버블 수와 같아야 해서
     * SessionWorker와 똑같은 방법으로 계산한다.
     *
     * @param a 화면이 갖고 있는 기사. 새 기사는 화면에 먼저 닿아서, 여기 있는 articles는 아직 옛 목록일 수 있다
     */
    public void countGatheredTopics(List<Article> a, long from, IntConsumer onResult) {
        List<Highlight> h = highlights;
        Map<String, String> labels = bubbleLabels;
        analysisExecutor.execute(() -> {
            Set<String> interests = DigestBuilder.interestWords(a, h);
            List<Story> stories = semanticEngine.withNouns(nouns ->
                    DigestBuilder.build(a, interests, from, System.currentTimeMillis(), nouns, labels));
            int count = stories == null ? 0 : stories.size();
            onMainThread(() -> onResult.accept(count));
        });
    }
}
