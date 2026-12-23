package com.instrumentalist.krs.screen;

import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.hacks.features.render.Interface;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.nanovg.NanoVGManager;
import com.instrumentalist.krs.utils.render.NanoVGTheme;
import com.instrumentalist.krs.utils.world.ChunkUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import org.lwjgl.BufferUtils;
import org.lwjgl.nanovg.NanoVG;
import org.nvgu.NVGU;

import java.awt.Color;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;

public class MapScreen extends Screen {
    private static final float MARGIN = 24f;
    private static final float INSET = 6f;
    private static final float MAP_RADIUS = 14f;
    private static final float MAX_SCALE = 16f;
    private static final int TILE_BLOCKS = 128;
    private static final int TILE_CHUNKS = TILE_BLOCKS / 16;
    private static final int GRID = 32;
    private static final long SAMPLE_BUDGET_NANOS = 2_000_000L;
    private static final long REFRESH_NANOS = 5_000_000_000L;
    private static final Color BACKDROP = new Color(0, 0, 0, 64);
    private static final Color PLAYER_DOT = new Color(0, 255, 0, 230);
    private static final Color DIRECTION_LINE = new Color(255, 255, 0, 220);

    private final ClientLevel level;
    private final Tile[] tiles = new Tile[GRID * GRID];
    private final ByteBuffer uploadBuffer = BufferUtils.createByteBuffer(TILE_BLOCKS * TILE_BLOCKS * 4).order(ByteOrder.BIG_ENDIAN);
    private final BlockPos.MutableBlockPos samplePos = new BlockPos.MutableBlockPos();
    private final Consumer<NVGU> renderer = this::render;
    private double viewX;
    private double viewZ;
    private float scale = 3f;
    private boolean dragging;

    public MapScreen(ClientLevel level, double viewX, double viewZ) {
        super(Component.literal("World Map"));
        this.level = level;
        this.viewX = viewX;
        this.viewZ = viewZ;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context) {
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        if (Client.nanoVgManager != null)
            Client.nanoVgManager.load(renderer);
    }

    @Override
    public void tick() {
        if (minecraft.gui.screen() == this && minecraft.level != level)
            onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != Keys.MOUSE_BUTTON_LEFT)
            return super.mouseClicked(event, doubleClick);
        dragging = true;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (!dragging)
            return false;
        viewX -= NanoVGManager.toScaledMouseX(deltaX) / scale;
        viewZ -= NanoVGManager.toScaledMouseY(deltaY) / scale;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == Keys.MOUSE_BUTTON_LEFT)
            dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        float offsetX = NanoVGManager.toScaledMouseX(mouseX) - NanoVGManager.getScaledScreenWidth() / 2f;
        float offsetZ = NanoVGManager.toScaledMouseY(mouseY) - NanoVGManager.getScaledScreenHeight() / 2f;
        double anchorX = viewX + offsetX / scale;
        double anchorZ = viewZ + offsetZ / scale;
        scale = clampScale(scale * (float) Math.pow(1.2, vertical));
        viewX = anchorX - offsetX / scale;
        viewZ = anchorZ - offsetZ / scale;
        return true;
    }

    private static float clampScale(float scale) {
        float longestSide = Math.max(NanoVGManager.getScaledScreenWidth(), NanoVGManager.getScaledScreenHeight());
        float minScale = Math.max(1f, longestSide / ((GRID - 1) * TILE_BLOCKS));
        return Math.clamp(scale, minScale, Math.max(minScale, MAX_SCALE));
    }

    private void render(NVGU vg) {
        if (minecraft.player == null || minecraft.level != level)
            return;

        scale = clampScale(scale);
        float screenWidth = NanoVGManager.getScaledScreenWidth();
        float screenHeight = NanoVGManager.getScaledScreenHeight();
        float width = screenWidth - MARGIN * 2f;
        float height = screenHeight - MARGIN * 2f;
        float mapWidth = width - INSET * 2f;
        float mapHeight = height - INSET * 2f;
        if (mapWidth <= 0f || mapHeight <= 0f)
            return;

        int minX = (int) Math.floor(viewX - mapWidth / 2f / scale);
        int maxX = (int) Math.floor(viewX + mapWidth / 2f / scale);
        int minZ = (int) Math.floor(viewZ - mapHeight / 2f / scale);
        int maxZ = (int) Math.floor(viewZ + mapHeight / 2f / scale);
        sampleChunks(minX >> 4, maxX >> 4, minZ >> 4, maxZ >> 4);

        vg.rectangle(0f, 0f, screenWidth, screenHeight, BACKDROP);
        vg.beginEffectBatch();
        NanoVGTheme.renderPanelEffects(vg, MARGIN, MARGIN, width, height, NanoVGTheme.RADIUS_MENU, 1f);
        vg.flushEffectBatch();
        NanoVGTheme.renderPanel(vg, MARGIN, MARGIN, width, height, NanoVGTheme.RADIUS_MENU, 1f);
        vg.scissor(MARGIN + INSET, MARGIN + INSET, mapWidth, mapHeight, () -> {
            renderTiles(vg, minX, maxX, minZ, maxZ);
            renderPlayers(vg);
        });
    }

    private void renderTiles(NVGU vg, int minX, int maxX, int minZ, int maxZ) {
        for (int tileZ = Math.floorDiv(minZ, TILE_BLOCKS); tileZ <= Math.floorDiv(maxZ, TILE_BLOCKS); tileZ++) {
            for (int tileX = Math.floorDiv(minX, TILE_BLOCKS); tileX <= Math.floorDiv(maxX, TILE_BLOCKS); tileX++) {
                int slot = slot(tileX, tileZ);
                Tile tile = tiles[slot];
                if (tile == null || tile.x != tileX || tile.z != tileZ)
                    continue;

                String texture = "krs_map_" + slot;
                if (tile.dirty || !vg.hasTexture(texture)) {
                    uploadBuffer.asIntBuffer().put(tile.colors);
                    vg.createOrUpdateTextureRGBA(texture, TILE_BLOCKS, TILE_BLOCKS, uploadBuffer, NanoVG.NVG_IMAGE_NEAREST);
                    tile.dirty = false;
                }

                float left = snap(screenX((double) tileX * TILE_BLOCKS));
                float top = snap(screenY((double) tileZ * TILE_BLOCKS));
                float right = snap(screenX((tileX + 1.0) * TILE_BLOCKS));
                float bottom = snap(screenY((tileZ + 1.0) * TILE_BLOCKS));
                fillTile(vg, texture, left, top, right, bottom);
            }
        }
    }

    private static void fillTile(NVGU vg, String texture, float left, float top, float right, float bottom) {
        float mapLeft = MARGIN + INSET;
        float mapTop = MARGIN + INSET;
        float mapRight = NanoVGManager.getScaledScreenWidth() - mapLeft;
        float mapBottom = NanoVGManager.getScaledScreenHeight() - mapTop;
        float pathLeft = left < mapLeft + MAP_RADIUS ? mapLeft : left - MAP_RADIUS * 2f;
        float pathTop = top < mapTop + MAP_RADIUS ? mapTop : top - MAP_RADIUS * 2f;
        float pathRight = right > mapRight - MAP_RADIUS ? mapRight : right + MAP_RADIUS * 2f;
        float pathBottom = bottom > mapBottom - MAP_RADIUS ? mapBottom : bottom + MAP_RADIUS * 2f;
        vg.scissor(left, top, right - left, bottom - top, () -> vg.roundedRectangle(
                pathLeft, pathTop, pathRight - pathLeft, pathBottom - pathTop, MAP_RADIUS,
                vg.texture(texture, left, top, right - left, bottom - top)
        ));
    }

    private void renderPlayers(NVGU vg) {
        for (AbstractClientPlayer player : level.players()) {
            if (player != minecraft.player)
                vg.rectangle(screenX(player.getX()) - 2f, screenY(player.getZ()) - 2f, 4f, 4f, PLAYER_DOT);
        }

        float selfX = screenX(minecraft.player.getX());
        float selfY = screenY(minecraft.player.getZ());
        double yaw = Math.toRadians(minecraft.player.getYRot());
        vg.line(selfX, selfY, selfX - (float) Math.sin(yaw) * 16f, selfY + (float) Math.cos(yaw) * 16f, 1.5f, DIRECTION_LINE);
        vg.circle(selfX, selfY, 3f, NanoVGTheme.accent(240));
    }

    private void sampleChunks(int minX, int maxX, int minZ, int maxZ) {
        int radius = minecraft.options.getEffectiveRenderDistance() + 3;
        ChunkPos center = minecraft.player.chunkPosition();
        long now = System.nanoTime();
        for (int chunkZ = Math.max(minZ, center.z() - radius); chunkZ <= Math.min(maxZ, center.z() + radius); chunkZ++) {
            for (int chunkX = Math.max(minX, center.x() - radius); chunkX <= Math.min(maxX, center.x() + radius); chunkX++) {
                if (!level.getChunkSource().hasChunk(chunkX, chunkZ))
                    continue;

                Tile tile = tile(Math.floorDiv(chunkX, TILE_CHUNKS), Math.floorDiv(chunkZ, TILE_CHUNKS));
                int index = Math.floorMod(chunkZ, TILE_CHUNKS) * TILE_CHUNKS + Math.floorMod(chunkX, TILE_CHUNKS);
                if (tile.sampled[index] && now - tile.sampledNanos[index] < REFRESH_NANOS)
                    continue;

                sampleChunk(tile, chunkX << 4, chunkZ << 4);
                tile.sampled[index] = true;
                tile.sampledNanos[index] = now;
                if (System.nanoTime() - now >= SAMPLE_BUDGET_NANOS)
                    return;
            }
        }
    }

    private void sampleChunk(Tile tile, int startX, int startZ) {
        boolean hasCeiling = level.dimensionType().hasCeiling();
        boolean northLoaded = level.getChunkSource().hasChunk(startX >> 4, (startZ >> 4) - 1);
        for (int x = startX; x < startX + 16; x++) {
            int northY = northLoaded ? ChunkUtil.getSurfaceY(level, x, startZ - 1) : ChunkUtil.getSurfaceY(level, x, startZ);
            for (int z = startZ; z < startZ + 16; z++) {
                int surfaceY = ChunkUtil.getSurfaceY(level, x, z);
                int color = 0;
                if (surfaceY >= level.getMinY()) {
                    int referenceY = hasCeiling
                            ? minecraft.player.getBlockY()
                            : surfaceY - Math.clamp((surfaceY - northY) * 8, -14, 14);
                    color = Interface.getMinimapTerrainColor(level, samplePos.set(x, surfaceY, z), surfaceY, referenceY);
                    if (color != 0)
                        color |= 0xFF;
                }
                northY = surfaceY;

                int index = Math.floorMod(z, TILE_BLOCKS) * TILE_BLOCKS + Math.floorMod(x, TILE_BLOCKS);
                if (tile.colors[index] != color) {
                    tile.colors[index] = color;
                    tile.dirty = true;
                }
            }
        }
    }

    private Tile tile(int x, int z) {
        int slot = slot(x, z);
        Tile tile = tiles[slot];
        if (tile == null || tile.x != x || tile.z != z)
            tiles[slot] = tile = new Tile(x, z);
        return tile;
    }

    private static int slot(int x, int z) {
        return Math.floorMod(z, GRID) * GRID + Math.floorMod(x, GRID);
    }

    private float screenX(double x) {
        return NanoVGManager.getScaledScreenWidth() / 2f + (float) ((x - viewX) * scale);
    }

    private float screenY(double z) {
        return NanoVGManager.getScaledScreenHeight() / 2f + (float) ((z - viewZ) * scale);
    }

    private static float snap(float value) {
        float uiScale = NanoVGManager.getUiScale();
        return Math.round(value * uiScale) / uiScale;
    }

    private static final class Tile {
        final int x;
        final int z;
        final int[] colors = new int[TILE_BLOCKS * TILE_BLOCKS];
        final boolean[] sampled = new boolean[TILE_CHUNKS * TILE_CHUNKS];
        final long[] sampledNanos = new long[TILE_CHUNKS * TILE_CHUNKS];
        boolean dirty = true;

        Tile(int x, int z) {
            this.x = x;
            this.z = z;
        }
    }
}
