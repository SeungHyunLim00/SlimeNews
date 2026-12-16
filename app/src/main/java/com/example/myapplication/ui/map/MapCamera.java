package com.example.myapplication.ui.map;

/**
 * 지도에서 지금 보고 있는 부분.
 *
 * <p>버블의 자리는 dp로 된 지도 좌표에 있고 화면은 픽셀이다. 둘은 {@code 화면 = 지도 × density × zoom + pan}으로
 * 오간다.
 */
final class MapCamera {

    /** 버블이 이보다 많으면 지도가 화면보다 넓어진다. */
    private static final int BUBBLES_PER_SCREEN = 16;
    private static final float MAX_WORLD_SCALE = 3f;

    private final float density;
    private final float minZoom;
    private final float maxZoom;

    private float viewWidthDp = 0f;
    private float viewHeightDp = 0f;
    /** 지도의 가로세로가 화면의 몇 배인지 */
    private float worldScale = 1f;
    private float zoom = 1f;
    private float panX = 0f;
    private float panY = 0f;
    /** 사용자가 옮기거나 확대했는지. 그때부터는 버블 수가 바뀌어도 보던 곳을 그대로 둔다. */
    private boolean moved = false;

    MapCamera(float density, float minZoom, float maxZoom) {
        this.density = density;
        this.minZoom = minZoom;
        this.maxZoom = maxZoom;
    }

    void setViewSize(int widthPx, int heightPx) {
        viewWidthDp = widthPx / density;
        viewHeightDp = heightPx / density;
        fitUnlessMoved();
    }

    /** 면적이 버블 수에 비례하도록 지도를 넓힌다. */
    void setBubbleCount(int count) {
        float scale = (float) Math.sqrt(count / (float) BUBBLES_PER_SCREEN);
        worldScale = Math.max(1f, Math.min(MAX_WORLD_SCALE, scale));
        fitUnlessMoved();
    }

    private void fitUnlessMoved() {
        if (!moved) {
            fitAll();
        }
    }

    /** 지도 전체가 화면에 들어오게 한다. */
    void fitAll() {
        zoom = 1f / worldScale;
        panX = 0f;
        panY = 0f;
        moved = false;
    }

    /** (centerX, centerY)에 있던 것이 손가락을 따라가도록 확대하고 옮긴다. */
    void transform(float centerX, float centerY, float dx, float dy, float zoomChange) {
        float newZoom = Math.max(minZoom, Math.min(maxZoom, zoom * zoomChange));
        float ratio = newZoom / zoom;
        panX = centerX - (centerX - panX) * ratio + dx;
        panY = centerY - (centerY - panY) * ratio + dy;
        zoom = newZoom;
        moved = true;
    }

    float worldWidth() {
        return viewWidthDp * worldScale;
    }

    float worldHeight() {
        return viewHeightDp * worldScale;
    }

    float zoom() {
        return zoom;
    }

    float panX() {
        return panX;
    }

    float panY() {
        return panY;
    }

    boolean isMoved() {
        return moved;
    }

    /** 화면의 픽셀 길이를 지도의 길이로 */
    float toWorld(float px) {
        return px / (density * zoom);
    }

    float toWorldX(float screenX) {
        return toWorld(screenX - panX);
    }

    float toWorldY(float screenY) {
        return toWorld(screenY - panY);
    }

    float toScreenX(float worldX) {
        return worldX * density * zoom + panX;
    }

    float toScreenY(float worldY) {
        return worldY * density * zoom + panY;
    }

    /** 지도의 길이를 화면의 픽셀 길이로 */
    float toScreen(float world) {
        return world * density * zoom;
    }

    /** 버블이 화면 안에 조금이라도 보이는지 */
    boolean isVisible(Bubble b, float margin) {
        float reach = b.radius + margin;
        return b.x + reach >= toWorldX(0f)
                && b.x - reach <= toWorldX(viewWidthDp * density)
                && b.y + reach >= toWorldY(0f)
                && b.y - reach <= toWorldY(viewHeightDp * density);
    }
}
