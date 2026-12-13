package com.instrumentalist.krs.utils.navigation;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Reference2FloatOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

public final class NavWorld {
    public static final float FREE = 0.0F;
    public static final float WATER = -1.0F;
    public static final float BLOCKED = Float.POSITIVE_INFINITY;
    public static final float OPEN_COST = 3.0F;

    private static final float MAX_BREAK_TICKS = 600.0F;
    private static final float BREAK_PENALTY = 4.0F;
    private static final float CREATIVE_TICKS = 6.0F;
    private static final float HEALTH_MARGIN = 2.0F;
    private static final double SAFE_WATER_FALL = 24.0D;
    private static final double MAX_DROP = 64.0D;
    private static final float FALLING_PENALTY = 6.0F;
    private static final float LAVA_NEAR = 24.0F;
    private static final float HURT_NEAR = 8.0F;
    private static final float BUBBLE_PENALTY = 10.0F;
    private static final int[] SIDE_X = {1, -1, 0, 0};
    private static final int[] SIDE_Z = {0, 0, 1, -1};
    private static final Set<Block> THROWAWAY = Set.of(
            Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT, Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.MYCELIUM,
            Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.COBBLED_DEEPSLATE, Blocks.NETHERRACK,
            Blocks.STONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF, Blocks.CALCITE,
            Blocks.END_STONE, Blocks.BLACKSTONE, Blocks.BASALT, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.DRIPSTONE_BLOCK
    );

    private final ClientLevel level;
    private final ItemStack[] hotbar = new ItemStack[9];
    private final boolean cached;
    private final Long2ObjectOpenHashMap<NavBlock> blockCache;
    private final Long2FloatOpenHashMap breakCache;
    private final Long2FloatOpenHashMap dangerCache;
    private final Reference2FloatOpenHashMap<BlockState> ticksCache = new Reference2FloatOpenHashMap<>(64);
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private LongSet avoid;

    public final boolean allowBreak;
    public final boolean allowPlace;
    public final boolean creative;
    public final boolean invulnerable;
    public final float damageBudget;
    public final double dropLimit;
    public final int minY;
    public final int maxY;
    private final double safeFall;
    private final double fallMultiplier;

    private NavWorld(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, boolean cached) {
        this.level = level;
        this.cached = cached;
        this.blockCache = cached ? new Long2ObjectOpenHashMap<>(8192) : null;
        this.breakCache = cached ? new Long2FloatOpenHashMap(1024) : null;
        this.dangerCache = cached ? new Long2FloatOpenHashMap(4096) : null;
        if (cached) {
            breakCache.defaultReturnValue(Float.NaN);
            dangerCache.defaultReturnValue(Float.NaN);
        }
        ticksCache.defaultReturnValue(Float.NaN);

        Inventory inventory = player.getInventory();
        for (int i = 0; i < 9; i++)
            hotbar[i] = inventory.getItem(i);

        GameType mode = gameMode.getPlayerMode();
        Abilities abilities = player.getAbilities();
        this.creative = mode == GameType.CREATIVE && abilities.instabuild;
        this.allowBreak = (mode == GameType.SURVIVAL || mode == GameType.CREATIVE) && abilities.mayBuild;
        this.allowPlace = allowBreak && throwawaySlot(inventory) >= 0;
        this.minY = level.getMinY();
        this.maxY = level.getMinY() + level.getHeight() - 1;

        this.safeFall = player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE);
        this.fallMultiplier = player.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER);
        this.invulnerable = abilities.invulnerable || fallMultiplier <= 0.0D;
        this.damageBudget = invulnerable ? Float.MAX_VALUE : Math.max(0.0F, player.getHealth() + player.getAbsorptionAmount() - HEALTH_MARGIN);
        double damageDrop = invulnerable ? MAX_DROP : safeFall + (damageBudget + 1.0D) / fallMultiplier;
        this.dropLimit = Math.min(MAX_DROP, Math.max(SAFE_WATER_FALL, damageDrop));
    }

    public float fallDamage(double distance) {
        if (invulnerable)
            return 0.0F;
        return Math.max(0, Mth.floor((distance + 1.0E-6D - safeFall) * fallMultiplier));
    }

    public static float survivable(LocalPlayer player) {
        return player.getAbilities().invulnerable ? Float.MAX_VALUE : player.getHealth() + player.getAbsorptionAmount() - HEALTH_MARGIN;
    }

    public static NavWorld snapshot(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode) {
        return new NavWorld(player, level, gameMode, true);
    }

    public static NavWorld live(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode) {
        return new NavWorld(player, level, gameMode, false);
    }

    void avoid(LongSet positions) {
        this.avoid = positions;
    }

    boolean avoided(int x, int y, int z) {
        return avoid != null && !avoid.isEmpty() && avoid.contains(BlockPos.asLong(x, y, z));
    }

    NavBlock block(BlockPos pos) {
        return block(pos.getX(), pos.getY(), pos.getZ());
    }

    NavBlock block(int x, int y, int z) {
        if (!cached)
            return compute(x, y, z);

        long key = BlockPos.asLong(x, y, z);
        NavBlock value = blockCache.get(key);
        if (value == null) {
            value = compute(x, y, z);
            blockCache.put(key, value);
        }
        return value;
    }

    private NavBlock compute(int x, int y, int z) {
        if (y < minY || y > maxY || !level.hasChunk(x >> 4, z >> 4))
            return NavBlock.UNLOADED;

        BlockPos pos = cursor.set(x, y, z);
        return NavBlock.of(level.getBlockState(pos), level, pos);
    }

    public float through(BlockPos pos, int need) {
        return through(pos.getX(), pos.getY(), pos.getZ(), need);
    }

    public float through(int x, int y, int z, int need) {
        NavBlock block = block(x, y, z);
        if (block == NavBlock.UNLOADED || block.hazard)
            return BLOCKED;
        if ((block.mask & need) == 0)
            return block.water ? WATER : FREE;
        if (avoided(x, y, z))
            return BLOCKED;
        if (block.openable && (block.openMask & need) == 0)
            return OPEN_COST;
        return breakCost(x, y, z, block);
    }

    public boolean needsOpen(BlockPos pos, int need) {
        NavBlock block = block(pos);
        return block.openable && (block.mask & need) != 0 && (block.openMask & need) == 0;
    }

    public float pass(int x, int y, int z) {
        return through(x, y, z, NavBlock.ALL);
    }

    public boolean water(int x, int y, int z) {
        return block(x, y, z).water;
    }

    public boolean water(BlockPos pos) {
        return block(pos).water;
    }

    public boolean climbable(int x, int y, int z) {
        return block(x, y, z).climbable;
    }

    public boolean lowFloor(int x, int y, int z) {
        return block(x, y, z).lowFloor;
    }

    public double stand(BlockPos pos) {
        return stand(pos.getX(), pos.getY(), pos.getZ());
    }

    public double stand(int x, int y, int z) {
        NavBlock feet = block(x, y, z);
        if (feet == NavBlock.UNLOADED || feet.hazard)
            return Double.NaN;
        if (feet.lowFloor)
            return feet.top;
        if ((feet.mask & NavBlock.CENTER) != 0)
            return Double.NaN;

        NavBlock below = block(x, y - 1, z);
        if (below.floor)
            return below.top - 1.0D;
        return feet.climbable ? 0.0D : Double.NaN;
    }

    public double floorBelow(int x, int y, int z) {
        NavBlock below = block(x, y - 1, z);
        return below.floor ? below.top - 1.0D : Double.NaN;
    }

    public boolean replaceable(BlockPos pos) {
        return replaceable(pos.getX(), pos.getY(), pos.getZ());
    }

    public boolean replaceable(int x, int y, int z) {
        NavBlock block = block(x, y, z);
        if (block == NavBlock.UNLOADED || block.lava || !block.state.canBeReplaced())
            return false;
        return !(block.state.getBlock() instanceof SnowLayerBlock) || block.state.getValue(SnowLayerBlock.LAYERS) == 1;
    }

    public float dig(int x, int y, int z) {
        NavBlock block = block(x, y, z);
        if (block == NavBlock.UNLOADED || block.hazard || avoided(x, y, z))
            return BLOCKED;
        return block.state.isAir() ? FREE : breakCost(x, y, z, block);
    }

    public float vacate(BlockPos pos) {
        return vacate(pos.getX(), pos.getY(), pos.getZ());
    }

    public float vacate(int x, int y, int z) {
        NavBlock block = block(x, y, z);
        if (block == NavBlock.UNLOADED || avoided(x, y, z))
            return BLOCKED;
        if (block.state.isAir() || replaceable(x, y, z))
            return FREE;
        if (block.hazard)
            return BLOCKED;
        return breakCost(x, y, z, block);
    }

    public float clearColumn(BlockPos pos) {
        return clearColumn(pos.getX(), pos.getY(), pos.getZ());
    }

    public float clearColumn(int x, int y, int z) {
        NavBlock block = block(x, y, z);
        if (block == NavBlock.UNLOADED)
            return BLOCKED;
        if (!block.column)
            return FREE;
        if (block.hazard || avoided(x, y, z))
            return BLOCKED;
        return breakCost(x, y, z, block);
    }

    public boolean supportable(int x, int y, int z) {
        NavBlock block = block(x, y, z);
        return block != NavBlock.UNLOADED && block.outline && !replaceable(x, y, z);
    }

    public boolean placeAgainst(BlockPos pos, boolean sneaking) {
        return sneaking ? supportable(pos.getX(), pos.getY(), pos.getZ()) : clickable(pos);
    }

    public boolean loose(BlockPos pos) {
        NavBlock block = block(pos);
        if (block == NavBlock.UNLOADED || block.hazard || block.climbable || block.state.isAir() || !block.state.getFluidState().isEmpty())
            return false;
        if ((block.mask & NavBlock.CENTER) != 0 && !block.lowFloor)
            return false;
        return breakCost(pos.getX(), pos.getY(), pos.getZ(), block) != BLOCKED;
    }

    public boolean supported(int x, int y, int z) {
        if (supportable(x, y - 1, z))
            return true;
        for (int i = 0; i < 4; i++) {
            if (supportable(x + SIDE_X[i], y, z + SIDE_Z[i]))
                return true;
        }
        return false;
    }

    public boolean clickable(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isCollisionShapeFullBlock(level, pos)
                && !state.hasBlockEntity()
                && !(state.getBlock() instanceof NoteBlock)
                && state.getMenuProvider(level, pos) == null;
    }

    public float danger(int x, int y, int z) {
        if (!cached)
            return computeDanger(x, y, z);

        long key = BlockPos.asLong(x, y, z);
        float value = dangerCache.get(key);
        if (Float.isNaN(value)) {
            value = computeDanger(x, y, z);
            dangerCache.put(key, value);
        }
        return value;
    }

    private float computeDanger(int x, int y, int z) {
        float danger = 0.0F;
        for (int dy = 0; dy <= 1; dy++) {
            for (int i = 0; i < 4; i++) {
                NavBlock side = block(x + SIDE_X[i], y + dy, z + SIDE_Z[i]);
                if (side.lava)
                    danger = Math.max(danger, LAVA_NEAR);
                else if (side.hurts)
                    danger = Math.max(danger, HURT_NEAR);
            }
        }
        if (block(x, y + 2, z).lava || block(x, y - 1, z).lava)
            danger = Math.max(danger, LAVA_NEAR);
        if (block(x, y, z).bubbles || block(x, y + 1, z).bubbles)
            danger += BUBBLE_PENALTY;
        return danger;
    }

    private float breakCost(int x, int y, int z, NavBlock block) {
        if (!cached)
            return computeBreakCost(x, y, z, block);

        long key = BlockPos.asLong(x, y, z);
        float value = breakCache.get(key);
        if (Float.isNaN(value)) {
            value = computeBreakCost(x, y, z, block);
            breakCache.put(key, value);
        }
        return value;
    }

    private float computeBreakCost(int x, int y, int z, NavBlock block) {
        if (!allowBreak || !block.breakable)
            return BLOCKED;
        if (wet(x, y + 1, z))
            return BLOCKED;
        for (int i = 0; i < 4; i++) {
            if (wet(x + SIDE_X[i], y, z + SIDE_Z[i]))
                return BLOCKED;
        }

        float ticks = ticks(block.state, x, y, z);
        if (ticks > MAX_BREAK_TICKS)
            return BLOCKED;

        float cost = ticks + BREAK_PENALTY;
        for (int i = 1; i <= 4; i++) {
            NavBlock above = block(x, y + i, z);
            if (!above.falling)
                break;
            if (!above.breakable)
                return BLOCKED;
            cost += FALLING_PENALTY + ticks(above.state, x, y + i, z);
        }
        return cost;
    }

    private boolean wet(int x, int y, int z) {
        NavBlock block = block(x, y, z);
        return block == NavBlock.UNLOADED || !block.state.getFluidState().isEmpty();
    }

    private float ticks(BlockState state, int x, int y, int z) {
        float value = ticksCache.getFloat(state);
        if (!Float.isNaN(value))
            return value;

        float hardness = state.getDestroySpeed(level, cursor.set(x, y, z));
        if (hardness < 0.0F) {
            value = BLOCKED;
        } else if (creative) {
            value = CREATIVE_TICKS;
        } else {
            value = Float.MAX_VALUE;
            for (ItemStack stack : hotbar)
                value = Math.min(value, breakTicks(state, hardness, stack));
        }
        ticksCache.put(state, value);
        return value;
    }

    private static float breakTicks(BlockState state, float hardness, ItemStack stack) {
        if (hardness == 0.0F)
            return 1.0F;

        float speed = Math.max(1.0F, stack.getDestroySpeed(state));
        boolean correct = !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
        return (float) Math.ceil(hardness * (correct ? 30.0F : 100.0F) / speed);
    }

    public static int bestToolSlot(Inventory inventory, BlockState state, float hardness) {
        int bestSlot = -1;
        float best = breakTicks(state, hardness, inventory.getItem(inventory.getSelectedSlot()));
        for (int i = 0; i < 9; i++) {
            float ticks = breakTicks(state, hardness, inventory.getItem(i));
            if (ticks < best) {
                best = ticks;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    public static int throwawaySlot(Inventory inventory) {
        int selected = inventory.getSelectedSlot();
        int best = -1;
        int bestRank = placeRank(inventory.getItem(selected));
        if (bestRank > 0)
            best = selected;

        for (int i = 0; i < 9; i++) {
            int rank = placeRank(inventory.getItem(i));
            if (rank > bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best;
    }

    private static int placeRank(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem))
            return 0;

        Block block = blockItem.getBlock();
        BlockState state = block.defaultBlockState();
        if (THROWAWAY.contains(block) || state.is(BlockTags.PLANKS))
            return 2;
        if (state.hasBlockEntity() || block instanceof Fallable || block instanceof TntBlock || block instanceof MagmaBlock
                || block instanceof SlimeBlock || state.isSignalSource() || state.is(BlockTags.BEACON_BASE_BLOCKS) || state.is(BlockTags.ORES)
                || block == Blocks.ANCIENT_DEBRIS || block.defaultDestroyTime() < 0.0F)
            return 0;
        return state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? 1 : 0;
    }
}
