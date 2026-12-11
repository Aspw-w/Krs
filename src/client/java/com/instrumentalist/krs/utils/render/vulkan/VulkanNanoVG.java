package com.instrumentalist.krs.utils.render.vulkan;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.StencilTest;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;
import org.lwjgl.nanovg.NanoVG;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public final class VulkanNanoVG {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static final int UNIFORM_FLOATS = 48;
    private static final int UNIFORM_BYTES = UNIFORM_FLOATS * Float.BYTES;
    private static final int VERTEX_BYTES = 16;

    private static final int CALL_FILL = 0;
    private static final int CALL_CONVEX_FILL = 1;
    private static final int CALL_STROKE = 2;
    private static final int CALL_TRIANGLES = 3;

    private static final int SHADER_FILL_GRADIENT = 0;
    private static final int SHADER_FILL_IMAGE = 1;
    private static final int SHADER_SIMPLE = 2;
    private static final int SHADER_IMAGE = 3;

    private static final int TEXTURE_ALPHA = 1;
    private static final int IMAGE_REPEAT_X = 2;
    private static final int IMAGE_REPEAT_Y = 4;
    private static final int IMAGE_FLIP_Y = 8;
    private static final int IMAGE_PREMULTIPLIED = 16;
    private static final int IMAGE_NEAREST = 32;

    private static final int MODE_DRAW = 0;
    private static final int MODE_FILL_STENCIL = 1;
    private static final int MODE_STENCIL_EQUAL_ZERO = 2;
    private static final int MODE_STENCIL_COVER = 3;
    private static final int MODE_STROKE_BASE = 4;
    private static final int MODE_STENCIL_CLEAR = 5;

    private static final int CALLS_PER_WINDOW = 80;
    private static final int WINDOW_BYTES = CALLS_PER_WINDOW * UNIFORM_BYTES;
    private static final VertexFormat VERTEX_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RG32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .build();
    private static final BindGroupLayout BIND_GROUP = BindGroupLayout.builder()
            .withUniform("NanoVGFrag", UniformType.UNIFORM_BUFFER)
            .withUniform("NanoVGTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    private static final Map<Long, RenderPipeline> PIPELINES = new HashMap<>();
    private static final Int2ObjectOpenHashMap<Texture> TEXTURES = new Int2ObjectOpenHashMap<>();

    private static boolean active;
    private static long context;
    private static Arena arena;
    private static int nextTextureId = 1;
    private static float viewWidth = 1f;
    private static float viewHeight = 1f;

    private static ByteBuffer vertices = MemoryUtil.memAlloc(VERTEX_BYTES * 4096).order(ByteOrder.nativeOrder());
    private static int vertexCount;
    private static ByteBuffer uniforms = MemoryUtil.memAlloc(UNIFORM_BYTES * 256).order(ByteOrder.nativeOrder());
    private static int uniformCount;
    private static int windowStride = WINDOW_BYTES;
    private static int drawnLeft;
    private static int drawnTop;
    private static int drawnRight;
    private static int drawnBottom;
    private static CompiledRenderPipeline boundPipeline;
    private static int boundWindow = -1;
    private static GpuTextureView boundView;
    private static GpuSampler boundSampler;
    private static int boundUniform;
    private static ByteBuffer uniformUpload = MemoryUtil.memAlloc(UNIFORM_BYTES * 256);
    private static boolean precompiled;
    private static int[] callData = new int[256 * 8];
    private static int callCount;
    private static long[] callBlends = new long[256];
    private static int[] pathData = new int[1024 * 4];
    private static int pathCount;

    private static final float[] PAINT_XFORM = new float[6];
    private static final float[] SCISSOR_XFORM = new float[6];
    private static final float[] INVERSE = new float[6];
    private static final float[] TEMP_A = new float[6];
    private static final float[] TEMP_B = new float[6];

    private static GpuTexture stencilTexture;
    private static GpuTextureView stencilView;
    private static GpuTexture dummyTexture;
    private static GpuTextureView dummyView;

    private VulkanNanoVG() {
    }

    public static boolean isActive() {
        return active;
    }

    public static long create() {
        if (context != 0L)
            return context;

        try {
            long createAddress = functionAddress("nvgCreateInternal");
            Arena newArena = Arena.ofShared();
            MemorySegment params = newArena.allocate(112, 8);
            params.set(ValueLayout.ADDRESS, 0, MemorySegment.NULL);
            params.set(ValueLayout.JAVA_INT, 8, 1);
            MemoryLayout compositeLayout = MemoryLayout.structLayout(
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT
            );
            AddressLayout p = ValueLayout.ADDRESS;
            ValueLayout.OfInt i = ValueLayout.JAVA_INT;
            ValueLayout.OfFloat f = ValueLayout.JAVA_FLOAT;
            params.set(p, 16, upcall(newArena, "renderCreate", FunctionDescriptor.of(i, p)));
            params.set(p, 24, upcall(newArena, "renderCreateTexture", FunctionDescriptor.of(i, p, i, i, i, i, p)));
            params.set(p, 32, upcall(newArena, "renderDeleteTexture", FunctionDescriptor.of(i, p, i)));
            params.set(p, 40, upcall(newArena, "renderUpdateTexture", FunctionDescriptor.of(i, p, i, i, i, i, i, p)));
            params.set(p, 48, upcall(newArena, "renderGetTextureSize", FunctionDescriptor.of(i, p, i, p, p)));
            params.set(p, 56, upcall(newArena, "renderViewport", FunctionDescriptor.ofVoid(p, f, f, f)));
            params.set(p, 64, upcall(newArena, "renderCancel", FunctionDescriptor.ofVoid(p)));
            params.set(p, 72, upcall(newArena, "renderFlush", FunctionDescriptor.ofVoid(p)));
            params.set(p, 80, upcall(newArena, "renderFill", FunctionDescriptor.ofVoid(p, p, compositeLayout, p, f, p, p, i)));
            params.set(p, 88, upcall(newArena, "renderStroke", FunctionDescriptor.ofVoid(p, p, compositeLayout, p, f, f, p, i)));
            params.set(p, 96, upcall(newArena, "renderTriangles", FunctionDescriptor.ofVoid(p, p, compositeLayout, p, p, i, f)));
            params.set(p, 104, upcall(newArena, "renderDelete", FunctionDescriptor.ofVoid(p)));

            arena = newArena;
            long handle = JNI.invokePP(params.address(), createAddress);
            if (handle == 0L)
                throw new IllegalStateException("nvgCreateInternal returned no context");

            context = handle;
            active = true;
            LOGGER.info("Krs NanoVG renders natively on the Vulkan backend");
            return handle;
        } catch (Throwable failure) {
            if (arena != null) {
                arena.close();
                arena = null;
            }
            active = false;
            throw new IllegalStateException("Failed to initialize the Krs NanoVG Vulkan backend", failure);
        }
    }

    public static void delete(long handle) {
        if (handle == 0L || handle != context)
            return;

        try {
            JNI.invokePV(handle, functionAddress("nvgDeleteInternal"));
        } catch (Throwable failure) {
            LOGGER.warn("Failed to delete Krs NanoVG Vulkan context", failure);
        }
        context = 0L;
        active = false;
        VulkanCachedLayer.destroyAll();
        destroyResources();
        if (arena != null) {
            arena.close();
            arena = null;
        }
    }

    private static long functionAddress(String name) throws ReflectiveOperationException {
        Field field = NanoVG.class.getDeclaredField(name);
        field.setAccessible(true);
        long address = field.getLong(null);
        if (address == 0L)
            throw new IllegalStateException("NanoVG function " + name + " is unavailable");
        return address;
    }

    private static MemorySegment upcall(Arena target, String name, FunctionDescriptor descriptor) throws ReflectiveOperationException {
        MethodType type = descriptor.toMethodType();
        MethodHandle handle = MethodHandles.lookup().findStatic(VulkanNanoVG.class, name, type);
        return Linker.nativeLinker().upcallStub(handle, descriptor, target);
    }

    private static int renderCreate(MemorySegment userPointer) {
        return 1;
    }

    private static int renderCreateTexture(MemorySegment userPointer, int type, int width, int height, int imageFlags, MemorySegment data) {
        try {
            GpuDevice device = RenderSystem.getDevice();
            GpuFormat format = type == TEXTURE_ALPHA ? GpuFormat.R8_UNORM : GpuFormat.RGBA8_UNORM;
            int pixelBytes = type == TEXTURE_ALPHA ? 1 : 4;
            GpuTexture texture = device.createTexture(
                    "Krs NanoVG image",
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    format,
                    Math.max(1, width),
                    Math.max(1, height),
                    1,
                    1
            );
            Texture entry = new Texture(texture, device.createTextureView(texture), type, Math.max(1, width), Math.max(1, height), imageFlags);
            int id = nextTextureId++;
            TEXTURES.put(id, entry);
            long size = (long) entry.width * entry.height * pixelBytes;
            CommandEncoder encoder = device.createCommandEncoder();
            if (data.address() != 0L) {
                encoder.writeToTexture(texture, MemoryUtil.memByteBuffer(data.address(), (int) size), 0, 0, 0, 0, entry.width, entry.height);
            } else {
                ByteBuffer zero = MemoryUtil.memCalloc((int) size);
                try {
                    encoder.writeToTexture(texture, zero, 0, 0, 0, 0, entry.width, entry.height);
                } finally {
                    MemoryUtil.memFree(zero);
                }
            }
            return id;
        } catch (Throwable failure) {
            LOGGER.error("Failed to create Krs NanoVG Vulkan texture", failure);
            return 0;
        }
    }

    private static int renderDeleteTexture(MemorySegment userPointer, int image) {
        try {
            Texture texture = TEXTURES.remove(image);
            if (texture == null)
                return 0;
            texture.close();
            return 1;
        } catch (Throwable failure) {
            LOGGER.error("Failed to delete Krs NanoVG Vulkan texture", failure);
            return 0;
        }
    }

    private static int renderUpdateTexture(MemorySegment userPointer, int image, int x, int y, int width, int height, MemorySegment data) {
        try {
            Texture texture = TEXTURES.get(image);
            if (texture == null || data.address() == 0L)
                return 0;
            int pixelBytes = texture.type == TEXTURE_ALPHA ? 1 : 4;
            int top = Math.clamp(y, 0, texture.height);
            int rows = Math.clamp(height, 0, texture.height - top);
            if (rows <= 0)
                return 1;
            long source = data.address() + (long) top * texture.width * pixelBytes;
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                    texture.texture,
                    MemoryUtil.memByteBuffer(source, texture.width * rows * pixelBytes),
                    0, 0, 0, top, texture.width, rows
            );
            return 1;
        } catch (Throwable failure) {
            LOGGER.error("Failed to update Krs NanoVG Vulkan texture", failure);
            return 0;
        }
    }

    private static int renderGetTextureSize(MemorySegment userPointer, int image, MemorySegment width, MemorySegment height) {
        Texture texture = TEXTURES.get(image);
        if (texture == null)
            return 0;
        if (width.address() != 0L)
            MemoryUtil.memPutInt(width.address(), texture.width);
        if (height.address() != 0L)
            MemoryUtil.memPutInt(height.address(), texture.height);
        return 1;
    }

    private static void renderViewport(MemorySegment userPointer, float width, float height, float devicePixelRatio) {
        viewWidth = Math.max(1f, width);
        viewHeight = Math.max(1f, height);
    }

    private static void renderCancel(MemorySegment userPointer) {
        resetRecording();
    }

    private static void renderFlush(MemorySegment userPointer) {
        try {
            flush();
        } catch (Throwable failure) {
            LOGGER.error("Failed to flush Krs NanoVG Vulkan frame", failure);
        } finally {
            resetRecording();
        }
    }

    private static void renderDelete(MemorySegment userPointer) {
        resetRecording();
    }

    private static void renderFill(MemorySegment userPointer, MemorySegment paint, MemorySegment composite, MemorySegment scissor,
                                   float fringe, MemorySegment bounds, MemorySegment paths, int pathTotal) {
        try {
            long pathsAddress = paths.address();
            boolean convex = pathTotal == 1 && MemoryUtil.memGetInt(pathsAddress + 48) != 0;
            int call = beginCall(convex ? CALL_CONVEX_FILL : CALL_FILL, paint.address(), composite);
            int pathStart = pathCount;
            for (int index = 0; index < pathTotal; index++) {
                long path = pathsAddress + index * 56L;
                int fillOffset = vertexCount;
                int fillCount = appendFan(MemoryUtil.memGetAddress(path + 16), MemoryUtil.memGetInt(path + 24));
                int strokeOffset = vertexCount;
                int strokeCount = appendStrip(MemoryUtil.memGetAddress(path + 32), MemoryUtil.memGetInt(path + 40));
                appendPath(fillOffset, fillCount, strokeOffset, strokeCount);
            }
            setCallPaths(call, pathStart, pathCount - pathStart);

            if (!convex) {
                long boundsAddress = bounds.address();
                float minX = MemoryUtil.memGetFloat(boundsAddress);
                float minY = MemoryUtil.memGetFloat(boundsAddress + 4);
                float maxX = MemoryUtil.memGetFloat(boundsAddress + 8);
                float maxY = MemoryUtil.memGetFloat(boundsAddress + 12);
                int triangleOffset = vertexCount;
                ensureVertices(6);
                putVertex(maxX, maxY, 0.5f, 1f);
                putVertex(maxX, minY, 0.5f, 1f);
                putVertex(minX, maxY, 0.5f, 1f);
                putVertex(maxX, minY, 0.5f, 1f);
                putVertex(minX, minY, 0.5f, 1f);
                putVertex(minX, maxY, 0.5f, 1f);
                callData[call * 8 + 4] = triangleOffset;
                callData[call * 8 + 5] = 6;

                int simple = allocateUniform();
                clearUniform(simple);
                putUniform(simple, 45, -1f);
                putUniform(simple, 47, SHADER_SIMPLE);
                int fill = allocateUniform();
                convertPaint(fill, paint.address(), scissor.address(), fringe, fringe, -1f);
                callData[call * 8 + 6] = simple;
            } else {
                int fill = allocateUniform();
                convertPaint(fill, paint.address(), scissor.address(), fringe, fringe, -1f);
                callData[call * 8 + 6] = fill;
            }
        } catch (Throwable failure) {
            LOGGER.error("Failed to record Krs NanoVG fill", failure);
            dropLastCall();
        }
    }

    private static void renderStroke(MemorySegment userPointer, MemorySegment paint, MemorySegment composite, MemorySegment scissor,
                                     float fringe, float strokeWidth, MemorySegment paths, int pathTotal) {
        try {
            long pathsAddress = paths.address();
            int call = beginCall(CALL_STROKE, paint.address(), composite);
            int pathStart = pathCount;
            for (int index = 0; index < pathTotal; index++) {
                long path = pathsAddress + index * 56L;
                int strokeOffset = vertexCount;
                int strokeCount = appendStrip(MemoryUtil.memGetAddress(path + 32), MemoryUtil.memGetInt(path + 40));
                appendPath(0, 0, strokeOffset, strokeCount);
            }
            setCallPaths(call, pathStart, pathCount - pathStart);

            int antialias = allocateUniform();
            convertPaint(antialias, paint.address(), scissor.address(), strokeWidth, fringe, -1f);
            int base = allocateUniform();
            convertPaint(base, paint.address(), scissor.address(), strokeWidth, fringe, 1f - 0.5f / 255f);
            callData[call * 8 + 6] = antialias;
        } catch (Throwable failure) {
            LOGGER.error("Failed to record Krs NanoVG stroke", failure);
            dropLastCall();
        }
    }

    private static void renderTriangles(MemorySegment userPointer, MemorySegment paint, MemorySegment composite, MemorySegment scissor,
                                        MemorySegment verts, int vertTotal, float fringe) {
        try {
            int call = beginCall(CALL_TRIANGLES, paint.address(), composite);
            int triangleOffset = vertexCount;
            appendRaw(verts.address(), vertTotal);
            callData[call * 8 + 4] = triangleOffset;
            callData[call * 8 + 5] = vertTotal;
            int uniform = allocateUniform();
            convertPaint(uniform, paint.address(), scissor.address(), 1f, fringe, -1f);
            putUniform(uniform, 47, SHADER_IMAGE);
            callData[call * 8 + 6] = uniform;
        } catch (Throwable failure) {
            LOGGER.error("Failed to record Krs NanoVG triangles", failure);
            dropLastCall();
        }
    }

    private static int beginCall(int type, long paint, MemorySegment composite) {
        if (callCount * 8 + 8 > callData.length)
            callData = Arrays.copyOf(callData, callData.length * 2);
        if (callCount + 1 > callBlends.length)
            callBlends = Arrays.copyOf(callBlends, callBlends.length * 2);
        int call = callCount++;
        int base = call * 8;
        callData[base] = type;
        callData[base + 1] = MemoryUtil.memGetInt(paint + 72);
        callData[base + 2] = 0;
        callData[base + 3] = 0;
        callData[base + 4] = 0;
        callData[base + 5] = 0;
        callData[base + 6] = 0;
        callData[base + 7] = vertexCount;
        int sourceColor = composite.get(ValueLayout.JAVA_INT, 0);
        int destinationColor = composite.get(ValueLayout.JAVA_INT, 4);
        int sourceAlpha = composite.get(ValueLayout.JAVA_INT, 8);
        int destinationAlpha = composite.get(ValueLayout.JAVA_INT, 12);
        callBlends[call] = (long) (sourceColor & 0xFFFF)
                | (long) (destinationColor & 0xFFFF) << 16
                | (long) (sourceAlpha & 0xFFFF) << 32
                | (long) (destinationAlpha & 0xFFFF) << 48;
        return call;
    }

    private static void setCallPaths(int call, int pathStart, int paths) {
        callData[call * 8 + 2] = pathStart;
        callData[call * 8 + 3] = paths;
    }

    private static void dropLastCall() {
        if (callCount > 0)
            callCount--;
    }

    private static void appendPath(int fillOffset, int fillCount, int strokeOffset, int strokeCount) {
        if ((pathCount + 1) * 4 > pathData.length)
            pathData = Arrays.copyOf(pathData, pathData.length * 2);
        int base = pathCount++ * 4;
        pathData[base] = fillOffset;
        pathData[base + 1] = fillCount;
        pathData[base + 2] = strokeOffset;
        pathData[base + 3] = strokeCount;
    }

    private static int appendFan(long source, int count) {
        if (source == 0L || count < 3)
            return 0;
        int triangles = count - 2;
        ensureVertices(triangles * 3);
        for (int index = 1; index + 1 < count; index++) {
            copyVertex(source, 0);
            copyVertex(source, index);
            copyVertex(source, index + 1);
        }
        return triangles * 3;
    }

    private static int appendStrip(long source, int count) {
        if (source == 0L || count < 3)
            return 0;
        int triangles = count - 2;
        ensureVertices(triangles * 3);
        for (int index = 0; index + 2 < count; index++) {
            copyVertex(source, index);
            copyVertex(source, index + 1);
            copyVertex(source, index + 2);
        }
        return triangles * 3;
    }

    private static void appendRaw(long source, int count) {
        if (source == 0L || count <= 0)
            return;
        ensureVertices(count);
        MemoryUtil.memCopy(source, MemoryUtil.memAddress(vertices) + (long) vertexCount * VERTEX_BYTES, (long) count * VERTEX_BYTES);
        vertexCount += count;
    }

    private static void copyVertex(long source, int index) {
        MemoryUtil.memCopy(source + (long) index * VERTEX_BYTES, MemoryUtil.memAddress(vertices) + (long) vertexCount * VERTEX_BYTES, VERTEX_BYTES);
        vertexCount++;
    }

    private static void putVertex(float x, float y, float u, float v) {
        long address = MemoryUtil.memAddress(vertices) + (long) vertexCount * VERTEX_BYTES;
        MemoryUtil.memPutFloat(address, x);
        MemoryUtil.memPutFloat(address + 4, y);
        MemoryUtil.memPutFloat(address + 8, u);
        MemoryUtil.memPutFloat(address + 12, v);
        vertexCount++;
    }

    private static void ensureVertices(int additional) {
        long required = (long) (vertexCount + additional) * VERTEX_BYTES;
        if (required <= vertices.capacity())
            return;
        int capacity = vertices.capacity();
        while (capacity < required)
            capacity *= 2;
        vertices = MemoryUtil.memRealloc(vertices, capacity).order(ByteOrder.nativeOrder());
    }

    private static int allocateUniform() {
        long required = (long) (uniformCount + 1) * UNIFORM_BYTES;
        if (required > uniforms.capacity())
            uniforms = MemoryUtil.memRealloc(uniforms, uniforms.capacity() * 2).order(ByteOrder.nativeOrder());
        return uniformCount++;
    }

    private static void clearUniform(int uniform) {
        MemoryUtil.memSet(MemoryUtil.memAddress(uniforms) + (long) uniform * UNIFORM_BYTES, 0, UNIFORM_BYTES);
        putUniform(uniform, 0, viewWidth);
        putUniform(uniform, 1, viewHeight);
    }

    private static void putUniform(int uniform, int index, float value) {
        MemoryUtil.memPutFloat(MemoryUtil.memAddress(uniforms) + (long) uniform * UNIFORM_BYTES + (long) index * Float.BYTES, value);
    }

    private static void convertPaint(int uniform, long paint, long scissor, float width, float fringe, float strokeThreshold) {
        clearUniform(uniform);
        for (int index = 0; index < 6; index++) {
            PAINT_XFORM[index] = MemoryUtil.memGetFloat(paint + index * 4L);
            SCISSOR_XFORM[index] = MemoryUtil.memGetFloat(scissor + index * 4L);
        }
        float extentX = MemoryUtil.memGetFloat(paint + 24);
        float extentY = MemoryUtil.memGetFloat(paint + 28);
        float radius = MemoryUtil.memGetFloat(paint + 32);
        float feather = MemoryUtil.memGetFloat(paint + 36);
        putPremultipliedColor(uniform, 28, paint + 40);
        putPremultipliedColor(uniform, 32, paint + 56);

        float scissorExtentX = MemoryUtil.memGetFloat(scissor + 24);
        float scissorExtentY = MemoryUtil.memGetFloat(scissor + 28);
        if (scissorExtentX < -0.5f || scissorExtentY < -0.5f) {
            putUniform(uniform, 36, 1f);
            putUniform(uniform, 37, 1f);
            putUniform(uniform, 38, 1f);
            putUniform(uniform, 39, 1f);
        } else {
            inverse(INVERSE, SCISSOR_XFORM);
            putMatrix(uniform, 4, INVERSE);
            putUniform(uniform, 36, scissorExtentX);
            putUniform(uniform, 37, scissorExtentY);
            putUniform(uniform, 38, (float) Math.sqrt(SCISSOR_XFORM[0] * SCISSOR_XFORM[0] + SCISSOR_XFORM[2] * SCISSOR_XFORM[2]) / fringe);
            putUniform(uniform, 39, (float) Math.sqrt(SCISSOR_XFORM[1] * SCISSOR_XFORM[1] + SCISSOR_XFORM[3] * SCISSOR_XFORM[3]) / fringe);
        }

        putUniform(uniform, 40, extentX);
        putUniform(uniform, 41, extentY);
        putUniform(uniform, 44, (width * 0.5f + fringe * 0.5f) / fringe);
        putUniform(uniform, 45, strokeThreshold);

        int image = MemoryUtil.memGetInt(paint + 72);
        Texture texture = image != 0 ? TEXTURES.get(image) : null;
        if (texture != null) {
            if ((texture.flags & IMAGE_FLIP_Y) != 0) {
                translate(TEMP_A, 0f, extentY * 0.5f);
                multiply(TEMP_A, PAINT_XFORM);
                scale(TEMP_B, 1f, -1f);
                multiply(TEMP_B, TEMP_A);
                translate(TEMP_A, 0f, -extentY * 0.5f);
                multiply(TEMP_A, TEMP_B);
                inverse(INVERSE, TEMP_A);
            } else {
                inverse(INVERSE, PAINT_XFORM);
            }
            putUniform(uniform, 47, SHADER_FILL_IMAGE);
            putUniform(uniform, 46, textureType(texture));
        } else {
            putUniform(uniform, 47, SHADER_FILL_GRADIENT);
            putUniform(uniform, 42, radius);
            putUniform(uniform, 43, feather);
            inverse(INVERSE, PAINT_XFORM);
        }
        putMatrix(uniform, 16, INVERSE);
    }

    private static int textureType(Texture texture) {
        if (texture.type == TEXTURE_ALPHA)
            return 2;
        return (texture.flags & IMAGE_PREMULTIPLIED) != 0 ? 0 : 1;
    }

    private static void putPremultipliedColor(int uniform, int index, long color) {
        float red = MemoryUtil.memGetFloat(color);
        float green = MemoryUtil.memGetFloat(color + 4);
        float blue = MemoryUtil.memGetFloat(color + 8);
        float alpha = MemoryUtil.memGetFloat(color + 12);
        putUniform(uniform, index, red * alpha);
        putUniform(uniform, index + 1, green * alpha);
        putUniform(uniform, index + 2, blue * alpha);
        putUniform(uniform, index + 3, alpha);
    }

    private static void putMatrix(int uniform, int index, float[] transform) {
        putUniform(uniform, index, transform[0]);
        putUniform(uniform, index + 1, transform[1]);
        putUniform(uniform, index + 2, 0f);
        putUniform(uniform, index + 3, 0f);
        putUniform(uniform, index + 4, transform[2]);
        putUniform(uniform, index + 5, transform[3]);
        putUniform(uniform, index + 6, 0f);
        putUniform(uniform, index + 7, 0f);
        putUniform(uniform, index + 8, transform[4]);
        putUniform(uniform, index + 9, transform[5]);
        putUniform(uniform, index + 10, 1f);
        putUniform(uniform, index + 11, 0f);
    }

    private static void inverse(float[] result, float[] transform) {
        double determinant = (double) transform[0] * transform[3] - (double) transform[2] * transform[1];
        if (determinant > -1e-6 && determinant < 1e-6) {
            result[0] = 1f;
            result[1] = 0f;
            result[2] = 0f;
            result[3] = 1f;
            result[4] = 0f;
            result[5] = 0f;
            return;
        }
        double inverseDeterminant = 1.0 / determinant;
        result[0] = (float) (transform[3] * inverseDeterminant);
        result[2] = (float) (-transform[2] * inverseDeterminant);
        result[4] = (float) (((double) transform[2] * transform[5] - (double) transform[3] * transform[4]) * inverseDeterminant);
        result[1] = (float) (-transform[1] * inverseDeterminant);
        result[3] = (float) (transform[0] * inverseDeterminant);
        result[5] = (float) (((double) transform[1] * transform[4] - (double) transform[0] * transform[5]) * inverseDeterminant);
    }

    private static void multiply(float[] target, float[] source) {
        float t0 = target[0] * source[0] + target[1] * source[2];
        float t2 = target[2] * source[0] + target[3] * source[2];
        float t4 = target[4] * source[0] + target[5] * source[2] + source[4];
        target[1] = target[0] * source[1] + target[1] * source[3];
        target[3] = target[2] * source[1] + target[3] * source[3];
        target[5] = target[4] * source[1] + target[5] * source[3] + source[5];
        target[0] = t0;
        target[2] = t2;
        target[4] = t4;
    }

    private static void translate(float[] target, float x, float y) {
        target[0] = 1f;
        target[1] = 0f;
        target[2] = 0f;
        target[3] = 1f;
        target[4] = x;
        target[5] = y;
    }

    private static void scale(float[] target, float x, float y) {
        target[0] = x;
        target[1] = 0f;
        target[2] = 0f;
        target[3] = y;
        target[4] = 0f;
        target[5] = 0f;
    }

    private static void resetRecording() {
        vertexCount = 0;
        uniformCount = 0;
        callCount = 0;
        pathCount = 0;
    }

    private static void flush() {
        if (callCount == 0 || vertexCount == 0)
            return;

        VulkanUiTarget.Target target = VulkanUiTarget.current();
        if (target == null)
            return;

        if (!computeDrawnArea(target))
            return;

        boolean stencil = false;
        for (int call = 0; call < callCount && !stencil; call++) {
            int type = callData[call * 8];
            stencil = type == CALL_FILL || type == CALL_STROKE;
        }

        GpuDevice device = RenderSystem.getDevice();
        if (stencil)
            ensureStencil(device, target.width(), target.height());
        ensureDummyTexture(device);
        precompile();

        int alignment = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
        windowStride = (WINDOW_BYTES + alignment - 1) / alignment * alignment;
        int windows = (uniformCount + CALLS_PER_WINDOW - 1) / CALLS_PER_WINDOW;
        int uploadBytes = windowStride * windows;
        if (uniformUpload.capacity() < uploadBytes)
            uniformUpload = MemoryUtil.memRealloc(uniformUpload, Math.max(uploadBytes, uniformUpload.capacity() * 2));
        long sourceBase = MemoryUtil.memAddress(uniforms);
        long targetBase = MemoryUtil.memAddress(uniformUpload);
        for (int window = 0; window < windows; window++) {
            int first = window * CALLS_PER_WINDOW;
            int count = Math.min(CALLS_PER_WINDOW, uniformCount - first);
            long destination = targetBase + (long) window * windowStride;
            MemoryUtil.memCopy(sourceBase + (long) first * UNIFORM_BYTES, destination, (long) count * UNIFORM_BYTES);
            if (count < CALLS_PER_WINDOW)
                MemoryUtil.memSet(destination + (long) count * UNIFORM_BYTES, 0, (long) (CALLS_PER_WINDOW - count) * UNIFORM_BYTES);
        }
        CommandEncoder encoder = device.createCommandEncoder();
        GpuBufferSlice uniformSlice = encoder.transientMemory().uploadGpu(MemoryUtil.memByteBuffer(targetBase, uploadBytes), alignment, GpuBuffer.USAGE_UNIFORM);
        ByteBuffer vertexUpload = MemoryUtil.memByteBuffer(MemoryUtil.memAddress(vertices), vertexCount * VERTEX_BYTES);
        GpuBufferSlice vertexSlice = encoder.transientMemory().uploadGpu(vertexUpload, VERTEX_BYTES, GpuBuffer.USAGE_VERTEX);

        try {
            RenderPass pass = VulkanUiPasses.begin(target, stencil ? stencilView : null, drawnLeft, drawnTop, drawnRight, drawnBottom);
            pass.setVertexBuffer(0, vertexSlice);
            resetBindState();
            for (int call = 0; call < callCount; call++)
                drawCall(pass, call, uniformSlice);
        } finally {
            resetBindState();
            VulkanUiPasses.release();
        }
    }

    private static boolean computeDrawnArea(VulkanUiTarget.Target target) {
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        long address = MemoryUtil.memAddress(vertices);
        for (int index = 0; index < vertexCount; index++) {
            long vertex = address + (long) index * VERTEX_BYTES;
            float x = MemoryUtil.memGetFloat(vertex);
            float y = MemoryUtil.memGetFloat(vertex + 4);
            if (x < minX)
                minX = x;
            if (x > maxX)
                maxX = x;
            if (y < minY)
                minY = y;
            if (y > maxY)
                maxY = y;
        }
        if (!(maxX >= minX) || !(maxY >= minY))
            return false;

        float scaleX = target.width() / viewWidth;
        float scaleY = target.height() / viewHeight;
        drawnLeft = Math.clamp(VulkanUiPasses.pixelFloor(minX, scaleX), 0, target.width());
        drawnRight = Math.clamp(VulkanUiPasses.pixelCeil(maxX, scaleX), 0, target.width());
        drawnTop = Math.clamp(VulkanUiPasses.pixelFloor(minY, scaleY), 0, target.height());
        drawnBottom = Math.clamp(VulkanUiPasses.pixelCeil(maxY, scaleY), 0, target.height());
        return drawnRight > drawnLeft && drawnBottom > drawnTop;
    }

    private static void precompile() {
        if (precompiled)
            return;
        precompiled = true;
        long sourceOver = 2L | 128L << 16 | 2L << 32 | 128L << 48;
        for (int mode = MODE_DRAW; mode <= MODE_STENCIL_CLEAR; mode++)
            RenderSystem.getCompiledPipeline(pipeline(mode, sourceOver, true), VulkanUiPasses.STENCIL_LAYOUT.subpass(0));
        RenderSystem.getCompiledPipeline(pipeline(MODE_DRAW, sourceOver, false), RenderPassLayouts.COLOR_ONLY.subpass(0));
        VulkanUiEffects.precompile();
    }

    private static void drawCall(RenderPass pass, int call, GpuBufferSlice uniformSlice) {
        int base = call * 8;
        int type = callData[base];
        int image = callData[base + 1];
        int pathStart = callData[base + 2];
        int paths = callData[base + 3];
        int triangleOffset = callData[base + 4];
        int triangleCount = callData[base + 5];
        int uniform = callData[base + 6];
        long blend = callBlends[call];

        switch (type) {
            case CALL_FILL -> {
                bind(pass, MODE_FILL_STENCIL, blend, uniformSlice, uniform, 0);
                for (int path = 0; path < paths; path++)
                    drawRange(pass, pathData[(pathStart + path) * 4], pathData[(pathStart + path) * 4 + 1], boundUniform);
                bind(pass, MODE_STENCIL_EQUAL_ZERO, blend, uniformSlice, uniform + 1, image);
                for (int path = 0; path < paths; path++)
                    drawRange(pass, pathData[(pathStart + path) * 4 + 2], pathData[(pathStart + path) * 4 + 3], boundUniform);
                bind(pass, MODE_STENCIL_COVER, blend, uniformSlice, uniform + 1, image);
                drawRange(pass, triangleOffset, triangleCount, boundUniform);
            }
            case CALL_CONVEX_FILL -> {
                bind(pass, MODE_DRAW, blend, uniformSlice, uniform, image);
                for (int path = 0; path < paths; path++) {
                    drawRange(pass, pathData[(pathStart + path) * 4], pathData[(pathStart + path) * 4 + 1], boundUniform);
                    drawRange(pass, pathData[(pathStart + path) * 4 + 2], pathData[(pathStart + path) * 4 + 3], boundUniform);
                }
            }
            case CALL_STROKE -> {
                bind(pass, MODE_STROKE_BASE, blend, uniformSlice, uniform + 1, image);
                for (int path = 0; path < paths; path++)
                    drawRange(pass, pathData[(pathStart + path) * 4 + 2], pathData[(pathStart + path) * 4 + 3], boundUniform);
                bind(pass, MODE_STENCIL_EQUAL_ZERO, blend, uniformSlice, uniform, image);
                for (int path = 0; path < paths; path++)
                    drawRange(pass, pathData[(pathStart + path) * 4 + 2], pathData[(pathStart + path) * 4 + 3], boundUniform);
                bind(pass, MODE_STENCIL_CLEAR, blend, uniformSlice, uniform, image);
                for (int path = 0; path < paths; path++)
                    drawRange(pass, pathData[(pathStart + path) * 4 + 2], pathData[(pathStart + path) * 4 + 3], boundUniform);
            }
            case CALL_TRIANGLES -> {
                bind(pass, MODE_DRAW, blend, uniformSlice, uniform, image);
                drawRange(pass, triangleOffset, triangleCount, boundUniform);
            }
            default -> {
            }
        }
    }

    private static void drawRange(RenderPass pass, int first, int count, int uniform) {
        if (count > 0)
            pass.draw(count, 1, first, uniform % CALLS_PER_WINDOW);
    }

    private static void resetBindState() {
        boundPipeline = null;
        boundWindow = -1;
        boundView = null;
        boundSampler = null;
        boundUniform = 0;
    }

    private static void bind(RenderPass pass, int mode, long blend, GpuBufferSlice uniformSlice, int uniform, int image) {
        CompiledRenderPipeline compiled = RenderSystem.getCompiledPipeline(pipeline(mode, blend, pass.activeSubpass().depthStencilAttachment() >= 0), pass.activeSubpass());
        Texture texture = image != 0 ? TEXTURES.get(image) : null;
        GpuTextureView view = texture != null ? texture.view : dummyView;
        GpuSampler sampler = texture != null ? texture.sampler() : RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        int window = uniform / CALLS_PER_WINDOW;
        boolean pipelineChanged = compiled != boundPipeline;
        if (pipelineChanged) {
            pass.setPipeline(compiled);
            boundPipeline = compiled;
        }
        if (pipelineChanged || window != boundWindow) {
            pass.setUniform("NanoVGFrag", uniformSlice.slice((long) window * windowStride, WINDOW_BYTES));
            boundWindow = window;
        }
        if (pipelineChanged || view != boundView || sampler != boundSampler) {
            pass.setUniform("NanoVGTexture", view, sampler);
            boundView = view;
            boundSampler = sampler;
        }
        boundUniform = uniform;
    }

    private static RenderPipeline pipeline(int mode, long blend, boolean stencil) {
        boolean colorWrites = mode != MODE_FILL_STENCIL && mode != MODE_STENCIL_CLEAR;
        long key = (colorWrites ? (blend << 3 | mode) : mode) << 1 | (stencil ? 1L : 0L);
        RenderPipeline pipeline = PIPELINES.get(key);
        if (pipeline != null)
            return pipeline;

        ColorTargetState colorTarget = colorWrites
                ? new ColorTargetState(blendFunction(blend))
                : new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE);
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("krs", "pipeline/nanovg_" + mode + "_" + Long.toHexString(colorWrites ? blend : 0L) + (stencil ? "_stencil" : "")))
                .withVertexShader(Identifier.fromNamespaceAndPath("krs", "core/krs_nanovg"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("krs", "core/krs_nanovg"))
                .withBindGroupLayout(BIND_GROUP)
                .withVertexBinding(0, VERTEX_FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false)
                .withColorTargetState(colorTarget);
        if (stencil)
            builder.withDepthStencilState(depthStencil(mode));
        pipeline = builder.build();
        PIPELINES.put(key, pipeline);
        return pipeline;
    }

    private static DepthStencilState depthStencil(int mode) {
        StencilTest test = switch (mode) {
            case MODE_FILL_STENCIL -> new StencilTest(
                    face(StencilTest.Op.KEEP, StencilTest.Op.INCREMENT_WRAP, CompareOp.ALWAYS_PASS),
                    face(StencilTest.Op.KEEP, StencilTest.Op.DECREMENT_WRAP, CompareOp.ALWAYS_PASS)
            );
            case MODE_STENCIL_EQUAL_ZERO -> both(StencilTest.Op.KEEP, StencilTest.Op.KEEP, CompareOp.EQUAL);
            case MODE_STENCIL_COVER -> both(StencilTest.Op.ZERO, StencilTest.Op.ZERO, CompareOp.NOT_EQUAL);
            case MODE_STROKE_BASE -> both(StencilTest.Op.KEEP, StencilTest.Op.INCREMENT_CLAMP, CompareOp.EQUAL);
            case MODE_STENCIL_CLEAR -> both(StencilTest.Op.ZERO, StencilTest.Op.ZERO, CompareOp.ALWAYS_PASS);
            default -> null;
        };
        return new DepthStencilState(CompareOp.ALWAYS_PASS, false, test);
    }

    private static StencilTest both(StencilTest.Op fail, StencilTest.Op pass, CompareOp compare) {
        StencilTest.PerFace face = face(fail, pass, compare);
        return new StencilTest(face, face);
    }

    private static StencilTest.PerFace face(StencilTest.Op fail, StencilTest.Op pass, CompareOp compare) {
        return new StencilTest.PerFace(fail, pass, fail, compare, (byte) 0xFF, (byte) 0xFF, (byte) 0);
    }

    private static BlendFunction blendFunction(long blend) {
        return new BlendFunction(
                blendFactor((int) (blend & 0xFFFF)),
                blendFactor((int) (blend >>> 16 & 0xFFFF)),
                blendFactor((int) (blend >>> 32 & 0xFFFF)),
                blendFactor((int) (blend >>> 48 & 0xFFFF))
        );
    }

    private static BlendFactor blendFactor(int factor) {
        return switch (factor) {
            case 1 -> BlendFactor.ZERO;
            case 2 -> BlendFactor.ONE;
            case 4 -> BlendFactor.SRC_COLOR;
            case 8 -> BlendFactor.ONE_MINUS_SRC_COLOR;
            case 16 -> BlendFactor.DST_COLOR;
            case 32 -> BlendFactor.ONE_MINUS_DST_COLOR;
            case 64 -> BlendFactor.SRC_ALPHA;
            case 128 -> BlendFactor.ONE_MINUS_SRC_ALPHA;
            case 256 -> BlendFactor.DST_ALPHA;
            case 512 -> BlendFactor.ONE_MINUS_DST_ALPHA;
            case 1024 -> BlendFactor.SRC_ALPHA_SATURATE;
            default -> BlendFactor.ONE;
        };
    }

    private static void ensureStencil(GpuDevice device, int width, int height) {
        if (stencilTexture != null && !stencilTexture.isClosed()
                && stencilTexture.getWidth(0) == width && stencilTexture.getHeight(0) == height)
            return;
        VulkanUiPasses.closePending();
        if (stencilView != null)
            stencilView.close();
        if (stencilTexture != null)
            stencilTexture.close();
        stencilTexture = device.createTexture("Krs NanoVG stencil", GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.D32_FLOAT_S8_UINT, width, height, 1, 1);
        stencilView = device.createTextureView(stencilTexture);
    }

    private static void ensureDummyTexture(GpuDevice device) {
        if (dummyTexture != null && !dummyTexture.isClosed())
            return;
        dummyTexture = device.createTexture("Krs NanoVG dummy", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        dummyView = device.createTextureView(dummyTexture);
        ByteBuffer white = MemoryUtil.memAlloc(4);
        try {
            white.putInt(0, 0xFFFFFFFF);
            device.createCommandEncoder().writeToTexture(dummyTexture, white, 0, 0, 0, 0, 1, 1);
        } finally {
            MemoryUtil.memFree(white);
        }
    }

    private static void destroyResources() {
        VulkanUiPasses.closePending();
        for (Texture texture : TEXTURES.values())
            texture.close();
        TEXTURES.clear();
        if (stencilView != null)
            stencilView.close();
        if (stencilTexture != null)
            stencilTexture.close();
        if (dummyView != null)
            dummyView.close();
        if (dummyTexture != null)
            dummyTexture.close();
        stencilView = null;
        stencilTexture = null;
        dummyView = null;
        dummyTexture = null;
        resetRecording();
    }

    private record Texture(GpuTexture texture, GpuTextureView view, int type, int width, int height, int flags) {
        GpuSampler sampler() {
            FilterMode filter = (flags & IMAGE_NEAREST) != 0 ? FilterMode.NEAREST : FilterMode.LINEAR;
            return RenderSystem.getSamplerCache().getSampler(
                    (flags & IMAGE_REPEAT_X) != 0 ? AddressMode.REPEAT : AddressMode.CLAMP_TO_EDGE,
                    (flags & IMAGE_REPEAT_Y) != 0 ? AddressMode.REPEAT : AddressMode.CLAMP_TO_EDGE,
                    filter,
                    filter,
                    false
            );
        }

        void close() {
            view.close();
            texture.close();
        }
    }
}
