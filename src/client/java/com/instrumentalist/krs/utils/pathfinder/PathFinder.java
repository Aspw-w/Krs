package com.instrumentalist.krs.utils.pathfinder;

import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.events.guards.BlockEventCollisionGuard;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.BarrierBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TintedGlassBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

public class PathFinder implements IMinecraft {
    private final Vec3 startVec3Path;
    private final Vec3 endVec3Path;
    private final Vec3 startExact;
    private final Vec3 endExact;
    private static final CompareHub COMPARE_HUB = new CompareHub();
    private static final byte NOT_PASSABLE = 1;
    private static final byte PASSABLE = 2;
    private static final Long2ByteOpenHashMap passableCache = new Long2ByteOpenHashMap();
    private static final Long2ObjectOpenHashMap<AABB[]> collisionCache = new Long2ObjectOpenHashMap<>();
    private static final Long2DoubleOpenHashMap standingCache = new Long2DoubleOpenHashMap();
    private static final AABB[] NO_BOXES = new AABB[0];
    private static Object cacheLevel;
    private static Object cachePlayer;
    private static long cacheTick = Long.MIN_VALUE;
    private final ArrayList<PathHub> pathHubs = new ArrayList<>();
    private final ArrayList<PathHub> expansionBatch = new ArrayList<>(4);
    private final PriorityQueue<PathHub> workingPathHubList = new PriorityQueue<>(COMPARE_HUB);
    private final Long2ObjectOpenHashMap<PathHub> pathHubByLocation = new Long2ObjectOpenHashMap<>();
    private ArrayList<Vec3> path = new ArrayList<>();
    private long nextSequence;
    private boolean targetStandable;

    public PathFinder(final Vec3 startVec3Path, final Vec3 endVec3Path) {
        this.startVec3Path = floorVec3d(startVec3Path);
        this.endVec3Path = floorVec3d(endVec3Path);
        this.startExact = startVec3Path;
        this.endExact = endVec3Path;
    }

    private Vec3 floorVec3d(Vec3 vec) {
        return new Vec3(Math.floor(vec.x), Math.floor(vec.y), Math.floor(vec.z));
    }

    public static boolean isValid(final Vec3 loc, final boolean checkGround) {
        return isValid((int) loc.x, (int) loc.y, (int) loc.z, checkGround);
    }

    public static boolean isValid(final int x, final int y, final int z, final boolean checkGround) {
        if (mc.level == null) return false;

        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, y, z);
        if (isNotPassable(pos) || isNotPassable(pos.setY(y + 1)))
            return false;

        pos.setY(y - 1);
        return (!checkGround || isNotPassable(pos)) && canWalkOn(pos);
    }

    private static boolean useCache() {
        if (mc.level == null || mc.player == null || !mc.isSameThread())
            return false;

        final long tick = mc.player.tickCount;
        if (cacheLevel != mc.level || cachePlayer != mc.player || cacheTick != tick) {
            passableCache.clear();
            collisionCache.clear();
            standingCache.clear();
            cacheLevel = mc.level;
            cachePlayer = mc.player;
            cacheTick = tick;
        }
        return true;
    }

    public static boolean isNotPassable(final BlockPos block) {
        if (mc.level == null) return true;
        if (!useCache())
            return computeNotPassable(block);

        long key = block.asLong();
        byte cached = passableCache.get(key);
        if (cached != 0)
            return cached == NOT_PASSABLE;

        boolean notPassable = computeNotPassable(block);
        passableCache.put(key, notPassable ? NOT_PASSABLE : PASSABLE);
        return notPassable;
    }

    public static AABB[] collisionBoxes(final int x, final int y, final int z) {
        if (mc.level == null) return NO_BOXES;
        if (!useCache())
            return computeCollisionBoxes(x, y, z);

        final long key = BlockPos.asLong(x, y, z);
        AABB[] cached = collisionCache.get(key);
        if (cached == null) {
            cached = computeCollisionBoxes(x, y, z);
            collisionCache.put(key, cached);
        }
        return cached;
    }

    private static AABB[] computeCollisionBoxes(final int x, final int y, final int z) {
        if (!mc.level.hasChunk(x >> 4, z >> 4))
            return new AABB[]{new AABB(x, y, z, x + 1.0, y + 1.0, z + 1.0)};

        final BlockPos pos = new BlockPos(x, y, z);
        final BlockState state = mc.level.getBlockState(pos);
        if (state.isAir())
            return NO_BOXES;

        final Block block = state.getBlock();
        if (block instanceof WebBlock || block instanceof EndPortalBlock
                || block instanceof CactusBlock || block instanceof MovingPistonBlock
                || block instanceof SweetBerryBushBlock || block instanceof PowderSnowBlock)
            return new AABB[]{new AABB(x, y, z, x + 1.0, y + 1.0, z + 1.0)};

        final CollisionContext context = mc.player == null ? CollisionContext.empty() : CollisionContext.of(mc.player);
        final VoxelShape shape = BlockEventCollisionGuard.getOriginalCollisionShape(state, mc.level, pos, context);
        if (shape.isEmpty())
            return NO_BOXES;

        final List<AABB> boxes = shape.toAabbs();
        final AABB[] result = new AABB[boxes.size()];
        for (int i = 0; i < result.length; i++)
            result[i] = boxes.get(i).move(x, y, z);
        return result;
    }

    public static boolean collides(final AABB box) {
        final int minX = Mth.floor(box.minX);
        final int maxX = Mth.floor(box.maxX);
        final int minY = Mth.floor(box.minY) - 1;
        final int maxY = Mth.floor(box.maxY);
        final int minZ = Mth.floor(box.minZ);
        final int maxZ = Mth.floor(box.maxZ);

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    for (AABB solid : collisionBoxes(x, y, z)) {
                        if (solid.intersects(box))
                            return true;
                    }
                }
            }
        }
        return false;
    }

    public static double standingHeight(final int x, final int y, final int z) {
        if (mc.level == null || mc.player == null) return Double.NaN;
        if (!useCache())
            return computeStandingHeight(x, y, z);

        final long key = BlockPos.asLong(x, y, z);
        if (standingCache.containsKey(key))
            return standingCache.get(key);

        final double height = computeStandingHeight(x, y, z);
        standingCache.put(key, height);
        return height;
    }

    private static double computeStandingHeight(final int x, final int y, final int z) {
        if (!canWalkOn(new BlockPos(x, y - 1, z)))
            return Double.NaN;

        if (fits(x + 0.5, y, z + 0.5))
            return y;

        double top = y;
        for (AABB solid : collisionBoxes(x, y, z)) {
            if (solid.maxY > top)
                top = solid.maxY;
        }

        if (top > y && top < y + 1.0 && fits(x + 0.5, top, z + 0.5))
            return top;

        return Double.NaN;
    }

    private static boolean fits(final double x, final double y, final double z) {
        final AABB box = MainPathFinder.standingBox(new Vec3(x, y, z));
        return box != null && mc.level.getWorldBorder().isWithinBounds(box) && !collides(box);
    }

    private static boolean computeNotPassable(final BlockPos block) {
        final BlockState state = mc.level.getBlockState(block);
        final Block b = state.getBlock();

        return b instanceof AbstractSkullBlock
                || b instanceof SnowLayerBlock
                || b == Blocks.GRASS_BLOCK
                || b == Blocks.MYCELIUM
                || b == Blocks.PODZOL
                || b instanceof DoorBlock
                || b instanceof LeavesBlock
                || b instanceof SlabBlock
                || b instanceof StairBlock
                || b instanceof CactusBlock
                || b instanceof ChestBlock
                || b instanceof EnderChestBlock
                || b instanceof SkullBlock
                || b instanceof IronBarsBlock
                || b instanceof FenceBlock
                || b instanceof WallBlock
                || b instanceof TintedGlassBlock
                || b instanceof StainedGlassBlock
                || b instanceof PistonBaseBlock
                || b instanceof MovingPistonBlock
                || b instanceof PistonHeadBlock
                || b instanceof TrapDoorBlock
                || b instanceof EndPortalFrameBlock
                || b instanceof EndPortalBlock
                || b instanceof BedBlock
                || b instanceof WebBlock
                || b instanceof BarrierBlock
                || b instanceof LadderBlock
                || b instanceof CarpetBlock
                || b.defaultBlockState().isRedstoneConductor(mc.level, block)
                || !state.getCollisionShape(mc.level, block).isEmpty();
    }

    private static boolean canWalkOn(final BlockPos block) {
        if (mc.level == null) return false;
        final Block b = mc.level.getBlockState(block).getBlock();
        return !(b instanceof FenceBlock) && !(b instanceof FenceGateBlock) && !(b instanceof WallBlock) && b != Blocks.BARRIER;
    }

    public ArrayList<Vec3> getPath() {
        return this.path;
    }

    public void compute() {
        this.compute(100, 4);
    }

    public void compute(final int loops, final int depth) {
        this.path.clear();
        this.pathHubs.clear();
        this.expansionBatch.clear();
        this.workingPathHubList.clear();
        this.pathHubByLocation.clear();
        this.nextSequence = 0L;

        if (loops <= 0 || depth <= 0 || mc.level == null || mc.player == null
                || !isFinite(this.startExact) || !isFinite(this.endExact)) return;

        this.targetStandable = MainPathFinder.isClearSegment(this.endExact, this.endExact);

        PathHub startHub = new PathHub(this.startExact, null,
                this.startExact.distanceToSqr(this.endExact), 0.0, 0.0, nextSequence++);
        this.workingPathHubList.add(startHub);
        this.pathHubByLocation.put(blockKey(this.startVec3Path), startHub);

        for (int i = 0; i < loops; ++i) {
            if (this.workingPathHubList.isEmpty()) break;

            final int nodesToExpand = Math.min(depth, this.workingPathHubList.size());
            for (int j = 0; j < nodesToExpand; j++) {
                final PathHub pathHub = this.workingPathHubList.poll();
                if (pathHub == null) break;
                this.expansionBatch.add(pathHub);
            }

            for (int j = 0, n = this.expansionBatch.size(); j < n; j++) {
                final PathHub pathHub = this.expansionBatch.get(j);
                this.pathHubs.add(pathHub);

                if (tryDirection(pathHub, 1, 0, 0)
                        || tryDirection(pathHub, -1, 0, 0)
                        || tryDirection(pathHub, 0, 0, 1)
                        || tryDirection(pathHub, 0, 0, -1)
                        || tryDirection(pathHub, 0, 1, 0)
                        || tryDirection(pathHub, 0, -1, 0)) {
                    return;
                }

            }
            this.expansionBatch.clear();
        }

        if (!this.pathHubs.isEmpty()) {
            PathHub closestHub = this.pathHubs.getFirst();
            for (int i = 1; i < this.pathHubs.size(); i++) {
                PathHub candidate = this.pathHubs.get(i);
                if (COMPARE_HUB.compare(candidate, closestHub) < 0)
                    closestHub = candidate;
            }
            this.path = closestHub.getPathway();
        }
    }

    private boolean tryDirection(final PathHub pathHub, final int x, final int y, final int z) {
        final Vec3 from = pathHub.getLoc();
        final int blockX = Mth.floor(from.x) + x;
        final int blockY = Mth.floor(from.y) + y;
        final int blockZ = Mth.floor(from.z) + z;
        final long key = BlockPos.asLong(blockX, blockY, blockZ);
        if (this.pathHubByLocation.containsKey(key))
            return false;

        final double feet = standingHeight(blockX, blockY, blockZ);
        if (Double.isNaN(feet))
            return false;

        final Vec3 loc = new Vec3(blockX + 0.5, feet, blockZ + 0.5);
        if (!MainPathFinder.isConnected(from, loc))
            return false;

        return this.putHub(pathHub, key, blockX, blockY, blockZ, loc);
    }

    private boolean putHub(final PathHub parent, final long key, final int blockX, final int blockY, final int blockZ, final Vec3 loc) {
        final double totalCost = parent != null ? parent.getMaxCost() : 0.0;

        final double dx = blockX - this.endVec3Path.x;
        final double dy = blockY - this.endVec3Path.y;
        final double dz = blockZ - this.endVec3Path.z;
        if (dx * dx + dy * dy + dz * dz <= 1.0
                && (!this.targetStandable || MainPathFinder.isConnected(loc, this.endExact))) {
            PathHub destination = new PathHub(loc, parent,
                    0.0, 0.0, totalCost, nextSequence++);
            this.path = destination.getPathway();
            return true;
        }

        PathHub newHub = new PathHub(loc, parent,
                loc.distanceToSqr(this.endExact), 0.0, totalCost, nextSequence++);
        this.workingPathHubList.add(newHub);
        this.pathHubByLocation.put(key, newHub);
        return false;
    }

    private static long blockKey(final Vec3 loc) {
        return BlockPos.asLong(Mth.floor(loc.x), Mth.floor(loc.y), Mth.floor(loc.z));
    }

    private static boolean isFinite(Vec3 vec) {
        return Double.isFinite(vec.x)
                && Double.isFinite(vec.y)
                && Double.isFinite(vec.z);
    }

    public static class CompareHub implements Comparator<PathHub> {
        @Override
        public int compare(final PathHub o1, final PathHub o2) {
            int scoreComparison = Double.compare(o1.getSqDist() + o1.getMaxCost(),
                    o2.getSqDist() + o2.getMaxCost());
            return scoreComparison != 0
                    ? scoreComparison
                    : Long.compare(o1.getSequence(), o2.getSequence());
        }
    }
}