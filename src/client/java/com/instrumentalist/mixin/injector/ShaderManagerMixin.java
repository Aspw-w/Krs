package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.render.LegacyGlint;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ShaderManager.class)
public abstract class ShaderManagerMixin {

    @ModifyExpressionValue(method = "loadShader", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;"))
    private static String legacyRendererGlintShaderHook(String contents, @Local(argsOnly = true) Identifier location) {
        if (!location.getNamespace().equals(Identifier.DEFAULT_NAMESPACE))
            return contents;

        return LegacyGlint.patchShader(location.getPath(), contents);
    }
}
