package com.instrumentalist.krs.utils.network;

import com.instrumentalist.krs.utils.IMinecraft;
import net.minecraft.client.multiplayer.ClientLevel;

import java.lang.ref.WeakReference;
import java.util.Locale;

public final class ServerTps implements IMinecraft {
    private static final int WINDOW = 6;
    private static final long LAG_THRESHOLD_NANOS = 1_500_000_000L;

    private static final long[] gameTimes = new long[WINDOW];
    private static final long[] receivedNanos = new long[WINDOW];
    private static int count;
    private static int head;
    private static WeakReference<ClientLevel> trackedLevel = new WeakReference<>(null);

    private ServerTps() {
    }

    public static void onTimeUpdate(long gameTime) {
        ClientLevel level = mc.level;
        long now = System.nanoTime();
        if (level != trackedLevel.get()) {
            trackedLevel = new WeakReference<>(level);
            count = 0;
        }

        if (count > 0) {
            int last = (head - 1 + WINDOW) % WINDOW;
            long ticks = gameTime - gameTimes[last];
            double seconds = (now - receivedNanos[last]) / 1.0E9;
            if (ticks < 0 || ticks > seconds * 20.0 * 2.0 + 40.0)
                count = 0;
        }

        gameTimes[head] = gameTime;
        receivedNanos[head] = now;
        head = (head + 1) % WINDOW;
        count = Math.min(WINDOW, count + 1);
    }

    public static String text() {
        if (mc.level == null || mc.level != trackedLevel.get() || count < 2)
            return "-- TPS";

        int last = (head - 1 + WINDOW) % WINDOW;
        long sinceLast = System.nanoTime() - receivedNanos[last];
        if (sinceLast >= LAG_THRESHOLD_NANOS)
            return String.format(Locale.ROOT, "Lag %.1fs", sinceLast / 1.0E9);

        int first = (head - count + WINDOW) % WINDOW;
        double seconds = (receivedNanos[last] - receivedNanos[first]) / 1.0E9;
        if (seconds <= 0.0)
            return "-- TPS";
        double tps = Math.clamp((gameTimes[last] - gameTimes[first]) / seconds, 0.0, 20.0);
        return String.format(Locale.ROOT, "%.1f TPS", tps);
    }

    public static float tps() {
        if (mc.level == null || mc.level != trackedLevel.get() || count < 2)
            return 20.0F;

        int last = (head - 1 + WINDOW) % WINDOW;
        int first = (head - count + WINDOW) % WINDOW;
        double seconds = (receivedNanos[last] - receivedNanos[first]) / 1.0E9;
        if (seconds <= 0.0)
            return 20.0F;
        return (float) Math.clamp((gameTimes[last] - gameTimes[first]) / seconds, 1.0, 20.0);
    }

    public static String[] widthSamples() {
        return new String[]{"20.0 TPS", "Lag 00.0s", "-- TPS"};
    }
}
