package com.instrumentalist.krs.utils.navigation;

import net.minecraft.core.BlockPos;

public record NavMove(BlockPos from, BlockPos to, Type type, float damage) {
    public enum Type {
        WALK,
        ASCEND,
        DESCEND,
        BRIDGE,
        PILLAR,
        DOWN,
        SWIM_UP,
        CLIMB_UP
    }

    public int dx() {
        return Integer.signum(to.getX() - from.getX());
    }

    public int dz() {
        return Integer.signum(to.getZ() - from.getZ());
    }

    public boolean diagonal() {
        return dx() != 0 && dz() != 0;
    }

    public boolean horizontal() {
        return dx() != 0 || dz() != 0;
    }
}
