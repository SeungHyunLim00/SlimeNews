package com.example.myapplication.ui.digest;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.myapplication.R;
import com.example.myapplication.context.ContextMode;
import com.example.myapplication.context.ContextStore;
import com.example.myapplication.context.Story;
import com.example.myapplication.data.Article;
import com.example.myapplication.ui.common.Ui;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.util.List;
import java.util.Set;

/**
 * '모은 소식' 팝업. 토픽 하나가 슬라임 버블 하나다.
 *
 * <p>버블을 누르면 그 토픽의 기사가 아래에 나오고, 그중 하나라도 읽으면 버블이 터진다. 닫아도 리스트 탭에
 * 카드로 남는다. 언제 띄울지는 {@link DigestController}가 정한다.
 */
public final class DigestDialog {

    public interface Host {
        /** 기사를 열어 달라. 팝업은 숨겨 두었으니 기사를 닫은 뒤 {@link #resume()}을 부르면 된다. */
        void openFromDigest(DigestDialog digest, String articleId);

        /** 사용자가 닫았거나 버블을 다 터뜨려서 닫혔다. */
        void onDigestClosed(DigestDialog digest);
    }

    private final Context context;
    private final NewsViewModel news;
    private final ContextStore store;
    private final Host host;
    private final Dialog dialog;
    private final List<Story> stories;
    private final DigestBubbleView bubbles;
    private final LinearLayout panel;
    private final TextView progressText;
    private final LinearProgressIndicator progress;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean closingForArticle = false;
    /** 방금 팝업에서 열어 읽은 기사: 돌아와서 팝업을 다시 띄울 때 그 버블을 터뜨린다 */
    @Nullable
    private static String justRead;

    private DigestDialog(Context context, NewsViewModel news, ContextStore store, Host host) {
        this.context = context;
        this.news = news;
        this.store = store;
        this.host = host;
        this.stories = store.digest();
        ContextMode mode = store.mode();

        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(context, 20);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(Ui.rounded(Ui.themeColor(context, com.google.android.material.R.attr.colorSurface),
                Ui.dp(context, 28)));

        // 머리말: 슬라임 + 제목 + ✕
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView slime = new ImageView(context);
        slime.setImageResource(slimeOf(mode));
        slime.setScaleType(ImageView.ScaleType.FIT_CENTER);
        slime.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(context, 72), Ui.dp(context, 56));
        slp.setMarginEnd(Ui.dp(context, 12));
        header.addView(slime, slp);
        LinearLayout titles = new LinearLayout(context);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setText(mode.digestTitle());
        titles.addView(title);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView close = new ImageView(context);
        close.setImageResource(R.drawable.ic_close);
        close.setColorFilter(Ui.themeColor(context, com.google.android.material.R.attr.colorOnSurface));
        close.setContentDescription("닫기");
        int cp = Ui.dp(context, 8);
        close.setPadding(cp, cp, cp, cp);
        close.setOnClickListener(v -> closeByUser());
        header.addView(close, new LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 40)));
        card.addView(header);

        // 진행: 3 / 8
        progressText = new TextView(context);
        progressText.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(context, 12);
        card.addView(progressText, plp);
        progress = new LinearProgressIndicator(context);
        progress.setMax(Math.max(1, stories.size()));
        card.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 버블
        bubbles = new DigestBubbleView(context);
        Set<String> read = readIds();
        for (Story s : stories) {
            boolean justReadHere = justRead != null && s.articleIds().contains(justRead);
            boolean popped = isPopped(s, read, news) && !justReadHere;
            // 방금 읽고 돌아온 기사는 아직 버블에 남겨 두었다가, 팝업이 뜬 뒤 터뜨린다
            bubbles.addBubble(s.label(), popped ? 0 : s.articleIds().size(), s.breaking());
        }
        bubbles.setOnBubbleTapListener(this::onBubbleTap);
        card.addView(bubbles, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 고른 버블의 기사들
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        card.addView(panel);

        FrameLayout frame = new FrameLayout(context);
        int margin = Ui.dp(context, 14);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        clp.setMargins(margin, Ui.dp(context, 48), margin, Ui.dp(context, 32));
        frame.addView(card, clp);
        dialog.setContentView(frame);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnCancelListener(d -> closeByUser()); // 뒤로 가기도 ✕와 같다
        dialog.setOnDismissListener(d -> host.onDigestClosed(this));
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(0x99000000));
        }
        updateProgress();
    }

    /** 아침에는 자는 슬라임, 휴식에는 밥 먹는 슬라임 */
    public static int slimeOf(ContextMode mode) {
        return switch (mode) {
            case COMMUTE_IN -> R.drawable.slime_sleep;
            case BREAK -> R.drawable.slime_lunch;
            default -> R.drawable.slime_happy;
        };
    }

    /** @return 띄운 팝업. 지금 세션에 띄울 소식이 없으면 null */
    @Nullable
    static DigestDialog showIfNeeded(Context context, NewsViewModel news, ContextStore store, Host host) {
        // 마지막 기사를 읽고 돌아온 경우에도 한 번 띄워서 마지막 버블이 터지는 걸 보여 준다
        boolean lastPop = justRead != null && store.mode().digest && !store.isDigestDismissed();
        if (!hasUnread(news, store) && !lastPop) return null;
        DigestDialog d = new DigestDialog(context, news, store, host);
        d.dialog.show();
        d.handler.postDelayed(d::popJustRead, 450);
        return d;
    }

    /** 팝업을 띄울 게 남아 있는지. 사용자가 이미 닫았으면 false */
    private static boolean hasUnread(NewsViewModel news, ContextStore store) {
        return !store.isDigestDismissed() && unpoppedCount(news, store) > 0;
    }

    /** 이번 세션에 아직 터지지 않은 버블 수. 리스트 탭 카드에도 쓰므로 팝업을 닫았는지는 보지 않는다. */
    public static int unpoppedCount(NewsViewModel news, ContextStore store) {
        if (!store.mode().digest) return 0;
        List<Story> stories = store.digest();
        if (stories.isEmpty()) return 0;
        Set<String> read = readIds(news, store);
        int n = 0;
        for (Story s : stories) if (!isPopped(s, read, news)) n++;
        return n;
    }

    /**
     * 사건의 기사를 하나라도 읽었으면 그 버블은 터진 것.
     * 기사가 모두 지워져 읽을 게 없어도 터진 것으로 본다 (하나만 지워진 건 아니다).
     */
    private static boolean isPopped(Story s, Set<String> read, NewsViewModel news) {
        boolean anyLeft = false;
        for (String id : s.articleIds()) {
            if (read.contains(id)) return true;
            if (news.article(id) != null) anyLeft = true;
        }
        return !anyLeft;
    }

    /** 팝업에서 읽은 기사 + 이번 세션에 리스트 등에서 읽은 기사 */
    static Set<String> readIds(NewsViewModel news, ContextStore store) {
        Set<String> read = store.digestRead();
        long since = store.modeSince();
        for (Story s : store.digest()) {
            for (String id : s.articleIds()) {
                Article a = news.article(id);
                if (a != null && a.isRead() && a.readAt() >= since) read.add(id);
            }
        }
        return read;
    }

    private Set<String> readIds() {
        return readIds(news, store);
    }

    private void updateProgress() {
        int popped = 0;
        Set<String> ids = readIds();
        for (Story s : stories) if (isPopped(s, ids, news)) popped++;
        progressText.setText(popped + " / " + stories.size() + " 터뜨림");
        progress.setProgressCompat(popped, true);
    }

    /** 기사를 읽고 돌아왔을 때: 남은 기사가 있어도 그 기사가 든 버블이 한 번에 '퐁' 터진다 */
    private void popJustRead() {
        String id = justRead;
        justRead = null;
        if (id == null) return;
        panel.removeAllViews(); // 읽은 사건의 기사 목록은 버블과 함께 없앤다
        for (int i = 0; i < stories.size(); i++) {
            if (stories.get(i).articleIds().contains(id)) {
                bubbles.readOne(i);
                break;
            }
        }
        updateProgress();
        if (!hasUnread(news, store)) {
            // 다 터뜨렸으면 잠깐 보여 주고 끝 인사
            handler.postDelayed(() -> {
                store.dismissDigest();
                dialog.dismiss();
            }, bubbles.animationMs() + 700);
        }
    }

    /** 버블을 누르면: 안 읽은 기사가 하나뿐이면 바로 그 기사로, 여러 개면 아래에 목록 */
    private void onBubbleTap(int index) {
        Set<String> read = readIds();
        List<String> unread = new java.util.ArrayList<>();
        for (String id : stories.get(index).articleIds()) {
            if (!read.contains(id) && news.article(id) != null) unread.add(id);
        }
        if (unread.size() == 1) readArticle(unread.get(0));
        else showStory(index);
    }

    /** 버블을 누르면 그 사건의 기사들을 아래에 보여 준다 */
    private void showStory(int index) {
        Story story = stories.get(index);
        panel.removeAllViews();
        TextView head = new TextView(context);
        head.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        head.setTypeface(head.getTypeface(), Typeface.BOLD);
        head.setText(story.label() + (story.sources() > 1 ? "  ·  " + story.sources() + "개 언론사" : "")
                + (story.breaking() ? "  ·  속보" : ""));
        panel.addView(head);
        Set<String> read = readIds();
        for (String id : story.articleIds()) {
            Article a = news.article(id);
            if (a == null) continue;
            boolean done = read.contains(id);
            TextView row = new TextView(context);
            row.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            row.setText(a.title() + "  ·  " + a.source());
            row.setMaxLines(2);
            row.setEllipsize(android.text.TextUtils.TruncateAt.END);
            int p = Ui.dp(context, 8);
            row.setPadding(0, p, 0, p);
            if (done) {
                row.setAlpha(0.45f);
                row.setPaintFlags(row.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            } else {
                row.setBackgroundResource(android.R.drawable.list_selector_background);
                row.setOnClickListener(v -> readArticle(id));
            }
            panel.addView(row);
        }
    }

    /**
     * 기사 하나 읽기: 팝업을 닫지 않고 숨겨 둔 채(parked) 기사를 연다.
     * 리스트 → 그동안 소식 → 기사 순서로 쌓이고, 기사에서 돌아오면 같은 팝업이 다시 보이며 그 버블이 터진다.
     */
    private void readArticle(String articleId) {
        store.markDigestRead(articleId);
        justRead = articleId;
        closingForArticle = true;
        dialog.hide();
        host.openFromDigest(this, articleId);
    }

    /** 기사를 닫고 돌아왔을 때: 숨겨 둔 팝업을 다시 보여 주고 그 버블을 터뜨린다 */
    public void resume() {
        closingForArticle = false;
        dialog.show();
        handler.postDelayed(this::popJustRead, 350);
    }

    /** 화면이 사라질 때 정리한다. 사용자가 닫은 게 아니므로 onDigestClosed는 부르지 않는다. */
    public void dismiss() {
        handler.removeCallbacksAndMessages(null);
        dialog.setOnDismissListener(null);
        dialog.dismiss();
    }

    private void closeByUser() {
        if (closingForArticle) return;
        store.dismissDigest();
        dialog.dismiss();
    }

    /** 기사를 보고 돌아왔는데 다 읽었으면 이번 세션의 모은 소식을 닫는다 */
    static void finishIfDone(NewsViewModel news, ContextStore store) {
        if (justRead != null) return; // 팝업을 다시 띄워 마지막 버블을 터뜨린 뒤에 끝낸다
        if (!store.mode().digest || store.isDigestDismissed() || store.digest().isEmpty()) return;
        if (hasUnread(news, store)) return;
        store.dismissDigest();
    }
}
