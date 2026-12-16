package com.example.myapplication.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.HighlightColor;
import com.example.myapplication.data.NewsRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 하이라이트: 사용자가 원문에서 칠한 문장 */
public class ScrapViewModel extends AndroidViewModel {

    private final NewsRepository repository;
    private final MutableLiveData<Integer> changes = new MutableLiveData<>(0);

    private List<Highlight> highlights = Collections.emptyList();
    private HighlightColor penColor = HighlightColor.YELLOW;

    private final Observer<List<Highlight>> highlightsObserver = list -> {
        highlights = list;
        changes.setValue(changes.getValue() + 1);
    };

    public ScrapViewModel(@NonNull Application application) {
        super(application);
        repository = NewsRepository.get(application);
        repository.getHighlights().observeForever(highlightsObserver);
    }

    @Override
    protected void onCleared() {
        repository.getHighlights().removeObserver(highlightsObserver);
    }

    public LiveData<Integer> changes() {
        return changes;
    }

    /** 칠한 순서대로 */
    public List<Highlight> getHighlights() {
        return highlights;
    }

    public List<Highlight> highlightsFor(String articleId) {
        List<Highlight> result = new ArrayList<>();
        for (Highlight h : highlights) {
            if (h.articleId().equals(articleId)) {
                result.add(h);
            }
        }
        return result;
    }

    /** 기사 id로 찾는 하이라이트 개수. 하나도 없는 기사는 들어 있지 않다. */
    public Map<String, Integer> highlightCounts() {
        Map<String, Integer> counts = new HashMap<>();
        for (Highlight h : highlights) {
            counts.merge(h.articleId(), 1, Integer::sum);
        }
        return counts;
    }

    public void addHighlight(String articleId, String text, String prefix, String suffix,
                             HighlightColor color, List<Long> mergedIds) {
        repository.addHighlight(articleId, text, prefix, suffix, color, mergedIds);
    }

    public void setHighlightColor(long id, HighlightColor color) {
        repository.setHighlightColor(id, color);
    }

    public void removeHighlight(long id) {
        repository.removeHighlight(id);
    }

    /** 원문 화면에서 마지막으로 고른 형광펜 색. 다른 기사를 열어도 이어서 쓴다. */
    public HighlightColor getPenColor() {
        return penColor;
    }

    public void setPenColor(HighlightColor color) {
        penColor = color;
    }
}
