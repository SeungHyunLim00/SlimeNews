package com.example.myapplication.ai;

import android.content.Context;

import com.google.ai.edge.litert.Accelerator;
import com.google.ai.edge.litert.CompiledModel;
import com.google.ai.edge.litert.Environment;
import com.google.ai.edge.litert.TensorBuffer;
import com.google.android.gms.litert.LiteRt;
import com.google.android.gms.tasks.Tasks;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * EmbeddingGemma 300M (LiteRT, 입력 256토큰) 으로 문장 → 768차원 벡터.
 * - 모델: assets/models/embeddinggemma-300M_seq256_mixed-precision.tflite (Gemma 라이선스, Hugging Face litert-community)
 * - 런타임: Google Play 서비스의 LiteRT (CompiledModel API, CPU)
 * - 입력: [BOS] + 토큰 + [EOS] + PAD (int32 [1,256]), 출력: float32 [1,768]
 *
 * 만들기·계산·닫기는 모두 같은 백그라운드 스레드 하나에서 해야 한다 (SemanticEngine 이 보장).
 * 만들 때 모델 파일(179MB)을 한 번 앱 저장공간에 복사하고 메모리에 올리느라 몇 초 걸린다.
 */
public final class GemmaEmbedder implements TextEmbedder, AutoCloseable {

    private static final String MODEL_ASSET = "models/embeddinggemma-300M_seq256_mixed-precision.tflite";
    private static final String TOKENIZER_ASSET = "models/sentencepiece.model";
    /** 모델 파일을 바꾸면 올린다 (예전 복사본을 지우고 새로 복사) */
    private static final String MODEL_VERSION = "v1";
    static final int SEQUENCE_LENGTH = 256;

    private static Environment environment; // 앱 전체에서 하나

    private final SentencePieceTokenizer tokenizer;
    private final CompiledModel model;
    private final List<TensorBuffer> inputs = new ArrayList<>();
    private final List<TensorBuffer> outputs = new ArrayList<>();

    public GemmaEmbedder(Context context) throws Exception {
        try (InputStream in = context.getAssets().open(TOKENIZER_ASSET)) {
            tokenizer = SentencePieceTokenizer.load(in);
        }
        File modelFile = stageModel(context);
        Environment env = environment(context);

        CompiledModel.Options options = new CompiledModel.Options(Accelerator.CPU);
        options.setCpuOptions(new CompiledModel.CpuOptions(4, null, null));
        model = CompiledModel.create(modelFile.getPath(), options, env);
        try {
            inputs.addAll(model.createInputBuffers());
            outputs.addAll(model.createOutputBuffers());
            embed("준비"); // 첫 계산은 느리므로 미리 한 번
        } catch (Exception e) {
            close();
            throw e;
        }
    }

    private static synchronized Environment environment(Context context) throws Exception {
        if (environment == null) {
            // Google Play 서비스가 LiteRT 런타임을 제공한다 (처음엔 내려받느라 오래 걸릴 수 있음)
            environment = Tasks.await(LiteRt.initialize(context.getApplicationContext()));
        }
        return environment;
    }

    /** assets 의 모델을 앱 저장공간에 복사해 두고 그 파일을 쓴다 (메모리에 통째로 올리지 않도록) */
    private static File stageModel(Context context) throws IOException {
        File dir = context.getNoBackupFilesDir();
        File file = new File(dir, MODEL_VERSION + "-embeddinggemma-300M_seq256_mixed-precision.tflite");
        if (file.isFile()) return file;
        File[] old = dir.listFiles();
        if (old != null) {
            for (File f : old) {
                if (f.getName().endsWith("-embeddinggemma-300M_seq256_mixed-precision.tflite") || f.getName().endsWith("-embeddinggemma_seq256.tflite")) f.delete();
            }
        }
        File tmp = new File(file.getPath() + ".tmp");
        try (InputStream in = context.getAssets().open(MODEL_ASSET);
             OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (!tmp.renameTo(file)) throw new IOException("모델 파일을 준비하지 못했어요");
        return file;
    }

    @Override
    public float[] embed(String text) throws Exception {
        inputs.get(0).writeInt(tokenizer.modelInput(text, SEQUENCE_LENGTH));
        model.run(inputs, outputs);
        return Vectors.normalize(outputs.get(0).readFloat());
    }

    @Override
    public void close() {
        for (TensorBuffer b : inputs) b.close();
        for (TensorBuffer b : outputs) b.close();
        inputs.clear();
        outputs.clear();
        model.close();
    }
}
