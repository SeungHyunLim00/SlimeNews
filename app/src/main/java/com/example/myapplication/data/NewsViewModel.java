package com.example.myapplication.data;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.example.myapplication.ai.AiEngineState;
import com.example.myapplication.ai.ArticleSemantics;
import com.example.myapplication.ai.LightweightScrapSummarizer;
import com.example.myapplication.ai.SemanticEngine;
import com.example.myapplication.ai.SemanticStatus;
import com.example.myapplication.backup.Backup;
import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.backup.NotionClient;
import com.example.myapplication.data.local.NewsDatabase;
import com.example.myapplication.ai.CorpusIndex;
import com.example.myapplication.ai.GeminiNanoScrapSummarizer;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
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

/**
 * 화면에 보여줄 데이터를 들고 있는 ViewModel (화면 회전에도 유지된다).
 *
 * 스레드 규칙
 * - 모든 getter·필드는 메인(UI) 스레드에서만 읽고 쓴다.
 * - DB·네트워크·AI 작업은 executor(백그라운드 스레드)에서 하고, 결과는 mainHandler 로 메인 스레드에 돌려준다.
 *
 * 화면은 {@link #changes()} 하나만 관찰(observe)하다가 값이 바뀌면 getter 로 최신 값을 읽어 다시 그린다.
 */
public class NewsViewModel extends AndroidViewModel {

    private static final long NEW_WINDOW_MS = 60 * 60_000L;
    private static final long AUTO_REFRESH_MS = 5 * 60_000L;

    private final NewsRepository repository;
    /** 밑줄 친 문장 분석 (형태소 분석 + EmbeddingGemma) */
    private final SemanticEngine semanticEngine;
    private final GeminiNanoScrapSummarizer summarizer;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /** DB 쓰기는 순서가 꼬이지 않도록 한 줄로 */
    private final ExecutorService dbExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService networkExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService computeExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService aiExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService semanticWorker = Executors.newSingleThreadExecutor();

    // ── 현재 값 (메인 스레드 전용) ──
    private List<Article> articles = Collections.emptyList();
    private List<Highlight> highlights = Collections.emptyList();
    private Map<String, ScrapSummary> summaries = Collections.emptyMap();
    /** 사용자가 지도에서 직접 묶은 버블 쌍 */
    private List<Relation> userLinks = Collections.emptyList();
    /** 한 번 정해 DB 에 저장한 버블 제목 */
    private Map<String, String> mapLabels = Collections.emptyMap();
    private final Set<String> labelSaving = new HashSet<>();
    private Insights insights = Insights.EMPTY;
    private boolean databaseLoaded = false;
    private RefreshState refreshState = RefreshState.IDLE;
    private long lastUpdatedAt = 0L;
    private int unseenNewCount = 0;
    private final Set<String> summarizing = new HashSet<>();
    private AiEngineState aiEngineState = AiEngineState.CHECKING;
    /** 원문 화면에서 고른 형광펜 색 */
    private HighlightColor penColor = HighlightColor.YELLOW;
    /** 버블 지도 기간 필터 */
    private MapPeriod mapPeriod = MapPeriod.TODAY;
    /** 자동 요약을 이미 시도한 '기사 + 하이라이트 묶음' (실패해도 같은 묶음을 끝없이 다시 돌리지 않음) */
    private final Set<String> autoSummaryAttempts = new HashSet<>();
    private boolean highlightsLoaded = false;
    private boolean summariesLoaded = false;
    /** 기사별 하이라이트 분석 결과 (버블 제목·연결·관심 키워드) */
    private final Map<String, ArticleSemantics> semantics = new HashMap<>();
    private final Set<String> semanticPending = new HashSet<>();
    private SemanticStatus semanticStatus = SemanticStatus.LOADING;

    private final MutableLiveData<Integer> changes = new MutableLiveData<>(0);

    // ── 인사이트(관심 키워드·추천·지도) 계산용 (computeExecutor 스레드 전용) ──
    private final AtomicInteger insightsGeneration = new AtomicInteger();
    private List<Article> indexedArticles = null;
    private CorpusIndex index = CorpusIndex.EMPTY;

    private final Observer<List<Article>> articlesObserver = list -> {
        articles = list;
        databaseLoaded = true;
        recomputeInsights();
        autoSummarize();
        refreshSemantics();
        notifyChanged();
    };
    private final Observer<List<Highlight>> highlightsObserver = list -> {
        highlights = list;
        highlightsLoaded = true;
        recomputeInsights();
        autoSummarize();
        refreshSemantics();
        notifyChanged();
    };
    private final Observer<Map<String, ScrapSummary>> summariesObserver = map -> {
        summaries = map;
        summariesLoaded = true; // 요약은 버블 지도 계산에 쓰지 않는다 (버블 제목은 기사 제목에서)
        autoSummarize();
        notifyChanged();
    };
    private final Observer<Map<String, String>> mapLabelsObserver = map -> {
        mapLabels = map;
        recomputeInsights();
        notifyChanged();
    };
    private final Observer<List<Relation>> userLinksObserver = list -> {
        userLinks = list;
        recomputeInsights();
        notifyChanged();
    };
    private final Observer<AiEngineState> aiStateObserver = s -> {
        aiEngineState = s;
        notifyChanged();
    };

    public NewsViewModel(@NonNull Application application) {
        super(application);
        repository = NewsRepository.create(application);
        semanticEngine = new SemanticEngine(application, NewsDatabase.get(application).newsDao(),
                status -> mainHandler.post(() -> {
                    semanticStatus = status;
                    semantics.clear(); // 모델이 준비되면 임베딩을 넣어 다시 분석
                    refreshSemantics();
                    notifyChanged();
                }));
        // 요약 키워드도 형태소 분석 + 임베딩으로 (준비 전이면 TF-IDF)
        summarizer = new GeminiNanoScrapSummarizer(new LightweightScrapSummarizer(
                (text, idx, limit) -> semanticEngine.keywords(text, idx, limit, true)));
        repository.articles.observeForever(articlesObserver);
        repository.highlights.observeForever(highlightsObserver);
        repository.summaries.observeForever(summariesObserver);
        repository.userLinks.observeForever(userLinksObserver);
        repository.mapLabels.observeForever(mapLabelsObserver);
        summarizer.getState().observeForever(aiStateObserver);
        aiExecutor.execute(summarizer::refreshStatus);
    }

    /** 무언가 바뀔 때마다 값이 바뀐다. 화면은 이것만 관찰하면 된다 */
    public LiveData<Integer> changes() {
        return changes;
    }

    private void notifyChanged() {
        Integer v = changes.getValue();
        changes.setValue(v == null ? 1 : v + 1);
    }

    // ───────────── 읽기 ─────────────

    public List<Article> getArticles() {
        return articles;
    }

    public List<Highlight> getHighlights() {
        return highlights;
    }

    @Nullable
    public ScrapSummary summaryOf(String articleId) {
        ScrapSummary saved = summaries.get(articleId);
        if (saved != null) return saved;
        // 밑줄 없이 '메인에 추가'만 한 기사: 요약 데이터는 기사 제목뿐이다
        Article a = article(articleId);
        if (a != null && a.pinnedAt() > 0L && highlightsFor(articleId).isEmpty()) {
            ArticleSemantics sem = semantics.get(articleId);
            List<WeightedKeyword> keywords = sem != null ? sem.keywords()
                    : com.example.myapplication.ai.KeywordEngine.extractKeywords(a.title(), insights.index(), 5);
            return new ScrapSummary(articleId, a.title(), Collections.singletonList(a.title()), keywords,
                    SummaryEngine.LIGHTWEIGHT);
        }
        return null;
    }

    public Insights getInsights() {
        return insights;
    }

    public boolean isDatabaseLoaded() {
        return databaseLoaded;
    }

    public RefreshState getRefreshState() {
        return refreshState;
    }

    /** 아직 '리스트' 탭에서 확인하지 않은 신규 기사 수 */
    public int getUnseenNewCount() {
        return unseenNewCount;
    }

    public boolean isSummarizing(String articleId) {
        return summarizing.contains(articleId);
    }

    public AiEngineState getAiEngineState() {
        return aiEngineState;
    }

    public SemanticStatus getSemanticStatus() {
        return semanticStatus;
    }

    public HighlightColor getPenColor() {
        return penColor;
    }

    public void setPenColor(HighlightColor color) {
        penColor = color;
    }

    public MapPeriod getMapPeriod() {
        return mapPeriod;
    }

    public void setMapPeriod(MapPeriod period) {
        if (period == mapPeriod) return;
        mapPeriod = period;
        recomputeInsights();
        notifyChanged();
    }

    @Nullable
    public Article article(String id) {
        for (Article a : articles) {
            if (a.id().equals(id)) return a;
        }
        return null;
    }

    /** 이 기사에서 칠한 문장 (칠한 순서대로) */
    public List<Highlight> highlightsFor(String articleId) {
        List<Highlight> result = new ArrayList<>();
        for (Highlight h : highlights) {
            if (h.articleId().equals(articleId)) result.add(h);
        }
        return result;
    }

    /** 기사별 하이라이트 개수 */
    public Map<String, Integer> highlightCounts() {
        Map<String, Integer> counts = new HashMap<>();
        for (Highlight h : highlights) counts.merge(h.articleId(), 1, Integer::sum);
        return counts;
    }

    public boolean isNew(Article article) {
        return !article.isRead() && System.currentTimeMillis() - article.publishedAt() < NEW_WINDOW_MS;
    }

    // ───────────── 인사이트 ─────────────

    /** 기사·하이라이트가 바뀌면 백그라운드에서 다시 계산한다. 계산 중 또 바뀌면 이전 결과는 버린다 */
    private void recomputeInsights() {
        final int generation = insightsGeneration.incrementAndGet();
        final List<Article> a = articles;
        final List<Highlight> h = highlights;
        final List<Relation> links = userLinks;
        final Map<String, String> fixedLabels = mapLabels;
        final Map<String, ArticleSemantics> sem = new HashMap<>(semantics);
        final MapPeriod period = mapPeriod;
        computeExecutor.execute(() -> {
            if (generation != insightsGeneration.get()) return; // 더 새로운 요청이 있음
            // 하이라이트만 바뀐 경우에는 기사 코퍼스 인덱스(토큰화 비용이 큼)를 재사용한다
            if (a != indexedArticles) {
                index = CorpusIndex.of(a);
                indexedArticles = a;
            }
            Insights result = Insights.compute(a, h, sem, links, fixedLabels, index, period,
                    System.currentTimeMillis(), java.time.ZoneId.systemDefault());
            mainHandler.post(() -> {
                if (generation == insightsGeneration.get()) {
                    boolean indexWasEmpty = insights.index() == CorpusIndex.EMPTY;
                    insights = result;
                    if (indexWasEmpty && result.index() != CorpusIndex.EMPTY) refreshSemantics();
                    notifyChanged();
                }
            });
        });
    }

    // ───────────── 문장 분석 (형태소 분석 + EmbeddingGemma) ─────────────

    /**
     * 버블이 될 기사를 백그라운드에서 분석한다 (핵심 단어 + 평균 벡터).
     * - 밑줄 친 기사: 제목 + 밑줄 문장
     * - '버블에 추가'만 한 기사: 제목만
     * 같은 문장·단어의 벡터는 DB 에 저장해 두므로 두 번째부터는 빠르다.
     */
    private void refreshSemantics() {
        if (!semanticEngine.canAnalyze() || !highlightsLoaded || articles.isEmpty()) return;
        final CorpusIndex idx = insights.index();
        String indexState = idx == CorpusIndex.EMPTY ? "e" : "i";

        Map<String, List<Highlight>> byArticle = new HashMap<>();
        for (Highlight h : highlights) byArticle.computeIfAbsent(h.articleId(), k -> new ArrayList<>()).add(h);

        Set<String> wanted = new HashSet<>();
        for (Article a : articles) {
            List<Highlight> mine = byArticle.get(a.id());
            if (mine == null && a.pinnedAt() == 0L) continue;
            wanted.add(a.id());
            String signature = (mine == null ? "title" : ids(mine)) + indexState + a.title().hashCode();
            ArticleSemantics current = semantics.get(a.id());
            if (current != null && current.signature().equals(signature)) continue;
            if (!semanticPending.add(a.id() + signature)) continue;
            List<String> texts = new ArrayList<>();
            if (mine != null) for (Highlight h : mine) texts.add(h.text());
            String title = a.title();
            String articleId = a.id();
            semanticWorker.execute(() -> {
                ArticleSemantics result = semanticEngine.analyze(signature, title, texts, idx);
                mainHandler.post(() -> {
                    semanticPending.remove(articleId + signature);
                    if (result == null) return;
                    semantics.put(articleId, result);
                    saveLabelOnce(articleId, result, idx);
                    recomputeInsights();
                });
            });
        }
        semantics.keySet().retainAll(wanted);
    }

    /**
     * 버블 제목을 한 번만 정해 DB 에 저장한다.
     * 기사 코퍼스(IDF)가 준비된 뒤의 분석 결과로만 정한다 (준비 전 결과는 단어 순위가 달라 이름이 바뀌었다).
     */
    private void saveLabelOnce(String articleId, ArticleSemantics result, CorpusIndex idx) {
        if (idx == CorpusIndex.EMPTY || result.titleKeywords().isEmpty()) return;
        if (mapLabels.containsKey(articleId) || !labelSaving.add(articleId)) return;
        Article a = article(articleId);
        if (a == null) return;
        String label = Insights.labelFor(a, result, idx);
        dbExecutor.execute(() -> {
            repository.saveMapLabel(articleId, label);
            mainHandler.post(() -> labelSaving.remove(articleId));
        });
    }

    // ───────────── 새로고침 ─────────────

    /** 화면이 보이는 동안 주기적으로 호출된다. 마지막 성공 후 5분이 지났을 때만 받아온다 */
    public void refreshIfStale() {
        if (System.currentTimeMillis() - lastUpdatedAt >= AUTO_REFRESH_MS) refresh(false);
    }

    public void refresh(boolean userInitiated) {
        if (refreshState.isLoading()) return;
        refreshState = RefreshState.loading(userInitiated);
        notifyChanged();
        networkExecutor.execute(() -> {
            NewsRepository.RefreshResult result = null;
            String error = null;
            try {
                result = repository.refresh();
            } catch (InterruptedException e) {
                return; // ViewModel 이 정리되는 중
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                error = "뉴스를 불러오지 못했어요: " + msg;
            }
            final NewsRepository.RefreshResult r = result;
            final String err = error;
            mainHandler.post(() -> {
                if (err != null) {
                    refreshState = RefreshState.error(err);
                } else if (r.allFailed()) {
                    refreshState = RefreshState.error("뉴스를 불러오지 못했어요. 인터넷 연결을 확인해 주세요.");
                } else {
                    lastUpdatedAt = System.currentTimeMillis();
                    if (!r.wasEmpty() && r.inserted() > 0) unseenNewCount += r.inserted();
                    refreshState = RefreshState.IDLE;
                }
                notifyChanged();
            });
        });
    }

    public void loadDemoArticles() {
        dbExecutor.execute(() -> {
            repository.loadDemoArticles();
            mainHandler.post(() -> {
                refreshState = RefreshState.IDLE;
                notifyChanged();
            });
        });
    }

    public void markRead(String articleId) {
        dbExecutor.execute(() -> repository.markRead(articleId));
    }

    /** 원문 화면의 '버블에 추가' / '버블에서 빼기' */
    public void setPinned(String articleId, boolean pinned) {
        dbExecutor.execute(() -> repository.setPinned(articleId, pinned));
    }

    /** 버블(기사 하나) 삭제: 하이라이트·요약을 지우고 '버블에 추가'도 푼다 */
    public void removeFromMap(String articleId) {
        dbExecutor.execute(() -> repository.removeFromMap(articleId));
    }

    /** 지도에서 버블을 다른 버블 위에 놓으면 두 기사를 묶는다 (DB 에 저장돼 계속 붙어 있다) */
    public void linkBubbles(String a, String b) {
        dbExecutor.execute(() -> repository.linkBubbles(a, b));
    }

    /** 수정 모드에서 이어진 두 버블을 떼어 놓으면: 연결을 끊고 다시 잇지 않는다 */
    public void unlinkPair(String a, String b) {
        dbExecutor.execute(() -> repository.unlinkPair(a, b));
    }

    /** 다른 앱에서 공유한 웹 페이지를 기사로 등록하고, 끝나면 onReady(기사 id)를 메인 스레드에서 부른다 */
    public void importSharedPage(String url, String title, java.util.function.Consumer<String> onReady) {
        dbExecutor.execute(() -> {
            String id = repository.importSharedPage(url, title);
            mainHandler.post(() -> onReady.accept(id));
        });
    }

    /** 수정 모드에서 사용자가 직접 고친 버블 제목 */
    public void setMapLabel(String articleId, String label) {
        dbExecutor.execute(() -> repository.setMapLabel(articleId, label));
    }

    /** 공유로 가져온 글의 진짜 제목 (페이지가 열리면 원문 화면이 알려준다) */
    public void updateTitle(String articleId, String title) {
        dbExecutor.execute(() -> repository.updateTitle(articleId, title));
    }

    public void clearUnseen() {
        if (unseenNewCount == 0) return;
        unseenNewCount = 0;
        notifyChanged();
    }

    /**
     * 업무 중 잠금 화면용: 지금 휴식·퇴근하면 '그동안 소식'에 나올 토픽(버블) 수.
     * SessionWorker 와 같은 계산(DigestBuilder + 형태소 분석)을 해서 두 화면의 숫자가 같다.
     * 결과는 메인 스레드에서 onResult 로 돌려준다.
     */
    public void countGatheredTopics(long from, java.util.function.IntConsumer onResult) {
        final List<Article> all = articles;
        final List<Highlight> h = highlights;
        final Map<String, String> labels = mapLabels;
        semanticWorker.execute(() -> {
            Set<String> ids = new HashSet<>();
            for (Highlight x : h) ids.add(x.articleId());
            List<Article> highlighted = new ArrayList<>();
            for (Article a : all) if (ids.contains(a.id())) highlighted.add(a);
            Set<String> interests = com.example.myapplication.context.DigestBuilder.interestWords(highlighted);
            long now = System.currentTimeMillis();
            List<com.example.myapplication.context.Story> stories = semanticEngine.withNouns(nouns ->
                    com.example.myapplication.context.DigestBuilder.build(all, interests, from, now, nouns, labels));
            int count = stories == null ? 0 : stories.size();
            mainHandler.post(() -> onResult.accept(count));
        });
    }

    // ───────────── 하이라이트 ─────────────

    public void addHighlight(String articleId, String text, String prefix, String suffix,
                             HighlightColor color, List<Long> mergedIds) {
        dbExecutor.execute(() -> repository.addHighlight(articleId, text, prefix, suffix, color, mergedIds));
    }

    /** 원문에서 칠한 문장을 탭해 색을 바꾼다 */
    public void setHighlightColor(long id, HighlightColor color) {
        dbExecutor.execute(() -> repository.setHighlightColor(id, color));
    }

    public void removeHighlight(long id) {
        dbExecutor.execute(() -> repository.removeHighlight(id));
    }

    /** 보관함: 기사별로 묶은 하이라이트 (최근에 칠한 기사부터) */
    public List<ScrapGroup> scrapGroups() {
        return ScrapGroup.of(highlights, this::article);
    }

    /**
     * 보관함 전체를 마크다운 파일로 만든다 (cacheDir/export, 시스템이 필요하면 지울 수 있는 임시 파일).
     * 끝나면 메인 스레드에서 onReady(파일)를 부른다. 저장하지 못했으면 null.
     */
    public void exportArchive(java.util.function.Consumer<File> onReady) {
        List<ScrapExport.Entry> entries = new ArrayList<>();
        for (ScrapGroup g : scrapGroups()) {
            entries.add(new ScrapExport.Entry(g.article(), g.highlights(), summaryOf(g.article().id())));
        }
        dbExecutor.execute(() -> {
            File file = null;
            try {
                file = writeExport(entries);
            } catch (IOException e) {
                android.util.Log.w("NewsViewModel", "export failed", e);
            }
            final File result = file;
            mainHandler.post(() -> onReady.accept(result));
        });
    }

    /** 노션 연결: 토큰과 페이지를 확인하고 저장한다. 끝나면 onDone(오류 메시지, 성공이면 null) */
    public void connectNotion(String token, String pageLink, java.util.function.Consumer<String> onDone) {
        networkExecutor.execute(() -> {
            String error = null;
            try {
                String pageId = NotionClient.pageIdOf(pageLink);
                if (pageId == null) {
                    error = "페이지 링크가 아니에요. 노션 페이지에서 '링크 복사'한 주소를 붙여 넣어 주세요.";
                } else {
                    String title = new NotionClient(token, pageId).parentTitle();
                    new BackupStore(getApplication()).connectNotion(token, pageId, title);
                }
            } catch (NotionClient.SetupException e) {
                error = e.getMessage();
            } catch (IOException e) {
                error = "노션에 연결하지 못했어요. 인터넷 연결을 확인해 주세요.";
            } catch (java.security.GeneralSecurityException | RuntimeException e) {
                android.util.Log.w("NewsViewModel", "notion connect failed", e);
                error = "토큰을 저장하지 못했어요.";
            }
            final String message = error;
            mainHandler.post(() -> onDone.accept(message));
        });
    }

    /** 지금 백업. 끝나면 결과 문구를 메인 스레드에서 돌려준다 */
    public void backupNow(boolean toFile, boolean toNotion, java.util.function.Consumer<String> onDone) {
        networkExecutor.execute(() -> {
            String message = Backup.run(getApplication(), toFile, toNotion).message();
            mainHandler.post(() -> onDone.accept(message));
        });
    }

    private File writeExport(List<ScrapExport.Entry> entries) throws IOException {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        File dir = new File(getApplication().getCacheDir(), "export");
        Files.createDirectories(dir.toPath());
        File file = new File(dir, ScrapExport.fileName(now, zone));
        File[] old = dir.listFiles();
        if (old != null) {
            for (File f : old) if (!f.equals(file)) Files.deleteIfExists(f.toPath()); // 지난 내보내기
        }
        // 다른 앱이 아직 읽고 있는 같은 이름의 파일을 덮어쓰지 않도록, 새로 써서 바꿔 놓는다
        File tmp = new File(dir, file.getName() + ".tmp");
        Files.write(tmp.toPath(), ScrapExport.archiveMarkdown(entries, now, zone).getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return file;
    }

    // ───────────── AI 요약 ─────────────

    /**
     * 기획서: "스크랩한 내용은 자동 요약 → 메인 화면의 버블 제목이 됨".
     * 하이라이트가 있는데 요약이 없는 기사(새로 칠했거나, 바뀌어서 요약이 지워진 기사)를 자동으로 요약한다.
     */
    private void autoSummarize() {
        // DB 에서 저장된 요약을 읽기 전에 돌면, 이미 있는 요약을 다시 만들어 버린다
        if (!highlightsLoaded || !summariesLoaded || articles.isEmpty()) return;
        Map<String, List<Long>> idsByArticle = new HashMap<>();
        for (Highlight h : highlights) {
            idsByArticle.computeIfAbsent(h.articleId(), k -> new ArrayList<>()).add(h.id());
        }
        for (Map.Entry<String, List<Long>> e : idsByArticle.entrySet()) {
            String articleId = e.getKey();
            if (summaries.containsKey(articleId) || summarizing.contains(articleId)) continue;
            if (article(articleId) == null) continue;
            if (!autoSummaryAttempts.add(articleId + e.getValue())) continue;
            summarize(articleId);
        }
    }

    public void summarize(String articleId) {
        if (summarizing.contains(articleId)) return;
        Article article = article(articleId);
        if (article == null) return;
        List<Highlight> snapshot = highlightsFor(articleId);
        if (snapshot.isEmpty()) return;
        summarizing.add(articleId);
        notifyChanged();

        CorpusIndex currentIndex = insights.index();
        aiExecutor.execute(() -> {
            ScrapSummary result = null;
            try {
                result = summarizer.summarize(article, snapshot, currentIndex);
            } catch (RuntimeException e) {
                android.util.Log.w("NewsViewModel", "summarize failed", e);
            }
            final ScrapSummary summary = result;
            mainHandler.post(() -> {
                // 요약하는 동안 하이라이트가 바뀌었다면 저장하지 않는다
                if (summary != null && ids(highlightsFor(articleId)).equals(ids(snapshot))) {
                    dbExecutor.execute(() -> {
                        repository.saveSummary(summary);
                        mainHandler.post(() -> finishSummarizing(articleId));
                    });
                } else {
                    finishSummarizing(articleId);
                }
            });
        });
    }

    private void finishSummarizing(String articleId) {
        summarizing.remove(articleId);
        autoSummarize(); // 요약하는 동안 하이라이트가 바뀌었으면 새 묶음으로 다시
        notifyChanged();
    }

    private static List<Long> ids(List<Highlight> list) {
        List<Long> result = new ArrayList<>();
        for (Highlight h : list) result.add(h.id());
        return result;
    }

    @Override
    protected void onCleared() {
        repository.articles.removeObserver(articlesObserver);
        repository.highlights.removeObserver(highlightsObserver);
        repository.summaries.removeObserver(summariesObserver);
        repository.userLinks.removeObserver(userLinksObserver);
        repository.mapLabels.removeObserver(mapLabelsObserver);
        summarizer.getState().removeObserver(aiStateObserver);
        mainHandler.removeCallbacksAndMessages(null);
        networkExecutor.shutdownNow();
        computeExecutor.shutdownNow();
        dbExecutor.shutdown(); // 진행 중인 저장은 끝까지
        aiExecutor.shutdownNow();
        semanticWorker.shutdownNow();
        semanticEngine.close();
        summarizer.close();
    }
}
