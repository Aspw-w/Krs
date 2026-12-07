package com.instrumentalist.krs.hacks.features.render;

import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerSkin;
import com.instrumentalist.krs.utils.value.BooleanValue;
import com.instrumentalist.krs.utils.input.Keys;

public class Capes extends Module {

    @Setting
    public static final BooleanValue customCape = new BooleanValue("Custom Cape", false);

    @Setting
    public static final BooleanValue capeOverride = new BooleanValue("Cape Override", true, customCape::get);

    @Setting
    public static final BooleanValue enchantmentGlint = new BooleanValue("Enchantment Glint", true);

    @Setting
    public static final BooleanValue oldCapeMovement = new BooleanValue("1.8 Cape Movement", true);

    private static final ClientAsset.Texture CUSTOM_CAPE = new ClientAsset.ResourceTexture(
            Identifier.fromNamespaceAndPath("krs", "cape"),
            Identifier.fromNamespaceAndPath("krs", "cape.png")
    );

    public Capes() {
        super("Capes", ModuleCategory.Render, Keys.KEY_UNKNOWN, false, false);
    }

    public static boolean isCustomCapeActive() {
        return ModuleManager.getModuleState(Capes.class) && customCape.get();
    }

    public static PlayerSkin applyCustomCape(PlayerSkin skin) {
        if (skin == null || !isCustomCapeActive() || skin.cape() != null && !capeOverride.get())
            return skin;

        return new PlayerSkin(skin.body(), CUSTOM_CAPE, CUSTOM_CAPE, skin.model(), skin.secure());
    }

    public static boolean isCapeEnabledLocally() {
        return mc.options.isModelPartEnabled(PlayerModelPart.CAPE);
    }

    @Override
    public void onDisable() {
    }

    @Override
    public void onEnable() {
    }

}
