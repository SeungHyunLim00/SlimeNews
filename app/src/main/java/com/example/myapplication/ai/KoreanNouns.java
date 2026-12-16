package com.example.myapplication.ai;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import com.example.myapplication.util.Texts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import kr.pe.bab2min.Kiwi;
import kr.pe.bab2min.KiwiBuilder;

/**
 * 형태소 분석기 Kiwi(Apache 2.0)로 글에서 명사를 뽑는다. "한국은행이 기준금리를 동결하면서"를 넣으면 한국은행, 기준금리,
 * 동결이 나온다.
 *
 * <p>전에 쓰던 KOMORAN은 사전에 없는 이름을 조각냈다. 2026년 12월에 모은 기사로 재 보니 '조희대'가 나온 글 89개 중
 * 1개에서만 이름을 온전히 뽑았고, Kiwi는 89개 모두 뽑았다.
 *
 * <p>사전이 커서 만드는 데 몇 초 걸리고 메모리를 250MB쯤 쓴다. 다 썼으면 {@link #close}로 내린다. 여러 스레드에서
 * 같이 쓰면 안 된다.
 */
public final class KoreanNouns implements AutoCloseable {

    private static final String TAG = "KoreanNouns";
    private static final String MODEL_DIR = "kiwi/";
    /** 분석기가 낱말로 쪼개는 이름. 국민의힘은 '국민의 힘'이 된다. */
    private static final List<String> NAMES = Collections.singletonList("국민의힘");

    private final Kiwi kiwi;
    private final Kiwi.AnalyzeOption option = new Kiwi.AnalyzeOption(Kiwi.Match.allWithNormalizing);

    /** 사전 파일이 없거나 이 기기에서 돌지 않으면 예외나 에러를 던진다. */
    public KoreanNouns(Context context) throws Exception {
        AssetManager assets = context.getAssets();
        KiwiBuilder.StreamProvider files = name -> {
            try {
                return assets.open(MODEL_DIR + name);
            } catch (IOException e) {
                return null; // 파일이 없다는 뜻으로 null을 돌려주기로 되어 있다
            }
        };
        // 오타 사전과 여러 단어 사전은 쓰지 않는다. 넣어도 결과가 같고 메모리만 200MB 더 쓴다.
        int dictionaries = KiwiBuilder.BuildOption.integrateAllomorph | KiwiBuilder.BuildOption.loadDefaultDict;
        try (KiwiBuilder builder = new KiwiBuilder(files, 1, dictionaries)) {
            for (String name : NAMES) {
                builder.addWord(name, Kiwi.POSTag.nnp, 0f);
            }
            kiwi = builder.build();
        }
    }

    public List<Noun> of(String text) {
        if (Texts.isBlank(text)) {
            return new ArrayList<>();
        }
        List<NounCollector.Morph> morphs = new ArrayList<>();
        for (Kiwi.Token t : kiwi.tokenize(text, option)) {
            morphs.add(new NounCollector.Morph(t.form, Kiwi.POSTag.toString(t.tag), t.position,
                    t.position + t.length));
        }
        return NounCollector.collect(text, morphs);
    }

    /** 제목의 명사. [포토]나 ('유퀴즈') 같은 머리말은 기사 내용이 아니라서 뺀다. */
    public List<Noun> ofTitle(String title) {
        String clean = KeywordEngine.cleanTitle(title);
        return of(clean.isEmpty() ? title : clean);
    }

    @Override
    public void close() {
        try {
            kiwi.close();
        } catch (Exception e) {
            Log.w(TAG, "Kiwi close failed", e);
        }
    }
}
