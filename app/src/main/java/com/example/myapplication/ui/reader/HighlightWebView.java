package com.example.myapplication.ui.reader;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.WebView;

import androidx.annotation.Nullable;

/**
 * 글자를 길게 눌러 선택했을 때 뜨는 메뉴(복사·공유 …) 맨 앞에 "하이라이트" 항목을 끼워 넣는 WebView.
 * 항목을 누르면 onHighlightRequested 가 호출되고, 실제 선택 영역은 페이지 스크립트가 읽는다.
 */
@SuppressLint("ViewConstructor")
public class HighlightWebView extends WebView {

    private static final int MENU_HIGHLIGHT = 0x511E00;

    @Nullable
    private Runnable onHighlightRequested;

    public HighlightWebView(Context context) {
        super(context);
    }

    public void setOnHighlightRequested(@Nullable Runnable listener) {
        onHighlightRequested = listener;
    }

    @Override
    public ActionMode startActionMode(ActionMode.Callback callback, int type) {
        return super.startActionMode(callback == null ? null : wrap(callback), type);
    }

    @Override
    public ActionMode startActionMode(ActionMode.Callback callback) {
        return super.startActionMode(callback == null ? null : wrap(callback));
    }

    /** 원래 메뉴 콜백을 감싸서 "하이라이트" 항목만 추가하고 나머지는 그대로 넘긴다 */
    private ActionMode.Callback wrap(ActionMode.Callback delegate) {
        return new ActionMode.Callback2() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                boolean result = delegate.onCreateActionMode(mode, menu);
                addItem(menu);
                return result;
            }

            // Chromium 은 선택이 바뀔 때마다 메뉴를 비우고 다시 채우므로 여기서도 넣어 준다
            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                boolean changed = delegate.onPrepareActionMode(mode, menu);
                boolean added = addItem(menu);
                return changed || added;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (item.getItemId() == MENU_HIGHLIGHT) {
                    if (onHighlightRequested != null) onHighlightRequested.run();
                    mode.finish();
                    return true;
                }
                return delegate.onActionItemClicked(mode, item);
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
                delegate.onDestroyActionMode(mode);
            }

            @Override
            public void onGetContentRect(ActionMode mode, View view, Rect outRect) {
                if (delegate instanceof ActionMode.Callback2 callback2) {
                    callback2.onGetContentRect(mode, view, outRect);
                } else {
                    super.onGetContentRect(mode, view, outRect);
                }
            }
        };
    }

    private boolean addItem(Menu menu) {
        if (onHighlightRequested == null || menu.findItem(MENU_HIGHLIGHT) != null) return false;
        menu.add(Menu.NONE, MENU_HIGHLIGHT, 0, "하이라이트")
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }
}
