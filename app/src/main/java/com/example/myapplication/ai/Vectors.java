package com.example.myapplication.ai;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/** 임베딩 벡터(숫자 배열) 계산 도우미 */
public final class Vectors {
    private Vectors() {
    }

    /** 길이를 1로 맞춘다 (그러면 두 벡터의 내적 = 코사인 유사도) */
    public static float[] normalize(float[] v) {
        double sum = 0;
        for (float x : v) sum += x * x;
        float norm = (float) Math.sqrt(sum);
        if (norm == 0f) return v.clone();
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) out[i] = v[i] / norm;
        return out;
    }

    /** 코사인 유사도 (두 벡터 모두 normalize 된 상태라고 가정) */
    public static float dot(float[] a, float[] b) {
        float sum = 0f;
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) sum += a[i] * b[i];
        return sum;
    }

    /** 여러 벡터의 평균 방향. 기사 하나의 하이라이트들을 기사 벡터로 합칠 때 쓴다. */
    public static float[] meanNormalized(List<float[]> vectors) {
        if (vectors.isEmpty()) return new float[0];
        float[] sum = new float[vectors.get(0).length];
        for (float[] v : vectors) {
            for (int i = 0; i < sum.length && i < v.length; i++) sum[i] += v[i];
        }
        return normalize(sum);
    }

    public static byte[] toBytes(float[] v) {
        ByteBuffer buf = ByteBuffer.allocate(v.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float x : v) buf.putFloat(x);
        return buf.array();
    }

    public static float[] fromBytes(byte[] bytes) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] v = new float[bytes.length / 4];
        for (int i = 0; i < v.length; i++) v[i] = buf.getFloat();
        return v;
    }
}
