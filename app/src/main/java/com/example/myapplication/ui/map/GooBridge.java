package com.example.myapplication.ui.map;

import android.graphics.Path;

/**
 * 두 원을 잇는 끈적한 다리의 모양.
 *
 * <p>원마다 위아래로 점을 하나씩 잡고, 거기서 원에 접하는 방향으로 곡선을 뻗어 반대쪽 원의 점까지 잇는다. 접하는
 * 방향으로 시작하기 때문에 원과 다리 사이에 꺾인 자국이 보이지 않는다.
 */
final class GooBridge {

    /** 두 원의 중심을 이은 선에서 점까지의 각도(라디안). 두 원이 가까워지면 이보다 벌어진다. */
    private static final float BASE_SPREAD = 0.85f;

    private GooBridge() {
    }

    /**
     * @param neck 가운데 가장 가는 곳의 폭의 절반
     * @return 다리를 그릴 수 없으면 false. 한 원이 다른 원 안에 있거나 이미 겹쳐서 다리가 필요 없을 때다
     */
    static boolean build(Path path, float x1, float y1, float r1, float x2, float y2, float r2, float neck) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float distance = (float) Math.sqrt(dx * dx + dy * dy);
        if (distance < 1f || distance <= Math.abs(r1 - r2)) {
            return false;
        }
        // u는 1번 원에서 2번 원을 보는 방향, n은 거기서 90도 돌린 방향
        float ux = dx / distance;
        float uy = dy / distance;
        float nx = -uy;
        float ny = ux;

        float spread = Math.max(BASE_SPREAD, (float) Math.acos(clamp(0.9f * distance / (r1 + r2), -1f, 1f)));
        float cos = (float) Math.cos(spread);
        float sin = (float) Math.sin(spread);
        float gap = distance - (r1 + r2) * cos;
        if (gap <= 0f) {
            return false;
        }

        // 3차 베지어 곡선의 한가운데를 구하는 식을 거꾸로 풀어, 가운데 폭이 neck이 되는 손잡이 길이를 구한다.
        // gap / 2sin보다 길면 양쪽 곡선이 서로 꼬인다.
        float handle = clamp(((r1 + r2) * sin / 2f - neck) * 4f / (3f * Math.max(cos, 0.05f)), 0f, gap / (2f * sin));

        float ax = x1 + r1 * (cos * ux + sin * nx);
        float ay = y1 + r1 * (cos * uy + sin * ny);
        float bx = x2 + r2 * (-cos * ux + sin * nx);
        float by = y2 + r2 * (-cos * uy + sin * ny);
        float cx = x2 + r2 * (-cos * ux - sin * nx);
        float cy = y2 + r2 * (-cos * uy - sin * ny);
        float ex = x1 + r1 * (cos * ux - sin * nx);
        float ey = y1 + r1 * (cos * uy - sin * ny);

        path.reset();
        path.moveTo(ax, ay);
        path.cubicTo(
                ax + (sin * ux - cos * nx) * handle, ay + (sin * uy - cos * ny) * handle,
                bx + (-sin * ux - cos * nx) * handle, by + (-sin * uy - cos * ny) * handle,
                bx, by);
        path.lineTo(cx, cy);
        path.cubicTo(
                cx + (-sin * ux + cos * nx) * handle, cy + (-sin * uy + cos * ny) * handle,
                ex + (sin * ux + cos * nx) * handle, ey + (sin * uy + cos * ny) * handle,
                ex, ey);
        path.close();
        return true;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
