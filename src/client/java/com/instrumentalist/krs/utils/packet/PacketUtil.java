package com.instrumentalist.krs.utils.packet;

import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.utils.IMinecraft;
import com.mojang.logging.LogUtils;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;
import org.slf4j.Logger;

public class PacketUtil implements IMinecraft {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ThreadLocal<Set<Packet<?>>> SILENT_PACKETS = new ThreadLocal<>();
    private static boolean batching;

    public static void sendPacket(Packet<?> packet) {
        ClientPacketListener networkHandler = mc.getConnection();
        if (networkHandler == null || packet == null) return;

        networkHandler.send(normalizeRotationPacket(packet));
    }

    public static void sendPacketAsSilent(Packet<?> packet) {
        ClientPacketListener networkHandler = mc.getConnection();
        if (networkHandler == null || packet == null) return;

        Packet<?> normalizedPacket = normalizeRotationPacket(packet);
        Set<Packet<?>> packetsForThread = SILENT_PACKETS.get();
        if (packetsForThread == null) {
            packetsForThread = Collections.newSetFromMap(new IdentityHashMap<>());
            SILENT_PACKETS.set(packetsForThread);
        }
        packetsForThread.add(normalizedPacket);
        try {
            networkHandler.send(normalizedPacket);
        } finally {
            // The send hook normally consumes this marker synchronously. Remove it
            // here as well so a failed or short-circuited send cannot leak markers.
            packetsForThread.remove(normalizedPacket);
            if (packetsForThread.isEmpty())
                SILENT_PACKETS.remove();
        }
    }

    public static void sendBatch(Runnable sends) {
        ClientPacketListener networkHandler = mc.getConnection();
        if (networkHandler == null) return;

        batching = true;
        try {
            sends.run();
        } finally {
            batching = false;
            networkHandler.getConnection().flushChannel();
        }
    }

    public static boolean isBatching() {
        return batching && mc.isSameThread();
    }

    public static boolean consumeSilentPacket(Packet<?> packet) {
        if (packet == null)
            return false;

        Set<Packet<?>> packetsForThread = SILENT_PACKETS.get();
        if (packetsForThread == null)
            return false;

        boolean removed = packetsForThread.remove(packet);
        if (packetsForThread.isEmpty())
            SILENT_PACKETS.remove();
        return removed;
    }

    private static Packet<?> normalizeRotationPacket(Packet<?> packet) {
        if (Client.rotationManager == null)
            return packet;

        return Client.rotationManager.normalizeOutgoingPacket(packet);
    }

    @SuppressWarnings("unchecked")
    public static void handlePacket(Packet<?> packet) {
        ClientGamePacketListener networkHandler = mc.getConnection();
        if (networkHandler == null || packet == null) return;

        try {
            Packet<ClientGamePacketListener> typedPacket = (Packet<ClientGamePacketListener>) packet;
            typedPacket.handle(networkHandler);
        } catch (Exception e) {
            LOGGER.error("Failed to handle clientbound packet {}", packet.getClass().getName(), e);
        }
    }
}
