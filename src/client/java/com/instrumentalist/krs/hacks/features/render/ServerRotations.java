package com.instrumentalist.krs.hacks.features.render;

import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.features.Render3DEvent;
import com.instrumentalist.krs.events.features.RenderHudEvent;
import com.instrumentalist.krs.events.features.UpdateEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.utils.value.BooleanValue;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.nanovg.NanoVGManager;
import com.instrumentalist.krs.utils.render.RenderUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.nvgu.NVGU;

import java.awt.Color;

import static org.lwjgl.nanovg.NanoVG.nvgBeginPath;
import static org.lwjgl.nanovg.NanoVG.nvgClosePath;
import static org.lwjgl.nanovg.NanoVG.nvgFill;
import static org.lwjgl.nanovg.NanoVG.nvgFillColor;
import static org.lwjgl.nanovg.NanoVG.nvgLineTo;
import static org.lwjgl.nanovg.NanoVG.nvgMoveTo;

public class ServerRotations extends Module {
    @Setting
    public static final BooleanValue vanillaBody = new BooleanValue("Vanilla Body", false);

    @Setting
    public static final BooleanValue capeMovementCorrection = new BooleanValue("Cape Movement Correction", false);

    @Setting
    public static final BooleanValue headInterpolation = new BooleanValue("Head Interpolation", false);

    @Setting
    public static final BooleanValue firstPersonIndicator = new BooleanValue("First Person Indicator", false);

    private static final float ARROW_RADIUS = 28f;

    private final float[] projected = new float[3];
    private boolean indicatorVisible;
    private boolean indicatorOnScreen;
    private float indicatorX;
    private float indicatorY;
    private float indicatorAngle;
    private float indicatorAlpha;

    private static float prevHeadPitch;
    private static float headPitch;
    private static boolean headPitchReady = false;

    public ServerRotations() {
        super("Server Rotations", ModuleCategory.Render, Keys.KEY_UNKNOWN, true, false);
    }

    public static boolean shouldUseVanilla() {
        return ModuleManager.getModuleState(ServerRotations.class) && vanillaBody.get();
    }

    public static boolean shouldInterpolateHead() {
        return headPitchReady && headInterpolation.get() && ModuleManager.getModuleState(ServerRotations.class);
    }

    public static float getInterpolatedHeadPitch(float partialTicks) {
        return Mth.lerp(partialTicks, prevHeadPitch, headPitch);
    }

    @Override
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null) {
            headPitchReady = false;
            return;
        }

        float pitch = mc.player.getXRot();
        if (!headPitchReady) {
            prevHeadPitch = pitch;
            headPitch = pitch;
            headPitchReady = true;
            return;
        }

        prevHeadPitch = headPitch;
        headPitch = pitch;
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        indicatorVisible = false;
        if (!firstPersonIndicator.get() || mc.player == null || mc.level == null || Client.rotationManager == null)
            return;
        if (!mc.options.getCameraType().isFirstPerson() || ModuleManager.getModuleState(Freecam.class))
            return;
        if (!Client.rotationManager.isRotating() || !RenderUtil.shouldRenderWorldHudOverlays())
            return;

        float partialTicks = event.selfPartialTicks;
        float serverYaw = Client.rotationManager.getInterpolatedYaw(partialTicks);
        float serverPitch = Client.rotationManager.getInterpolatedPitch(partialTicks);
        float yawDiff = Mth.wrapDegrees(serverYaw - mc.player.getViewYRot(partialTicks));
        float pitchDiff = serverPitch - mc.player.getViewXRot(partialTicks);
        float difference = (float) Math.sqrt(yawDiff * yawDiff + pitchDiff * pitchDiff);

        indicatorAlpha = Math.clamp((difference - 0.5f) / 2.5f, 0f, 1f);
        if (indicatorAlpha <= 0f)
            return;

        Vec3 camera = mc.gameRenderer.mainCamera().position();
        Vec3 target = camera.add(Vec3.directionFromRotation(serverPitch, serverYaw).scale(16.0));
        indicatorOnScreen = RenderUtil.INSTANCE.renderedWorldToScreen(target.x, target.y, target.z, projected);
        if (indicatorOnScreen) {
            indicatorX = NanoVGManager.fromFramebufferX(projected[0]);
            indicatorY = NanoVGManager.fromFramebufferY(projected[1]);
        } else {
            indicatorAngle = (float) Math.atan2(pitchDiff, yawDiff);
        }
        indicatorVisible = true;
    }

    @Override
    public void onRenderHud(RenderHudEvent event) {
        if (!indicatorVisible)
            return;

        Client.nanoVgManager.loadWorldAnchored(this::drawIndicator);
    }

    private void drawIndicator(NVGU vg) {
        float centerX = NanoVGManager.getScaledScreenWidth() / 2f;
        float centerY = NanoVGManager.getScaledScreenHeight() / 2f;
        int alpha = Math.round(indicatorAlpha * 255f);

        if (indicatorOnScreen) {
            vg.line(centerX, centerY, indicatorX, indicatorY, 1f, new Color(255, 255, 255, Math.round(alpha * 0.25f)));
            vg.roundedRectangle(indicatorX - 4f, indicatorY - 4f, 8f, 8f, 4f, new Color(0, 0, 0, Math.round(alpha * 0.55f)));
            vg.roundedRectangle(indicatorX - 2.5f, indicatorY - 2.5f, 5f, 5f, 2.5f, new Color(255, 255, 255, alpha));
            return;
        }

        float dirX = (float) Math.cos(indicatorAngle);
        float dirY = (float) Math.sin(indicatorAngle);
        float tipX = centerX + dirX * (ARROW_RADIUS + 7f);
        float tipY = centerY + dirY * (ARROW_RADIUS + 7f);
        float baseX = centerX + dirX * ARROW_RADIUS;
        float baseY = centerY + dirY * ARROW_RADIUS;
        float sideX = -dirY * 4.5f;
        float sideY = dirX * 4.5f;

        long handle = vg.getHandle();
        nvgBeginPath(handle);
        nvgMoveTo(handle, tipX, tipY);
        nvgLineTo(handle, baseX + sideX, baseY + sideY);
        nvgLineTo(handle, baseX - sideX, baseY - sideY);
        nvgClosePath(handle);
        nvgFillColor(handle, vg.createAndStoreColour(new Color(255, 255, 255, alpha)));
        nvgFill(handle);
    }

    @Override
    public void onWorld(WorldEvent event) {
        headPitchReady = false;
    }

    @Override
    public void onDisable() {
        headPitchReady = false;
    }

    @Override
    public void onEnable() {
        headPitchReady = false;
    }
}
