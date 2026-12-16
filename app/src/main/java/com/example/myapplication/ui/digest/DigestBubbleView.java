package com.example.myapplication.ui.digest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * '모은 소식' 팝업의 슬라임 버블들.
 * - 버블 하나 = 사건 하나 (키워드). 남은 기사가 많을수록 크다. 속보는 빨간 테두리.
 * - 기사를 하나 읽을 때마다 방울이 튀며 버블이 줄어들고, 다 읽으면 '퐁' 하고 터진다.
 * - 버블들은 화면 안에서 천천히 떠다니며 서로 밀어낸다 (간단한 물리).
 */
public class DigestBubbleView extends View {

    public interface OnBubbleTapListener {
        void onBubbleTap(int index);
    }

    /** 슬라임 색 (버블마다 돌아가며) */
    private static final int[] COLORS = {0xFF5BC98F, 0xFF4FA7E8, 0xFF9B7BEA, 0xFFF2A541, 0xFF45C1B6, 0xFFE57AA8, 0xFF7FB955};
    private static final int BREAKING_RING = 0xFFFF3B30;
    private static final long POP_MS = 420L;
    private static final long SQUISH_MS = 380L;

    static final class Bubble {
        String label;
        int remaining;
        boolean breaking;
        int color;
        float x, y, vx, vy, r;
        float phase;
        /** 다 읽어서 터지는 중 (시작 시각, 0 = 아님) */
        long popStart = 0L;
        /** 하나 읽어서 '찌그러지는' 중 (시작 시각) */
        long squishStart = 0L;
        boolean gone = false;
    }

    /** 터질 때 튀는 방울 */
    private static final class Drop {
        float x, y, vx, vy, r;
        int color;
        long start;
    }

    private final List<Bubble> bubbles = new ArrayList<>();
    private final List<Drop> drops = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint badge = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final float d; // density
    private long lastFrame = 0L;
    private boolean placed = false;
    @Nullable
    private OnBubbleTapListener listener;

    public DigestBubbleView(Context context) {
        super(context);
        d = getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3.5f * d);
        ring.setColor(BREAKING_RING);
        text.setColor(0xFFFFFFFF);
        text.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setShadowLayer(3f, 0f, 1f, 0x40000000);
        badge.setColor(0xFFFFFFFF);
        badge.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
        badge.setTextAlign(Paint.Align.CENTER);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public void setOnBubbleTapListener(@Nullable OnBubbleTapListener l) {
        listener = l;
    }

    /** 버블 하나 추가 (remaining = 아직 안 읽은 기사 수, 0 이면 넣지 않음) */
    public void addBubble(String label, int remaining, boolean breaking) {
        Bubble b = new Bubble();
        b.label = label;
        b.remaining = remaining;
        b.breaking = breaking;
        b.color = COLORS[bubbles.size() % COLORS.length];
        b.phase = random.nextFloat() * 6.28f;
        b.gone = remaining <= 0;
        bubbles.add(b);
        placed = false;
        invalidate();
    }

    /** 기사 하나를 읽었을 때: 방울이 튀고 버블이 줄어든다. 남은 게 없으면 터진다 */
    public void readOne(int index) {
        if (index < 0 || index >= bubbles.size()) return;
        Bubble b = bubbles.get(index);
        if (b.gone || b.popStart > 0) return;
        b.remaining = Math.max(0, b.remaining - 1);
        long now = System.currentTimeMillis();
        burst(b, b.remaining == 0 ? 14 : 6);
        if (b.remaining == 0) b.popStart = now;
        else b.squishStart = now;
        invalidate();
    }

    /** 처음 보여 줄 때, 다른 곳에서 이미 다 읽은 버블은 바로 터뜨린다 */
    public void popNow(int index) {
        if (index < 0 || index >= bubbles.size()) return;
        Bubble b = bubbles.get(index);
        if (b.gone) return;
        b.remaining = 0;
        burst(b, 14);
        b.popStart = System.currentTimeMillis();
        invalidate();
    }

    public int animationMs() {
        return (int) POP_MS;
    }

    private float targetRadius(Bubble b) {
        return (40f + 12f * Math.min(b.remaining, 3)) * d;
    }

    private void burst(Bubble b, int count) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < count; i++) {
            Drop p = new Drop();
            double a = random.nextDouble() * Math.PI * 2;
            float speed = (180f + random.nextFloat() * 260f) * d;
            p.x = b.x + (float) Math.cos(a) * b.r * 0.8f;
            p.y = b.y + (float) Math.sin(a) * b.r * 0.8f;
            p.vx = (float) Math.cos(a) * speed;
            p.vy = (float) Math.sin(a) * speed;
            p.r = (4f + random.nextFloat() * 7f) * d;
            p.color = b.color;
            p.start = now;
            drops.add(p);
        }
    }

    private void place() {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;
        int n = bubbles.size();
        for (int i = 0; i < n; i++) {
            Bubble b = bubbles.get(i);
            double a = i * 2.39996; // 황금각으로 퍼뜨리기
            float rad = (float) (Math.sqrt(i + 0.5) / Math.sqrt(n + 0.5)) * Math.min(w, h) * 0.36f;
            b.x = w / 2f + (float) Math.cos(a) * rad;
            b.y = h / 2f + (float) Math.sin(a) * rad;
            b.r = targetRadius(b);
        }
        placed = true;
    }

    private void step(float dt) {
        int w = getWidth();
        int h = getHeight();
        float t = System.currentTimeMillis() / 1000f;
        for (Bubble b : bubbles) {
            if (b.gone) continue;
            b.r += (targetRadius(b) - b.r) * Math.min(1f, dt * 6f);
            // 가운데로 살짝 끌리고, 천천히 일렁인다
            b.vx += ((w / 2f - b.x) * 0.25f + (float) Math.sin(t * 0.7f + b.phase) * 14f * d) * dt;
            b.vy += ((h / 2f - b.y) * 0.25f + (float) Math.cos(t * 0.6f + b.phase) * 14f * d) * dt;
        }
        // 서로 밀어내기
        for (int i = 0; i < bubbles.size(); i++) {
            Bubble a = bubbles.get(i);
            if (a.gone) continue;
            for (int j = i + 1; j < bubbles.size(); j++) {
                Bubble b = bubbles.get(j);
                if (b.gone) continue;
                float dx = b.x - a.x;
                float dy = b.y - a.y;
                float dist = (float) Math.max(1.0, Math.hypot(dx, dy));
                float min = a.r + b.r + 10f * d;
                if (dist < min) {
                    float push = (min - dist) * 6f * dt;
                    float ux = dx / dist;
                    float uy = dy / dist;
                    a.vx -= ux * push / dt * 0.5f;
                    a.vy -= uy * push / dt * 0.5f;
                    b.vx += ux * push / dt * 0.5f;
                    b.vy += uy * push / dt * 0.5f;
                }
            }
        }
        float damping = (float) Math.exp(-2.5f * dt);
        for (Bubble b : bubbles) {
            if (b.gone) continue;
            b.vx *= damping;
            b.vy *= damping;
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.x = Math.max(b.r, Math.min(w - b.r, b.x));
            b.y = Math.max(b.r, Math.min(h - b.r, b.y));
        }
        for (Drop p : drops) {
            p.vy += 600f * d * dt; // 중력
            p.x += p.vx * dt;
            p.y += p.vy * dt;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (!placed) place();
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0L ? 1f / 60f : Math.min(1f / 30f, (now - lastFrame) / 1000f);
        lastFrame = now;
        step(dt);

        for (Bubble b : bubbles) {
            if (b.gone) continue;
            float scale = 1f;
            float alpha = 1f;
            float sx = 1f, sy = 1f;
            if (b.popStart > 0) {
                float p = Math.min(1f, (now - b.popStart) / (float) POP_MS);
                scale = 1f + 0.45f * p;
                alpha = 1f - p;
                if (p >= 1f) {
                    b.gone = true;
                    continue;
                }
            } else if (b.squishStart > 0) {
                float p = Math.min(1f, (now - b.squishStart) / (float) SQUISH_MS);
                float wobble = (float) Math.sin(p * Math.PI * 3) * (1f - p) * 0.18f;
                sx = 1f + wobble;
                sy = 1f - wobble;
                if (p >= 1f) b.squishStart = 0L;
            } else {
                float t = now / 1000f;
                float breathe = (float) Math.sin(t * 1.6f + b.phase) * 0.025f;
                sx = 1f + breathe;
                sy = 1f - breathe;
            }
            float r = b.r * scale;
            canvas.save();
            canvas.scale(sx, sy, b.x, b.y);
            fill.setColor(b.color);
            fill.setAlpha((int) (235 * alpha));
            canvas.drawCircle(b.x, b.y, r, fill);
            fill.setColor(0xFFFFFFFF);
            fill.setAlpha((int) (70 * alpha)); // 물방울 광택
            canvas.drawCircle(b.x - r * 0.32f, b.y - r * 0.36f, r * 0.36f, fill);
            if (b.breaking) {
                ring.setAlpha((int) (255 * alpha));
                canvas.drawCircle(b.x, b.y, r + 3f * d, ring);
            }
            text.setAlpha((int) (255 * alpha));
            StaticLayout layout = StaticLayout.Builder
                    .obtain(b.label, 0, b.label.length(), text, Math.max(1, (int) (r * 1.6f)))
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(2)
                    .build();
            canvas.translate(b.x - layout.getWidth() / 2f, b.y - layout.getHeight() / 2f);
            layout.draw(canvas);
            canvas.restore();
            // 남은 기사 수
            if (b.popStart == 0) {
                float bx = b.x + r * 0.68f;
                float by = b.y - r * 0.68f;
                fill.setColor(0xFF2B2B2B);
                fill.setAlpha(200);
                canvas.drawCircle(bx, by, 11f * d, fill);
                canvas.drawText(String.valueOf(b.remaining), bx, by - (badge.ascent() + badge.descent()) / 2f, badge);
            }
        }

        for (int i = drops.size() - 1; i >= 0; i--) {
            Drop p = drops.get(i);
            float life = (now - p.start) / 650f;
            if (life >= 1f) {
                drops.remove(i);
                continue;
            }
            fill.setColor(p.color);
            fill.setAlpha((int) (230 * (1f - life)));
            canvas.drawCircle(p.x, p.y, p.r * (1f - life * 0.5f), fill);
        }
        postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (event.getActionMasked() != MotionEvent.ACTION_UP) return super.onTouchEvent(event);
        float x = event.getX();
        float y = event.getY();
        int best = -1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < bubbles.size(); i++) {
            Bubble b = bubbles.get(i);
            if (b.gone || b.popStart > 0) continue;
            float dist = (float) Math.hypot(b.x - x, b.y - y);
            if (dist <= b.r + 8f * d && dist < bestD) {
                best = i;
                bestD = dist;
            }
        }
        if (best >= 0) {
            performClick();
            if (listener != null) listener.onBubbleTap(best);
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
