package com.instrumentalist.mixin.injector;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.render.LegacyRenderer;
import com.instrumentalist.krs.hacks.features.render.OldHitting;
import com.instrumentalist.krs.hacks.features.render.Camera;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.render.FirstPersonItemOverrides;
import com.instrumentalist.krs.utils.render.LegacyItemTransform;
import com.instrumentalist.mixin.oringo.ILegacyHeldItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import net.minecraft.world.item.ItemUseAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import com.instrumentalist.krs.utils.math.TimerUtil;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * First person held item state. Split out of {@code ItemInHandRenderer} in 26.3; the rendering half lives in
 * {@link FirstPersonHandsAndItemsRendererMixin}.
 */
@Mixin(FirstPersonHandsAndItems.class)
public abstract class FirstPersonHandsAndItemsMixin implements ILegacyHeldItems {

    @Shadow private ItemStack mainHandItem;

    @Shadow private ItemStack offHandItem;

    @Shadow private float mainHandHeight;

    @Shadow private float oMainHandHeight;

    @Shadow private float offHandHeight;

    @Shadow private float oOffHandHeight;

    @Shadow protected abstract boolean shouldInstantlyReplaceVisibleItem(ItemStack currentlyVisibleItem, ItemStack expectedItem, LocalPlayer player);

    @Unique
    private static float krs$equipStep() {
        return 0.4F * TimerUtil.realTickStep();
    }

    @ModifyConstant(method = "tick", constant = {@Constant(floatValue = 0.4F), @Constant(floatValue = -0.4F)})
    private float krs$timerIndependentEquipStep(float original) {
        return original * TimerUtil.realTickStep();
    }

    @Unique
    private boolean shouldKeepOldEatSwingItemVisible(LocalPlayer player) {
        return player != null
                && ModuleManager.getModuleState(Camera.class)
                && Camera.oldEatSwing.get()
                && player.isUsingItem()
                && player.getUseItem().getUseAnimation() != ItemUseAnimation.NONE;
    }

    @Unique
    private ItemStack getFirstPersonSpoofStack(LocalPlayer player) {
        Integer spoofSlot = PlayerUtil.INSTANCE.getSpoofSlot();
        if (player == null || spoofSlot == null || spoofSlot < 0 || spoofSlot > 8)
            return null;

        return player.getInventory().getItem(spoofSlot);
    }

    @Unique
    private ItemStack getMainHandTarget(LocalPlayer player) {
        if (Freecam.isHotbarActive())
            return Freecam.getHotbarStack(Freecam.getHotbarSelectedSlot());

        if (OldHitting.shouldBlock() || shouldKeepOldEatSwingItemVisible(player))
            return player.getMainHandItem();

        if (PlayerUtil.INSTANCE.getSpoofSlot() != null) {
            ItemStack spoofedStack = getFirstPersonSpoofStack(player);
            return PlayerUtil.INSTANCE.getSpoofing() && spoofedStack != null ? spoofedStack : player.getMainHandItem();
        }

        return player.getMainHandItem();
    }

    @Unique
    private void replaceVisibleItemsWithoutEquipAnimation(LocalPlayer player) {
        if (player == null || !Camera.shouldSkipEquipAnimation())
            return;

        this.mainHandItem = getMainHandTarget(player);
        this.offHandItem = player.getOffhandItem();
    }

    @Unique
    private void updateOffhandHeldItems(LocalPlayer player) {
        this.oOffHandHeight = this.offHandHeight;
        ItemStack itemStack2 = player.getOffhandItem();

        if (this.shouldInstantlyReplaceVisibleItem(this.offHandItem, itemStack2, player)) {
            this.offHandItem = itemStack2;
        }

        float h = this.offHandItem != itemStack2 ? 0.0F : 1.0F;
        this.offHandHeight += Math.clamp(h - this.offHandHeight, -krs$equipStep(), krs$equipStep());

        if (this.offHandHeight < 0.1F) {
            this.offHandItem = itemStack2;
        }
    }

    @Unique
    private void updateSpoofedHeldItems(LocalPlayer player, ItemStack mainHandTarget, boolean forceNoCooldown) {
        updateOffhandHeldItems(player);

        this.oMainHandHeight = this.mainHandHeight;
        if (mainHandTarget == null)
            return;

        if (forceNoCooldown) {
            this.mainHandItem = mainHandTarget;
            this.oMainHandHeight = 1.0F;
            this.mainHandHeight = 1.0F;
            return;
        }

        if (this.shouldInstantlyReplaceVisibleItem(this.mainHandItem, mainHandTarget, player))
            this.mainHandItem = mainHandTarget;

        if (player.isHandsBusy()) {
            this.mainHandHeight = Math.clamp(this.mainHandHeight - krs$equipStep(), 0.0F, 1.0F);
        } else {
            float targetHeight = this.mainHandItem != mainHandTarget ? 0.0F : 1.0F;
            this.mainHandHeight += Math.clamp(targetHeight - this.mainHandHeight, -krs$equipStep(), krs$equipStep());
        }

        if (this.mainHandHeight < 0.1F)
            this.mainHandItem = mainHandTarget;
    }

    @Unique
    private static final float KRS$EQUIP_RESTART_DELAY_TICKS = 4.0F;

    @Unique
    private boolean krs$forcedEquipDip;

    @Unique
    private boolean krs$equipRestartPending;

    @Unique
    private float krs$equipRestartDelay;

    @Override
    public void krs$restartMainHandEquip() {
        this.krs$equipRestartDelay = KRS$EQUIP_RESTART_DELAY_TICKS;
        this.krs$equipRestartPending = true;
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void krs$forcedEquipDipHook(LocalPlayer player, CallbackInfo ci) {
        if (player == null) return;

        if (this.krs$equipRestartPending)
            this.krs$equipRestartDelay -= TimerUtil.realTickStep();

        if (this.krs$equipRestartPending && this.krs$equipRestartDelay <= 0.0F) {
            this.krs$equipRestartPending = false;
            this.krs$forcedEquipDip = true;
            ci.cancel();
            PlayerUtil.INSTANCE.tickSpoofRelease();
            updateOffhandHeldItems(player);
            this.mainHandHeight = 1.0F;
            this.oMainHandHeight = 1.0F;
            return;
        }

        if (!this.krs$forcedEquipDip) return;

        ci.cancel();
        PlayerUtil.INSTANCE.tickSpoofRelease();
        updateOffhandHeldItems(player);

        this.oMainHandHeight = this.mainHandHeight;
        this.mainHandHeight = Math.max(this.mainHandHeight - krs$equipStep(), 0.0F);

        if (this.mainHandHeight < 0.1F) {
            this.mainHandItem = getMainHandTarget(player);
            this.krs$forcedEquipDip = false;
        }
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void firstPersonItemSpoofHook(LocalPlayer player, CallbackInfo ci) {
        PlayerUtil.INSTANCE.tickSpoofRelease();

        if (player != null && Freecam.isHotbarActive()) {
            ci.cancel();
            updateSpoofedHeldItems(player, Freecam.getHotbarStack(Freecam.getHotbarSelectedSlot()), false);
            replaceVisibleItemsWithoutEquipAnimation(player);
            return;
        }

        if (OldHitting.shouldBlock() || shouldKeepOldEatSwingItemVisible(player)) {
            ci.cancel();

            if (player == null) return;
            updateOffhandHeldItems(player);

            this.oMainHandHeight = this.mainHandHeight;
            ItemStack itemStack = player.getMainHandItem();

            if (ItemStack.matches(this.mainHandItem, itemStack))
                this.mainHandItem = itemStack;

            this.mainHandHeight += Math.clamp((this.mainHandItem == itemStack ? 1f : 0.0F) - this.mainHandHeight, -krs$equipStep(), krs$equipStep());

            if (this.mainHandHeight < 0.1F)
                this.mainHandItem = itemStack;

            replaceVisibleItemsWithoutEquipAnimation(player);
        } else if (PlayerUtil.INSTANCE.getSpoofSlot() != null && player != null) {
            ci.cancel();

            ItemStack spoofedStack = getFirstPersonSpoofStack(player);
            ItemStack itemStack = PlayerUtil.INSTANCE.getSpoofing() && spoofedStack != null ? spoofedStack : player.getMainHandItem();
            boolean spoofStateActive = PlayerUtil.INSTANCE.getSpoofSlot() != null;
            updateSpoofedHeldItems(player, itemStack, spoofStateActive);
            replaceVisibleItemsWithoutEquipAnimation(player);
        }
    }

    @Unique
    private static boolean krs$legacyEquals(ItemStack a, ItemStack b) {
        return a == b || a.isEmpty() && b.isEmpty() || LegacyRenderer.isForcedBlockSwap(a, b);
    }

    @ModifyReturnValue(method = "shouldInstantlyReplaceVisibleItem", at = @At("RETURN"))
    private boolean legacyRendererForcedBlockSwap(boolean original, ItemStack currentlyVisibleItem, ItemStack expectedItem, LocalPlayer player) {
        return original || LegacyRenderer.isForcedBlockSwap(currentlyVisibleItem, expectedItem);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void legacyRendererHideSwordBlock(LocalPlayer player, float partialTicks, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        if (player != null && player.isUsingItem() && LegacyRenderer.isSwordBlock(player.getUseItem()))
            state.useItemRemainingTicks = 0;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void legacyRendererSwapScaleHook(LocalPlayer player, float partialTicks, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        if (!LegacyRenderer.isEquipAnimationActive()) return;

        state.mainHandSwapScale = 1.0F;
        state.offHandSwapScale = 1.0F;
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void legacyRendererEquipHook(LocalPlayer player, CallbackInfo ci) {
        if (player == null || !LegacyRenderer.isEquipAnimationActive()) return;

        ci.cancel();
        this.oMainHandHeight = this.mainHandHeight;
        this.oOffHandHeight = this.offHandHeight;
        ItemStack itemstack = getMainHandTarget(player);
        ItemStack itemstack1 = player.getOffhandItem();
        boolean holdRaised = false;

        if (this.krs$reequipDelay >= 0) {
            this.mainHandItem = this.krs$reequipStack;

            if (this.krs$reequipDelay > 0) {
                this.krs$reequipDelay--;
                holdRaised = true;
            } else {
                this.krs$reequipDelay = -1;
                this.krs$reequipStack = ItemStack.EMPTY;
                this.krs$reequipPending = true;
            }
        } else if (this.mainHandItem == this.krs$lastVisibleMainHandRef && this.mainHandItem.isEmpty() && !this.krs$lastVisibleMainHand.isEmpty()) {
            this.mainHandItem = this.krs$lastVisibleMainHand;
            this.krs$lastVisibleMainHandRef = null;
        }

        boolean mainForcedSwap = !holdRaised && !this.krs$reequipPending && LegacyRenderer.isForcedBlockSwap(this.mainHandItem, itemstack);

        if (player.isHandsBusy()) {
            LegacyRenderer.tickCooledAttackStrength(player);
            this.mainHandHeight = Math.clamp(this.mainHandHeight - krs$equipStep(), 0.0F, 1.0F);
            this.offHandHeight = Math.clamp(this.offHandHeight - krs$equipStep(), 0.0F, 1.0F);
        } else {
            float f = LegacyRenderer.tickCooledAttackStrength(player);
            boolean mainEquals = this.mainHandItem == itemstack || this.mainHandItem.isEmpty() && itemstack.isEmpty() || mainForcedSwap;
            this.mainHandHeight += Math.clamp((holdRaised || mainEquals ? f * f * f : 0.0F) - this.mainHandHeight, -krs$equipStep(), krs$equipStep());
            this.offHandHeight += Math.clamp((float) (krs$legacyEquals(this.offHandItem, itemstack1) ? 1 : 0) - this.offHandHeight, -krs$equipStep(), krs$equipStep());
        }

        if (this.mainHandHeight < 0.1F && !holdRaised || mainForcedSwap) {
            this.mainHandItem = itemstack;
            this.krs$reequipPending = false;
        }

        if (this.offHandHeight < 0.1F || LegacyRenderer.isForcedBlockSwap(this.offHandItem, itemstack1))
            this.offHandItem = itemstack1;

        if (!this.mainHandItem.isEmpty()) {
            this.krs$lastVisibleMainHandRef = this.mainHandItem;
            if (!ItemStack.matches(this.krs$lastVisibleMainHand, this.mainHandItem))
                this.krs$lastVisibleMainHand = this.mainHandItem.copy();
        }

        if (this.krs$pendingMainHandReset) {
            this.mainHandHeight = 0.0F;
            this.krs$pendingMainHandReset = false;
        }

        if (this.krs$pendingOffHandReset) {
            this.offHandHeight = 0.0F;
            this.krs$pendingOffHandReset = false;
        }
    }

    @Unique
    private ItemStack krs$lastVisibleMainHand = ItemStack.EMPTY;

    @Unique
    private ItemStack krs$lastVisibleMainHandRef;

    @Unique
    private ItemStack krs$reequipStack = ItemStack.EMPTY;

    @Unique
    private int krs$reequipDelay = -1;

    @Unique
    private boolean krs$reequipPending;

    @Override
    public void krs$scheduleMainHandReequip(ItemStack visible, int delay) {
        if (visible.isEmpty() || !LegacyRenderer.isEquipAnimationActive()) return;

        this.krs$reequipStack = visible;
        this.krs$reequipDelay = delay;
    }

    @Override
    public void krs$scheduleSyncedMainHandReequip(ItemStack current, int delay) {
        if (this.mainHandItem != current) return;

        krs$scheduleMainHandReequip(current.copy(), delay);
    }

    @Unique
    private boolean krs$pendingMainHandReset;

    @Unique
    private boolean krs$pendingOffHandReset;

    @Inject(method = "itemUsed", at = @At("HEAD"), cancellable = true)
    private void legacyRendererItemUsedHook(InteractionHand hand, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && LegacyRenderer.isSwordBlock(player.getItemInHand(hand))) {
            ci.cancel();
            return;
        }

        if (!LegacyRenderer.isEquipAnimationActive() || player == null || OldHitting.shouldBlock()
                || shouldKeepOldEatSwingItemVisible(player) || PlayerUtil.INSTANCE.getSpoofSlot() != null)
            return;

        ci.cancel();

        if (hand == InteractionHand.MAIN_HAND)
            this.krs$pendingMainHandReset = true;
        else
            this.krs$pendingOffHandReset = true;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void noEquipAnimationTickHook(LocalPlayer player, CallbackInfo ci) {
        replaceVisibleItemsWithoutEquipAnimation(player);
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void noEquipAnimationExtractHook(LocalPlayer player, float partialTicks, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        replaceVisibleItemsWithoutEquipAnimation(player);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void extractSpoofedItem(LocalPlayer player, float partialTicks, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        ItemStack spoofedStack = getFirstPersonSpoofStack(player);
        if (spoofedStack == null || spoofedStack.isEmpty()) {
            FirstPersonItemOverrides.clearSpoof();
            return;
        }

        ItemDisplayContext displayContext = player.getMainArm() == HumanoidArm.RIGHT
                ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        Minecraft.getInstance().getItemModelResolver().updateForTopItem(
                FirstPersonItemOverrides.beginSpoofExtraction(spoofedStack),
                spoofedStack,
                displayContext,
                player.level(),
                player,
                player.getId() + displayContext.ordinal()
        );
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void legacyBowIconExtractStart(LocalPlayer player, float partialTicks, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        LegacyItemTransform.setExtractingFirstPerson(true);
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void legacyBowIconExtractEnd(LocalPlayer player, float partialTicks, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        LegacyItemTransform.setExtractingFirstPerson(false);
    }
}
