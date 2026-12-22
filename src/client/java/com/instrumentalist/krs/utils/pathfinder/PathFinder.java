package com.instrumentalist.krs.utils.pathfinder;

import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.events.guards.BlockEventCollisionGuard;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

public class PathFinder implements IMinecraft {
    private static final int MIN_NODES = 400;
    private static final int MAX_NODES = 6000;
    private static final int MAX_TICK_NODES = 8000;
    private static final int MAX_ENCLOSURE_NODES = 512;
    private static final double HOP_COST = 2.0D;
    private static final double PRECISE_WEIGHT = 2.0D;
    private static final double GREEDY_WEIGHT = 5.0D;
    private static final Direction[] DIRECTIONS = {
            Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH, Direction.UP, Direction.DOWN
    };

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
    private static int tickNodes;
    private final PriorityQueue<PathHub> workingPathHubList = new PriorityQueue<>(COMPARE_HUB);
    private final Long2ObjectOpenHashMap<PathHub> pathHubByLocation = new Long2ObjectOpenHashMap<>();
    private ArrayList<Vec3> path = new ArrayList<>();
    private long nextSequence;
    private boolean targetStandable;
    private double heuristicWeight;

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
        if (isObstructed(pos) || isObstructed(pos.setY(y + 1)))
            return false;

        pos.setY(y - 1);
        return (!checkGround || isNotPassable(pos)) && canWalkOn(pos);
    }

    private static boolean isObstructed(final BlockPos block) {
        return isNotPassable(block) && !(mc.level.getBlockState(block).getBlock() instanceof LadderBlock);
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
            tickNodes = 0;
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
                || block instanceof SweetBerryBushBlock || block instanceof PowderSnowBlock
                || block instanceof DoorBlock)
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
        this.path.clear();

        if (mc.level == null || mc.player == null
                || !isFinite(this.startExact) || !isFinite(this.endExact)) return;

        useCache();
        this.targetStandable = MainPathFinder.isClearSegment(this.endExact, this.endExact);

        if (this.search(PRECISE_WEIGHT, tickNodes < MAX_TICK_NODES ? MIN_NODES : MIN_NODES / 2) || this.workingPathHubList.isEmpty()
                || tickNodes >= MAX_TICK_NODES || this.targetStandable && this.isTargetEnclosed())
            return;

        this.search(GREEDY_WEIGHT, Math.min(MAX_TICK_NODES - tickNodes, MAX_NODES));
    }

    private boolean search(final double weight, final int maxNodes) {
        this.workingPathHubList.clear();
        this.pathHubByLocation.clear();
        this.nextSequence = 0L;
        this.heuristicWeight = weight;

        PathHub closestHub = this.putHub(blockKey(this.startVec3Path), this.startExact, null, null, 0.0);

        for (int expanded = 0; expanded < maxNodes && !this.workingPathHubList.isEmpty(); ) {
            final PathHub pathHub = this.workingPathHubList.poll();
            final Vec3 loc = pathHub.getLoc();
            final long key = blockKey(loc);
            if (this.pathHubByLocation.get(key) != pathHub)
                continue;

            final PathHub parent = pathHub.getParentPathHub();
            final PathHub neighbour = pathHub.getNeighbourPathHub();
            if (parent != neighbour && !MainPathFinder.isClearSegment(parent.getLoc(), loc)) {
                this.putHub(key, loc, neighbour, neighbour, stepCost(neighbour, loc));
                continue;
            }

            pathHub.close();
            expanded++;
            tickNodes++;

            if (pathHub.getSqDist() < closestHub.getSqDist())
                closestHub = pathHub;

            if (this.isArrival(loc)) {
                this.path = pathHub.getPathway();
                return true;
            }

            this.expand(pathHub);
        }

        this.path = closestHub.getPathway();
        return false;
    }

    private boolean isArrival(final Vec3 loc) {
        if (this.targetStandable && loc.distanceToSqr(this.endExact) <= MainPathFinder.MAX_DASH_DISTANCE_SQUARED
                && MainPathFinder.isClearSegment(loc, this.endExact))
            return true;

        final double dx = Math.floor(loc.x) - this.endVec3Path.x;
        final double dy = Math.floor(loc.y) - this.endVec3Path.y;
        final double dz = Math.floor(loc.z) - this.endVec3Path.z;
        return dx * dx + dy * dy + dz * dz <= 1.0
                && (!this.targetStandable || MainPathFinder.isConnected(loc, this.endExact));
    }

    private void expand(final PathHub pathHub) {
        final Vec3 from = pathHub.getLoc();
        final PathHub parent = pathHub.getParentPathHub();

        for (Direction direction : DIRECTIONS) {
            final Vec3 loc = neighbour(from, direction);
            if (loc == null)
                continue;

            final long key = blockKey(loc);
            final PathHub known = this.pathHubByLocation.get(key);
            if (known != null && known.isClosed())
                continue;

            final boolean dash = parent != null
                    && parent.getLoc().distanceToSqr(loc) <= MainPathFinder.MAX_DASH_DISTANCE_SQUARED;
            final PathHub anchor = dash ? parent : pathHub;
            final double cost = stepCost(anchor, loc);
            if (known != null && known.getCurrentCost() <= cost || !MainPathFinder.isConnected(from, loc))
                continue;

            this.putHub(key, loc, anchor, pathHub, cost);
        }
    }

    private boolean isTargetEnclosed() {
        final LongOpenHashSet visited = new LongOpenHashSet();
        final ArrayDeque<Vec3> pending = new ArrayDeque<>();
        visited.add(blockKey(this.endExact));
        pending.add(this.endExact);

        while (!pending.isEmpty()) {
            if (visited.size() > MAX_ENCLOSURE_NODES)
                return false;

            final Vec3 to = pending.poll();
            for (Direction direction : DIRECTIONS) {
                final Vec3 loc = neighbour(to, direction);
                if (loc == null || visited.contains(blockKey(loc)) || !MainPathFinder.isConnected(loc, to))
                    continue;
                if (this.pathHubByLocation.containsKey(blockKey(loc)))
                    return false;

                visited.add(blockKey(loc));
                pending.add(loc);
            }
        }
        return true;
    }

    private static Vec3 neighbour(final Vec3 from, final Direction direction) {
        final int blockX = Mth.floor(from.x) + direction.getStepX();
        final int blockY = Mth.floor(from.y) + direction.getStepY();
        final int blockZ = Mth.floor(from.z) + direction.getStepZ();
        final double feet = standingHeight(blockX, blockY, blockZ);
        return Double.isNaN(feet) ? null : new Vec3(blockX + 0.5, feet, blockZ + 0.5);
    }

    private static double stepCost(final PathHub from, final Vec3 to) {
        return from.getCurrentCost() + from.getLoc().distanceTo(to) + HOP_COST;
    }

    private PathHub putHub(final long key, final Vec3 loc, final PathHub parent, final PathHub neighbour, final double cost) {
        final double sqDist = loc.distanceToSqr(this.endExact);
        final double score = cost + Math.sqrt(sqDist) * this.heuristicWeight;
        final PathHub hub = new PathHub(loc, parent, neighbour, sqDist, cost, score, this.nextSequence++);
        this.workingPathHubList.add(hub);
        this.pathHubByLocation.put(key, hub);
        return hub;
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
            int scoreComparison = Double.compare(o1.getScore(), o2.getScore());
            return scoreComparison != 0
                    ? scoreComparison
                    : Long.compare(o1.getSequence(), o2.getSequence());
        }
    }
}