package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.utils.render.TexturePixels;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.core.ClientAsset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

@Mixin(SkinTextureDownloader.class)
public abstract class SkinTextureDownloaderMixin {

    @Inject(method = "registerTextureInManager", at = @At("HEAD"))
    private void krs$keepSkinPixels(ClientAsset.Texture textureId, NativeImage contents, CallbackInfoReturnable<CompletableFuture<ClientAsset.Texture>> cir) {
        TexturePixels.putCopy(textureId.texturePath(), contents);
    }
}
