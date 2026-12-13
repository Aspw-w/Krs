package com.instrumentalist.krs.utils.navigation;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.WitherRoseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

final class NavBlock {
    static final int CENTER = 1;
    static final int NORTH = 2;
    static final int SOUTH = 4;
    static final int WEST = 8;
    static final int EAST = 16;
    static final int ALL = CENTER | NORTH | SOUTH | WEST | EAST;
    static final int SOLID = 32;

    static final NavBlock UNLOADED = new NavBlock();

    private static final double BODY_MIN = 0.2D;
    private static final double BODY_MAX = 0.8D;
    private static final double EPSILON = 1.0E-3D;
    private static final double STEP_OVER = 0.125D;
    private static final double WIDE = 0.6D;
    private static final Reference2ObjectOpenHashMap<BlockState, NavBlock> CACHE = new Reference2ObjectOpenHashMap<>(1024);

    final BlockState state;
    final int mask;
    final int openMask;
    final boolean openable;
    final boolean water;
    final boolean lava;
    final boolean hazard;
    final boolean hurts;
    final boolean climbable;
    final boolean floor;
    final boolean lowFloor;
    final double top;
    final boolean falling;
    final boolean breakable;
    final boolean bubbles;
    final boolean full;
    final boolean outline;
    final boolean column;

    private NavBlock() {
        state = null;
        mask = ALL | SOLID;
        openMask = ALL | SOLID;
        openable = false;
        water = false;
        lava = false;
        hazard = true;
        hurts = false;
        climbable = false;
        floor = false;
        lowFloor = false;
        top = 1.0D;
        falling = false;
        breakable = false;
        bubbles = false;
        full = false;
        outline = false;
        column = false;
    }

    private NavBlock(BlockState state, BlockGetter level, BlockPos pos) {
        this.state = state;
        Block block = state.getBlock();
        FluidState fluid = state.getFluidState();
        boolean hasWater = fluid.getType() == Fluids.WATER;
        boolean hasLava = fluid.getType() == Fluids.LAVA;
        VoxelShape shape = state.getCollisionShape(level, pos);
        int regions = regions(shape);

        boolean mustBreak = block instanceof WebBlock || block instanceof SweetBerryBushBlock || block instanceof WitherRoseBlock
                || block instanceof PowderSnowBlock;
        boolean danger = block instanceof BaseFireBlock || block instanceof NetherPortalBlock || block instanceof EndPortalBlock
                || block instanceof EndGatewayBlock || block instanceof CactusBlock || hasLava;

        this.mask = mustBreak ? ALL | SOLID : regions;
        this.water = hasWater && (regions & CENTER) == 0 && !mustBreak;
        this.lava = hasLava;
        this.hazard = danger;
        this.hurts = hasLava || block instanceof BaseFireBlock || block instanceof CactusBlock || block instanceof SweetBerryBushBlock;
        this.bubbles = block instanceof BubbleColumnBlock;
        this.climbable = state.is(BlockTags.CLIMBABLE) && !(block instanceof ScaffoldingBlock) && (regions & CENTER) == 0;
        this.falling = block instanceof Fallable;
        this.breakable = !state.hasBlockEntity() && state.getDestroySpeed(level, pos) >= 0.0F;
        this.full = state.isCollisionShapeFullBlock(level, pos);
        VoxelShape outlineShape = state.getShape(level, pos);
        this.outline = !outlineShape.isEmpty();
        this.column = outline && crossesCenter(outlineShape);

        boolean unsafeFloor = danger || block instanceof MagmaBlock || block instanceof CampfireBlock || block instanceof PointedDripstoneBlock;
        if (shape.isEmpty()) {
            this.top = 0.0D;
            this.floor = false;
            this.lowFloor = false;
        } else {
            AABB bounds = shape.bounds();
            boolean wide = bounds.maxX - bounds.minX >= WIDE && bounds.maxZ - bounds.minZ >= WIDE;
            this.top = bounds.maxY;
            this.floor = wide && !unsafeFloor && bounds.maxY >= 0.5D && bounds.maxY <= 1.0D + EPSILON;
            this.lowFloor = wide && !unsafeFloor && bounds.minY <= EPSILON && bounds.maxY > EPSILON && bounds.maxY < 0.5D;
        }

        boolean canToggle = block instanceof FenceGateBlock
                || block instanceof DoorBlock door && door.type().canOpenByHand()
                || block instanceof TrapDoorBlock && state.is(BlockTags.WOODEN_TRAPDOORS);
        int toggled = ALL;
        if (canToggle && state.hasProperty(DoorBlock.OPEN))
            toggled = regions(state.cycle(DoorBlock.OPEN).getCollisionShape(level, pos));
        this.openable = canToggle && toggled != regions;
        this.openMask = this.openable ? toggled : this.mask;
    }

    static NavBlock of(BlockState state, BlockGetter level, BlockPos pos) {
        Block block = state.getBlock();
        if (state.hasOffsetFunction() || block instanceof ScaffoldingBlock)
            return new NavBlock(state, level, pos);

        NavBlock info = CACHE.get(state);
        if (info == null) {
            info = new NavBlock(state, level, pos);
            CACHE.put(state, info);
        }
        return info;
    }

    boolean passable(int need) {
        return !hazard && (mask & need) == 0;
    }

    private static int regions(VoxelShape shape) {
        if (shape.isEmpty())
            return 0;

        int result = 0;
        for (AABB box : shape.toAabbs()) {
            if (box.minY >= 1.0D - EPSILON)
                continue;

            result |= SOLID;
            if (box.maxY <= STEP_OVER + EPSILON)
                continue;

            if (overlaps(box, BODY_MIN, BODY_MAX, BODY_MIN, BODY_MAX))
                result |= CENTER;
            if (overlaps(box, BODY_MIN, BODY_MAX, 0.0D, BODY_MIN))
                result |= NORTH;
            if (overlaps(box, BODY_MIN, BODY_MAX, BODY_MAX, 1.0D))
                result |= SOUTH;
            if (overlaps(box, 0.0D, BODY_MIN, BODY_MIN, BODY_MAX))
                result |= WEST;
            if (overlaps(box, BODY_MAX, 1.0D, BODY_MIN, BODY_MAX))
                result |= EAST;
            if (result == (ALL | SOLID))
                break;
        }
        return result;
    }

    private static boolean crossesCenter(VoxelShape shape) {
        for (AABB box : shape.toAabbs()) {
            if (box.minX < 0.7D && box.maxX > 0.3D && box.minZ < 0.7D && box.maxZ > 0.3D)
                return true;
        }
        return false;
    }

    private static boolean overlaps(AABB box, double minX, double maxX, double minZ, double maxZ) {
        return box.minX < maxX - EPSILON && box.maxX > minX + EPSILON && box.minZ < maxZ - EPSILON && box.maxZ > minZ + EPSILON;
    }

    static int exit(int dx, int dz) {
        int result = 0;
        if (dx > 0)
            result |= EAST;
        else if (dx < 0)
            result |= WEST;
        if (dz > 0)
            result |= SOUTH;
        else if (dz < 0)
            result |= NORTH;
        return result;
    }

    static int entry(int dx, int dz) {
        return exit(-dx, -dz) | CENTER;
    }
}
