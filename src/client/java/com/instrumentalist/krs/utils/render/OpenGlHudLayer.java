package com.instrumentalist.krs.utils.render;

import com.instrumentalist.krs.utils.nanovg.NanoVGManager;

public final class OpenGlHudLayer {
    private static final OpenGlCachedLayer LAYER = new OpenGlCachedLayer();

    private OpenGlHudLayer() {
    }

    public static void render(NanoVGManager manager) {
        boolean cacheable = manager.hasQueuedRenderers() && !manager.hasWorldAnchoredRenderers();
        LAYER.render(manager::renderQueued, manager::discardRenderQueue, cacheable);
    }

    public static void destroy() {
        LAYER.destroy();
        OpenGlCachedLayer.destroyProgram();
    }
}
