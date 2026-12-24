package com.instrumentalist.krs.hacks.features.render.hud;

import com.instrumentalist.krs.events.features.Render3DEvent;
import com.instrumentalist.krs.hacks.features.render.Interface;
import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.utils.entity.StreamConverter;
import com.instrumentalist.krs.utils.math.BehaviorUtils;
import com.instrumentalist.krs.utils.math.Interpolation;
import com.instrumentalist.krs.utils.math.Tuple;
import com.instrumentalist.krs.utils.nanovg.MaterialIcon;
import com.instrumentalist.krs.utils.nanovg.NVGFonts;
import com.instrumentalist.krs.utils.nanovg.NanoVGManager;
import com.instrumentalist.krs.utils.render.NanoVGTheme;
import com.instrumentalist.krs.utils.render.RenderColors;
import com.instrumentalist.krs.utils.render.RenderUtil;
import com.instrumentalist.krs.utils.value.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.nvgu.NVGU;
import org.nvgu.util.Alignment;

import java.io.InputStream;
import java.text.DecimalFormat;
import java.util.*;

/** Health panels anchored next to the current targets, drawn by the Interface module. */
public final class TargetHud implements IMinecraft {
    private static final ThreadLocal<DecimalFormat> ONE_DECIMAL_FORMAT = ThreadLocal.withInitial(() -> new DecimalFormat("0.0"));
    private static final int MAX_CLIP_REGIONS = 64;
    private static final float HEIGHT = 75f;
    private static final float FACE_SIZE = 56f;
    private static final float FACE_PAD = 10f;
    private static final float FACE_GAP = 8f;
    private static final Map<UUID, TargetState> hudStates = new HashMap<>();
    private static final List<Tuple<@Nullable Entity, UUID>> actualTargetEntitiesData = new ArrayList<>();
    private final List<TargetData> data = new ArrayList<>();
    private final List<RenderEntry> entryBuffer = new ArrayList<>(4);
    private final ArrayList<RenderEntry> frontToBackBuffer = new ArrayList<>(4);
    private final ArrayList<ClipRect> occluderBuffer = new ArrayList<>(4);
    private final ArrayList<RenderEntry> visibleEntryBuffer = new ArrayList<>(4);
    private final List<Entity> targetBuffer = new ArrayList<>(4);
    private final Set<UUID> targetUuidBuffer = new HashSet<>();
    private long lastRenderNanos;

    public boolean isEmpty() {
        return data.isEmpty() && hudStates.isEmpty();
    }

    public void skipFrame() {
        entryBuffer.clear();
        lastRenderNanos = 0L;
    }

    public void reset() {
        data.clear();
        entryBuffer.clear();
        frontToBackBuffer.clear();
        occluderBuffer.clear();
        visibleEntryBuffer.clear();
        clearTracking();
    }

    public void update(Render3DEvent event, boolean enabled) {
        if (mc.player == null || mc.level == null || !enabled) {
            data.clear();
            clearTracking();
            return;
        }
        if (!RenderUtil.shouldRenderWorldHudOverlays()) {
            data.clear();
            return;
        }

        float partialTicks = event.partialTicks;
        data.clear();

        BehaviorUtils.fillTargetList(targetBuffer);

        if (!targetBuffer.isEmpty()) {
            int existingSize = actualTargetEntitiesData.size();
            targetUuidBuffer.clear();
            for (int i = 0; i < existingSize; i++) {
                targetUuidBuffer.add(actualTargetEntitiesData.get(i).getSecond());
            }
            for (int i = 0, n = targetBuffer.size(); i < n; i++) {
                Entity target = targetBuffer.get(i);
                UUID uuid = target.getUUID();
                if (!targetUuidBuffer.contains(uuid)) {
                    actualTargetEntitiesData.add(new Tuple<>(target, uuid));
                }
            }
        }

        if (actualTargetEntitiesData.isEmpty()) return;

        Vec3 cameraPos = mc.gameRenderer.mainCamera().position();
        Vec3 forward = mc.player.getViewVector(event.selfPartialTicks);
        Vec3 right = forward.cross(new Vec3(0, 1, 0)).normalize().scale(0.7);

        for (int i = 0; i < actualTargetEntitiesData.size();) {
            Tuple<Entity, UUID> pair = actualTargetEntitiesData.get(i);
            Entity entity = pair.getFirst();
            UUID targetId = pair.getSecond();
            Vec3 lerpedPos = RenderUtil.INSTANCE.getLerpedPos(entity, partialTicks).add(right);
            Vec3 targetHudWorldPos = new Vec3(lerpedPos.x, lerpedPos.y + entity.getBbHeight(), lerpedPos.z);
            Vec3 screenPos = RenderUtil.INSTANCE.isEntityInCameraFrustum(entity, partialTicks)
                    ? RenderUtil.INSTANCE.worldToScreen(targetHudWorldPos)
                    : null;
            if (screenPos != null) {
                float hudX = NanoVGManager.fromFramebufferX(screenPos.x);
                float hudY = NanoVGManager.fromFramebufferY(screenPos.y);
                double depthSquared = targetHudWorldPos.distanceToSqr(cameraPos);
                data.add(new TargetData(targetId, entity, hudX, hudY, depthSquared));
                TargetState positionState = hudStates.get(targetId);
                if (positionState != null) {
                    positionState.hasLastPosition = true;
                    positionState.lastHudX = hudX;
                    positionState.lastHudY = hudY;
                    positionState.lastDepthSquared = depthSquared;
                }
            } else {
                boolean activeTarget = BehaviorUtils.isTarget(entity);
                if (activeTarget) {
                    i++;
                    continue;
                }

                TargetState fadingState = hudStates.get(targetId);
                if (fadingState != null && fadingState.hasLastPosition && fadingState.alpha >= 0.1f) {
                    data.add(new TargetData(targetId, entity, fadingState.lastHudX, fadingState.lastHudY, fadingState.lastDepthSquared));
                    i++;
                    continue;
                }

                actualTargetEntitiesData.remove(i);
                TargetState removedState = hudStates.remove(targetId);
                if (removedState != null)
                    removedState.resetPlayerTexture();
                continue;
            }
            i++;
        }
    }

    public void render(NVGU vg) {
        long now = System.nanoTime();
        long deltaNanos = lastRenderNanos == 0L || now - lastRenderNanos > 100_000_000L
                ? 16_666_667L : now - lastRenderNanos;
        lastRenderNanos = now;
        float deltaSpeed = Math.min(0.16f * (Math.clamp(deltaNanos / 1_000_000L, 1L, 100L) / 16f), 1f);

        entryBuffer.clear();
        for (int i = 0, n = data.size(); i < n; i++) {
            TargetData hudData = data.get(i);
            RenderEntry entry = prepare(hudData.id, hudData.entity, deltaSpeed, hudData.hudX, hudData.hudY, hudData.depthSquared);
            if (entry != null)
                entryBuffer.add(entry);
        }
        if (entryBuffer.isEmpty())
            return;

        List<RenderEntry> visibleEntries = buildVisibleEntries(entryBuffer);
        vg.beginEffectBatch();
        for (RenderEntry entry : visibleEntries)
            drawEffects(vg, entry);
        vg.flushEffectBatch();
        for (RenderEntry entry : visibleEntries)
            renderVisibleRegions(vg, entry, () -> drawBody(vg, entry));
    }

    private static RenderEntry prepare(UUID id, @Nullable Entity entity, float deltaSpeed, float hudX, float hudY, double depthSquared) {
        TargetState state = hudStates.computeIfAbsent(id, k -> new TargetState());

        if (entity != null) {
            if (state.lastTargetEntity != entity) {
                state.resetPlayerTexture();
                state.lastTargetEntity = entity;
            }
        }

        boolean activeTarget = BehaviorUtils.isTarget(entity);
        float animationDelta = Float.isFinite(deltaSpeed) ? Math.clamp(deltaSpeed, 0.01f, 1.0f) : 1.0f;
        float targetAlpha = activeTarget ? 1.0f : 0.0f;
        state.alpha = Math.clamp(
                Interpolation.INSTANCE.lerp(state.alpha, targetAlpha, animationDelta),
                0.0f,
                1.0f
        );

        if (!activeTarget && state.alpha < 0.1f) {
            state.previousHealthRatio = 0.5f;
            state.previousRegenRatio = 0.5f;
            state.previousTargetWidth = 0f;
            Iterator<Tuple<Entity, UUID>> iterator = actualTargetEntitiesData.iterator();
            while (iterator.hasNext()) {
                Tuple<Entity, UUID> pair = iterator.next();
                if (pair.getSecond().equals(id)) {
                    state.lastTargetEntity = null;
                    iterator.remove();
                }
            }
            state.resetPlayerTexture();
            hudStates.remove(id, state);
            return null;
        }

        if (state.lastTargetEntity == null) return null;

        if (state.lastTargetEntity instanceof Player player)
            requestPlayerTexture(state, player);

        String entityName = state.lastTargetEntity instanceof Player || state.lastTargetEntity.hasCustomName() ? state.lastTargetEntity.getName().getString() : StreamConverter.formatNameByPath(BuiltInRegistries.ENTITY_TYPE.getKey(state.lastTargetEntity.getType()).getPath());

        float health = state.lastTargetEntity instanceof LivingEntity ? ((LivingEntity) state.lastTargetEntity).getHealth() : -1;
        float maxHealth = state.lastTargetEntity instanceof LivingEntity ? ((LivingEntity) state.lastTargetEntity).getMaxHealth() : 1;
        float timeUntilRegen = state.lastTargetEntity instanceof LivingEntity ? ((LivingEntity) state.lastTargetEntity).hurtTime * 2 : 1;
        if (!Float.isFinite(health))
            health = 0f;
        if (!Float.isFinite(maxHealth) || maxHealth <= 0f)
            maxHealth = 1f;
        DecimalFormat formatter = ONE_DECIMAL_FORMAT.get();
        String healthPctStr = formatter.format((health / maxHealth) * 100) + "%";
        String regenPctStr = formatter.format((timeUntilRegen / 20f) * 100) + "%";

        float width = NVGFonts.INTER_SEMIBOLD.getWidth(entityName, 16f);
        float textWidth = Math.max(NVGFonts.INTER.getWidth(healthPctStr, 14f), NVGFonts.INTER.getWidth(regenPctStr, 14f));

        float barHeight = 10f;
        float healthBarX = hudX + 10f;
        float healthBarY = hudY + 35f;
        float regenBarY = healthBarY + barHeight + 5f;
        float healthRatioTarget = Math.max(0, Math.min(health / maxHealth, 1));
        float regenRatioTarget = Math.max(0, Math.min(timeUntilRegen / 20f, 1));
        float widthTarget = (entity != null) ? width : 0f;
        state.previousTargetWidth = Interpolation.INSTANCE.lerp(state.previousTargetWidth, widthTarget, animationDelta);
        state.previousHealthRatio = Interpolation.INSTANCE.lerp(state.previousHealthRatio, healthRatioTarget, animationDelta);
        state.previousRegenRatio = Interpolation.INSTANCE.lerp(state.previousRegenRatio, regenRatioTarget, animationDelta);
        float textX = healthBarX + state.previousTargetWidth + 5f;

        int alphaValue = Math.min(255, (int) (state.alpha * 250));
        int barAlpha = Math.min(255, (int) (state.alpha * 220));

        float iconFix = state.cachedPlayerTexture != null || state.playerTextureReady
                ? FACE_PAD + FACE_SIZE + FACE_GAP - 10f
                : 0f;
        float hudWidth = state.previousTargetWidth + textWidth + 40f + iconFix;

        return new RenderEntry(
                state,
                state.lastTargetEntity,
                hudX,
                hudY,
                hudWidth,
                iconFix,
                healthBarX,
                healthBarY,
                regenBarY,
                barHeight,
                textX,
                entityName,
                healthPctStr,
                regenPctStr,
                alphaValue,
                barAlpha,
                depthSquared
        );
    }

    private List<RenderEntry> buildVisibleEntries(List<RenderEntry> entries) {
        List<RenderEntry> frontToBack = frontToBackBuffer;
        frontToBack.clear();
        frontToBack.addAll(entries);
        frontToBack.sort(Comparator.comparingDouble(entry -> entry.depthSquared));

        List<ClipRect> occluders = occluderBuffer;
        List<RenderEntry> visibleEntries = visibleEntryBuffer;
        occluders.clear();
        visibleEntries.clear();

        for (RenderEntry entry : frontToBack) {
            List<ClipRect> visibleRects = subtractOccluders(entry.bounds(), occluders);
            if (!visibleRects.isEmpty()) {
                entry.visibleRects = visibleRects;
                visibleEntries.add(entry);
            }

            occluders.add(entry.bounds());
        }

        Collections.reverse(visibleEntries);
        return visibleEntries;
    }

    private static List<ClipRect> subtractOccluders(ClipRect source, List<ClipRect> occluders) {
        List<ClipRect> visibleRects = List.of(source);

        for (ClipRect occluder : occluders) {
            if (visibleRects.isEmpty())
                break;

            List<ClipRect> nextRects = new ArrayList<>(Math.min(MAX_CLIP_REGIONS, visibleRects.size() * 4));
            for (ClipRect rect : visibleRects) {
                subtractRect(rect, occluder, nextRects);
            }
            visibleRects = nextRects;
        }

        return visibleRects;
    }

    private static void subtractRect(ClipRect source, ClipRect occluder, List<ClipRect> output) {
        float left = Math.max(source.x, occluder.x);
        float top = Math.max(source.y, occluder.y);
        float right = Math.min(source.right(), occluder.right());
        float bottom = Math.min(source.bottom(), occluder.bottom());

        if (left >= right || top >= bottom) {
            output.add(source);
            return;
        }

        addClipRect(output, source.x, source.y, source.width, top - source.y);
        addClipRect(output, source.x, bottom, source.width, source.bottom() - bottom);
        addClipRect(output, source.x, top, left - source.x, bottom - top);
        addClipRect(output, right, top, source.right() - right, bottom - top);
    }

    private static void addClipRect(List<ClipRect> output, float x, float y, float width, float height) {
        if (output.size() < MAX_CLIP_REGIONS && width > 0.5f && height > 0.5f) {
            output.add(new ClipRect(x, y, width, height));
        }
    }

    private static void renderVisibleRegions(NVGU vg, RenderEntry entry, Runnable render) {
        for (ClipRect rect : entry.visibleRects) {
            vg.pushScissor(rect.x, rect.y, rect.width, rect.height);
            try {
                render.run();
            } finally {
                vg.popScissor();
            }
        }
    }

    private static void drawEffects(NVGU vg, RenderEntry entry) {
        NanoVGTheme.renderPanelEffects(
                vg,
                entry.hudX, entry.hudY, entry.hudWidth, HEIGHT,
                16f,
                entry.state.alpha
        );
    }

    private static void drawBody(NVGU vg, RenderEntry entry) {
        TargetState state = entry.state;

        NanoVGTheme.renderPanel(
                vg,
                entry.hudX, entry.hudY, entry.hudWidth, HEIGHT,
                16f,
                state.alpha
        );

        if (entry.targetEntity instanceof Player) {
            String identifier = entry.targetEntity.getStringUUID().toLowerCase(Locale.ROOT);
            InputStream playerTexture = state.cachedPlayerTexture;
            if (playerTexture != null) {
                state.cachedPlayerTexture = null;
                try {
                    vg.createTexture(identifier, playerTexture);
                    state.playerTextureReady = vg.hasTexture(identifier);
                    state.playerTextureFailed = !state.playerTextureReady;
                } catch (RuntimeException ignored) {
                    state.playerTextureReady = false;
                    state.playerTextureFailed = true;
                } finally {
                    closeInputStream(playerTexture);
                }
            }

            if (state.playerTextureReady && vg.hasTexture(identifier)) {
                float faceSize = state.alpha * FACE_SIZE;
                float faceX = entry.hudX + FACE_PAD + (FACE_SIZE - faceSize) / 2f;
                float faceY = entry.hudY + (HEIGHT - faceSize) / 2f;
                vg.texturedRoundedRectangle(faceX, faceY, faceSize, faceSize, 120f - (state.alpha * 115f), identifier);
            } else if (state.playerTextureReady) {
                state.playerTextureReady = false;
                state.playerTextureFailed = false;
            }
        }

        NVGFonts.INTER_SEMIBOLD.drawText(entry.entityName, entry.hudX + 10f + entry.iconFix, entry.hudY + 10f, 16f, RenderColors.alphaColor(255, 255, 255, entry.alphaValue), Alignment.LEFT_TOP, true);

        vg.roundedRectangle(entry.healthBarX + entry.iconFix, entry.healthBarY, state.previousTargetWidth, entry.barHeight, 5f, RenderColors.alphaColor(50, 50, 50, entry.alphaValue));
        if (state.previousHealthRatio >= 0.01f)
            vg.roundedRectangle(entry.healthBarX + entry.iconFix, entry.healthBarY, state.previousTargetWidth * state.previousHealthRatio, entry.barHeight, 5f, RenderColors.alphaColor(255, 50, 50, entry.barAlpha));
        NVGFonts.ICON.drawText(MaterialIcon.HEART, entry.textX - 0.5f + entry.iconFix, entry.healthBarY - 3f, 14f, RenderColors.alphaColor(255, 100, 100, entry.barAlpha), Alignment.LEFT_TOP, true);
        NVGFonts.INTER.drawText(entry.healthPctStr, entry.textX + 2f + NVGFonts.ICON.getWidth(MaterialIcon.HEART, 14f) + entry.iconFix, entry.healthBarY - 2f, 14f, RenderColors.alphaColor(255, 100, 100, entry.barAlpha), Alignment.LEFT_TOP, true);

        vg.roundedRectangle(entry.healthBarX + entry.iconFix, entry.regenBarY, state.previousTargetWidth, entry.barHeight, 5f, RenderColors.alphaColor(50, 50, 50, entry.alphaValue));
        if (state.previousRegenRatio >= 0.01f)
            vg.roundedRectangle(entry.healthBarX + entry.iconFix, entry.regenBarY, state.previousTargetWidth * state.previousRegenRatio, entry.barHeight, 5f, RenderColors.alphaColor(255, 254, 59, entry.barAlpha));
        NVGFonts.ICON.drawText(MaterialIcon.BROKEN_HEART, entry.textX - 0.5f + entry.iconFix, entry.regenBarY - 3f, 14f, RenderColors.alphaColor(255, 254, 59, entry.barAlpha), Alignment.LEFT_TOP, true);
        NVGFonts.INTER.drawText(entry.regenPctStr, entry.textX + 2f + entry.iconFix + NVGFonts.ICON.getWidth(MaterialIcon.BROKEN_HEART, 14f), entry.regenBarY - 2f, 14f, RenderColors.alphaColor(255, 254, 59, entry.barAlpha), Alignment.LEFT_TOP, true);
    }

    private static void requestPlayerTexture(TargetState state, Player player) {
        String identifier = player.getStringUUID().toLowerCase(Locale.ROOT);
        NVGU vg = NVGU.INSTANCE;
        if (vg != null && vg.isCreated() && vg.hasTexture(identifier)) {
            state.playerTextureReady = true;
            state.playerTextureFailed = false;
            return;
        }

        if (state.playerTextureReady)
            state.playerTextureReady = false;
        if (state.playerTextureRequestPending || state.playerTextureFailed || state.cachedPlayerTexture != null)
            return;

        state.playerTextureRequestPending = true;
        long requestGeneration = ++state.playerTextureRequestGeneration;
        Entity requestedEntity = state.lastTargetEntity;
        StreamConverter.getPlayerFaceAsInputStream(player, inputStream -> {
            if (state.playerTextureRequestGeneration != requestGeneration || state.lastTargetEntity != requestedEntity) {
                closeInputStream(inputStream);
                return;
            }

            state.playerTextureRequestPending = false;
            if (inputStream == null) {
                state.playerTextureFailed = true;
                return;
            }
            state.cachedPlayerTexture = inputStream;
        });
    }

    private static void closeInputStream(InputStream inputStream) {
        if (inputStream == null)
            return;

        try {
            inputStream.close();
        } catch (java.io.IOException ignored) {
        }
    }

    private static void clearTracking() {
        for (TargetState state : hudStates.values())
            state.resetPlayerTexture();
        hudStates.clear();
        actualTargetEntitiesData.clear();
    }

    private static class TargetState {
        Entity lastTargetEntity;
        InputStream cachedPlayerTexture;
        boolean playerTextureRequestPending;
        boolean playerTextureReady;
        boolean playerTextureFailed;
        long playerTextureRequestGeneration;
        float alpha = 0f;
        float previousHealthRatio = 0.5f;
        float previousRegenRatio = 0.5f;
        float previousTargetWidth = 0f;
        boolean hasLastPosition;
        float lastHudX;
        float lastHudY;
        double lastDepthSquared;

        void resetPlayerTexture() {
            playerTextureRequestGeneration++;
            playerTextureRequestPending = false;
            playerTextureReady = false;
            playerTextureFailed = false;
            closeInputStream(cachedPlayerTexture);
            cachedPlayerTexture = null;
        }
    }

    private static class TargetData {
        final UUID id;
        @Nullable
        final Entity entity;
        final float hudX;
        final float hudY;
        final double depthSquared;

        TargetData(UUID id, @Nullable Entity entity, float hudX, float hudY, double depthSquared) {
            this.id = id;
            this.entity = entity;
            this.hudX = hudX;
            this.hudY = hudY;
            this.depthSquared = depthSquared;
        }
    }

    private static class ClipRect {
        final float x;
        final float y;
        final float width;
        final float height;

        ClipRect(float x, float y, float width, float height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        float right() {
            return x + width;
        }

        float bottom() {
            return y + height;
        }
    }

    private static class RenderEntry {
        final TargetState state;
        final Entity targetEntity;
        final float hudX;
        final float hudY;
        final float hudWidth;
        final float iconFix;
        final float healthBarX;
        final float healthBarY;
        final float regenBarY;
        final float barHeight;
        final float textX;
        final String entityName;
        final String healthPctStr;
        final String regenPctStr;
        final int alphaValue;
        final int barAlpha;
        final double depthSquared;
        final ClipRect bounds;
        List<ClipRect> visibleRects = List.of();

        RenderEntry(TargetState state, Entity targetEntity, float hudX, float hudY, float hudWidth,
                             float iconFix, float healthBarX, float healthBarY, float regenBarY, float barHeight,
                             float textX, String entityName, String healthPctStr, String regenPctStr,
                             int alphaValue, int barAlpha, double depthSquared) {
            this.state = state;
            this.targetEntity = targetEntity;
            this.hudX = hudX;
            this.hudY = hudY;
            this.hudWidth = hudWidth;
            this.iconFix = iconFix;
            this.healthBarX = healthBarX;
            this.healthBarY = healthBarY;
            this.regenBarY = regenBarY;
            this.barHeight = barHeight;
            this.textX = textX;
            this.entityName = entityName;
            this.healthPctStr = healthPctStr;
            this.regenPctStr = regenPctStr;
            this.alphaValue = alphaValue;
            this.barAlpha = barAlpha;
            this.depthSquared = depthSquared;
            this.bounds = new ClipRect(hudX, hudY, hudWidth, HEIGHT);
        }

        ClipRect bounds() {
            return bounds;
        }
    }
}
