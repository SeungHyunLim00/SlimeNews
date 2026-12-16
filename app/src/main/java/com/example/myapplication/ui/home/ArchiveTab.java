package com.example.myapplication.ui.home;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.myapplication.R;
import com.example.myapplication.ai.AiEngineState;
import com.example.myapplication.backup.BackupStore;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapGroup;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.ui.Navigator;
import com.example.myapplication.ui.common.ShareSheet;
import com.example.myapplication.viewmodel.BackupViewModel;
import com.example.myapplication.viewmodel.InsightsViewModel;
import com.example.myapplication.viewmodel.NewsViewModel;
import com.example.myapplication.viewmodel.ScrapViewModel;
import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** '보관함' 탭. 하이라이트한 기사를 모아 보여 주고, 검색하고, 밖으로 내보낸다. */
public class ArchiveTab {

    private static final int MENU_SHARE_FILE = 1;
    private static final int MENU_SAVE_TO_NOTION = 2;

    private final Activity activity;
    private final NewsViewModel news;
    private final ScrapViewModel scraps;
    private final InsightsViewModel insights;
    private final BackupViewModel backup;

    private final View root;
    private final TextView countText;
    private final TextView aiStatus;
    private final View searchBox;
    private final MaterialButton exportButton;
    private final ArchiveAdapter adapter;

    /** 검색어. 소문자로 바꿔 두고, 비어 있으면 전체를 보여 준다. */
    private String query = "";

    public ArchiveTab(Activity activity, ViewGroup parent, ViewModelProvider models, Navigator navigator) {
        this.activity = activity;
        news = models.get(NewsViewModel.class);
        scraps = models.get(ScrapViewModel.class);
        insights = models.get(InsightsViewModel.class);
        backup = models.get(BackupViewModel.class);

        root = LayoutInflater.from(parent.getContext()).inflate(R.layout.tab_archive, parent, false);
        countText = root.findViewById(R.id.archive_sub);
        aiStatus = root.findViewById(R.id.archive_ai);
        searchBox = root.findViewById(R.id.archive_search_box);
        exportButton = root.findViewById(R.id.archive_export);
        exportButton.setOnClickListener(v -> showExportMenu());

        adapter = new ArchiveAdapter(navigator, scraps::removeHighlight);
        RecyclerView list = root.findViewById(R.id.archive_list);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setAdapter(adapter);

        EditText search = root.findViewById(R.id.archive_search);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
    }

    public View getRoot() {
        return root;
    }

    public void render() {
        List<ScrapGroup> groups = ScrapGroup.of(scraps.getHighlights(), news::article);
        int visibility = groups.isEmpty() ? View.GONE : View.VISIBLE;
        searchBox.setVisibility(visibility);
        exportButton.setVisibility(visibility);
        countText.setText("기사 " + groups.size() + "개 · 하이라이트 " + scraps.getHighlights().size() + "개");
        AiEngineState ai = insights.getAiEngineState();
        aiStatus.setText("요약: " + ai.label + " — " + ai.description + "\n" + insights.getSemanticStatus().label);
        adapter.submitList(toRows(groups));
    }

    private List<ArchiveRow> toRows(List<ScrapGroup> groups) {
        List<ArchiveRow> rows = new ArrayList<>();
        if (groups.isEmpty()) {
            rows.add(new ArchiveRow.Empty());
            return rows;
        }
        List<ArchiveRow> found = new ArrayList<>();
        for (ScrapGroup group : groups) {
            String id = group.article().id();
            ScrapSummary summary = insights.summaryOf(id);
            if (matches(group, summary)) {
                found.add(new ArchiveRow.Scrap(group, summary, insights.isSummarizing(id)));
            }
        }
        if (query.isEmpty()) {
            rows.add(new ArchiveRow.Interests(insights.getInsights().interestKeywords()));
            rows.add(new ArchiveRow.Heading("최근 메모와 스크랩", true));
        } else {
            rows.add(new ArchiveRow.Heading("검색 결과 " + found.size() + "개", false));
        }
        rows.addAll(found);
        return rows;
    }

    /** 기사 제목, 칠한 문장, 요약 키워드 중 하나에라도 검색어가 들어 있는지 */
    private boolean matches(ScrapGroup group, @Nullable ScrapSummary summary) {
        if (query.isEmpty() || containsQuery(group.article().title())) {
            return true;
        }
        for (Highlight h : group.highlights()) {
            if (containsQuery(h.text())) {
                return true;
            }
        }
        if (summary != null) {
            for (WeightedKeyword k : summary.keywords()) {
                if (containsQuery(k.word())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean containsQuery(String text) {
        return text.toLowerCase(Locale.ROOT).contains(query);
    }

    // 내보내기

    /** 노션 앱에 파일을 공유하면 첨부파일로 붙는다. 페이지로 넣고 싶을 때는 노션 API로 보내야 한다. */
    private void showExportMenu() {
        PopupMenu menu = new PopupMenu(activity, exportButton);
        menu.getMenu().add(Menu.NONE, MENU_SHARE_FILE, Menu.NONE, ".md 파일로 공유");
        menu.getMenu().add(Menu.NONE, MENU_SAVE_TO_NOTION, Menu.NONE, "노션에 페이지로 저장");
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == MENU_SHARE_FILE) {
                shareFile();
            } else if (new BackupStore(activity).hasNotion()) {
                saveToNotion();
            } else {
                NotionConnectDialog.show(activity, backup, this::saveToNotion);
            }
            return true;
        });
        menu.show();
    }

    /** 검색 중이어도 보관함 전체를 내보낸다. */
    private void shareFile() {
        exportButton.setEnabled(false);
        backup.exportArchive(file -> {
            exportButton.setEnabled(true);
            if (root.isAttachedToWindow()) {
                onFileReady(file);
            }
        });
    }

    private void onFileReady(@Nullable File file) {
        if (file == null) {
            Toast.makeText(activity, "파일을 만들지 못했어요. 저장 공간을 확인해 주세요.", Toast.LENGTH_LONG).show();
        } else {
            ShareSheet.markdownFile(activity, file);
        }
    }

    private void saveToNotion() {
        exportButton.setEnabled(false);
        Toast.makeText(activity, "노션에 저장하는 중이에요…", Toast.LENGTH_SHORT).show();
        backup.backupNow(false, true, message -> {
            exportButton.setEnabled(true);
            if (root.isAttachedToWindow()) {
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            }
        });
    }
}
