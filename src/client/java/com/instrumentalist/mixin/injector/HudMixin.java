package com.instrumentalist.mixin.injector;

import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.dev.TextDebugger;
import com.instrumentalist.krs.hacks.features.render.HUDHider;
import com.instrumentalist.krs.hacks.features.render.Interface;
import com.instrumentalist.krs.utils.render.VanillaHudStyle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import java.util.Comparator;
import java.util.List;
import com.instrumentalist.krs.hacks.features.render.NoRender;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.utils.ServerAddressSpoof;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.contextualbar.ContextualBar;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Team;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.features.RenderHudEvent;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Unique;
import java.util.Collection;
import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.core.Holder;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;

@Mixin(Hud.class)
public abstract class HudMixin implements IMinecraft {
    @Inject(method = "extractVignette", at = @At("HEAD"), cancellable = true)
    private void noRenderVignette(GuiGraphicsExtractor graphics, Entity camera, CallbackInfo ci) {
        if (NoRender.active(NoRender.vignette))
            ci.cancel();
    }

    @Inject(method = "extractPortalOverlay", at = @At("HEAD"), cancellable = true)
    private void noRenderPortalOverlay(GuiGraphicsExtractor graphics, float alpha, CallbackInfo ci) {
        if (NoRender.active(NoRender.portalOverlay))
            ci.cancel();
    }

    @Inject(method = "extractConfusionOverlay", at = @At("HEAD"), cancellable = true)
    private void noRenderConfusionOverlay(GuiGraphicsExtractor graphics, float strength, CallbackInfo ci) {
        if (NoRender.active(NoRender.portalOverlay))
            ci.cancel();
    }

    @Inject(method = "extractScoreboardSidebar", at = @At("HEAD"), cancellable = true)
    private void hideScoreboard(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (ModuleManager.getModuleState(HUDHider.class) && HUDHider.board.get()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractBossOverlay", at = @At("HEAD"), cancellable = true)
    private void hideBossBar(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (ModuleManager.getModuleState(HUDHider.class) && HUDHider.bos.get()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractOverlayMessage", at = @At("HEAD"), cancellable = true)
    private void hideActionBar(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (ModuleManager.getModuleState(HUDHider.class) && HUDHider.bar.get()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractTitle", at = @At("HEAD"), cancellable = true)
    private void hideTitle(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (ModuleManager.getModuleState(HUDHider.class) && HUDHider.titled.get()) {
            ci.cancel();
        }
    }

    @Shadow
    @Final
    private static Comparator<PlayerScoreEntry> SCORE_DISPLAY_ORDER;

    @Inject(method = "displayScoreboardSidebar", at = @At("HEAD"), cancellable = true)
    private void krs$styledSidebar(GuiGraphicsExtractor graphics, Objective objective, CallbackInfo ci) {
        if (!Interface.styleScoreboard())
            return;

        boolean raw = TextDebugger.scoreboardActive();
        Scoreboard scoreboard = objective.getScoreboard();
        List<PlayerScoreEntry> entries = scoreboard.listPlayerScores(objective).stream()
                .filter(entry -> !entry.isHidden())
                .sorted(SCORE_DISPLAY_ORDER)
                .limit(15L)
                .toList();
        Component[] names = new Component[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            PlayerScoreEntry entry = entries.get(i);
            PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
            Component name = ServerAddressSpoof.scoreboard(PlayerTeam.formatNameForTeam(team, entry.ownerName()));
            names[i] = raw ? TextDebugger.raw(name) : name;
        }
        Component displayName = ServerAddressSpoof.scoreboard(objective.getDisplayName());
        Component title = raw ? TextDebugger.raw(displayName) : displayName;
        if (VanillaHudStyle.scoreboard(graphics, title, names))
            ci.cancel();
    }

    @WrapOperation(method = "displayScoreboardSidebar", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/scores/Objective;getDisplayName()Lnet/minecraft/network/chat/Component;"))
    private Component rawSidebarTitle(Objective objective, Operation<Component> original) {
        Component title = ServerAddressSpoof.scoreboard(original.call(objective));
        return TextDebugger.scoreboardActive() ? TextDebugger.raw(title) : title;
    }

    @WrapOperation(method = "lambda$displayScoreboardSidebar$1", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/scores/PlayerTeam;formatNameForTeam(Lnet/minecraft/world/scores/Team;Lnet/minecraft/network/chat/Component;)Lnet/minecraft/network/chat/MutableComponent;"))
    private MutableComponent rawSidebarName(Team team, Component name, Operation<MutableComponent> original) {
        Component spoofed = ServerAddressSpoof.scoreboard(original.call(team, name));
        MutableComponent formatted = spoofed instanceof MutableComponent mutable ? mutable : spoofed.copy();
        return TextDebugger.scoreboardActive() ? TextDebugger.raw(formatted) : formatted;
    }

    @WrapOperation(method = "lambda$displayScoreboardSidebar$1", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/scores/PlayerScoreEntry;formatValue(Lnet/minecraft/network/chat/numbers/NumberFormat;)Lnet/minecraft/network/chat/MutableComponent;"))
    private MutableComponent rawSidebarScore(PlayerScoreEntry entry, NumberFormat format, Operation<MutableComponent> original) {
        MutableComponent score = original.call(entry, format);
        return TextDebugger.scoreboardActive() ? TextDebugger.raw(score) : score;
    }

    @Shadow
    @Final
    private static Identifier HOTBAR_SPRITE;

    @Shadow
    @Final
    private static Identifier HOTBAR_SELECTION_SPRITE;

    @Shadow
    @Final
    private static Identifier HOTBAR_OFFHAND_LEFT_SPRITE;

    @Shadow
    @Final
    private static Identifier HOTBAR_OFFHAND_RIGHT_SPRITE;

    @Shadow
    @Final
    private static Identifier HOTBAR_ATTACK_INDICATOR_BACKGROUND_SPRITE;

    @Shadow
    private int toolHighlightTimer;

    @Shadow
    private ItemStack lastToolHighlight;

    @Inject(method = "extractHotbarAndDecorations", at = @At("HEAD"))
    private void krs$beginStyledHotbar(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        VanillaHudStyle.beginHotbar(Interface.styleHotbar());
    }

    @Inject(method = "extractHotbarAndDecorations", at = @At("RETURN"))
    private void krs$endStyledHotbar(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        VanillaHudStyle.endHotbar(graphics);
    }

    @WrapOperation(method = "extractHotbarAndDecorations", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/contextualbar/ContextualBar;extractExperienceLevel(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;I)V"))
    private void krs$styledExperienceLevel(GuiGraphicsExtractor graphics, Font font, int level, Operation<Void> original) {
        if (VanillaHudStyle.hotbarActive())
            VanillaHudStyle.hotbarLevel(level);
        else
            original.call(graphics, font, level);
    }

    @Inject(method = "extractSelectedItemName", at = @At("HEAD"), cancellable = true)
    private void krs$styledSelectedItemName(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (!VanillaHudStyle.hotbarActive())
            return;
        ci.cancel();
        if (toolHighlightTimer <= 0 || lastToolHighlight.isEmpty())
            return;
        MutableComponent name = Component.empty().append(lastToolHighlight.getHoverName()).withStyle(lastToolHighlight.getRarity().color());
        if (lastToolHighlight.has(DataComponents.CUSTOM_NAME))
            name.withStyle(ChatFormatting.ITALIC);
        int y = graphics.guiHeight() - 59;
        if (!mc.gameMode.canHurtPlayer())
            y += 14;
        VanillaHudStyle.hotbarItemName(name, Math.min(255, toolHighlightTimer * 256f / 10f) / 255f, y);
    }

    @WrapOperation(method = "extractItemHotbar", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
    private void krs$styledHotbarSprite(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier sprite, int x, int y, int width, int height, Operation<Void> original) {
        if (!VanillaHudStyle.hotbarActive()) {
            original.call(graphics, pipeline, sprite, x, y, width, height);
            return;
        }
        if (sprite.equals(HOTBAR_SPRITE))
            VanillaHudStyle.hotbar(graphics, x, y, width, height);
        else if (sprite.equals(HOTBAR_SELECTION_SPRITE))
            VanillaHudStyle.hotbarSelection(graphics, x, y, width, height);
        else if (sprite.equals(HOTBAR_OFFHAND_LEFT_SPRITE))
            VanillaHudStyle.hotbarOffhand(graphics, x, y, true);
        else if (sprite.equals(HOTBAR_OFFHAND_RIGHT_SPRITE))
            VanillaHudStyle.hotbarOffhand(graphics, x, y, false);
        else if (sprite.equals(HOTBAR_ATTACK_INDICATOR_BACKGROUND_SPRITE))
            VanillaHudStyle.hotbarAttackBackground(graphics, x, y, width, height);
        else
            original.call(graphics, pipeline, sprite, x, y, width, height);
    }

    @WrapOperation(method = "extractItemHotbar", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIIIIIII)V"))
    private void krs$styledHotbarAttackProgress(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier sprite, int textureWidth, int textureHeight, int u, int v, int x, int y, int width, int height, Operation<Void> original) {
        if (VanillaHudStyle.hotbarActive())
            VanillaHudStyle.hotbarAttackProgress(height, textureHeight);
        else
            original.call(graphics, pipeline, sprite, textureWidth, textureHeight, u, v, x, y, width, height);
    }

    @WrapOperation(method = "extractTitle", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;textWithBackdrop(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIII)V", ordinal = 0))
    private void krs$styledTitle(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int width, int color, Operation<Void> original) {
        if (Interface.styleTitle())
            VanillaHudStyle.title(graphics, text, false, color);
        else
            original.call(graphics, font, text, x, y, width, color);
    }

    @WrapOperation(method = "extractTitle", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;textWithBackdrop(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIII)V", ordinal = 1))
    private void krs$styledSubtitle(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int width, int color, Operation<Void> original) {
        if (Interface.styleTitle())
            VanillaHudStyle.title(graphics, text, true, color);
        else
            original.call(graphics, font, text, x, y, width, color);
    }

    @WrapOperation(method = "extractOverlayMessage", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;textWithBackdrop(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIII)V"))
    private void krs$styledActionBar(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int width, int color, Operation<Void> original) {
        if (Interface.styleActionBar())
            VanillaHudStyle.actionBar(graphics, text, color);
        else
            original.call(graphics, font, text, x, y, width, color);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;nextStratum()V", ordinal = 0))
    private void krs$markHudLayerSplit(GuiGraphicsExtractor graphics, Operation<Void> original) {
        original.call(graphics);
        VanillaHudStyle.markHudSplit(graphics.guiRenderState);
    }

    @Inject(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Hud;extractHotbarAndDecorations(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", shift = At.Shift.AFTER))
    private void krs$markHudTextLayer(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        VanillaHudStyle.markHudTextSplit(graphics);
    }

    @Shadow @Final private Minecraft minecraft;

    @Shadow @Final private static Identifier EFFECT_BACKGROUND_AMBIENT_SPRITE;

    @Shadow @Final private static Identifier EFFECT_BACKGROUND_SPRITE;

    @Unique private List<MobEffectInstance> krs$sortedEffects;
    @Unique private Identifier[] krs$effectSprites;
    @Unique private int[] krs$effectIconX;
    @Unique private int[] krs$effectIconY;
    @Unique private float[] krs$effectIconAlpha;
    @Unique private static final Comparator<MobEffectInstance> KRS_EFFECT_ORDER = Comparator.reverseOrder();

    @Inject(method = "extractRenderState", at = @At(value = "HEAD"))
    public void renderHud(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (Client.eventManager == null || !Client.eventManager.hasListeners(RenderHudEvent.class))
            return;

        DeltaTracker tickCounter = this.minecraft.getDeltaTracker();
        RenderHudEvent event = new RenderHudEvent(tickCounter.getGameTimeDeltaPartialTick(true));
        Client.eventManager.call(event);
    }

    @ModifyExpressionValue(method = "extractItemHotbar", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;getSelectedSlot()I"))
    private int krs$spoofHotbarSelection(int original) {
        if (Freecam.isHotbarActive())
            return Freecam.getHotbarSelectedSlot();
        if (this.minecraft.player != null && this.minecraft.getCameraEntity() == this.minecraft.player && PlayerUtil.INSTANCE.hasVisualSpoofSlot())
            return PlayerUtil.INSTANCE.getSpoofSlot();
        return original;
    }

    @ModifyExpressionValue(method = "tick()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;getSelectedItem()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack krs$spoofToolHighlight(ItemStack original) {
        if (Freecam.isHotbarActive())
            return Freecam.getHotbarStack(Freecam.getHotbarSelectedSlot());
        if (this.minecraft.player != null && PlayerUtil.INSTANCE.hasVisualSpoofSlot())
            return this.minecraft.player.getInventory().getItem(PlayerUtil.INSTANCE.getSpoofSlot());
        return original;
    }

    @WrapOperation(method = "extractItemHotbar", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;getItem(I)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack krs$freecamHotbarItems(Inventory inventory, int slot, Operation<ItemStack> original) {
        if (Freecam.isHotbarActive())
            return Freecam.getHotbarStack(slot);
        return original.call(inventory, slot);
    }

    @Inject(at = @At("HEAD"), method = "extractTextureOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;F)V", cancellable = true)
    private void antiBlindHook(GuiGraphicsExtractor context, Identifier texture, float opacity, CallbackInfo ci) {
        if (NoRender.active(NoRender.pumpkin))
            ci.cancel();
    }

    @Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true)
    private void disableStatusEffectOverlay(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (ModuleManager.getModuleState(Interface.class)) {
            DeltaTracker tickCounter = this.minecraft.getDeltaTracker();
            ci.cancel();
            if (!Interface.someInformation.get()) {
                context.pose().pushMatrix();
                try {
                    context.pose().translate(0.0F, mc.getWindow().getGuiScaledHeight() - 26.0F);
                    this.customRenderStatusEffectOverlay(context, tickCounter);
                } finally {
                    context.pose().popMatrix();
                }
            }
        }
    }

    @Unique
    private void customRenderStatusEffectOverlay(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        if (this.minecraft.player == null)
            return;

        Collection<MobEffectInstance> collection = this.minecraft.player.getActiveEffects();
        if (krs$sortedEffects == null) krs$sortedEffects = new ArrayList<>();
        if (krs$effectSprites == null) krs$effectSprites = new Identifier[8];
        if (krs$effectIconX == null) krs$effectIconX = new int[8];
        if (krs$effectIconY == null) krs$effectIconY = new int[8];
        if (krs$effectIconAlpha == null) krs$effectIconAlpha = new float[8];
        krs$sortedEffects.clear();
        if (!collection.isEmpty() && (this.minecraft.gui.screen() == null || !this.minecraft.gui.screen().showsActiveEffects())) {
            int i = 0;
            int j = 0;
            int iconCount = 0;

            krs$sortedEffects.addAll(collection);
            krs$sortedEffects.sort(KRS_EFFECT_ORDER);

            for (MobEffectInstance statusEffectInstance : krs$sortedEffects) {
                Holder<MobEffect> registryEntry = statusEffectInstance.getEffect();
                if (statusEffectInstance.showIcon()) {
                    int k = context.guiWidth();
                    int l = 1;

                    if (((MobEffect)registryEntry.value()).isBeneficial()) {
                        ++i;
                        k -= 25 * i;
                    } else {
                        ++j;
                        k -= 25 * j;
                        l -= 26;
                    }

                    float f = 1.0F;
                    if (statusEffectInstance.isAmbient()) {
                        context.blitSprite(GuiPipeline.TEXTURED, EFFECT_BACKGROUND_AMBIENT_SPRITE, k, l, 24, 24);
                    } else {
                        context.blitSprite(GuiPipeline.TEXTURED, EFFECT_BACKGROUND_SPRITE, k, l, 24, 24);
                        if (statusEffectInstance.endsWithin(200)) {
                            int m = statusEffectInstance.getDuration();
                            int n = 10 - m / 20;
                            f = Math.clamp((float)m / 10.0F / 5.0F * 0.5F, 0.0F, 0.5F) + Mth.cos((float)m * (float)Math.PI / 5.0F) * Math.clamp((float)n / 10.0F * 0.25F, 0.0F, 0.25F);
                            f = Math.clamp(f, 0.0F, 1.0F);
                        }
                    }

                    Identifier sprite = Hud.getMobEffectSprite(registryEntry);
                    krs$ensureEffectIconCapacity(iconCount + 1);
                    krs$effectSprites[iconCount] = sprite;
                    krs$effectIconX[iconCount] = k + 3;
                    krs$effectIconY[iconCount] = l + 3;
                    krs$effectIconAlpha[iconCount] = f;
                    iconCount++;
                }
            }

            try {
                for (int index = 0; index < iconCount; index++) {
                    int color = ARGB.white(krs$effectIconAlpha[index]);
                    context.blitSprite(GuiPipeline.TEXTURED, krs$effectSprites[index], krs$effectIconX[index], krs$effectIconY[index], 18, 18, color);
                }
            } finally {
                Arrays.fill(krs$effectSprites, 0, iconCount, null);
            }
        }
    }

    @Unique
    private void krs$ensureEffectIconCapacity(int requiredCapacity) {
        if (requiredCapacity <= krs$effectSprites.length)
            return;

        int newCapacity = Math.max(requiredCapacity, krs$effectSprites.length * 2);
        krs$effectSprites = Arrays.copyOf(krs$effectSprites, newCapacity);
        krs$effectIconX = Arrays.copyOf(krs$effectIconX, newCapacity);
        krs$effectIconY = Arrays.copyOf(krs$effectIconY, newCapacity);
        krs$effectIconAlpha = Arrays.copyOf(krs$effectIconAlpha, newCapacity);
    }
}
