package com.example.myapplication.ai;

import android.util.Log;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.SummaryEngine;
import com.example.myapplication.data.WeightedKeyword;
import com.example.myapplication.util.Texts;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.genai.common.DownloadCallback;
import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.common.GenAiException;
import com.google.mlkit.genai.prompt.Candidate;
import com.google.mlkit.genai.prompt.GenerateContentRequest;
import com.google.mlkit.genai.prompt.GenerateContentResponse;
import com.google.mlkit.genai.prompt.Generation;
import com.google.mlkit.genai.prompt.GenerativeModel;
import com.google.mlkit.genai.prompt.TextPart;
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Gemini Nano(ML Kit GenAI Prompt API) 요약기. Java용 API인 GenerativeModelFutures를 쓴다.
 *
 * <p>지원하지 않는 기기이거나, 모델을 내려받는 중이거나, 오류가 나면 경량 요약을 그대로 돌려준다. 모든 메서드가
 * 결과를 기다리므로 백그라운드 스레드에서 부른다.
 */
public class GeminiNanoScrapSummarizer implements ScrapSummarizer, AutoCloseable {

    private static final String TAG = "GeminiNanoSummarizer";

    private final ScrapSummarizer fallback;
    private final MutableLiveData<AiEngineState> state = new MutableLiveData<>(AiEngineState.CHECKING);

    @Nullable
    private GenerativeModel model;
    @Nullable
    private GenerativeModelFutures futures;
    private volatile boolean downloading = false;
    /** 설정에서 이 모델을 골랐는지. 아니면 기기가 지원해도 경량 요약만 한다 */
    private volatile boolean enabled = true;

    public GeminiNanoScrapSummarizer(ScrapSummarizer fallback) {
        this.fallback = fallback;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /** 설정에서 이 모델을 고른 직후에 부른다. 기기에 모델이 없으면 바로 내려받는다. */
    public void prepare() {
        if (refreshStatus() == FeatureStatus.DOWNLOADABLE) startDownload();
    }

    /** 화면에서 관찰하는 엔진 상태 */
    public LiveData<AiEngineState> getState() {
        return state;
    }

    /** 처음 쓸 때 모델 클라이언트를 만든다 */
    private synchronized GenerativeModelFutures model() {
        if (futures == null) {
            model = Generation.INSTANCE.getClient();
            futures = GenerativeModelFutures.from(model);
        }
        return futures;
    }

    /** 현재 Gemini Nano 상태를 확인한다 (네트워크 다운로드는 하지 않음) */
    public int refreshStatus() {
        int status;
        try {
            status = model().checkStatus().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            status = FeatureStatus.UNAVAILABLE;
        } catch (Exception e) {
            Log.w(TAG, "Gemini Nano status check failed", e);
            status = FeatureStatus.UNAVAILABLE;
        }
        if (!downloading) {
            if (status == FeatureStatus.AVAILABLE) state.postValue(AiEngineState.READY);
            else if (status == FeatureStatus.DOWNLOADABLE) state.postValue(AiEngineState.DOWNLOADABLE);
            else if (status == FeatureStatus.DOWNLOADING) state.postValue(AiEngineState.DOWNLOADING);
            else state.postValue(AiEngineState.UNAVAILABLE);
        }
        return status;
    }

    /** 용량이 커서 앱을 켤 때 받지 않고, 처음 요약하거나 설정에서 이 모델을 골랐을 때만 내려받는다 */
    private void startDownload() {
        if (downloading) return;
        downloading = true;
        state.postValue(AiEngineState.DOWNLOADING);
        ListenableFuture<Void> download = model().download(new DownloadCallback() {
            @Override
            public void onDownloadCompleted() {
                downloading = false;
                state.postValue(AiEngineState.READY);
            }

            @Override
            public void onDownloadFailed(GenAiException e) {
                Log.w(TAG, "Gemini Nano download failed", e);
                downloading = false;
                state.postValue(AiEngineState.UNAVAILABLE);
            }
        });
        download.addListener(() -> {
            try {
                download.get();
            } catch (Exception e) {
                Log.w(TAG, "Gemini Nano download failed", e);
                downloading = false;
                state.postValue(AiEngineState.UNAVAILABLE);
            }
        }, Runnable::run);
    }

    @Override
    public ScrapSummary summarize(Article article, List<Highlight> highlights, CorpusIndex index) {
        // 경량 엔진으로 먼저 만들어 두고, 되는 기기에서만 요약문을 Gemini Nano 것으로 바꾼다.
        ScrapSummary base = fallback.summarize(article, highlights, index);

        if (!enabled) return base;

        int status = refreshStatus();
        if (status == FeatureStatus.DOWNLOADABLE) {
            startDownload();
            return base;
        }
        if (status != FeatureStatus.AVAILABLE) return base;

        try {
            Digest digest = generateDigest(article, highlights);
            if (digest == null || !enabled) return base; // 만드는 사이에 설정에서 경량 모델로 바꿨을 수 있다

            // 모델 키워드를 앞에, 경량 엔진 키워드를 뒤에 붙이고 중복 제거 후 5개
            List<WeightedKeyword> merged = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            int i = 0;
            for (String raw : digest.keywords) {
                String w = Texts.trimStart(raw.trim(), "#");
                if (w.isEmpty() || w.length() > 20 || !seen.add(w.toLowerCase(Locale.ROOT))) continue;
                merged.add(new WeightedKeyword(w, 1f - i * 0.12f));
                i++;
            }
            for (WeightedKeyword k : base.keywords()) {
                if (seen.add(k.word().toLowerCase(Locale.ROOT))) merged.add(k);
            }
            String headline = digest.summary.trim().isEmpty() ? base.headline() : digest.summary.trim();
            return new ScrapSummary(base.articleId(), headline, base.keySentences(),
                    new ArrayList<>(merged.subList(0, Math.min(5, merged.size()))), SummaryEngine.GEMINI_NANO);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return base;
        } catch (Exception e) {
            Log.w(TAG, "Gemini Nano inference failed, using lightweight summary", e);
            return base;
        }
    }

    /** 모델이 돌려준 요약문 + 키워드 */
    static final class Digest {
        final String summary;
        final List<String> keywords;

        Digest(String summary, List<String> keywords) {
            this.summary = summary;
            this.keywords = keywords;
        }
    }

    @Nullable
    private Digest generateDigest(Article article, List<Highlight> highlights) throws Exception {
        GenerateContentResponse response = model().generateContent(buildRequest(article, highlights)).get();
        List<Candidate> candidates = response.getCandidates();
        if (candidates.isEmpty()) return null;
        String text = candidates.get(0).getText();
        return text == null ? null : parsePlainText(text);
    }

    /*
     * JSON 객체를 바로 받는 Structured Output(@Generable)은 Kotlin에서만 된다. Java에서는
     * "요약: … / 키워드: …" 형식의 글로 받아 직접 나눈다.
     */
    private GenerateContentRequest buildRequest(Article article, List<Highlight> highlights) {
        // Gemini Nano 입력 한도(약 4000 토큰)를 넉넉히 밑돌도록 자른다
        StringBuilder underlined = new StringBuilder();
        for (Highlight h : highlights) {
            if (underlined.length() > 0) underlined.append('\n');
            underlined.append("- ").append(h.text());
        }
        String prompt = "## 기사 제목\n" + article.title() + "\n"
                + "## 사용자가 밑줄 친 문장\n" + Texts.take(underlined.toString(), 2500) + "\n"
                + "## 지시\n"
                + "밑줄 친 문장만 근거로, 사용자가 이 기사에서 무엇에 주목했는지 한국어 한두 문장(90자 이내)으로 요약하고 "
                + "핵심 키워드 3~5개를 뽑아라. 기사에 없는 내용은 쓰지 마라.\n"
                + "## 출력 형식\n"
                + "요약: <한두 문장>\n"
                + "키워드: <키워드1>, <키워드2>, <키워드3>";

        GenerateContentRequest.Builder builder = new GenerateContentRequest.Builder(new TextPart(prompt));
        builder.setTemperature(0.2f);
        builder.setTopK(16);
        builder.setMaxOutputTokens(256);
        return builder.build();
    }

    @Nullable
    static Digest parsePlainText(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n")) lines.add(line.trim());

        String summary = null;
        for (String line : lines) {
            if (line.startsWith("요약")) {
                summary = afterColon(line);
                break;
            }
        }
        if (summary == null) {
            for (String line : lines) {
                if (!line.isEmpty() && !line.startsWith("키워드")) {
                    summary = line;
                    break;
                }
            }
        }
        if (summary == null) return null;

        List<String> keywords = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("키워드")) {
                for (String k : afterColon(line).split("[,·#]")) {
                    if (!k.trim().isEmpty()) keywords.add(k.trim());
                }
                break;
            }
        }
        return new Digest(summary, keywords);
    }

    private static String afterColon(String line) {
        int i = line.indexOf(':');
        return (i >= 0 ? line.substring(i + 1) : line).trim();
    }

    @Override
    public synchronized void close() {
        if (model != null) model.close();
    }
}
