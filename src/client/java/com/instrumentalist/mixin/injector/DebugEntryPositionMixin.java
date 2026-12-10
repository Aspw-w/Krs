package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.math.TimerUtil;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugEntryPosition;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DebugEntryPosition.class)
public abstract class DebugEntryPositionMixin {
    @Inject(method = "display", at = @At("HEAD"), cancellable = true)
    private void freecamPositionHook(DebugScreenDisplayer displayer, Level serverOrClientLevel, LevelChunk clientChunk, LevelChunk serverChunk, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!ModuleManager.getModuleState(Freecam.class) || !Freecam.getCanFly() || minecraft.level == null)
            return;

        ci.cancel();
        Vec3 position = Freecam.getCamPos(TimerUtil.selfPartialTick(minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(true)));
        float yaw = Freecam.getCamYaw();
        float pitch = Freecam.getCamPitch();
        BlockPos blockPos = BlockPos.containing(position);
        ChunkPos chunkPos = ChunkPos.containing(blockPos);
        Direction direction = Direction.fromYRot(yaw);
        String faceString = switch (direction) {
            case NORTH -> "Towards negative Z";
            case SOUTH -> "Towards positive Z";
            case WEST -> "Towards negative X";
            case EAST -> "Towards positive X";
            default -> "Invalid";
        };
        LongSet chunks = serverOrClientLevel instanceof ServerLevel serverLevel ? serverLevel.getForceLoadedChunks() : LongSets.EMPTY_SET;
        displayer.addFactToGroup(
                DebugGroups.POSITION,
                "XYZ",
                fact -> fact.formattedValue("%.3f", position.x)
                        .text(" / ")
                        .formattedValue("%.5f", position.y)
                        .text(" / ")
                        .formattedValue("%.3f", position.z)
        );
        displayer.addFactToGroup(DebugGroups.POSITION, "Block", fact -> fact.value(blockPos.getX()).text(" ").value(blockPos.getY()).text(" ").value(blockPos.getZ()));
        displayer.addFactToGroup(
                DebugGroups.POSITION,
                "Chunk",
                fact -> fact.value(chunkPos.x())
                        .text(" ")
                        .value(SectionPos.blockToSectionCoord(blockPos.getY()))
                        .text(" ")
                        .value(chunkPos.z())
                        .text(" [")
                        .value(chunkPos.getRegionLocalX())
                        .text(" ")
                        .value(chunkPos.getRegionLocalZ())
                        .text(" in ")
                        .formattedValue("r.%d.%d.mca", chunkPos.getRegionX(), chunkPos.getRegionZ())
                        .text("]")
        );
        displayer.addFactToGroup(
                DebugGroups.POSITION,
                "Facing",
                fact -> fact.value(direction.toString())
                        .text(" (")
                        .value(faceString)
                        .text(") (")
                        .formattedValue("%.1f", Mth.wrapDegrees(yaw))
                        .text(" / ")
                        .formattedValue("%.1f", Mth.wrapDegrees(pitch))
                        .text(")")
        );
        displayer.addFactToGroup(DebugGroups.POSITION, "Dimension", fact -> fact.value(minecraft.level.dimension().identifier().toString()));
        if (!chunks.isEmpty())
            displayer.addFactToGroup(DebugGroups.POSITION, "Forced Chunks", fact -> fact.value(chunks.size()));
    }
}
