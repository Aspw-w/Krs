package com.instrumentalist.krs.utils.world;

import com.instrumentalist.krs.utils.IMinecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

public enum ChunkUtil implements IMinecraft {;

    public static int getSurfaceY(ClientLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        if (y >= level.getMinY())
            return y;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, 0, z);
        y = getHighestNonEmptySectionYOffset(level.getChunk(x >> 4, z >> 4)) + 15;
        while (y >= level.getMinY() && level.getBlockState(pos.setY(y)).isAir())
            y--;
        return y;
    }

    public static int getHighestNonEmptySectionYOffset(ChunkAccess chunk) {
        int i = chunk.getHighestFilledSectionIndex();
        if (i == -1)
            return chunk.getMinY();

        return SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
    }
}
