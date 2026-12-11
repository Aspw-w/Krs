package com.instrumentalist.krs.utils.pathfinder;

import com.instrumentalist.krs.utils.IMinecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Locale;

public class MainPathFinder implements IMinecraft {
    private static final double NODE_OFFSET = 0.6;
    private static final double SWEEP_STEP = 0.125;
    private static final int MAX_DASH_DISTANCE_SQUARED = 5 * 5;

    private final ArrayList<Vec3> path = new ArrayList<>();

    public MainPathFinder(final Vec3 startVec3, final Vec3 endVec3) {
        Vec3 startVec31 = new Vec3(startVec3.x, startVec3.y, startVec3.z);
        Vec3 endVec31 = new Vec3(endVec3.x, endVec3.y, endVec3.z);
    }

    public ArrayList<Vec3> getPath() {
        return this.path;
    }

    public static boolean isValid(final int x, final int y, final int z, final boolean checkGround) {
        return PathFinder.isValid(x, y, z, checkGround);
    }

    public static boolean canPassThrough(final BlockPos pos) {
        ClientLevel level = mc.level;
        if (level == null) return false;
        Block block = level.getBlockState(pos).getBlock();
        Block down = level.getBlockState(pos.below()).getBlock();

        return block.defaultBlockState().isAir()
                || down instanceof AbstractSkullBlock
                || block instanceof BushBlock
                || block instanceof StandingSignBlock
                || block instanceof CeilingHangingSignBlock
                || block instanceof WallHangingSignBlock
                || block == Blocks.LADDER
                || block == Blocks.VINE
                || block == Blocks.SCAFFOLDING
                || block == Blocks.WATER;
    }

    public static boolean isClearSegment(final Vec3 from, final Vec3 to) {
        if (mc.player == null || mc.level == null || !isFinite(from) || !isFinite(to))
            return false;

        AABB baseBox = mc.player.getBoundingBox().move(
                -mc.player.getX(),
                -mc.player.getY(),
                -mc.player.getZ()
        ).deflate(1.0E-7D);
        int steps = Math.max(1, Mth.ceil(from.distanceTo(to) / SWEEP_STEP));
        for (int step = 1; step <= steps; step++) {
            Vec3 position = from.lerp(to, (double) step / steps);
            if (!mc.level.noCollision(mc.player, baseBox.move(position)))
                return false;
        }

        return true;
    }

    private static ArrayList<Vec3> getVerticalPassThroughPath(final Vec3 from, final Vec3 to) {
        final int fromX = (int) Math.floor(from.x);
        final int fromZ = (int) Math.floor(from.z);
        final int toX = (int) Math.floor(to.x);
        final int toZ = (int) Math.floor(to.z);
        final double yDistance = Math.abs(to.y - from.y);

        if (fromX != toX || fromZ != toZ || yDistance <= 0.0 || yDistance > com.instrumentalist.krs.hacks.features.exploit.PathFinder.maxVerticalRange.get()) {
            return null;
        }

        final ArrayList<Vec3> path = new ArrayList<>();
        final int steps = Math.max(1, (int) Math.ceil(yDistance));

        for (int i = 1; i <= steps; i++) {
            final double progress = (double) i / steps;
            path.add(new Vec3(from.x, from.y + (to.y - from.y) * progress, from.z));
        }

        return path;
    }

    public static ArrayList<Vec3> computePath(Vec3 topFrom, final Vec3 to) {
        if (!isFinite(topFrom) || !isFinite(to) || mc.level == null)
            return new ArrayList<>();

        PathFinder.beginCache();
        try {
            switch (com.instrumentalist.krs.hacks.features.exploit.PathFinder.mode.get().toLowerCase(Locale.ROOT)) {
                case "reconstruct":
                    if (com.instrumentalist.krs.hacks.features.exploit.PathFinder.verticalPassThrough.get()) {
                        final ArrayList<Vec3> verticalPath = getVerticalPassThroughPath(topFrom, to);
                        if (verticalPath != null) return verticalPath;
                    }

                    return computeReconstructPath(topFrom, to);

                case "linear":
                    return LinearPathFinder.INSTANCE.getPaths(new BlockPos((int) Math.floor(topFrom.x), (int) Math.floor(topFrom.y), (int) Math.floor(topFrom.z)), new BlockPos((int) Math.floor(to.x), (int) Math.floor(to.y), (int) Math.floor(to.z)), com.instrumentalist.krs.hacks.features.exploit.PathFinder.linearSteps.get(), 4);
            }

            return new ArrayList<>();
        } finally {
            PathFinder.endCache();
        }
    }

    private static ArrayList<Vec3> computeReconstructPath(final Vec3 topFrom, final Vec3 to) {
        final PathFinder pathfinder = new PathFinder(topFrom, to);
        pathfinder.compute();

        final ArrayList<Vec3> nodes = pathfinder.getPath();
        final ArrayList<Vec3> path = new ArrayList<>();
        if (nodes.isEmpty())
            return path;

        final ArrayList<Integer> dashIndices = selectDashIndices(nodes);
        int previous = dashIndices.getFirst();
        Vec3 previousPoint = topFrom;
        path.add(topFrom);

        for (int i = 1; i < dashIndices.size(); i++) {
            final int next = dashIndices.get(i);
            if (next <= previous)
                continue;

            final Vec3 nextPoint = offsetNode(nodes, next);
            if (isClearSegment(previousPoint, nextPoint)) {
                path.add(nextPoint);
                previous = next;
                previousPoint = nextPoint;
                continue;
            }

            while (previous < next) {
                int reached = -1;
                for (int step = next; step > previous; step--) {
                    if (isClearSegment(previousPoint, offsetNode(nodes, step))) {
                        reached = step;
                        break;
                    }
                }

                if (reached == -1) {
                    reached = previous + 1;
                    final Vec3 corner = findClearCorner(previousPoint, offsetNode(nodes, reached));
                    if (corner == null)
                        return path;
                    path.add(corner);
                }

                previousPoint = offsetNode(nodes, reached);
                path.add(previousPoint);
                previous = reached;
            }
        }

        return path;
    }

    private static ArrayList<Integer> selectDashIndices(final ArrayList<Vec3> nodes) {
        final ArrayList<Integer> indices = new ArrayList<>();
        final int last = nodes.size() - 1;
        Vec3 lastDashLoc = null;

        for (int i = 0; i <= last; i++) {
            final Vec3 pathElm = nodes.get(i);
            if (i == 0 || i == last) {
                if (i > 0)
                    indices.add(i - 1);
                indices.add(i);
                lastDashLoc = pathElm;
                continue;
            }

            if (!canDash(lastDashLoc, pathElm)) {
                indices.add(i - 1);
                lastDashLoc = nodes.get(i - 1);
            }
        }

        return indices;
    }

    private static boolean canDash(final Vec3 from, final Vec3 to) {
        if (to.distanceToSqr(from) > MAX_DASH_DISTANCE_SQUARED)
            return false;

        for (int x = Math.min((int) from.x, (int) to.x); x <= Math.max((int) from.x, (int) to.x); x++) {
            for (int y = Math.min((int) from.y, (int) to.y); y <= Math.max((int) from.y, (int) to.y); y++) {
                for (int z = Math.min((int) from.z, (int) to.z); z <= Math.max((int) from.z, (int) to.z); z++) {
                    if (!isValid(x, y, z, false))
                        return false;
                }
            }
        }

        return true;
    }

    private static Vec3 findClearCorner(final Vec3 from, final Vec3 to) {
        final double topY = Math.max(from.y, to.y);
        final Vec3 riseFirst = new Vec3(from.x, topY, from.z);
        if (isClearSegment(from, riseFirst) && isClearSegment(riseFirst, to))
            return riseFirst;

        final Vec3 moveFirst = new Vec3(to.x, topY, to.z);
        if (isClearSegment(from, moveFirst) && isClearSegment(moveFirst, to))
            return moveFirst;

        return null;
    }

    private static Vec3 offsetNode(final ArrayList<Vec3> nodes, final int index) {
        return nodes.get(index).add(NODE_OFFSET, 0.0, NODE_OFFSET);
    }

    private static boolean isFinite(Vec3 vec) {
        return vec != null
                && Double.isFinite(vec.x)
                && Double.isFinite(vec.y)
                && Double.isFinite(vec.z);
    }
}
