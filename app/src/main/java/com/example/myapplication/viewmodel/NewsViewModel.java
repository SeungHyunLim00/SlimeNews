package com.example.myapplication.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.work.WorkInfo;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.NewsRepository;
import com.example.myapplication.data.refresh.RefreshManager;
import com.example.myapplication.data.refresh.RefreshState;
import com.example.myapplication.data.refresh.RefreshWorker;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 기사 목록과 새로고침.
 *
 * <p>이 앱의 ViewModel은 모두 같은 방식으로 쓴다. 화면은 {@link #changes()}만 관찰하고 있다가 값이
 * 바뀌면 getter로 최신 값을 읽어 다시 그린다. getter와 필드는 메인 스레드에서만 만진다.
 */
public class NewsViewModel extends AndroidViewModel {

    /** 화면을 보는 동안 새로고침 간격 */
    private static final long REFRESH_INTERVAL_MS = TimeUnit.MINUTES.toMillis(5);
    private static final long RETRY_INTERVAL_MS = TimeUnit.MINUTES.toMillis(1);
    /** 나온 지 한 시간이 안 된 기사에 '새 기사' 표시를 붙인다. */
    private static final long NEW_BADGE_MS = TimeUnit.HOURS.toMillis(1);

    private final NewsRepository repository;
    private final MutableLiveData<Integer> changes = new MutableLiveData<>(0);

    private List<Article> articles = Collections.emptyList();
    private boolean loaded = false;
    private int unseenCount = 0;

    private RefreshState refreshState = RefreshState.IDLE;
    private long lastRefreshedAt = 0L;
    private boolean autoRefresh = false;
    /** 지금 걸어 둔 새로고침. 새로 걸 때마다 바뀌므로 전에 보던 것은 관찰을 끊어야 한다. */
    @Nullable
    private LiveData<WorkInfo> refreshWork;

    private final Observer<WorkInfo> refreshObserver = this::onRefreshWork;
    private final Observer<List<Article>> articlesObserver = list -> {
        articles = list;
        loaded = true;
        notifyChanged();
    };

    public NewsViewModel(@NonNull Application application) {
        super(application);
        repository = NewsRepository.get(application);
        repository.getArticles().observeForever(articlesObserver);
    }

    @Override
    protected void onCleared() {
        // observeForever는 화면 수명을 따라가지 않아서 직접 떼지 않으면 ViewModel이 메모리에 남는다.
        repository.getArticles().removeObserver(articlesObserver);
        watch(null);
    }

    public LiveData<Integer> changes() {
        return changes;
    }

    private void notifyChanged() {
        changes.setValue(changes.getValue() + 1);
    }

    // 기사

    /** 최신순 */
    public List<Article> getArticles() {
        return articles;
    }

    /** DB를 한 번이라도 읽었는지. 이 전에는 기사가 없는 건지 아직 못 읽은 건지 알 수 없다. */
    public boolean isLoaded() {
        return loaded;
    }

    @Nullable
    public Article article(String id) {
        for (Article a : articles) {
            if (a.id().equals(id)) {
                return a;
            }
        }
        return null;
    }

    public boolean isNew(Article article) {
        return !article.isRead() && System.currentTimeMillis() - article.publishedAt() < NEW_BADGE_MS;
    }

    public void markRead(String articleId) {
        repository.markRead(articleId);
    }

    public void updateTitle(String articleId, String title) {
        repository.updateTitle(articleId, title);
    }

    /** 다른 앱에서 공유한 페이지를 기사로 등록한다. 끝나면 onReady가 기사 id를 받는다. */
    public void importSharedPage(String url, String title, Consumer<String> onReady) {
        repository.importSharedPage(url, title, onReady);
    }

    public void loadDemoArticles() {
        repository.loadDemoArticles(() -> setRefreshState(RefreshState.IDLE));
    }

    /** 받아 왔지만 아직 '리스트' 탭에서 보지 않은 기사 수 */
    public int getUnseenCount() {
        return unseenCount;
    }

    public void clearUnseen() {
        if (unseenCount == 0) {
            return;
        }
        unseenCount = 0;
        notifyChanged();
    }

    // 새로고침

    public RefreshState getRefreshState() {
        return refreshState;
    }

    /** 화면이 보이기 시작하면 부른다. 마지막으로 받은 지 5분이 지났으면 바로 받는다. */
    public void startAutoRefresh() {
        autoRefresh = true;
        if (!refreshState.isLoading()) {
            scheduleNext(lastRefreshedAt + REFRESH_INTERVAL_MS - System.currentTimeMillis());
        }
    }

    /** 화면이 가려지면 부른다. 이미 받고 있던 것은 끝까지 받는다. */
    public void stopAutoRefresh() {
        autoRefresh = false;
        if (!refreshState.isLoading()) {
            watch(null);
            RefreshManager.cancel(getApplication());
        }
    }

    /** 사용자가 목록을 당기거나 '다시 시도'를 눌렀을 때 */
    public void refreshNow() {
        if (refreshState.isLoading()) {
            return;
        }
        // 작업이 시작되기를 기다리지 않고 먼저 표시해야 당긴 느낌이 바로 난다.
        setRefreshState(RefreshState.loading(true));
        watch(RefreshManager.enqueue(getApplication(), 0));
    }

    private void scheduleNext(long delayMs) {
        if (delayMs <= 0) {
            setRefreshState(RefreshState.loading(false));
        }
        watch(RefreshManager.enqueue(getApplication(), Math.max(0, delayMs)));
    }

    private void watch(@Nullable LiveData<WorkInfo> work) {
        if (refreshWork != null) {
            refreshWork.removeObserver(refreshObserver);
        }
        refreshWork = work;
        if (work != null) {
            work.observeForever(refreshObserver);
        }
    }

    private void onRefreshWork(@Nullable WorkInfo work) {
        if (work == null) {
            return; // 예약이 아직 WorkManager DB에 적히기 전
        }
        switch (work.getState()) {
            case RUNNING -> {
                if (!refreshState.isLoading()) {
                    setRefreshState(RefreshState.loading(false));
                }
            }
            case SUCCEEDED -> {
                lastRefreshedAt = System.currentTimeMillis();
                unseenCount += RefreshWorker.newCountOf(work);
                onRefreshFinished(RefreshState.IDLE, REFRESH_INTERVAL_MS);
            }
            case FAILED -> {
                String error = RefreshWorker.errorOf(work);
                onRefreshFinished(error == null ? RefreshState.IDLE : RefreshState.failed(error), RETRY_INTERVAL_MS);
            }
            case CANCELLED -> onRefreshFinished(RefreshState.IDLE, RETRY_INTERVAL_MS);
            default -> {
                // ENQUEUED, BLOCKED: 차례를 기다리는 중
            }
        }
    }

    private void onRefreshFinished(RefreshState state, long nextDelayMs) {
        watch(null);
        setRefreshState(state);
        if (autoRefresh) {
            scheduleNext(nextDelayMs);
        }
    }

    private void setRefreshState(RefreshState state) {
        refreshState = state;
        notifyChanged();
    }
}
