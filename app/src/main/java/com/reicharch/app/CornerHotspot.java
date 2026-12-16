package com.reicharch.app;

/**
 * Pure geometry/state for the bottom-right pointer hot corner.
 *
 * <p>Tracks whether the pointer is inside the corner zone and reports only
 * state transitions so callers never get repeated show/hide notifications
 * while the pointer moves inside the same zone.
 */
final class CornerHotspot {

    private float zonePx;
    private boolean inside;

    CornerHotspot(float zonePx) {
        setZonePx(zonePx);
    }

    void setZonePx(float zonePx) {
        this.zonePx = Math.max(0f, zonePx);
    }

    void reset() {
        inside = false;
    }

    boolean isInside() {
        return inside;
    }

    /**
     * Update with pointer position in view pixels. Returns true when the
     * inside/outside state changed.
     */
    boolean update(float x, float y, float width, float height) {
        boolean now = contains(x, y, width, height, zonePx);
        if (now == inside) {
            return false;
        }
        inside = now;
        return true;
    }

    static boolean contains(float x, float y, float width, float height,
                            float zonePx) {
        if (width <= 0f || height <= 0f || zonePx <= 0f) {
            return false;
        }
        float minX = Math.max(0f, width - zonePx);
        float minY = Math.max(0f, height - zonePx);
        return x >= minX && x <= width && y >= minY && y <= height;
    }
}
