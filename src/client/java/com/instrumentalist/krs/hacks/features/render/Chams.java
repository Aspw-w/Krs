package com.instrumentalist.krs.hacks.features.render;

import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.dev.DevFeatures;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.value.BooleanValue;
import com.instrumentalist.mixin.oringo.IEntityRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;

public class Chams extends Module {

    @Setting
    private static final BooleanValue onlyPlayers = new BooleanValue("Only Players", true);

    @Setting
    private static final BooleanValue local = new BooleanValue("Local", true);

    @Setting
    private static final BooleanValue chests = new BooleanValue("Chests", true);

    private static final double NEAREST_DISTANCE = 0.1;
    private static final double CHEST_VIEW_DISTANCE = 64.0;
    private static final LongOpenHashSet EXTRACTED_CHESTS = new LongOpenHashSet();
    private static final double LAYER_MARGIN = 1.01;
    private static final Comparator<Layer> LAYER_ORDER = Comparator.comparingDouble(layer -> layer.front);
    private static final ArrayList<Layer> LAYERS = new ArrayList<>();
    private static final IdentityHashMap<Object, Float> SCALES = new IdentityHashMap<>();
    private static final Matrix4f LEVEL_BOB = new Matrix4f();
    private static final Matrix4f VIEW = new Matrix4f();
    private static final Matrix4f VIEW_INVERSE = new Matrix4f();
    private static final Matrix4f TRANSFORM = new Matrix4f();

    public Chams() {
        super("Chams", ModuleCategory.Render, Keys.KEY_UNKNOWN, false, false);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }

    public static void setLevelBob(Matrix4fc bob) {
        LEVEL_BOB.set(bob);
    }

    public static void resetLevelBob() {
        LEVEL_BOB.identity();
    }

    public static boolean isVisibleThroughWalls(Entity entity, Frustum frustum, double camX, double camY, double camZ, float partialTicks) {
        return ModuleManager.getModuleState(Chams.class)
                && isTarget(entity)
                && !DevFeatures.shouldHideEntity(entity)
                && entity.shouldRender(camX, camY, camZ)
                && frustum.isVisible(entity.getInterpolatedBoundingBox(partialTicks).inflate(0.5));
    }

    public static void extractHiddenChests(ClientLevel level, BlockEntityRenderDispatcher dispatcher, Vec3 camera, Frustum frustum, float partialTicks, LevelRenderState output) {
        if (!ModuleManager.getModuleState(Chams.class) || !chests.get())
            return;

        EXTRACTED_CHESTS.clear();
        for (BlockEntityRenderState state : output.blockEntityRenderStates) {
            if (state instanceof ChestRenderState)
                EXTRACTED_CHESTS.add(state.blockPos.asLong());
        }

        int minX = SectionPos.blockToSectionCoord(camera.x - CHEST_VIEW_DISTANCE);
        int maxX = SectionPos.blockToSectionCoord(camera.x + CHEST_VIEW_DISTANCE);
        int minZ = SectionPos.blockToSectionCoord(camera.z - CHEST_VIEW_DISTANCE);
        int maxZ = SectionPos.blockToSectionCoord(camera.z + CHEST_VIEW_DISTANCE);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!level.hasChunk(x, z))
                    continue;

                for (BlockEntity blockEntity : level.getChunk(x, z).getBlockEntities().values()) {
                    if (!(blockEntity instanceof ChestBlockEntity)
                            || EXTRACTED_CHESTS.contains(blockEntity.getBlockPos().asLong())
                            || !frustum.isVisible(new AABB(blockEntity.getBlockPos()).inflate(1.0)))
                        continue;

                    BlockEntityRenderState state = dispatcher.tryExtractRenderState(blockEntity, partialTicks, null, false);
                    if (state != null)
                        output.blockEntityRenderStates.add(state);
                }
            }
        }
    }

    public static void prepareFrame(LevelRenderState levelState) {
        SCALES.clear();
        if (!ModuleManager.getModuleState(Chams.class))
            return;

        Vec3 camera = levelState.cameraRenderState.pos;
        int count = 0;

        for (EntityRenderState state : levelState.entityRenderStates) {
            Entity entity = ((IEntityRenderState) state).client$getEntity();
            if (entity == null || !isTarget(entity))
                continue;

            double radius = Math.max(entity.getBbWidth(), entity.getBbHeight()) * 0.5;
            count = addLayer(count, state, state.x - camera.x, state.y + entity.getBbHeight() * 0.5 - camera.y, state.z - camera.z, radius);
        }

        if (chests.get()) {
            for (BlockEntityRenderState state : levelState.blockEntityRenderStates) {
                if (!(state instanceof ChestRenderState chest) || chest.material == ChestRenderState.ChestMaterialType.ENDER_CHEST)
                    continue;

                BlockPos pos = state.blockPos;
                double radius = chest.type == ChestType.SINGLE ? 0.87 : 1.23;
                count = addLayer(count, state, pos.getX() + 0.5 - camera.x, pos.getY() + 0.5 - camera.y, pos.getZ() + 0.5 - camera.z, radius);
            }
        }

        if (count == 0)
            return;

        LAYERS.subList(0, count).sort(LAYER_ORDER);
        double front = NEAREST_DISTANCE;
        for (int i = 0; i < count; i++) {
            Layer layer = LAYERS.get(i);
            double scale = Math.min(1.0, front / layer.front);
            SCALES.put(layer.state, (float) scale);
            front = Math.max(front, layer.back * scale * LAYER_MARGIN);
            layer.state = null;
        }
    }

    public static float depthScale(Object state) {
        Float scale = SCALES.get(state);
        return scale == null ? 1.0f : scale;
    }

    private static int addLayer(int index, Object state, double x, double y, double z, double radius) {
        double distance = Math.sqrt(x * x + y * y + z * z);
        while (LAYERS.size() <= index)
            LAYERS.add(new Layer());
        Layer layer = LAYERS.get(index);
        layer.state = state;
        layer.front = Math.max(distance - radius, NEAREST_DISTANCE);
        layer.back = distance + radius;
        return index + 1;
    }

    public static void pushDepthScale(PoseStack poseStack, Matrix4fc viewRotation, float scale) {
        VIEW.set(LEVEL_BOB).mul(viewRotation);
        VIEW.invert(VIEW_INVERSE);
        TRANSFORM.set(VIEW_INVERSE).scale(scale).mul(VIEW);
        poseStack.pushPose();
        poseStack.last().pose().mulLocal(TRANSFORM);
    }

    private static boolean isTarget(Entity entity) {
        if (!(entity instanceof LivingEntity) || entity instanceof ArmorStand)
            return false;

        if (onlyPlayers.get() && !(entity instanceof Player))
            return false;

        return local.get() || !(entity instanceof LocalPlayer);
    }

    private static final class Layer {
        private Object state;
        private double front;
        private double back;
    }
}
