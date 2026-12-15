package com.instrumentalist.krs.hacks.features.world;

import com.instrumentalist.krs.events.features.ReceivedPacketEvent;
import com.instrumentalist.krs.events.features.UpdateEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.hacks.features.combat.AntiBot;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.math.MSTimer;
import com.instrumentalist.krs.utils.packet.PacketUtil;
import com.instrumentalist.krs.utils.value.IntValue;
import com.instrumentalist.krs.utils.value.ListValue;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public class ReportAbuse extends Module {

    public ReportAbuse() {
        super("Report Abuse", ModuleCategory.World, Keys.KEY_UNKNOWN, false, true);
    }

    @Setting
    private static final ListValue mode = new ListValue("Mode", new String[]{"Cubecraft"}, "Cubecraft");

    @Setting
    private static final IntValue delay = new IntValue("Delay", 3000, 500, 30000, "ms");

    @Setting
    private static final IntValue timeout = new IntValue("Timeout", 5000, 1000, 15000, "ms");

    private enum Stage {
        IDLE,
        WAITING_MENU,
        SELECT_REASON,
        WAITING_SUBMIT,
        SUBMIT
    }

    private static final String REASON = "fly";
    private static final String SUBMIT = "submit report";

    private final Set<String> reported = new HashSet<>();
    private final MSTimer delayTimer = new MSTimer();
    private final MSTimer stageTimer = new MSTimer();

    private volatile Stage stage = Stage.IDLE;
    private volatile int containerId = -1;
    private volatile int staleContainerId = -1;
    private volatile int stateId;
    private volatile int reasonSlot = -1;
    private volatile int submitSlot = -1;
    private volatile int menuSlots = -1;

    @Override
    public void onEnable() {
        reset();
        delayTimer.reset();
    }

    @Override
    public void onDisable() {
        closeMenu();
        reset();
    }

    @Override
    public String tag() {
        return mode.get();
    }

    @Override
    public void onWorld(WorldEvent event) {
        reported.clear();
        staleContainerId = -1;
        reset();
        delayTimer.reset();
    }

    @Override
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;

        if (mode.get().equalsIgnoreCase("cubecraft"))
            updateCubecraft();
    }

    private void updateCubecraft() {
        switch (stage) {
            case IDLE -> {
                if (!delayTimer.hasTimePassed(delay.get())) return;

                String target = pickTarget();
                if (target == null) return;

                reported.add(target.toLowerCase(Locale.ROOT));
                mc.player.connection.sendCommand("report " + target);
                stage = Stage.WAITING_MENU;
                stageTimer.reset();
            }
            case SELECT_REASON -> {
                click(reasonSlot);
                stage = Stage.WAITING_SUBMIT;
                stageTimer.reset();
            }
            case SUBMIT -> {
                click(submitSlot);
                closeMenu();
                finish();
            }
            default -> {
                if (stageTimer.hasTimePassed(timeout.get())) {
                    closeMenu();
                    finish();
                }
            }
        }
    }

    @Override
    public void onReceivedPacket(ReceivedPacketEvent event) {
        Packet<?> packet = event.packet;

        if (packet instanceof ClientboundContainerClosePacket staleClose && staleContainerId != -1 && staleClose.getContainerId() == staleContainerId) {
            staleContainerId = -1;
            event.cancel();
            return;
        }

        if (stage == Stage.IDLE) return;

        if (packet instanceof ClientboundOpenScreenPacket open) {
            if (!open.getTitle().getString().contains("Report")) return;

            containerId = open.getContainerId();
            menuSlots = -1;
            stageTimer.reset();
            event.cancel();
            return;
        }

        if (containerId == -1) return;

        if (packet instanceof ClientboundContainerSetContentPacket content && content.containerId() == containerId) {
            event.cancel();
            stateId = content.stateId();

            List<ItemStack> items = content.items();
            menuSlots = Math.max(0, items.size() - 36);
            for (int i = 0; i < items.size(); i++)
                inspectSlot(i, items.get(i));
        } else if (packet instanceof ClientboundContainerSetSlotPacket slot && slot.getContainerId() == containerId) {
            event.cancel();
            stateId = slot.getStateId();
            inspectSlot(slot.getSlot(), slot.getItem());
        } else if (packet instanceof ClientboundContainerClosePacket close && close.getContainerId() == containerId) {
            event.cancel();
            if (stage != Stage.SUBMIT)
                finish();
        }
    }

    private void inspectSlot(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;

        String name = normalize(stack.getHoverName().getString());
        boolean inMenu = menuSlots < 0 || slot < menuSlots;

        if (stage == Stage.WAITING_MENU && (name.equals(REASON) || inMenu && stack.is(Items.FEATHER))) {
            reasonSlot = slot;
            stage = Stage.SELECT_REASON;
        } else if (stage == Stage.WAITING_SUBMIT && (name.equals(SUBMIT) || inMenu && stack.is(Items.EMERALD))) {
            submitSlot = slot;
            stage = Stage.SUBMIT;
        }
    }

    private String pickTarget() {
        List<String> candidates = new ArrayList<>();
        boolean antiBot = ModuleManager.getModuleState(AntiBot.class);

        for (Player player : mc.level.players()) {
            if (player == mc.player) continue;
            if (antiBot && AntiBot.inBotList(player)) continue;

            String name = player.getGameProfile().name();
            if (name == null || name.isBlank()) continue;
            if (name.toLowerCase(Locale.ROOT).contains("npc")) continue;
            if (reported.contains(name.toLowerCase(Locale.ROOT))) continue;

            candidates.add(name);
        }

        if (candidates.isEmpty()) return null;
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    private void click(int slot) {
        if (containerId == -1 || slot < 0) return;

        PacketUtil.sendPacket(new ServerboundContainerClickPacket(
                containerId,
                stateId,
                (short) slot,
                (byte) 0,
                ContainerInput.PICKUP,
                new Int2ObjectOpenHashMap<>(),
                HashedStack.EMPTY
        ));
    }

    private void closeMenu() {
        if (containerId != -1)
            PacketUtil.sendPacket(new ServerboundContainerClosePacket(containerId));
    }

    private void finish() {
        if (containerId != -1)
            staleContainerId = containerId;
        reset();
        delayTimer.reset();
    }

    private void reset() {
        stage = Stage.IDLE;
        containerId = -1;
        stateId = 0;
        reasonSlot = -1;
        submitSlot = -1;
        menuSlots = -1;
    }

    private static String normalize(String text) {
        String stripped = ChatFormatting.stripFormatting(text);
        if (stripped == null) return "";

        StringBuilder builder = new StringBuilder();
        for (char c : stripped.toLowerCase(Locale.ROOT).toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_')
                builder.append(c);
            else if (c == ' ' && builder.length() > 0 && builder.charAt(builder.length() - 1) != ' ')
                builder.append(' ');
        }
        return builder.toString().trim();
    }
}
