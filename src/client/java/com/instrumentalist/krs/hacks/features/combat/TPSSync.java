package com.instrumentalist.krs.hacks.features.combat;

import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.network.ServerTps;

public class TPSSync extends Module {

    public TPSSync() {
        super("TPS Sync", ModuleCategory.Combat, Keys.KEY_UNKNOWN, false, false);
    }

    public static float applyAttackDelay(float delay) {
        if (!ModuleManager.getModuleState(TPSSync.class))
            return delay;

        return delay * (20.0F / ServerTps.tps());
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
