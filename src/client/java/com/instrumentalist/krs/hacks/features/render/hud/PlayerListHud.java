package com.instrumentalist.krs.hacks.features.render.hud;

import com.instrumentalist.krs.utils.IMinecraft;
import com.instrumentalist.krs.utils.nanovg.NVGFonts;
import com.instrumentalist.krs.utils.nanovg.NanoVGTextFormatter;
import com.instrumentalist.krs.utils.nanovg.TextWrap;
import com.instrumentalist.krs.utils.render.NanoVGTheme;
import com.instrumentalist.krs.utils.value.*;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.nvgu.NVGU;
import org.nvgu.util.Alignment;

import java.awt.Color;
import java.util.*;

/** Online player list drawn by the Interface module. */
public final class PlayerListHud implements IMinecraft {
    private static final float FONT_SIZE = 15f;
    private static boolean enabled;
    private static final long REFRESH_NANOS = 250_000_000L;
    private static long cacheFrame = -1L;
    private static long nextRefreshNanos;
    private static boolean cacheInitialized;
    private static List<PlayerInfo> cachedEntries = Collections.emptyList();
    private static final ArrayList<PlayerInfo> entryBuffer = new ArrayList<>();
    private static final ArrayList<Row> rowBuffer = new ArrayList<>(10);
    private static float cachedHeight;
    private static float displayHeight = Float.NaN;
    private static long frameCounter;

    private PlayerListHud() {
    }

    public static void beginFrame(boolean enabled) {
        PlayerListHud.enabled = enabled;
        frameCounter++;
    }

    private static List<PlayerInfo> getEntries() {
        if (cacheFrame == frameCounter)
            return cachedEntries;

        cacheFrame = frameCounter;

        if (!enabled || mc.getConnection() == null)
            return clearEntries();

        long now = System.nanoTime();
        if (cacheInitialized && now < nextRefreshNanos)
            return cachedEntries;

        cacheInitialized = true;
        nextRefreshNanos = now + REFRESH_NANOS;
        cachedHeight = 0f;

        ArrayList<PlayerInfo> players = entryBuffer;
        players.clear();
        players.addAll(mc.getConnection().getListedOnlinePlayers());
        players.sort((first, second) -> {
            boolean firstSelf = isSelf(first);
            boolean secondSelf = isSelf(second);
            if (firstSelf != secondSelf)
                return firstSelf ? -1 : 1;

            return getPlainName(first).compareToIgnoreCase(getPlainName(second));
        });
        cachedEntries = players;
        prepareRows(players);
        return cachedEntries;
    }

    public static List<PlayerInfo> clearEntries() {
        entryBuffer.clear();
        rowBuffer.clear();
        cachedEntries = Collections.emptyList();
        cacheInitialized = false;
        nextRefreshNanos = 0L;
        cachedHeight = 0f;
        displayHeight = Float.NaN;
        return cachedEntries;
    }

    private static float getTargetHeight() {
        getEntries();
        if (rowBuffer.isEmpty())
            return 0f;
        return cachedHeight;
    }

    public static void resetHeight() {
        displayHeight = Float.NaN;
    }

    public static float getHeight() {
        if (!Float.isNaN(displayHeight))
            return displayHeight > 0.01f ? displayHeight : 0f;
        return getTargetHeight();
    }

    public static void updateHeightAnimation(float deltaSpeed) {
        float target = getTargetHeight();
        if (Float.isNaN(displayHeight)) {
            displayHeight = target;
            return;
        }
        displayHeight = NanoVGTheme.approach(displayHeight, target, deltaSpeed);
        if (Math.abs(displayHeight - target) < 0.25f)
            displayHeight = target;
    }

    private static void prepareRows(List<PlayerInfo> players) {
        rowBuffer.clear();
        float height = 6f + 6f;
        int visiblePlayers = Math.min(players.size(), 10);
        for (int i = 0; i < visiblePlayers; i++) {
            PlayerInfo entry = players.get(i);
            String pingText = getPingText(entry.getLatency());
            Color pingColor = NanoVGTheme.pingColor(entry.getLatency());
            float pingWidth = NVGFonts.INTER.getWidth(pingText, 13f);
            List<String> nameLines = new ArrayList<>();
            TextWrap.wrapParagraph(getName(entry), NVGFonts.INTER, FONT_SIZE, 240f - pingWidth - 28f, nameLines);
            float rowHeight = Math.max(22f, 6f + nameLines.size() * 16f);
            Color nameColor = NanoVGTheme.TEXT;
            rowBuffer.add(new Row(
                    pingText,
                    pingColor,
                    nameColor,
                    nameLines,
                    rowHeight
            ));
            height += rowHeight;
        }
        cachedHeight = height;
    }

    public static void renderBody(NVGU vg, float x, float y) {
        float height = getHeight();
        if (height <= 0.01f)
            return;

        getEntries();
        int visiblePlayers = rowBuffer.size();

        NanoVGTheme.renderPanel(vg, x, y, 240f, height, NanoVGTheme.RADIUS_HUD, 1f);

        vg.pushScissor(x, y, 240f, height);
        float rowY = y + 6f;
        for (int i = 0; i < visiblePlayers; i++) {
            Row row = rowBuffer.get(i);

            for (int line = 0; line < row.nameLines.size(); line++) {
                NVGFonts.INTER.drawText(row.nameLines.get(line), x + 12f, rowY + 3f + line * 16f, FONT_SIZE, row.nameColor, Alignment.LEFT_TOP, true);
            }
            NVGFonts.INTER.drawText(row.pingText, x + 240f - 10f, rowY + 4f, 13f, row.pingColor, Alignment.RIGHT_TOP, true);

            rowY += row.rowHeight;
        }
        vg.popScissor();
    }

    public static void renderEffects(NVGU vg, float x, float y) {
        float height = getHeight();
        if (height <= 0.01f)
            return;

        NanoVGTheme.renderPanelEffects(vg, x, y, 240f, height, NanoVGTheme.RADIUS_HUD, 1f);
    }

    private static boolean isSelf(PlayerInfo entry) {
        return mc.player != null && Objects.equals(entry.getProfile().id(), mc.player.getUUID());
    }

    private static String getName(PlayerInfo entry) {
        Component displayName = getDisplayName(entry);
        String plain = displayName.getString();
        String plainName = stripRankPrefix(plain);
        if (plainName == null || plainName.isBlank()) {
            String formatted = NanoVGTextFormatter.formatColors(displayName).strip();
            return formatted.isEmpty() ? "Unknown" : formatted;
        }
        return NanoVGTextFormatter.formatColors(displayName, getRankPrefixLength(plain));
    }

    private static String getPlainName(PlayerInfo entry) {
        String name = stripRankPrefix(getDisplayName(entry).getString());
        return name == null || name.isBlank() ? "Unknown" : name;
    }

    private static Component getDisplayName(PlayerInfo entry) {
        return mc.gui.hud.getTabList().getNameForDisplay(entry);
    }

    private static String stripRankPrefix(String name) {
        if (name == null)
            return name;

        int prefixLength = getRankPrefixLength(name);
        return prefixLength <= 0 ? name : name.substring(prefixLength);
    }

    private static int getRankPrefixLength(String name) {
        if (name == null || name.isEmpty())
            return 0;

        int separatorIndex = name.indexOf('|');
        if (separatorIndex >= 0) {
            int start = separatorIndex + 1;
            while (start < name.length() && Character.isWhitespace(name.charAt(start)))
                start++;
            return start;
        }

        if (!name.startsWith("["))
            return 0;

        int closingBracketIndex = name.indexOf(']');
        if (closingBracketIndex <= 0)
            return 0;

        int start = closingBracketIndex + 1;
        while (start < name.length() && Character.isWhitespace(name.charAt(start)))
            start++;
        return start;
    }

    private static String getPingText(int latency) {
        return latency >= 0 ? latency + "ms" : "--";
    }

    private static final class Row {
        final String pingText;
        final Color pingColor;
        final Color nameColor;
        final List<String> nameLines;
        final float rowHeight;

        private Row(String pingText, Color pingColor, Color nameColor,
                              List<String> nameLines, float rowHeight) {
            this.pingText = pingText;
            this.pingColor = pingColor;
            this.nameColor = nameColor;
            this.nameLines = nameLines;
            this.rowHeight = rowHeight;
        }
    }
}
