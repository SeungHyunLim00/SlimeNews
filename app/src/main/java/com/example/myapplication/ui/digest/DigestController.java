package com.example.myapplication.ui.digest;

import android.app.Activity;

import androidx.annotation.Nullable;

import com.example.myapplication.context.ContextStore;
import com.example.myapplication.context.SessionWorker;
import com.example.myapplication.viewmodel.NewsViewModel;

import java.util.function.Consumer;

/**
 * 모은 소식 팝업을 언제 띄울지 정한다.
 *
 * <p>팝업은 저절로 뜨지 않는다. 알림이나 리스트 탭의 카드를 눌렀을 때만 뜬다. 팝업에서 기사를 열면
 * 팝업을 닫지 않고 숨겨 두었다가, 기사를 닫고 돌아왔을 때 다시 보여 준다.
 */
public class DigestController implements DigestDialog.Host {

    private final Activity activity;
    private final NewsViewModel news;
    private final ContextStore store;
    private final Consumer<String> openArticle;
    private final Runnable onClosed;

    private boolean requested = false;
    @Nullable
    private DigestDialog showing;
    /** 팝업을 띄운 세션. 다음 세션으로 넘어가면 앞 세션의 팝업이 떠 있어도 새로 띄울 수 있다. */
    @Nullable
    private String showingSession;
    /** 기사를 보는 동안 숨겨 둔 팝업 */
    @Nullable
    private DigestDialog hidden;
    /** 소식을 만들어 달라고 이미 부탁한 세션 */
    private String preparedSession = "";

    /** @param onClosed 팝업이 닫혔을 때 */
    public DigestController(Activity activity, NewsViewModel news, ContextStore store,
                            Consumer<String> openArticle, Runnable onClosed) {
        this.activity = activity;
        this.news = news;
        this.store = store;
        this.openArticle = openArticle;
        this.onClosed = onClosed;
    }

    /** 다음 {@link #render}에서 팝업을 띄운다. 기사 목록을 아직 못 읽었으면 읽은 뒤에 뜬다. */
    public void request() {
        requested = true;
    }

    public boolean isShowing() {
        return store.sessionKey().equals(showingSession);
    }

    /** @param covered 원문이나 스크랩 화면이 위에 떠 있는지 */
    public void render(boolean covered) {
        if (!store.mode().digest || !news.isLoaded()) {
            return;
        }
        // 보통은 세션이 시작될 때 만들어진다. 그때 못 만들었으면 지금 한 번만 부탁한다.
        String session = store.sessionKey();
        if (!store.hasDigestForSession() && !preparedSession.equals(session)) {
            preparedSession = session;
            SessionWorker.enqueueNow(activity);
            return;
        }
        if (covered || isShowing()) {
            return;
        }
        if (hidden != null) {
            DigestDialog dialog = hidden;
            hidden = null;
            onShown(dialog);
            dialog.resume();
            return;
        }
        DigestDialog.finishIfDone(news, store);
        if (requested) {
            requested = false;
            onShown(DigestDialog.showIfNeeded(activity, news, store, this));
        }
    }

    private void onShown(@Nullable DigestDialog dialog) {
        showing = dialog;
        showingSession = dialog == null ? null : store.sessionKey();
    }

    @Override
    public void openFromDigest(DigestDialog dialog, String articleId) {
        onShown(null);
        hidden = dialog;
        openArticle.accept(articleId);
    }

    @Override
    public void onDigestClosed(DigestDialog dialog) {
        if (dialog == showing) {
            onShown(null);
            onClosed.run();
        }
    }

    /** Activity가 사라질 때 부른다. 창을 띄워 둔 채로 사라지면 메모리에 남는다. */
    public void destroy() {
        if (showing != null) {
            showing.dismiss();
        }
        if (hidden != null) {
            hidden.dismiss();
        }
    }
}
