package com.instrumentalist.krs.hacks.features.world;

import com.instrumentalist.krs.events.features.TickEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import com.instrumentalist.krs.utils.input.Keys;

public class CaveFinder extends Module {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final ThreadLocal<BlockPos.MutableBlockPos> NEIGHBOUR_POS = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final LongOpenHashSet EMPTY = new LongOpenHashSet();
    private static final int CAVE_RADIUS = 32;
    private static final int MAX_CAVE_BLOCKS = 60000;
    private static final int RESCAN_DISTANCE = 4;
    private static volatile boolean active;
    private static volatile LongOpenHashSet ownCave = EMPTY;
    private static BlockPos scanOrigin;

    public CaveFinder() {
        super("Cave Finder", ModuleCategory.World, Keys.KEY_UNKNOWN, false, true);
    }

    @Override
    public void onEnable() {
        active = true;
        ownCave = EMPTY;
        scanOrigin = null;
        updateOwnCave(false);
        reloadChunks();
    }

    @Override
    public void onDisable() {
        active = false;
        ownCave = EMPTY;
        scanOrigin = null;
        reloadChunks();
    }

    @Override
    public void onTick(TickEvent event) {
        updateOwnCave(true);
    }

    public static boolean isActive() {
        return active;
    }

    public static Boolean shouldDrawFace(BlockAndTintGetter level, BlockState state, BlockPos pos, Direction face) {
        if (!active || level == null || state == null || pos == null || state.isAir())
            return null;

        if (!state.canOcclude())
            return isCaveSpace(level, pos) ? null : Boolean.FALSE;

        BlockPos.MutableBlockPos neighbourPos = NEIGHBOUR_POS.get();
        if (face != null)
            return isCaveSpace(level, neighbourPos.setWithOffset(pos, face)) ? null : Boolean.FALSE;

        for (Direction direction : DIRECTIONS) {
            if (isCaveSpace(level, neighbourPos.setWithOffset(pos, direction)))
                return null;
        }
        return Boolean.FALSE;
    }

    private static boolean isCaveSpace(BlockAndTintGetter level, BlockPos pos) {
        return !ownCave.contains(pos.asLong()) && isOpenCave(level, pos);
    }

    private static boolean isOpenCave(BlockAndTintGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.canOcclude())
            return false;

        return level.getBrightness(LightLayer.SKY, pos) == 0 || state.getFluidState().isEmpty() && isBelowSurface(pos);
    }

    private static boolean isBelowSurface(BlockPos pos) {
        ClientLevel world = mc.level;
        return world != null && pos.getY() < world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
    }

    private static void updateOwnCave(boolean markDirty) {
        ClientLevel level = mc.level;
        if (!active || level == null || mc.gameRenderer == null)
            return;

        BlockPos camera = BlockPos.containing(mc.gameRenderer.mainCamera().position());
        LongOpenHashSet current = ownCave;
        if (scanOrigin != null && camera.distManhattan(scanOrigin) < RESCAN_DISTANCE
                && (current.isEmpty() ? !isOpenCave(level, camera) : current.contains(camera.asLong())))
            return;
        scanOrigin = camera;

        LongOpenHashSet next = scanCave(level, camera);
        if (next.size() == current.size() && current.containsAll(next))
            return;

        ownCave = next;
        if (markDirty)
            markChanged(current, next);
    }

    private static LongOpenHashSet scanCave(ClientLevel level, BlockPos origin) {
        if (!isOpenCave(level, origin))
            return EMPTY;

        LongOpenHashSet visited = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        visited.add(origin.asLong());
        queue.enqueue(origin.asLong());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos neighbour = new BlockPos.MutableBlockPos();
        int radiusSqr = CAVE_RADIUS * CAVE_RADIUS;

        while (!queue.isEmpty() && visited.size() < MAX_CAVE_BLOCKS) {
            pos.set(queue.dequeueLong());
            for (Direction direction : DIRECTIONS) {
                neighbour.setWithOffset(pos, direction);
                long key = neighbour.asLong();
                if (visited.contains(key) || neighbour.distSqr(origin) > radiusSqr || level.isOutsideBuildHeight(neighbour))
                    continue;
                if (!isOpenCave(level, neighbour))
                    continue;
                visited.add(key);
                queue.enqueue(key);
            }
        }
        return visited;
    }

    private static void markChanged(LongOpenHashSet previous, LongOpenHashSet next) {
        LongOpenHashSet sections = new LongOpenHashSet();
        collectChangedSections(previous, next, sections);
        collectChangedSections(next, previous, sections);

        LongIterator iterator = sections.iterator();
        while (iterator.hasNext()) {
            long section = iterator.nextLong();
            mc.levelExtractor.setSectionDirty(SectionPos.x(section), SectionPos.y(section), SectionPos.z(section));
        }
    }

    private static void collectChangedSections(LongOpenHashSet from, LongOpenHashSet other, LongOpenHashSet sections) {
        LongIterator iterator = from.iterator();
        while (iterator.hasNext()) {
            long key = iterator.nextLong();
            if (other.contains(key))
                continue;
            int x = BlockPos.getX(key);
            int y = BlockPos.getY(key);
            int z = BlockPos.getZ(key);
            sections.add(SectionPos.asLong(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(y), SectionPos.blockToSectionCoord(z)));
            for (Direction direction : DIRECTIONS) {
                sections.add(SectionPos.asLong(
                        SectionPos.blockToSectionCoord(x + direction.getStepX()),
                        SectionPos.blockToSectionCoord(y + direction.getStepY()),
                        SectionPos.blockToSectionCoord(z + direction.getStepZ())));
            }
        }
    }

    private void reloadChunks() {
        if (mc.level != null)
            mc.levelExtractor.allChanged();
    }
}
