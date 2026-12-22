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
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Locale;

public class MainPathFinder implements IMinecraft {
    private static final double BOX_EPSILON = 1.0E-7D;
    private static final int MAX_SCAN_NODES = 32;
    static final int MAX_DASH_DISTANCE_SQUARED = 5 * 5;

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

        final AABB startBox = standingBox(from);
        if (startBox == null || !mc.level.getWorldBorder().isWithinBounds(startBox.move(to.subtract(from))))
            return false;

        final double dx = to.x - from.x;
        final double dy = to.y - from.y;
        final double dz = to.z - from.z;

        if (!sweepClear(startBox, dx, dy, dz))
            return false;

        int movingAxes = 0;
        if (dx != 0.0) movingAxes++;
        if (dy != 0.0) movingAxes++;
        if (dz != 0.0) movingAxes++;
        if (movingAxes <= 1)
            return true;

        AABB box = startBox;
        if (dy != 0.0) {
            if (!sweepClear(box, 0.0, dy, 0.0))
                return false;
            box = box.move(0.0, dy, 0.0);
        }

        if (Math.abs(dx) < Math.abs(dz)) {
            if (dz != 0.0) {
                if (!sweepClear(box, 0.0, 0.0, dz))
                    return false;
                box = box.move(0.0, 0.0, dz);
            }
            return dx == 0.0 || sweepClear(box, dx, 0.0, 0.0);
        }

        if (dx != 0.0) {
            if (!sweepClear(box, dx, 0.0, 0.0))
                return false;
            box = box.move(dx, 0.0, 0.0);
        }
        return dz == 0.0 || sweepClear(box, 0.0, 0.0, dz);
    }

    private static boolean sweepClear(final AABB startBox, final double dx, final double dy, final double dz) {
        final AABB endBox = startBox.move(dx, dy, dz);
        final AABB swept = startBox.minmax(endBox);
        final int minX = Mth.floor(swept.minX);
        final int maxX = Mth.floor(swept.maxX);
        final int minY = Mth.floor(swept.minY) - 1;
        final int maxY = Mth.floor(swept.maxY);
        final int minZ = Mth.floor(swept.minZ);
        final int maxZ = Mth.floor(swept.maxZ);

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    for (AABB solid : PathFinder.collisionBoxes(x, y, z)) {
                        if (!solid.intersects(swept))
                            continue;

                        if (startBox.intersects(solid)) {
                            if (endBox.intersects(solid))
                                return false;
                            continue;
                        }

                        if (sweepHits(startBox, dx, dy, dz, solid))
                            return false;
                    }
                }
            }
        }

        return true;
    }

    public static AABB standingBox(final Vec3 feet) {
        if (mc.player == null)
            return null;

        final EntityDimensions dimensions = mc.player.getDimensions(Pose.STANDING);
        final double halfWidth = dimensions.width() / 2.0 - BOX_EPSILON;
        final double height = dimensions.height() - BOX_EPSILON * 2.0;
        return new AABB(feet.x - halfWidth, feet.y + BOX_EPSILON, feet.z - halfWidth,
                feet.x + halfWidth, feet.y + BOX_EPSILON + height, feet.z + halfWidth);
    }

    static boolean isConnected(final Vec3 from, final Vec3 to) {
        return isClearSegment(from, to) || findClearCorner(from, to) != null;
    }

    private static boolean appendConnection(final ArrayList<Vec3> path, final Vec3 from, final Vec3 to) {
        if (isClearSegment(from, to)) {
            path.add(to);
            return true;
        }

        final Vec3 corner = findClearCorner(from, to);
        if (corner == null)
            return false;

        path.add(corner);
        path.add(to);
        return true;
    }

    private static boolean sweepHits(final AABB box, final double dx, final double dy, final double dz, final AABB solid) {
        double enter = 0.0;
        double exit = 1.0;

        if (dx == 0.0) {
            if (box.minX >= solid.maxX || box.maxX <= solid.minX) return false;
        } else {
            final double a = (solid.minX - box.maxX) / dx;
            final double b = (solid.maxX - box.minX) / dx;
            enter = Math.max(enter, Math.min(a, b));
            exit = Math.min(exit, Math.max(a, b));
            if (enter >= exit) return false;
        }

        if (dy == 0.0) {
            if (box.minY >= solid.maxY || box.maxY <= solid.minY) return false;
        } else {
            final double a = (solid.minY - box.maxY) / dy;
            final double b = (solid.maxY - box.minY) / dy;
            enter = Math.max(enter, Math.min(a, b));
            exit = Math.min(exit, Math.max(a, b));
            if (enter >= exit) return false;
        }

        if (dz == 0.0) {
            return box.minZ < solid.maxZ && box.maxZ > solid.minZ;
        }

        final double a = (solid.minZ - box.maxZ) / dz;
        final double b = (solid.maxZ - box.minZ) / dz;
        enter = Math.max(enter, Math.min(a, b));
        exit = Math.min(exit, Math.max(a, b));
        return enter < exit;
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
    }

    private static Vec3 resolveStandable(final Vec3 target) {
        if (isClearSegment(target, target))
            return target;

        final int blockX = Mth.floor(target.x);
        final int blockY = Mth.floor(target.y);
        final int blockZ = Mth.floor(target.z);
        final Vec3 centered = new Vec3(blockX + 0.5, target.y, blockZ + 0.5);
        if (isClearSegment(centered, centered))
            return centered;

        final double feet = PathFinder.standingHeight(blockX, blockY, blockZ);
        return Double.isNaN(feet) ? target : new Vec3(centered.x, feet, centered.z);
    }

    private static ArrayList<Vec3> computeReconstructPath(final Vec3 topFrom, final Vec3 target) {
        final Vec3 to = resolveStandable(target);
        final ArrayList<Vec3> path = new ArrayList<>();
        path.add(topFrom);

        if (topFrom.distanceToSqr(to) <= MAX_DASH_DISTANCE_SQUARED && isClearSegment(topFrom, to)) {
            path.add(to);
            return path;
        }

        final PathFinder pathfinder = new PathFinder(topFrom, to);
        pathfinder.compute();

        final ArrayList<Vec3> nodes = pathfinder.getPath();
        if (nodes.isEmpty())
            return path;

        final int last = nodes.size() - 1;
        Vec3 current = topFrom;
        int index = 0;

        while (index < last) {
            if (current.distanceToSqr(to) <= MAX_DASH_DISTANCE_SQUARED && isClearSegment(current, to)) {
                path.add(to);
                return path;
            }

            int reached = -1;
            for (int candidate = Math.min(last, index + MAX_SCAN_NODES); candidate > index; candidate--) {
                final Vec3 point = nodes.get(candidate);
                if (current.distanceToSqr(point) <= MAX_DASH_DISTANCE_SQUARED && isClearSegment(current, point)) {
                    reached = candidate;
                    break;
                }
            }

            if (reached == -1) {
                reached = index + 1;
                if (!appendConnection(path, current, nodes.get(reached)))
                    return path;
            } else {
                path.add(nodes.get(reached));
            }

            current = nodes.get(reached);
            index = reached;
        }

        final double remaining = current.distanceToSqr(to);
        if (remaining > 1.0E-12 && remaining <= MAX_DASH_DISTANCE_SQUARED)
            appendConnection(path, current, to);

        return path;
    }

    static Vec3 findClearCorner(final Vec3 from, final Vec3 to) {
        if (from.y != to.y) {
            final Vec3 verticalFirst = new Vec3(from.x, to.y, from.z);
            if (isClearCorner(from, verticalFirst, to))
                return verticalFirst;

            final Vec3 horizontalFirst = new Vec3(to.x, from.y, to.z);
            if (isClearCorner(from, horizontalFirst, to))
                return horizontalFirst;
        }

        if (from.x != to.x && from.z != to.z) {
            final Vec3 xFirst = new Vec3(to.x, from.y, from.z);
            if (isClearCorner(from, xFirst, to))
                return xFirst;

            final Vec3 zFirst = new Vec3(from.x, from.y, to.z);
            if (isClearCorner(from, zFirst, to))
                return zFirst;
        }

        return null;
    }

    private static boolean isClearCorner(final Vec3 from, final Vec3 corner, final Vec3 to) {
        return isClearSegment(from, corner) && isClearSegment(corner, to);
    }

    private static boolean isFinite(Vec3 vec) {
        return vec != null
                && Double.isFinite(vec.x)
                && Double.isFinite(vec.y)
                && Double.isFinite(vec.z);
    }
}
