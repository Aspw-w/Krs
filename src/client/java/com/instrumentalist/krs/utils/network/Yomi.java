package com.instrumentalist.krs.utils.network;

import com.instrumentalist.krs.utils.ChatUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.json.JSONObject;
import oshi.hardware.ComputerSystem;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.spi.SystemInfoFactory;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class Yomi implements WebSocket.Listener {
    private static final URI ENDPOINT = URI.create("wss://krsclient.download/yomi/");
    private static final int TIMEOUT_SECONDS = 10;
    private static final int PING_INTERVAL_SECONDS = 30;
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "krs-yomi");
        thread.setDaemon(true);
        return thread;
    });
    private static WebSocket socket;
    private static volatile boolean responsive;
    private static boolean loggedIn;
    private static String hardwareId;

    private final StringBuilder buffer = new StringBuilder();

    private Yomi() {
    }

    public static void start() {
        EXECUTOR.scheduleWithFixedDelay(() -> {
            if (socket != null && !responsive)
                socket.abort();
            try {
                WebSocket current = connection();
                responsive = false;
                current.sendPing(ByteBuffer.allocate(0)).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception ignored) {
            }
        }, 0, PING_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    public static void send(String text) {
        if (text.isBlank())
            return;

        String message = new JSONObject()
                .put("text", text)
                .toString();
        EXECUTOR.execute(() -> {
            try {
                connection().sendText(message, true).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception ignored) {
                print(Component.literal("Failed to send message"));
            }
        });
    }

    public static void shutdown() {
        EXECUTOR.shutdownNow();
        CLIENT.shutdownNow();
    }

    private static WebSocket connection() throws Exception {
        if (socket == null || socket.isInputClosed() || socket.isOutputClosed()) {
            String registration = new JSONObject()
                    .put("name", new File(System.getProperty("user.home")).getName())
                    .put("id", hardwareId())
                    .put("login", !loggedIn)
                    .toString();
            WebSocket opened = CLIENT.newWebSocketBuilder()
                    .buildAsync(ENDPOINT, new Yomi())
                    .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            opened.sendText(registration, true).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            socket = opened;
            responsive = true;
            loggedIn = true;
        }
        return socket;
    }

    private static String hardwareId() {
        if (hardwareId == null) {
            try {
                HardwareAbstractionLayer hardware = SystemInfoFactory.create().getHardware();
                ComputerSystem computer = hardware.getComputerSystem();
                String source = String.join("|",
                        computer.getHardwareUUID(),
                        computer.getBaseboard().getSerialNumber(),
                        hardware.getProcessor().getProcessorIdentifier().getProcessorID());
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
                hardwareId = HexFormat.of().formatHex(hash, 0, 8);
            } catch (Throwable ignored) {
                hardwareId = "";
            }
        }
        return hardwareId;
    }

    private static void print(MutableComponent message) {
        ChatUtil.printModifiedChat(Component.literal("[Yomi] ").withStyle(ChatFormatting.GRAY)
                .append(message.withStyle(ChatFormatting.WHITE)));
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        buffer.append(data);
        if (last) {
            JSONObject message = new JSONObject(buffer.toString());
            buffer.setLength(0);
            String text = message.getString("text");
            print(switch (message.getString("type")) {
                case "chat" -> Component.literal(message.getString("name") + ": " + text);
                case "announce" -> Component.literal("Announcement: " + text).withStyle(ChatFormatting.BOLD);
                default -> Component.literal(text);
            });
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
        responsive = true;
        webSocket.request(1);
        return null;
    }
}
