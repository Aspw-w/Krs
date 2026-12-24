package com.instrumentalist.krs.hacks.features.render.hud;

import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.utils.render.NanoVGTheme;
import com.instrumentalist.krs.utils.value.*;
import com.instrumentalist.krs.utils.world.ChunkUtil;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.lwjgl.BufferUtils;
import org.lwjgl.nanovg.NanoVG;
import org.nvgu.NVGU;

import java.awt.Color;
import java.nio.ByteBuffer;
import java.util.*;

/** Terrain minimap drawn by the Interface module. */
public final class Minimap implements IMinecraft {
    public static final float SIZE = 150f;
    private static final int VISIBLE_RADIUS_BLOCKS = 24;
    private static final int TEXTURE_MARGIN_BLOCKS = 10;
    private static final int REBUILD_DRIFT_BLOCKS = 8;
    private static final int TERRAIN_SAMPLES_PER_FRAME = 192;
    private static final int TERRAIN_TEXTURE_SCALE = 4;
    private static final int TERRAIN_TEXTURE_ROWS_PER_FRAME = 69;
    private static final int TERRAIN_BLEND_COLOR_DISTANCE = 52;
    private static final int TERRAIN_BLEND_ALPHA_DISTANCE = 48;
    private static final long TERRAIN_REFRESH_NANOS = 5_000_000_000L;

    private final Map<UUID, PlayerDotState> playerDots = new HashMap<>();
    private final Set<UUID> playerUuidBuffer = new HashSet<>();
    private final ByteBuffer terrainBuffer = BufferUtils.createByteBuffer(terrainTextureBytes());
    private int[] terrainColors = new int[terrainResolution() * terrainResolution()];
    private int[] terrainBuildColors = new int[terrainResolution() * terrainResolution()];
    private final int[] terrainDirtyIndices = new int[terrainResolution() * terrainResolution()];
    private final BlockPos.MutableBlockPos terrainSamplePos = new BlockPos.MutableBlockPos();
    private int terrainCenterBlockX = Integer.MIN_VALUE;
    private int terrainCenterBlockZ = Integer.MIN_VALUE;
    private int terrainPlayerBlockY = Integer.MIN_VALUE;
    private long terrainLastUpdateNanos;
    private boolean terrainDirty = true;
    private boolean terrainDataReady;
    private boolean terrainTextureReady;
    private boolean terrainBuildInProgress;
    private int terrainBuildCenterBlockX;
    private int terrainBuildCenterBlockZ;
    private int terrainBuildPlayerBlockY;
    private int terrainDirtyCount;
    private int terrainDirtyCursor;
    private int terrainTextureRow;
    private boolean viewInitialized;
    private double viewX;
    private double viewZ;

    public void render(NVGU vg, float mapX, float mapY, long deltaTime) {
        if (mc.player == null || mc.level == null) return;

        ClientLevel level = mc.level;
        BlockPos playerBlockPos = mc.player.blockPosition();
        double playerX = mc.player.getX();
        double playerZ = mc.player.getZ();
        updateView(playerX, playerZ, deltaTime);

        updateTerrainTexture(vg, level, (int) Math.floor(viewX), (int) Math.floor(viewZ), playerBlockPos.getY());
        draw(vg, mapX, mapY, viewX, viewZ, deltaTime);
    }

    private void draw(NVGU vg, float mapX, float mapY, double viewX, double viewZ, long deltaTime) {
        float halfSize = SIZE / 2f;
        float centerX = mapX + halfSize;
        float centerY = mapY + halfSize;

        NanoVGTheme.renderPanel(vg, mapX, mapY, SIZE, SIZE, NanoVGTheme.RADIUS_MENU, 1f);
        float blockScale = (SIZE - 12f) / (VISIBLE_RADIUS_BLOCKS * 2f);
        renderTerrain(vg, mapX, mapY, centerX, centerY, blockScale, viewX, viewZ);
        vg.line(centerX, mapY + 7f, centerX, mapY + SIZE - 7f, 1f, new Color(255, 255, 255, 28));
        vg.line(mapX + 7f, centerY, mapX + SIZE - 7f, centerY, 1f, new Color(255, 255, 255, 28));

        renderPlayerDots(vg, centerX, centerY, blockScale, viewX, viewZ, deltaTime);

        float yawRadians = (float) Math.toRadians(mc.player.getYRot() - 180f);
        float dirX = (float) Math.sin(yawRadians);
        float dirZ = (float) -Math.cos(yawRadians);
        vg.line(centerX, centerY, centerX + dirX * 12f, centerY + dirZ * 12f, 1.5f, new Color(255, 255, 0, 220));

        float selfX = centerX - 4f / 2f;
        float selfY = centerY - 4f / 2f;
        vg.roundedRectangle(selfX, selfY, 4f, 4f, 2f, NanoVGTheme.accent(240));
    }

    public static void renderEffects(NVGU vg, float mapX, float mapY) {
        if (mc.player == null || mc.level == null) return;

        NanoVGTheme.renderPanelEffects(vg, mapX, mapY, SIZE, SIZE, NanoVGTheme.RADIUS_MENU, 1f);
    }

    private void renderTerrain(NVGU vg, float mapX, float mapY, float centerX, float centerY, float blockScale, double viewX, double viewZ) {
        if (!terrainTextureReady || !vg.hasTexture("krs_minimap_terrain")) {
            terrainDirty = true;
            return;
        }
        float inset = 6f;
        float terrainX = mapX + inset;
        float terrainY = mapY + inset;
        float terrainSize = SIZE - inset * 2f;
        int terrainStartX = terrainCenterBlockX - terrainTextureRangeBlocks();
        int terrainStartZ = terrainCenterBlockZ - terrainTextureRangeBlocks();
        float textureX = centerX + (float) (terrainStartX - viewX) * blockScale;
        float textureY = centerY + (float) (terrainStartZ - viewZ) * blockScale;
        float textureSize = terrainResolution() * blockScale;
        float clipX = Math.max(terrainX, textureX);
        float clipY = Math.max(terrainY, textureY);
        float clipRight = Math.min(terrainX + terrainSize, textureX + textureSize);
        float clipBottom = Math.min(terrainY + terrainSize, textureY + textureSize);
        if (clipRight <= clipX || clipBottom <= clipY)
            return;

        vg.scissor(clipX, clipY, clipRight - clipX, clipBottom - clipY, () ->
                vg.roundedRectangle(
                        terrainX,
                        terrainY,
                        terrainSize,
                        terrainSize,
                        Math.max(0f, 20f - inset),
                        vg.texture("krs_minimap_terrain", textureX, textureY, textureSize, textureSize)
                )
        );
    }

    private void renderPlayerDots(NVGU vg, float centerX, float centerY, float blockScale, double viewX, double viewZ, long deltaTime) {
        double radius = VISIBLE_RADIUS_BLOCKS + 1.5;
        double radiusSquared = radius * radius;
        playerUuidBuffer.clear();

        for (AbstractClientPlayer otherPlayer : mc.level.players()) {
            if (otherPlayer == mc.player) continue;

            UUID uuid = otherPlayer.getUUID();
            playerUuidBuffer.add(uuid);
            PlayerDotState dotState = playerDots.get(uuid);

            if (dotState == null) {
                dotState = new PlayerDotState(otherPlayer.getX(), otherPlayer.getZ());
                playerDots.put(uuid, dotState);
            } else {
                smoothDot(dotState, otherPlayer.getX(), otherPlayer.getZ(), deltaTime);
            }

            double dx = dotState.x - viewX;
            double dz = dotState.z - viewZ;
            if (dx * dx + dz * dz > radiusSquared) continue;

            float drawX = centerX + (float) dx * blockScale - 3f / 2f;
            float drawY = centerY + (float) dz * blockScale - 3f / 2f;
            vg.rectangle(drawX, drawY, 3f, 3f, new Color(0, 255, 0, 230));
        }

        playerDots.keySet().removeIf(uuid -> !playerUuidBuffer.contains(uuid));
        playerUuidBuffer.clear();
    }

    private void updateView(double playerX, double playerZ, long deltaTime) {
        if (!viewInitialized || !Double.isFinite(viewX) || !Double.isFinite(viewZ)) {
            viewX = playerX;
            viewZ = playerZ;
            viewInitialized = true;
            return;
        }

        double dx = playerX - viewX;
        double dz = playerZ - viewZ;
        double distance = Math.sqrt(dx * dx + dz * dz);

        if (!Double.isFinite(distance) || distance > (VISIBLE_RADIUS_BLOCKS * 6.0)) {
            viewX = playerX;
            viewZ = playerZ;
            return;
        }

        double factor = getSmoothFactor(deltaTime, 14.0, 0.012, distance);
        viewX += dx * factor;
        viewZ += dz * factor;
    }

    private static void smoothDot(PlayerDotState dotState, double targetX, double targetZ, long deltaTime) {
        double dx = targetX - dotState.x;
        double dz = targetZ - dotState.z;
        double distance = Math.sqrt(dx * dx + dz * dz);

        if (!Double.isFinite(distance) || distance > (VISIBLE_RADIUS_BLOCKS * 4.0)) {
            dotState.x = targetX;
            dotState.z = targetZ;
            return;
        }

        double factor = getSmoothFactor(deltaTime, 18.0, 0.018, distance);
        dotState.x += dx * factor;
        dotState.z += dz * factor;
    }

    private static double getSmoothFactor(long deltaTime, double responsiveness, double distanceBoost, double distance) {
        long clampedDelta = Math.clamp(deltaTime, 0L, 100L);
        double baseFactor = 1.0 - Math.exp(-responsiveness * (clampedDelta / 1000.0));
        return Math.clamp(baseFactor + distance * distanceBoost, baseFactor, 0.92);
    }

    private void updateTerrainTexture(NVGU vg, ClientLevel level, int centerBlockX, int centerBlockZ, int playerBlockY) {
        boolean hasTexture = vg.hasTexture("krs_minimap_terrain");
        if (!hasTexture) {
            terrainTextureReady = false;
            if (terrainDataReady && !terrainBuildInProgress) {
                terrainTextureRow = 0;
                fillTerrainTexture(terrainColors, terrainTextureResolution());
                uploadTerrainTexture(vg);
                return;
            }
            terrainDirty = true;
        }

        long now = System.nanoTime();
        boolean hasCachedCenter = terrainDataReady
                && terrainCenterBlockX != Integer.MIN_VALUE
                && terrainCenterBlockZ != Integer.MIN_VALUE;
        long centerDriftX = hasCachedCenter ? Math.abs((long) centerBlockX - terrainCenterBlockX) : Long.MAX_VALUE;
        long centerDriftZ = hasCachedCenter ? Math.abs((long) centerBlockZ - terrainCenterBlockZ) : Long.MAX_VALUE;
        boolean centerMovedFar = Math.max(centerDriftX, centerDriftZ) >= REBUILD_DRIFT_BLOCKS;
        boolean verticalMovedFar = hasCachedCenter
                && Math.abs((long) playerBlockY - terrainPlayerBlockY) >= 16L;
        boolean refreshDue = hasCachedCenter
                && now - terrainLastUpdateNanos >= TERRAIN_REFRESH_NANOS;

        if (terrainBuildInProgress) {
            long buildDriftX = Math.abs((long) centerBlockX - terrainBuildCenterBlockX);
            long buildDriftZ = Math.abs((long) centerBlockZ - terrainBuildCenterBlockZ);
            if (Math.max(buildDriftX, buildDriftZ) > terrainTextureRangeBlocks())
                startTerrainBuild(centerBlockX, centerBlockZ, playerBlockY, false);
        } else if (terrainDirty || !hasCachedCenter || centerMovedFar || verticalMovedFar || refreshDue) {
            boolean reuseCachedTerrain = hasCachedCenter && centerMovedFar
                    && !verticalMovedFar && !refreshDue && !terrainDirty;
            startTerrainBuild(centerBlockX, centerBlockZ, playerBlockY, reuseCachedTerrain);
        }

        if (!terrainBuildInProgress)
            return;

        int sampleBudget = terrainTextureReady
                ? TERRAIN_SAMPLES_PER_FRAME
                : TERRAIN_SAMPLES_PER_FRAME * 2;
        if (terrainDirtyCursor < terrainDirtyCount) {
            processTerrainBuild(level, sampleBudget);
            return;
        }
        if (!fillTerrainTexture(terrainBuildColors, TERRAIN_TEXTURE_ROWS_PER_FRAME))
            return;

        int[] previousColors = terrainColors;
        terrainColors = terrainBuildColors;
        terrainBuildColors = previousColors;
        terrainCenterBlockX = terrainBuildCenterBlockX;
        terrainCenterBlockZ = terrainBuildCenterBlockZ;
        terrainPlayerBlockY = terrainBuildPlayerBlockY;
        terrainLastUpdateNanos = now;
        terrainBuildInProgress = false;
        terrainDataReady = true;
        terrainDirty = false;
        uploadTerrainTexture(vg);
    }

    private void startTerrainBuild(int centerBlockX, int centerBlockZ, int playerBlockY, boolean reuseCachedTerrain) {
        terrainBuildCenterBlockX = centerBlockX;
        terrainBuildCenterBlockZ = centerBlockZ;
        terrainBuildPlayerBlockY = playerBlockY;
        terrainDirtyCount = 0;
        terrainDirtyCursor = 0;
        terrainTextureRow = 0;
        terrainBuildInProgress = true;

        int resolution = terrainResolution();
        int range = terrainTextureRangeBlocks();
        int buildStartX = centerBlockX - range;
        int buildStartZ = centerBlockZ - range;
        int cachedStartX = terrainCenterBlockX - range;
        int cachedStartZ = terrainCenterBlockZ - range;

        for (int pixelZ = 0; pixelZ < resolution; pixelZ++) {
            int sampleZ = buildStartZ + pixelZ;
            int cachedPixelZ = sampleZ - cachedStartZ;
            for (int pixelX = 0; pixelX < resolution; pixelX++) {
                int destinationIndex = pixelZ * resolution + pixelX;
                int sampleX = buildStartX + pixelX;
                int cachedPixelX = sampleX - cachedStartX;
                if (reuseCachedTerrain
                        && cachedPixelX >= 0 && cachedPixelX < resolution
                        && cachedPixelZ >= 0 && cachedPixelZ < resolution) {
                    terrainBuildColors[destinationIndex] = terrainColors[cachedPixelZ * resolution + cachedPixelX];
                } else {
                    terrainDirtyIndices[terrainDirtyCount++] = destinationIndex;
                }
            }
        }
    }

    private void processTerrainBuild(ClientLevel level, int sampleBudget) {
        int resolution = terrainResolution();
        int range = terrainTextureRangeBlocks();
        int startX = terrainBuildCenterBlockX - range;
        int startZ = terrainBuildCenterBlockZ - range;
        int end = Math.min(terrainDirtyCount, terrainDirtyCursor + Math.max(1, sampleBudget));

        while (terrainDirtyCursor < end) {
            int destinationIndex = terrainDirtyIndices[terrainDirtyCursor++];
            int pixelX = destinationIndex % resolution;
            int pixelZ = destinationIndex / resolution;
            int sampleX = startX + pixelX;
            int sampleZ = startZ + pixelZ;
            int rgba = 0;

            if (level.hasChunk(sampleX >> 4, sampleZ >> 4)) {
                int surfaceY = ChunkUtil.getSurfaceY(level, sampleX, sampleZ);
                if (surfaceY >= level.getMinY()) {
                    terrainSamplePos.set(sampleX, surfaceY, sampleZ);
                    rgba = getTerrainColor(
                            level,
                            terrainSamplePos,
                            surfaceY,
                            terrainBuildPlayerBlockY
                    );
                }
            }
            terrainBuildColors[destinationIndex] = rgba;
        }
    }

    private boolean fillTerrainTexture(int[] colors, int rows) {
        if (terrainTextureRow == 0)
            terrainBuffer.clear();
        int sourceResolution = terrainResolution();
        int textureResolution = terrainTextureResolution();
        int endRow = Math.min(textureResolution, terrainTextureRow + rows);
        for (int textureZ = terrainTextureRow; textureZ < endRow; textureZ++) {
            for (int textureX = 0; textureX < textureResolution; textureX++) {
                putRgba(
                        terrainBuffer,
                        getTerrainInterpolatedColor(colors, sourceResolution, textureX, textureZ)
                );
            }
        }
        terrainTextureRow = endRow;
        return endRow == textureResolution;
    }

    private void uploadTerrainTexture(NVGU vg) {
        int textureResolution = terrainTextureResolution();
        terrainBuffer.flip();
        vg.createOrUpdateTextureRGBA(
                "krs_minimap_terrain",
                textureResolution,
                textureResolution,
                terrainBuffer,
                NanoVG.NVG_IMAGE_NEAREST
        );
        terrainTextureReady = vg.hasTexture("krs_minimap_terrain");
    }

    private static int getTerrainInterpolatedColor(int[] colors, int resolution, int textureX, int textureZ) {
        float sourceX = (textureX + 0.5f) / TERRAIN_TEXTURE_SCALE - 0.5f;
        float sourceZ = (textureZ + 0.5f) / TERRAIN_TEXTURE_SCALE - 0.5f;
        int left = (int) Math.floor(sourceX);
        int top = (int) Math.floor(sourceZ);
        float horizontalProgress = sourceX - left;
        float verticalProgress = sourceZ - top;

        int leftIndex = Math.clamp(left, 0, resolution - 1);
        int rightIndex = Math.clamp(left + 1, 0, resolution - 1);
        int topIndex = Math.clamp(top, 0, resolution - 1);
        int bottomIndex = Math.clamp(top + 1, 0, resolution - 1);
        int nearestX = Math.clamp(Math.round(sourceX), 0, resolution - 1);
        int nearestZ = Math.clamp(Math.round(sourceZ), 0, resolution - 1);
        int anchor = colors[nearestZ * resolution + nearestX];

        float topLeftWeight = (1f - horizontalProgress) * (1f - verticalProgress);
        float topRightWeight = horizontalProgress * (1f - verticalProgress);
        float bottomLeftWeight = (1f - horizontalProgress) * verticalProgress;
        float bottomRightWeight = horizontalProgress * verticalProgress;

        int topLeft = colors[topIndex * resolution + leftIndex];
        int topRight = colors[topIndex * resolution + rightIndex];
        int bottomLeft = colors[bottomIndex * resolution + leftIndex];
        int bottomRight = colors[bottomIndex * resolution + rightIndex];

        float totalWeight = 0f;
        float red = 0f;
        float green = 0f;
        float blue = 0f;
        float alpha = 0f;

        if (shouldBlendTerrainColors(anchor, topLeft)) {
            totalWeight += topLeftWeight;
            red += ((topLeft >> 24) & 0xFF) * topLeftWeight;
            green += ((topLeft >> 16) & 0xFF) * topLeftWeight;
            blue += ((topLeft >> 8) & 0xFF) * topLeftWeight;
            alpha += (topLeft & 0xFF) * topLeftWeight;
        }
        if (shouldBlendTerrainColors(anchor, topRight)) {
            totalWeight += topRightWeight;
            red += ((topRight >> 24) & 0xFF) * topRightWeight;
            green += ((topRight >> 16) & 0xFF) * topRightWeight;
            blue += ((topRight >> 8) & 0xFF) * topRightWeight;
            alpha += (topRight & 0xFF) * topRightWeight;
        }
        if (shouldBlendTerrainColors(anchor, bottomLeft)) {
            totalWeight += bottomLeftWeight;
            red += ((bottomLeft >> 24) & 0xFF) * bottomLeftWeight;
            green += ((bottomLeft >> 16) & 0xFF) * bottomLeftWeight;
            blue += ((bottomLeft >> 8) & 0xFF) * bottomLeftWeight;
            alpha += (bottomLeft & 0xFF) * bottomLeftWeight;
        }
        if (shouldBlendTerrainColors(anchor, bottomRight)) {
            totalWeight += bottomRightWeight;
            red += ((bottomRight >> 24) & 0xFF) * bottomRightWeight;
            green += ((bottomRight >> 16) & 0xFF) * bottomRightWeight;
            blue += ((bottomRight >> 8) & 0xFF) * bottomRightWeight;
            alpha += (bottomRight & 0xFF) * bottomRightWeight;
        }

        if (totalWeight <= 0f)
            return anchor;

        int blendedRed = Math.clamp(Math.round(red / totalWeight), 0, 255);
        int blendedGreen = Math.clamp(Math.round(green / totalWeight), 0, 255);
        int blendedBlue = Math.clamp(Math.round(blue / totalWeight), 0, 255);
        int blendedAlpha = Math.clamp(Math.round(alpha / totalWeight), 0, 255);
        return blendedRed << 24 | blendedGreen << 16 | blendedBlue << 8 | blendedAlpha;
    }

    private static boolean shouldBlendTerrainColors(int first, int second) {
        int firstAlpha = first & 0xFF;
        int secondAlpha = second & 0xFF;
        if (firstAlpha == 0 || secondAlpha == 0)
            return firstAlpha == secondAlpha;
        if (Math.abs(firstAlpha - secondAlpha) > TERRAIN_BLEND_ALPHA_DISTANCE)
            return false;

        int redDifference = ((first >> 24) & 0xFF) - ((second >> 24) & 0xFF);
        int greenDifference = ((first >> 16) & 0xFF) - ((second >> 16) & 0xFF);
        int blueDifference = ((first >> 8) & 0xFF) - ((second >> 8) & 0xFF);
        int colorDistanceSquared = redDifference * redDifference
                + greenDifference * greenDifference
                + blueDifference * blueDifference;
        return colorDistanceSquared <= TERRAIN_BLEND_COLOR_DISTANCE * TERRAIN_BLEND_COLOR_DISTANCE;
    }

    public static int getTerrainColor(ClientLevel level, BlockPos.MutableBlockPos pos, int surfaceY, int playerBlockY) {
        int playerTopY = Math.min(surfaceY, playerBlockY + 16);
        int playerBottomY = Math.max(level.getMinY(), playerBlockY - 96);
        int color = scanTerrainColumn(level, pos, playerTopY, playerBottomY, playerBlockY);

        if (color != 0)
            return color;

        int fallbackBottomY = Math.max(level.getMinY(), surfaceY - 256);
        return scanTerrainColumn(level, pos, surfaceY, fallbackBottomY, playerBlockY);
    }

    private static int scanTerrainColumn(ClientLevel level, BlockPos.MutableBlockPos pos, int topY, int bottomY, int playerBlockY) {
        if (topY < bottomY)
            return 0;

        for (int y = topY; y >= bottomY; y--) {
            pos.setY(y);
            BlockState state = level.getBlockState(pos);

            if (state.isAir() || shouldHideTerrainBlock(state))
                continue;

            int color = getTerrainColor(level, state, pos, y, playerBlockY);
            if (color != 0)
                return color;
        }

        return 0;
    }

    private static int getTerrainColor(ClientLevel level, BlockState state, BlockPos pos, int surfaceY, int playerBlockY) {
        MapColor mapColor = state.getMapColor(level, pos);
        if (mapColor == MapColor.NONE)
            return 0;

        int argb = mapColor.calculateARGBColor(MapColor.Brightness.NORMAL);
        int red = (argb >> 16) & 0xFF;
        int green = (argb >> 8) & 0xFF;
        int blue = argb & 0xFF;
        float heightShade = Math.clamp(0.92f + (surfaceY - playerBlockY) * 0.018f, 0.68f, 1.18f);

        red = Math.clamp((int) (red * heightShade), 0, 255);
        green = Math.clamp((int) (green * heightShade), 0, 255);
        blue = Math.clamp((int) (blue * heightShade), 0, 255);

        int alpha;
        if (!state.getFluidState().isEmpty())
            alpha = 135;
        else if (state.canOcclude())
            alpha = 170;
        else
            alpha = 115;

        return red << 24 | green << 16 | blue << 8 | alpha;
    }

    private static boolean shouldHideTerrainBlock(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.BARRIER
                || block == Blocks.GLASS_PANE
                || block instanceof TransparentBlock
                || block instanceof StainedGlassPaneBlock;
    }

    private static void putRgba(ByteBuffer buffer, int rgba) {
        buffer.put((byte) ((rgba >> 24) & 0xFF));
        buffer.put((byte) ((rgba >> 16) & 0xFF));
        buffer.put((byte) ((rgba >> 8) & 0xFF));
        buffer.put((byte) (rgba & 0xFF));
    }

    public void reset() {
        terrainCenterBlockX = Integer.MIN_VALUE;
        terrainCenterBlockZ = Integer.MIN_VALUE;
        terrainPlayerBlockY = Integer.MIN_VALUE;
        terrainLastUpdateNanos = 0L;
        terrainDirty = true;
        terrainDataReady = false;
        terrainTextureReady = false;
        terrainBuildInProgress = false;
        terrainDirtyCount = 0;
        terrainDirtyCursor = 0;
        viewInitialized = false;
        viewX = 0.0;
        viewZ = 0.0;
        playerDots.clear();
        playerUuidBuffer.clear();
        terrainBuffer.clear();
    }

    private static int terrainTextureRangeBlocks() {
        return VISIBLE_RADIUS_BLOCKS + TEXTURE_MARGIN_BLOCKS;
    }

    private static int terrainResolution() {
        int range = terrainTextureRangeBlocks();
        return range * 2 + 1;
    }

    private static int terrainTextureBytes() {
        int resolution = terrainTextureResolution();
        return resolution * resolution * 4;
    }

    private static int terrainTextureResolution() {
        return terrainResolution() * TERRAIN_TEXTURE_SCALE;
    }

    private static class PlayerDotState {
        double x;
        double z;

        PlayerDotState(double x, double z) {
            this.x = x;
            this.z = z;
        }
    }
}
