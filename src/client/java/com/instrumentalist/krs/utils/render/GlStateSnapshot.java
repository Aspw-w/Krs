package com.instrumentalist.krs.utils.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;

/** GL state touched by {@link Shader2DRenderer}, captured before drawing and restored afterwards. */
public record GlStateSnapshot(
        int activeTexture,
        int textureBinding,
        int sampler,
        int textureBinding1,
        int sampler1,
        int textureBinding2,
        int sampler2,
        int textureBinding3,
        int sampler3,
        int program,
        int vertexArray,
        int arrayBuffer,
        int elementArrayBuffer,
        int readFramebuffer,
        int drawFramebuffer,
        int blendSrcRgb,
        int blendDstRgb,
        int blendSrcAlpha,
        int blendDstAlpha,
        int blendEquationRgb,
        int blendEquationAlpha,
        int depthFunc,
        int viewportX,
        int viewportY,
        int viewportWidth,
        int viewportHeight,
        boolean blend,
        boolean depthTest,
        boolean cullFace,
        boolean scissorTest,
        boolean depthMask,
        int[] scissorBox
) {
    private static final NanoVgFrameState ROOT_NANO_VG_FRAME_STATE = new NanoVgFrameState();
    private static NanoVgFrameState nanoVgFrameState;

    public static NanoVgFrameState enterNanoVgFrameState() {
        NanoVgFrameState previous = nanoVgFrameState;
        NanoVgFrameState state = previous == null ? ROOT_NANO_VG_FRAME_STATE : new NanoVgFrameState();
        state.invariantsCaptured = false;
        nanoVgFrameState = state;
        return previous;
    }

    public static void exitNanoVgFrameState(NanoVgFrameState previous) {
        nanoVgFrameState = previous;
    }

    public static final class NanoVgFrameState {
        private boolean invariantsCaptured;
        private int textureBinding1;
        private int sampler1;
        private int textureBinding2;
        private int sampler2;
        private int textureBinding3;
        private int sampler3;
        private int readFramebuffer;
        private int drawFramebuffer;
        private int depthFunc;
        private int viewportX;
        private int viewportY;
        private int viewportWidth;
        private int viewportHeight;
        private final int[] scissorBox = new int[4];

        private NanoVgFrameState() {
        }

        private void captureInvariants() {
            if (invariantsCaptured)
                return;

            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            textureBinding1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            sampler1 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            textureBinding2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            sampler2 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE3);
            textureBinding3 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            sampler3 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);

            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer viewport = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                viewportX = viewport.get(0);
                viewportY = viewport.get(1);
                viewportWidth = viewport.get(2);
                viewportHeight = viewport.get(3);
                IntBuffer scissor = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
                scissor.get(scissorBox);
            }

            readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
            invariantsCaptured = true;
        }
    }

    static GlStateSnapshot capture() {
        NanoVgFrameState frameState = nanoVgFrameState;
        if (frameState != null)
            return capture(frameState);

        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int textureBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int sampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        int textureBinding1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int sampler1 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        int textureBinding2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int sampler2 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        int textureBinding3 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int sampler3 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        GL13.glActiveTexture(activeTexture);

        int viewportX;
        int viewportY;
        int viewportWidth;
        int viewportHeight;
        int[] scissorBox = new int[4];
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            viewportX = viewport.get(0);
            viewportY = viewport.get(1);
            viewportWidth = viewport.get(2);
            viewportHeight = viewport.get(3);
            IntBuffer scissor = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
            scissor.get(scissorBox);
        }

        return new GlStateSnapshot(
                activeTexture,
                textureBinding,
                sampler,
                textureBinding1,
                sampler1,
                textureBinding2,
                sampler2,
                textureBinding3,
                sampler3,
                GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),
                GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING),
                GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING),
                GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING),
                GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),
                GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA),
                GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                viewportX,
                viewportY,
                viewportWidth,
                viewportHeight,
                GL11.glIsEnabled(GL11.GL_BLEND),
                GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                GL11.glIsEnabled(GL11.GL_CULL_FACE),
                GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                scissorBox
        );
    }

    private static GlStateSnapshot capture(NanoVgFrameState frameState) {
        frameState.captureInvariants();

        return new GlStateSnapshot(
                GL13.GL_TEXTURE0,
                GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D),
                0,
                frameState.textureBinding1,
                frameState.sampler1,
                frameState.textureBinding2,
                frameState.sampler2,
                frameState.textureBinding3,
                frameState.sampler3,
                GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),
                GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING),
                GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING),
                frameState.readFramebuffer,
                frameState.drawFramebuffer,
                GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                GL14.GL_FUNC_ADD,
                GL14.GL_FUNC_ADD,
                frameState.depthFunc,
                frameState.viewportX,
                frameState.viewportY,
                frameState.viewportWidth,
                frameState.viewportHeight,
                true,
                false,
                false,
                false,
                false,
                frameState.scissorBox
        );
    }

    void restore() {
        restoreCapability(GL11.GL_BLEND, blend);
        GL20.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);
        GL14.glBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
        restoreCapability(GL11.GL_DEPTH_TEST, depthTest);
        GL11.glDepthFunc(depthFunc);
        restoreCapability(GL11.GL_CULL_FACE, cullFace);
        restoreCapability(GL11.GL_SCISSOR_TEST, scissorTest);
        GL11.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
        GL11.glDepthMask(depthMask);
        GL11.glViewport(viewportX, viewportY, viewportWidth, viewportHeight);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GL20.glUseProgram(program);
        GL30.glBindVertexArray(vertexArray);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, elementArrayBuffer);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL33.glBindSampler(0, sampler);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL33.glBindSampler(1, sampler1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding1);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL33.glBindSampler(2, sampler2);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding2);
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        GL33.glBindSampler(3, sampler3);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding3);
        GL13.glActiveTexture(activeTexture);
    }

    private static void restoreCapability(int capability, boolean enabled) {
        if (enabled) {
            GL11.glEnable(capability);
        } else {
            GL11.glDisable(capability);
        }
    }
}
