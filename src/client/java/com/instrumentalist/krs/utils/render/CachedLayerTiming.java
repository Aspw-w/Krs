package com.instrumentalist.krs.utils.render;

/** Decides when a cached UI layer pays off and when it is due for a redraw. */
public final class CachedLayerTiming {
    private static final long MAX_FRAME_SAMPLE_NANOS = 100_000_000L;
    private static final float ENTER_LAYER_RATIO = 0.7f;
    private static final float LEAVE_LAYER_RATIO = 0.9f;

    private boolean layerMode;
    private long lastFrameNanos;
    private float averageFrameNanos;
    private long nextRenderNanos;

    public boolean updateMode(long now) {
        if (lastFrameNanos != 0L) {
            long sample = Math.min(MAX_FRAME_SAMPLE_NANOS, now - lastFrameNanos);
            averageFrameNanos = averageFrameNanos == 0f ? sample : averageFrameNanos * 0.95f + sample * 0.05f;
        }
        lastFrameNanos = now;

        if (averageFrameNanos == 0f)
            return layerMode = false;

        long interval = GraphicsApiCompatibility.displayRefreshIntervalNanos(now);
        if (layerMode)
            layerMode = averageFrameNanos < interval * LEAVE_LAYER_RATIO;
        else
            layerMode = averageFrameNanos < interval * ENTER_LAYER_RATIO;
        return layerMode;
    }

    public boolean isRenderDue(long now) {
        return now >= nextRenderNanos;
    }

    public void scheduleNextRender(long now) {
        long interval = GraphicsApiCompatibility.displayRefreshIntervalNanos(now);
        long next = nextRenderNanos;
        if (next == 0L || now - next > interval * 4L) {
            nextRenderNanos = now + interval;
            return;
        }

        do {
            next += interval;
        } while (next <= now);
        nextRenderNanos = next;
    }
}
