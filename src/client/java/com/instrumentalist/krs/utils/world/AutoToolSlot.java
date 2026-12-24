package com.instrumentalist.krs.utils.world;

import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.player.AutoTool;
import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.math.ToolUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;

/** Swaps to the best tool while mining and puts the original hotbar slot back afterwards. */
public final class AutoToolSlot implements IMinecraft {
    private int originalSlot = -1;

    public void select(LocalPlayer player, BlockPos pos) {
        if (!ModuleManager.getModuleState(AutoTool.class))
            return;

        int bestSlot = ToolUtil.INSTANCE.findBestTool(pos);
        int selected = player.getInventory().getSelectedSlot();
        if (bestSlot == -1 || bestSlot == selected)
            return;

        if (originalSlot == -1)
            originalSlot = selected;
        PlayerUtil.INSTANCE.doSpoof(originalSlot);
        player.getInventory().setSelectedSlot(bestSlot);
    }

    public void restore() {
        if (originalSlot == -1)
            return;

        LocalPlayer player = mc.player;
        if (player != null && player.getInventory().getSelectedSlot() != originalSlot)
            player.getInventory().setSelectedSlot(originalSlot);
        originalSlot = -1;
        PlayerUtil.INSTANCE.stopSpoof();
    }

    public void forget() {
        originalSlot = -1;
    }
}
