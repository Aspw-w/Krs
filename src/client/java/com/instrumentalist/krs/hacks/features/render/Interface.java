package com.instrumentalist.krs.hacks.features.render;

import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.features.KeyboardEvent;
import com.instrumentalist.krs.events.features.Render3DEvent;
import com.instrumentalist.krs.events.features.RenderHudEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.utils.rotation.AimHistory;
import com.instrumentalist.krs.hacks.features.render.hud.Minimap;
import com.instrumentalist.krs.hacks.features.render.hud.PlayerListHud;
import com.instrumentalist.krs.hacks.features.render.hud.TabGui;
import com.instrumentalist.krs.hacks.features.render.hud.TargetHud;
import com.instrumentalist.krs.screen.NanoVGClickGuiScreen;
import net.minecraft.core.Direction;
import com.instrumentalist.krs.utils.math.TimerUtil;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import com.instrumentalist.krs.hacks.features.exploit.disabler.DisablerModule;
import com.instrumentalist.krs.hacks.features.exploit.LookTP;
import com.instrumentalist.krs.hacks.features.exploit.Teleportation;
import com.instrumentalist.krs.hacks.features.player.MurdererDetector;
import com.instrumentalist.krs.hacks.features.player.Scaffold;
import com.instrumentalist.krs.hacks.features.exploit.disabler.features.HypixelDisabler;
import com.instrumentalist.krs.hacks.features.world.Breaker;
import com.instrumentalist.krs.hacks.features.world.CivBreak;
import com.instrumentalist.krs.hacks.features.world.Nuker;
import com.instrumentalist.krs.hacks.features.player.Stalker;
import com.instrumentalist.krs.utils.entity.StreamConverter;
import com.instrumentalist.krs.utils.math.Interpolation;
import com.instrumentalist.krs.utils.nanovg.MaterialIcon;
import com.instrumentalist.krs.utils.nanovg.NanoVGManager;
import com.instrumentalist.krs.utils.nanovg.NVGFonts;
import com.instrumentalist.krs.utils.network.ServerTps;
import com.instrumentalist.krs.utils.render.CoordinateDisplay;
import com.instrumentalist.krs.utils.render.NanoVGTheme;
import com.instrumentalist.krs.utils.render.RenderColors;
import com.instrumentalist.krs.utils.render.VanillaHudStyle;
import com.instrumentalist.krs.utils.ServerAddressSpoof;
import com.instrumentalist.krs.utils.value.*;
import com.instrumentalist.mixin.injector.ChatComponentAccessor;
import com.instrumentalist.mixin.injector.ChatScreenAccessor;
import com.instrumentalist.mixin.injector.CommandSuggestionsAccessor;
import com.instrumentalist.mixin.injector.SuggestionsListAccessor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import com.instrumentalist.krs.utils.input.Keys;
import org.nvgu.NVGU;
import org.nvgu.util.Alignment;
import org.nvgu.util.NVGFont;

import java.awt.Color;
import java.time.LocalTime;
import java.util.*;

public class Interface extends Module {
    private static final float MODULE_LIST_FONT_SIZE = 15f;
    private static final float HUD_FONT_SIZE = 15f;
    private static final float CHAT_SUGGESTION_GAP = 4f;
    private static final float CHAT_INPUT_TOP_OFFSET = 14f;
    private static final float INFO_HUD_ICON_GAP = 4f;
    private static final float INFO_HUD_SECONDARY_GAP = 15f;
    private static final float WATERMARK_DIVIDER_GAP = 20f;
    private static final Color MODULE_LIST_TAG_COLOR = new Color(176, 174, 194);
    private static final float MODULE_LIST_HORIZONTAL_GRADIENT_SPAN = 300f;
    private static final float WATERMARK_FADE_LENGTH = 0.7f;
    private static final int WATERMARK_SOFT_WHITE = 232;
    private static final int FADE_LUT_SIZE = 2048;
    private static final int[] FADE_RGB = new int[FADE_LUT_SIZE];
    private static final Color[] FADE_OPAQUE_COLORS = new Color[FADE_LUT_SIZE];

    static {
        for (int i = 0; i < FADE_LUT_SIZE; i++) {
            int rgb = computeFadedRgb(i / (float) FADE_LUT_SIZE);
            FADE_RGB[i] = rgb;
            FADE_OPAQUE_COLORS[i] = new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, 255);
        }
    }
    private static long cachedTimeSecond = -1L;
    private static String cachedTimeText = "00:00:00";

    public Interface() {
        super("Interface", ModuleCategory.Render, Keys.KEY_UNKNOWN, true, false);
    }

    @Setting
    private static final BooleanValue waterMark = new BooleanValue(
            "Watermark",
            true
    );

    @Setting
    private final TextValue waterMarkText = new TextValue(
            "Watermark Text",
            "Krs",
            waterMark::get
    );

    @Setting
    private static final BooleanValue waterMarkVersion = new BooleanValue(
            "Watermark Version",
            true,
            waterMark::get
    );

    @Setting
    private static final ListValue waterMarkMode = new ListValue(
            "Watermark Mode",
            new String[]{"Simple", "Bullshit"},
            "Simple",
            waterMark::get
    );

    @Setting
    private final BooleanValue moduleList = new BooleanValue(
            "Module List",
            true
    );

    @Setting
    private static final BooleanValue tabGui = new BooleanValue(
            "TabGui",
            false
    );

    @Setting
    private final BooleanValue notifications = new BooleanValue(
            "Notifications",
            true
    );

    @Setting
    private final BooleanValue targetHud = new BooleanValue(
            "Target Hud",
            true
    );

    @Setting
    private static final BooleanValue miniMap = new BooleanValue(
            "Minimap",
            true
    );

    @Setting
    private static final BooleanValue playerList = new BooleanValue(
            "Players",
            false
    );

    @Setting
    private final BooleanValue moduleInformation = new BooleanValue(
            "Module Information",
            true
    );

    @Setting
    public static final BooleanValue someInformation = new BooleanValue(
            "Some Information",
            true
    );

    @Setting
    private static final BooleanValue styledScoreboard = new BooleanValue(
            "Scoreboard",
            false
    );

    @Setting
    private static final BooleanValue styledChat = new BooleanValue(
            "Chat",
            false
    );

    @Setting
    private static final BooleanValue styledTabList = new BooleanValue(
            "Tab List",
            false
    );

    @Setting
    private static final BooleanValue styledBossBar = new BooleanValue(
            "Boss Bar",
            false
    );

    @Setting
    private static final BooleanValue styledHotbar = new BooleanValue(
            "Hotbar",
            false
    );

    @Setting
    private static final BooleanValue styledTitle = new BooleanValue(
            "Title",
            false
    );

    @Setting
    private static final BooleanValue styledActionBar = new BooleanValue(
            "Action Bar",
            false
    );

    public static boolean styleActionBar() {
        return styledActionBar.get() && ModuleManager.getModuleState(Interface.class);
    }

    @Setting
    private static final BooleanValue styledDebugScreen = new BooleanValue(
            "Debug Screen",
            false
    );

    public static boolean styleDebugScreen() {
        return styledDebugScreen.get() && ModuleManager.getModuleState(Interface.class);
    }

    @Setting
    private static final BooleanValue styledToasts = new BooleanValue(
            "Toasts",
            false
    );

    public static boolean styleToasts() {
        return styledToasts.get() && ModuleManager.getModuleState(Interface.class);
    }

    public static boolean styleTitle() {
        return styledTitle.get() && ModuleManager.getModuleState(Interface.class);
    }

    public static boolean styleHotbar() {
        return styledHotbar.get() && ModuleManager.getModuleState(Interface.class);
    }

    public static boolean styleBossBar() {
        return styledBossBar.get() && ModuleManager.getModuleState(Interface.class);
    }

    private static float[] moduleListRows = new float[96];
    private static int moduleListRowCount;

    public static float moduleListLeftEdge(float top, float bottom) {
        if (!ModuleManager.getModuleState(Interface.class))
            return Float.NaN;
        float left = Float.NaN;
        for (int i = 0; i < moduleListRowCount; i++) {
            int o = i * 3;
            if (moduleListRows[o + 2] <= top || moduleListRows[o + 1] >= bottom)
                continue;
            left = Float.isNaN(left) ? moduleListRows[o] : Math.min(left, moduleListRows[o]);
        }
        return left;
    }

    public static boolean styleScoreboard() {
        return styledScoreboard.get() && ModuleManager.getModuleState(Interface.class);
    }

    public static boolean styleChat() {
        return styledChat.get() && ModuleManager.getModuleState(Interface.class);
    }

    public static boolean styleTabList() {
        return styledTabList.get() && ModuleManager.getModuleState(Interface.class);
    }

    public static List<Module> sortedModules;

    private static volatile boolean sortedModulesDirty = true;
    private static final int INFO_HYPIXEL_DISABLER = 0;
    private static final int INFO_LOOK_TP = 1;
    private static final int INFO_BREAKING = 2;
    private static final int INFO_SCAFFOLD_BLOCKS = 3;
    private static final int INFO_MURDERER_COUNT = 4;
    private static final int INFO_CALCULATING_ROTATIONS = 5;
    private static final float[] moduleInformationFadeProgress = new float[6];
    private long lastRenderNanos;

    private final Minimap minimap = new Minimap();
    private final TabGui tabGuiPanel = new TabGui();
    private final TargetHud targetHudPanel = new TargetHud();

    private final List<ModuleListEntry> moduleListEntryBuffer = new ArrayList<>();
    private final Map<Module, ModuleListEntry> moduleListEntryCache = new HashMap<>();
    private final Map<Module, Float> moduleListSortWidthCache = new HashMap<>();
    private final List<Module> moduleListChangedSortKeys = new ArrayList<>();
    private final List<ModuleListRenderEntry> moduleListRenderEntryBuffer = new ArrayList<>();
    private final List<ModuleListRenderEntry> moduleListRenderEntryPool = new ArrayList<>();
    private final List<StyledTextRenderEntry> moduleInformationEntryBuffer = new ArrayList<>();
    private final ArrayList<InfoHudEntry> informationEntryBuffer = new ArrayList<>(2);
    private final ArrayList<PotionHudEntry> potionEntryBuffer = new ArrayList<>();
    private final ArrayList<InfoHudEntry> connectionEntryBuffer = new ArrayList<>(3);
    private final SomeInformationRenderState someInformationRenderState = new SomeInformationRenderState(
            informationEntryBuffer, potionEntryBuffer, connectionEntryBuffer
    );

    private static class ModuleListEntry {
        String text;
        String tagText;
        float progress;
        float textWidth;
        float fullWidth;

        void update(String text, String tagText, float progress, float fontSize) {
            if (!Objects.equals(this.text, text) || !Objects.equals(this.tagText, tagText)) {
                float textWidth = NVGFonts.INTER_MEDIUM.getWidth(text, fontSize);
                float tagWidth = tagText != null ? NVGFonts.INTER.getWidth(tagText, fontSize) : 0f;
                this.textWidth = textWidth;
                this.fullWidth = textWidth + tagWidth;
            }
            this.text = text;
            this.tagText = tagText;
            this.progress = progress;
        }
    }

    private interface ConnectedHudRect extends NanoVGTheme.ConnectedGlassRect {
        float x();

        float y();

        float width();

        float height();

        default float right() {
            return x() + width();
        }
    }

    private static class ModuleListRenderEntry implements ConnectedHudRect {
        ModuleListEntry entry;
        float x;
        float y;
        float width;
        float height;
        float textX;
        float textY;
        int alpha;
        int colorIndex;
        int colorCount;
        long colorTimeMillis;
        float topLeftRadius;
        float topRightRadius;
        float bottomRightRadius;
        float bottomLeftRadius;

        void update(ModuleListEntry entry, float x, float y, float width, float height,
                    float textX, float textY, int alpha, int colorIndex, int colorCount, long colorTimeMillis) {
            this.entry = entry;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.textX = textX;
            this.textY = textY;
            this.alpha = alpha;
            this.colorIndex = colorIndex;
            this.colorCount = colorCount;
            this.colorTimeMillis = colorTimeMillis;
        }

        void updateCornerRadii(float topLeft, float topRight, float bottomRight, float bottomLeft) {
            this.topLeftRadius = topLeft;
            this.topRightRadius = topRight;
            this.bottomRightRadius = bottomRight;
            this.bottomLeftRadius = bottomLeft;
        }

        @Override
        public boolean hasExplicitCorners() {
            return true;
        }

        @Override
        public float topLeftRadius() {
            return topLeftRadius;
        }

        @Override
        public float topRightRadius() {
            return topRightRadius;
        }

        @Override
        public float bottomRightRadius() {
            return bottomRightRadius;
        }

        @Override
        public float bottomLeftRadius() {
            return bottomLeftRadius;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }

        public float width() {
            return width;
        }

        public float height() {
            return height;
        }
    }

    private static class StyledTextRenderEntry {
        final String text;
        final float x;
        final float y;
        final float alpha;

        StyledTextRenderEntry(String text, float x, float y, float alpha) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.alpha = alpha;
        }
    }

    private static class SomeInformationRenderState {
        final List<InfoHudEntry> informationEntries;
        final List<PotionHudEntry> potionEntries;
        final List<InfoHudEntry> connectionEntries;

        SomeInformationRenderState(List<InfoHudEntry> informationEntries, List<PotionHudEntry> potionEntries, List<InfoHudEntry> connectionEntries) {
            this.informationEntries = informationEntries;
            this.potionEntries = potionEntries;
            this.connectionEntries = connectionEntries;
        }
    }

    private static class PotionHudEntry implements ConnectedHudRect {
        final String text;
        final float rectX;
        final float rectY;
        final float width;
        final float height;
        final float textX;
        final float textY;

        PotionHudEntry(String text, float rectX, float rectY, float width, float height, float textX, float textY) {
            this.text = text;
            this.rectX = rectX;
            this.rectY = rectY;
            this.width = width;
            this.height = height;
            this.textX = textX;
            this.textY = textY;
        }

        public float x() {
            return rectX;
        }

        public float y() {
            return rectY;
        }

        public float width() {
            return width;
        }

        public float height() {
            return height;
        }
    }

    private static class InfoHudEntry implements ConnectedHudRect {
        final String text;
        final @Nullable String icon;
        final float iconWidth;
        final float width;
        final float height;
        float x;
        float y;

        final boolean coordinates;
        @Nullable String secondaryIcon;
        String secondaryText = "";
        float secondaryOffset;

        InfoHudEntry(String text, @Nullable String icon) {
            this(text, icon, NVGFonts.INTER.getWidth(text, HUD_FONT_SIZE), false);
        }

        InfoHudEntry(String text, @Nullable String icon, String secondaryIcon, String secondaryText, String[] secondaryWidthSamples) {
            this(text, icon, NVGFonts.INTER.getWidth(text, HUD_FONT_SIZE) + secondaryExtraWidth(secondaryIcon, secondaryWidthSamples), false);
            this.secondaryIcon = secondaryIcon;
            this.secondaryText = secondaryText;
            this.secondaryOffset = NVGFonts.INTER.getWidth(text, HUD_FONT_SIZE) + INFO_HUD_SECONDARY_GAP;
        }

        private static float secondaryExtraWidth(String secondaryIcon, String[] samples) {
            float widest = 0f;
            for (String sample : samples)
                widest = Math.max(widest, NVGFonts.INTER.getWidth(sample, HUD_FONT_SIZE));
            return INFO_HUD_SECONDARY_GAP + NVGFonts.ICON.getWidth(secondaryIcon, HUD_FONT_SIZE) + INFO_HUD_ICON_GAP + widest;
        }

        InfoHudEntry(String icon, float coordinatesWidth) {
            this("", icon, coordinatesWidth, true);
        }

        private InfoHudEntry(String text, @Nullable String icon, float textWidth, boolean coordinates) {
            this.text = text;
            this.icon = icon;
            this.coordinates = coordinates;
            this.iconWidth = icon != null ? NVGFonts.ICON.getWidth(icon, HUD_FONT_SIZE) + INFO_HUD_ICON_GAP : 0f;
            this.width = textWidth + iconWidth + 16f;
            this.height = NVGFonts.INTER.getHeight(HUD_FONT_SIZE) + 8f;
        }

        public float right() {
            return x + width;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }

        public float width() {
            return width;
        }

        public float height() {
            return height;
        }
    }

    private static class ModuleSortEntry {
        final Module module;
        final float width;

        ModuleSortEntry(Module module, float width) {
            this.module = module;
            this.width = width;
        }
    }

    public static Color getFadedColor(int index, int totalModules) {
        return getFadedColor(index, totalModules, 255, System.currentTimeMillis(), 0f);
    }

    private static Color getFadedColor(int index, int totalModules, int alpha, long currentTimeMillis, float phaseOffset) {
        totalModules = Math.max(1, totalModules);
        float cycleDuration = 2000f;
        float progress = ((currentTimeMillis % (long) cycleDuration) / cycleDuration + (float) index / totalModules + phaseOffset) % 1.0f;
        if (progress < 0f)
            progress += 1.0f;

        int lutIndex = (int) (progress * FADE_LUT_SIZE + 0.5f) & (FADE_LUT_SIZE - 1);
        int clampedAlpha = Math.clamp(alpha, 0, 255);
        if (clampedAlpha == 255)
            return FADE_OPAQUE_COLORS[lutIndex];

        int rgb = FADE_RGB[lutIndex];
        return new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, clampedAlpha);
    }

    private static int computeFadedRgb(float progress) {
        progress = 0.5f - 0.5f * (float) Math.cos(progress * 2 * Math.PI);
        float saturation = 0.58f + 0.1f * progress - 0.23f * (float) Math.sin(progress * Math.PI);
        return Color.HSBtoRGB((236f + 133f * progress) / 360f, saturation, 1f) & 0xFFFFFF;
    }

    private static String getCachedTimeText() {
        long second = System.currentTimeMillis() / 1000L;
        if (second != cachedTimeSecond) {
            cachedTimeSecond = second;
            cachedTimeText = formatTime(LocalTime.now());
        }
        return cachedTimeText;
    }

    public static String formatTime(LocalTime time) {
        char[] text = new char[8];
        twoDigits(text, 0, time.getHour());
        text[2] = ':';
        twoDigits(text, 3, time.getMinute());
        text[5] = ':';
        twoDigits(text, 6, time.getSecond());
        return new String(text);
    }

    private static void twoDigits(char[] text, int offset, int value) {
        text[offset] = (char) ('0' + value / 10);
        text[offset + 1] = (char) ('0' + value % 10);
    }

    private static String formatDurationTicks(int ticks) {
        int totalSeconds = Math.max(0, ticks / 20);
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return "(" + minutes + ":" + (seconds < 10 ? "0" : "") + seconds + ")";
    }

    private static float getLeftHudTopY() {
        if (tabGui.get()) {
            float tabGuiHeight = TabGui.getCategoryPanelHeight();
            if (tabGuiHeight > 0f)
                return getTabGuiBaseY() + tabGuiHeight + 12f;
        }

        if (!waterMark.get())
            return 20f;

        return getTabGuiBaseY();
    }

    private static float getTabGuiBaseY() {
        if (!waterMark.get())
            return 16f;

        return waterMarkMode.get().equalsIgnoreCase("bullshit") ? 100f : 70f;
    }

    private static float getLeftHudX() {
        return 16f;
    }

    private static float getMinimapY() {
        float y = getLeftHudTopY() + 5f;
        float playerListHeight = PlayerListHud.getHeight();

        if (playerListHeight > 0f)
            y += playerListHeight + 8f;

        return y;
    }

    private static float getInformationBaseY() {
        float y = getLeftHudTopY();
        float playerListHeight = PlayerListHud.getHeight();

        if (playerListHeight > 0f)
            y += playerListHeight + 8f;

        if (miniMap.get())
            y += Minimap.SIZE + 20f;
        else
            y += 6f;

        return y;
    }

    private SomeInformationRenderState prepareSomeInformation() {
        float baseY = getInformationBaseY();
        float infoLeftX = getLeftHudX();

        boolean freecam = ModuleManager.getModuleState(Freecam.class) && Freecam.getCanFly();
        Entity cameraEntity = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
        Vec3 debugPosition = freecam
                ? Freecam.getCamPos(TimerUtil.selfPartialTick(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true)))
                : cameraEntity.position();
        Direction debugDirection = freecam ? Direction.fromYRot(Freecam.getCamYaw()) : cameraEntity.getDirection();
        double x = debugPosition.x;
        double y = debugPosition.y;
        double z = debugPosition.z;
        boolean inNether = mc.level.dimension() == Level.NETHER;
        double netherX = inNether ? x * 8 : x / 8;
        double netherZ = inNether ? z * 8 : z / 8;
        float positionWidth = CoordinateDisplay.update(x, y, z, netherX, netherZ, debugDirection.getSerializedName().toUpperCase(Locale.ROOT), HUD_FONT_SIZE);
        List<InfoHudEntry> informationEntries = informationEntryBuffer;
        informationEntries.clear();
        informationEntries.add(new InfoHudEntry(getCachedTimeText(), MaterialIcon.CLOCK));
        informationEntries.add(new InfoHudEntry(MaterialIcon.CORDS, positionWidth));
        layoutConnectedInfoHudChips(informationEntries, infoLeftX, baseY + informationEntries.get(0).height);

        Map<Holder<MobEffect>, MobEffectInstance> activeEffects = mc.player.getActiveEffectsMap();
        List<PotionHudEntry> potionEntries = potionEntryBuffer;
        potionEntries.clear();
        potionEntryBuffer.ensureCapacity(activeEffects.size());

        if (!activeEffects.isEmpty()) {
            float screenWidth = NanoVGManager.getScaledScreenWidth();
            float yOffset = NanoVGManager.getScaledScreenHeight() - 20f;
            if (VanillaHudStyle.chatScreenStyled())
                yOffset = Math.min(yOffset, VanillaHudStyle.chatInputTop() - 6f);

            for (Map.Entry<Holder<MobEffect>, MobEffectInstance> entry : activeEffects.entrySet()) {
                MobEffect effect = entry.getKey().value();
                MobEffectInstance instance = entry.getValue();
                var effectKey = BuiltInRegistries.MOB_EFFECT.getKey(effect);
                if (effectKey == null) continue;
                String effectName = StreamConverter.formatNameByPath(effectKey.getPath());

                String durationText = instance.isInfiniteDuration() ? "(\u221e)" : formatDurationTicks(instance.getDuration());
                String effectText = effectName + " " + getRomanNumeral(instance.getAmplifier() + 1) + " " + durationText;

                float textWidth = NVGFonts.INTER.getWidth(effectText, HUD_FONT_SIZE);
                float fontHeight = NVGFonts.INTER.getHeight(HUD_FONT_SIZE);
                float width = textWidth + 16f;
                float height = fontHeight + 8f;
                float rectX = screenWidth - 10f - width;
                float rectY = yOffset - height;
                float textX = rectX + width - 8f;
                float textY = rectY + 4f;

                potionEntries.add(new PotionHudEntry(effectText, rectX, rectY, width, height, textX, textY));

                yOffset -= height;
            }

            if (!potionEntries.isEmpty()) {
                potionEntries.sort(Comparator.comparingDouble(PotionHudEntry::y));
            }
        }

        String connectionType;
        int ping = -1;
        String serverIp = "Unknown";

        if (mc.isLocalServer()) {
            connectionType = "Singleplayer";
        } else if (mc.getCurrentServer() != null) {
            connectionType = "Multiplayer";
            serverIp = ServerAddressSpoof.interfaceAddress(mc.getCurrentServer().ip);
        } else {
            connectionType = "Integrated Server";
        }

        if (mc.getConnection() != null && mc.player != null) {
            PlayerInfo entry = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            if (entry != null) {
                ping = entry.getLatency();
            }
        }

        float leftX = 10f;
        float windowHeight = NanoVGManager.getScaledScreenHeight();
        float startY = windowHeight - 30f - getChatScreenOffset();
        List<InfoHudEntry> connectionEntries = connectionEntryBuffer;
        connectionEntries.clear();

        connectionEntries.add(new InfoHudEntry(connectionType, MaterialIcon.PUBLIC));

        if (!connectionType.equals("Singleplayer")) {
            String pingText = ping > 0 ? ping + "ms" : "-- ms";
            connectionEntries.add(new InfoHudEntry(serverIp, MaterialIcon.LAN));
            connectionEntries.add(new InfoHudEntry(pingText, MaterialIcon.SIGNAL, MaterialIcon.SPEED, ServerTps.text(), ServerTps.widthSamples()));
        }

        startY = Math.min(startY, getChatSuggestionTop() - CHAT_SUGGESTION_GAP - connectionEntries.getFirst().height);
        boolean besideChat = VanillaHudStyle.chatScreenStyled() && !Float.isNaN(VanillaHudStyle.chatPanelRight());
        if (besideChat) {
            leftX = VanillaHudStyle.chatPanelRight() + 16f;
            startY = VanillaHudStyle.chatInputTop() - 6f - connectionEntries.getFirst().height;
        }
        layoutConnectedInfoHudChips(connectionEntries, leftX, startY);
        if (besideChat && !informationEntries.isEmpty())
            layoutConnectedInfoHudChips(informationEntries, leftX, connectionEntries.getFirst().y - 8f - informationEntries.getFirst().height);

        return someInformationRenderState;
    }

    private static void renderSomeInformationEffects(NVGU vg, SomeInformationRenderState state) {
        NanoVGTheme.renderConnectedEffects(vg, state.informationEntries, NanoVGTheme.RADIUS_HUD, 1f);
        NanoVGTheme.renderConnectedEffects(vg, state.potionEntries, NanoVGTheme.RADIUS_HUD, 1f);
        NanoVGTheme.renderConnectedEffects(vg, state.connectionEntries, NanoVGTheme.RADIUS_HUD, 1f);
    }

    private static void renderSomeInformationBody(NVGU vg, SomeInformationRenderState state) {
        renderConnectedInfoHudChipBodies(vg, state.informationEntries, 1f);
        renderPotionHudBodies(vg, state.potionEntries);
        renderConnectedInfoHudChipBodies(vg, state.connectionEntries, 1f);
    }

    private static void layoutConnectedInfoHudChips(List<InfoHudEntry> entries, float x, float bottomY) {
        if (entries.isEmpty()) return;

        float rowHeight = entries.get(0).height;
        float topY = bottomY - rowHeight * (entries.size() - 1);
        for (int i = 0, n = entries.size(); i < n; i++) {
            InfoHudEntry entry = entries.get(i);
            entry.x = x;
            entry.y = topY + rowHeight * i;
        }
    }

    private static void renderConnectedInfoHudChipBodies(NVGU vg, List<InfoHudEntry> entries, float alpha) {
        NanoVGTheme.renderConnected(vg, entries, NanoVGTheme.RADIUS_HUD, alpha);

        for (InfoHudEntry entry : entries) {
            renderInfoHudChipText(entry);
        }
    }

    private static void renderPotionHudBodies(NVGU vg, List<PotionHudEntry> potionEntries) {
        NanoVGTheme.renderConnected(vg, potionEntries, NanoVGTheme.RADIUS_HUD, 1f);
        for (int i = 0, n = potionEntries.size(); i < n; i++) {
            PotionHudEntry entry = potionEntries.get(i);
            NVGFonts.INTER.drawText(entry.text, entry.textX, entry.textY, HUD_FONT_SIZE, NanoVGTheme.ACCENT, Alignment.RIGHT_TOP, true);
        }
    }

    private static float getExposedHudCornerRadius(@Nullable ConnectedHudRect neighbor, float cornerX, float maxRadius) {
        if (neighbor == null)
            return maxRadius;
        if (cornerX >= neighbor.x() - 0.5f && cornerX <= neighbor.right() + 0.5f)
            return 0f;

        float exposedWidth = cornerX < neighbor.x()
                ? neighbor.x() - cornerX
                : cornerX - neighbor.right();
        return Math.min(maxRadius, Math.max(0f, exposedWidth));
    }

    private static void renderInfoHudChipText(InfoHudEntry entry) {
        if (entry.icon != null)
            NVGFonts.ICON.drawText(entry.icon, entry.x + 8f, entry.y + 3f, HUD_FONT_SIZE, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
        if (entry.coordinates) {
            CoordinateDisplay.render(entry.x + 8f + entry.iconWidth, entry.y + 4f, entry.y + 6f, entry.y + entry.height - 6f);
            return;
        }
        NVGFonts.INTER.drawText(entry.text, entry.x + 8f + entry.iconWidth, entry.y + 4f, HUD_FONT_SIZE, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
        if (entry.secondaryIcon != null) {
            float secondaryX = entry.x + 8f + entry.iconWidth + entry.secondaryOffset;
            float dividerX = secondaryX - INFO_HUD_SECONDARY_GAP / 2f;
            NVGU.INSTANCE.line(dividerX, entry.y + 6f, dividerX, entry.y + entry.height - 6f, 1f, NanoVGTheme.accent(60));
            NVGFonts.ICON.drawText(entry.secondaryIcon, secondaryX, entry.y + 3f, HUD_FONT_SIZE, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
            float secondaryTextX = secondaryX + NVGFonts.ICON.getWidth(entry.secondaryIcon, HUD_FONT_SIZE) + INFO_HUD_ICON_GAP;
            NVGFonts.INTER.drawText(entry.secondaryText, secondaryTextX, entry.y + 4f, HUD_FONT_SIZE, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
        }
    }

    private static float getChatSuggestionTop() {
        if (!(mc.gui.screen() instanceof ChatScreen chatScreen))
            return Float.MAX_VALUE;

        CommandSuggestions suggestions = ((ChatScreenAccessor) chatScreen).krs$getCommandSuggestions();
        if (suggestions == null)
            return Float.MAX_VALUE;

        float guiToNanoVgScale = NanoVGManager.getScaledScreenHeight() / Math.max(1f, mc.getWindow().getGuiScaledHeight());
        CommandSuggestionsAccessor accessor = (CommandSuggestionsAccessor) suggestions;
        CommandSuggestions.SuggestionsList list = accessor.krs$getSuggestions();
        if (list != null)
            return (((SuggestionsListAccessor) (Object) list).krs$getRect().getY() - 1) * guiToNanoVgScale;

        int usageLines = accessor.krs$getCommandUsage().size();
        if (usageLines > 0)
            return (chatScreen.height - CommandSuggestions.USAGE_OFFSET_FROM_BOTTOM - CommandSuggestions.LINE_HEIGHT * (usageLines - 1)) * guiToNanoVgScale;

        return Float.MAX_VALUE;
    }

    private static float getChatScreenOffset() {
        if (!(mc.gui.screen() instanceof ChatScreen))
            return 0f;

        ChatComponent chat = mc.gui.hud.getChat();
        ChatComponentAccessor chatAccessor = (ChatComponentAccessor) chat;
        int visibleLines = Math.max(0, Math.min(
                chat.getLinesPerPage(),
                chatAccessor.krs$getTrimmedMessages().size() - Math.max(0, chatAccessor.krs$getChatScrollbarPos())
        ));
        double lineSpacing = (Double) mc.options.chatLineSpacing().get();
        float chatLineHeight = (int) (9.0D * (lineSpacing + 1.0D));
        float chatScale = ((Double) mc.options.chatScale().get()).floatValue();
        float guiToNanoVgScale = NanoVGManager.getScaledScreenHeight() / Math.max(1f, mc.getWindow().getGuiScaledHeight());
        float visibleChatHeight = visibleLines * chatLineHeight * chatScale;

        if (visibleLines == 0)
            return CHAT_INPUT_TOP_OFFSET * guiToNanoVgScale - 30f + (16f + 12f);

        return (40f + visibleChatHeight) * guiToNanoVgScale - 30f + (16f + 12f);
    }

    private static void prepareModuleInformationEntries(List<StyledTextRenderEntry> entries, float startY, float deltaSpeed) {
        entries.clear();
        float screenWidth = NanoVGManager.getScaledScreenWidth();
        float centerX = screenWidth * 0.5f;

        boolean hypixelDisablerActive = ModuleManager.getModuleState(DisablerModule.class) && HypixelDisabler.stuckOnAir && HypixelDisabler.airTicks >= 9 && !HypixelDisabler.watchDogDisabled;
        float progress = advanceModuleInformationFade(INFO_HYPIXEL_DISABLER, hypixelDisablerActive, deltaSpeed);
        if (progress > 0f)
            entries.add(new StyledTextRenderEntry("Disabling... " + HypixelDisabler.airStuckTicks + "/25", centerX, startY, progress));
        if (hypixelDisablerActive) startY -= 40f;

        LookTP lookTP = Teleportation.lookTeleport();
        boolean lookTpTeleporting = lookTP != null && lookTP.isClientsideTeleporting();
        progress = advanceModuleInformationFade(INFO_LOOK_TP, lookTpTeleporting, deltaSpeed);
        if (progress > 0f)
            entries.add(new StyledTextRenderEntry("Look TP: " + lookTP.getTeleportProgressPercent() + "%", centerX, startY, progress));
        if (lookTpTeleporting) startY -= 40f;

        boolean breakingActive = mc.gameMode != null && (
                ModuleManager.getModuleState(Breaker.class) && Breaker.getWasBreaking()
                        || ModuleManager.getModuleState(CivBreak.class) && CivBreak.getWasBreaking()
                        || ModuleManager.getModuleState(Nuker.class) && Nuker.getWasBreaking());
        progress = advanceModuleInformationFade(INFO_BREAKING, breakingActive, deltaSpeed);
        if (progress > 0f)
            entries.add(new StyledTextRenderEntry("Breaking...", centerX, startY, progress));
        if (breakingActive) startY -= 40f;

        boolean scaffoldActive = ModuleManager.getModuleState(Scaffold.class) && mc.player != null;
        progress = advanceModuleInformationFade(INFO_SCAFFOLD_BLOCKS, scaffoldActive, deltaSpeed);
        if (progress > 0f) {
            int scaffoldBlocks = mc.player != null ? Scaffold.countUsableInventoryBlocks(mc.player.getInventory()) : 0;
            entries.add(new StyledTextRenderEntry("Amount: " + scaffoldBlocks, centerX, startY, progress));
        }
        if (scaffoldActive) startY -= 40f;

        boolean calculatingRotations = mc.player != null && !Client.rotationManager.aimHistory.isReady();
        progress = advanceModuleInformationFade(INFO_CALCULATING_ROTATIONS, calculatingRotations, deltaSpeed);
        if (progress > 0f)
            entries.add(new StyledTextRenderEntry("Calculating Rotations... (" + Client.rotationManager.aimHistory.recordedFlicks() + "/" + AimHistory.REQUIRED_FLICKS + ")", centerX, startY, progress));
        if (calculatingRotations) startY -= 40f;

        List<Player> murdererList = MurdererDetector.murderers;
        if (!murdererList.isEmpty()) {
            for (Player murderer : murdererList) {
                String distance = mc.player != null ? Interpolation.INSTANCE.getDecimalFormat().format(mc.player.distanceTo(murderer)) : Interpolation.INSTANCE.getDecimalFormat().format(0f);
                entries.add(new StyledTextRenderEntry("> " + murderer.getName().getString() + " (" + distance + "m)", centerX, startY, 1f));
                startY -= 27f;
            }
        }
        boolean murdererDetectorActive = ModuleManager.getModuleState(MurdererDetector.class);
        progress = advanceModuleInformationFade(INFO_MURDERER_COUNT, murdererDetectorActive, deltaSpeed);
        if (progress > 0f)
            entries.add(new StyledTextRenderEntry("Murderers: " + murdererList.size(), centerX, startY, progress));
    }

    private static float advanceModuleInformationFade(int slot, boolean active, float deltaSpeed) {
        float progress = moduleInformationFadeProgress[slot] + (active ? deltaSpeed : -deltaSpeed);
        progress = Math.max(0f, Math.min(1f, progress));
        moduleInformationFadeProgress[slot] = progress;
        return progress;
    }

    private static void renderStyledTextEffects(NVGU vg, List<StyledTextRenderEntry> entries) {
        for (StyledTextRenderEntry entry : entries) {
            renderStyledTextEffect(vg, entry);
        }
    }

    private static void renderStyledTextBodies(NVGU vg, List<StyledTextRenderEntry> entries) {
        for (StyledTextRenderEntry entry : entries) {
            renderStyledTextBody(vg, entry);
        }
    }

    private static void renderStyledTextEffect(NVGU vg, StyledTextRenderEntry entry) {
        float textWidth = NVGFonts.INTER.getWidth(entry.text, HUD_FONT_SIZE) + 16f;
        float textHeight = NVGFonts.INTER.getHeight(HUD_FONT_SIZE) + 8f;

        NanoVGTheme.renderCompactEffects(
                vg,
                entry.x - textWidth / 2f, entry.y, textWidth, textHeight,
                NanoVGTheme.RADIUS_HUD,
                entry.alpha
        );
    }

    private static void renderStyledTextBody(NVGU vg, StyledTextRenderEntry entry) {
        String text = entry.text;
        float x = entry.x;
        float y = entry.y;
        float alpha = entry.alpha;
        float textWidth = NVGFonts.INTER.getWidth(text, HUD_FONT_SIZE) + 16f;
        float textHeight = NVGFonts.INTER.getHeight(HUD_FONT_SIZE) + 8f;
        Color textColor = NanoVGTheme.text((int) (255 * alpha));

        NanoVGTheme.renderCompact(vg, x - textWidth / 2f, y, textWidth, textHeight, NanoVGTheme.RADIUS_HUD, alpha);
        NVGFonts.INTER.drawText(text, x, y + 4f, HUD_FONT_SIZE, textColor, Alignment.CENTER_TOP, true);
    }

    public boolean isHandlingTabGuiKey(int key, int action) {
        return tempEnabled
                && tabGui.get()
                && !ModuleManager.getModuleState(Stalker.class)
                && mc.gui.screen() == null
                && (action == Keys.PRESS || action == Keys.REPEAT)
                && TabGui.isArrowKey(key);
    }

    private List<ModuleListEntry> prepareModuleListEntries(long deltaTime) {
        if (sortedModulesDirty || sortedModules == null || moduleListSortWidthCache.size() != sortedModules.size())
            refreshSortedModules();

        List<Module> sourceModules = sortedModules != null ? sortedModules : Collections.emptyList();
        List<ModuleListEntry> renderEntries = moduleListEntryBuffer;
        renderEntries.clear();
        moduleListChangedSortKeys.clear();
        float speed = 0.14f * (deltaTime / 16f);

        for (Module m : sourceModules) {
            if (!m.showOnArray) continue;

            boolean isActive = m.tempEnabled;
            ModuleListEntry entry = moduleListEntryCache.get(m);
            if (!isActive && (entry == null || entry.progress <= 0.0f)) continue;
            if (entry == null) {
                entry = new ModuleListEntry();
                moduleListEntryCache.put(m, entry);
            }

            float progress = entry.progress;
            progress = isActive ? Math.min(1.0f, progress + speed) : Math.max(0.0f, progress - speed);

            if (progress <= 0.0f && !isActive) {
                entry.progress = 0.0f;
                continue;
            }

            String text = m.moduleName;
            String tagText = getModuleListTagText(m);
            entry.update(text, tagText, progress, MODULE_LIST_FONT_SIZE);
            Float sortedWidth = moduleListSortWidthCache.get(m);
            if (sortedWidth == null || Float.compare(sortedWidth, entry.fullWidth) != 0) {
                moduleListSortWidthCache.put(m, entry.fullWidth);
                moduleListChangedSortKeys.add(m);
            }
            renderEntries.add(entry);
        }

        if (!moduleListChangedSortKeys.isEmpty()) {
            updateChangedModuleSortKeys();
            rebuildModuleListEntriesInSortOrder(renderEntries);
        }

        return renderEntries;
    }

    private void updateChangedModuleSortKeys() {
        List<Module> reorderedModules = new ArrayList<>(sortedModules);
        reorderedModules.removeAll(moduleListChangedSortKeys);

        for (Module module : moduleListChangedSortKeys) {
            int insertionIndex = Collections.binarySearch(reorderedModules, module, this::compareModuleListOrder);
            if (insertionIndex < 0)
                insertionIndex = -insertionIndex - 1;
            reorderedModules.add(insertionIndex, module);
        }

        sortedModules = List.copyOf(reorderedModules);
    }

    private int compareModuleListOrder(Module first, Module second) {
        float firstWidth = moduleListSortWidthCache.getOrDefault(first, 0f);
        float secondWidth = moduleListSortWidthCache.getOrDefault(second, 0f);
        int widthComparison = Float.compare(secondWidth, firstWidth);
        if (widthComparison != 0)
            return widthComparison;

        int nameComparison = String.CASE_INSENSITIVE_ORDER.compare(first.moduleName, second.moduleName);
        if (nameComparison != 0)
            return nameComparison;

        return first.moduleName.compareTo(second.moduleName);
    }

    private void rebuildModuleListEntriesInSortOrder(List<ModuleListEntry> renderEntries) {
        renderEntries.clear();
        for (Module module : sortedModules) {
            ModuleListEntry entry = moduleListEntryCache.get(module);
            if (entry != null && entry.progress > 0.0f)
                renderEntries.add(entry);
        }
    }

    private List<ModuleListRenderEntry> prepareModuleListRenderEntries(List<ModuleListEntry> entries) {
        List<ModuleListRenderEntry> renderEntries = moduleListRenderEntryBuffer;
        renderEntries.clear();
        moduleListRowCount = 0;
        if (entries.isEmpty())
            return renderEntries;

        float listY = 10f;
        float screenWidth = NanoVGManager.getScaledScreenWidth();
        float fontHeight = NVGFonts.INTER.getHeight(MODULE_LIST_FONT_SIZE);
        float rowHeight = fontHeight + 7f;
        float rightMargin = 10f;
        float horizontalPadding = 8f;
        float rightX = screenWidth - rightMargin;
        int visibleCount = countVisibleModuleListEntries(entries, rowHeight);

        if (visibleCount == 0)
            return renderEntries;

        int visibleIndex = 0;
        long colorTimeMillis = System.currentTimeMillis();
        for (ModuleListEntry entry : entries) {
            if (rowHeight * entry.progress <= 0.5f)
                continue;

            float textX = rightX - horizontalPadding - entry.fullWidth;
            int alpha = Math.clamp((int) (entry.progress * 255f), 0, 255);
            float leftX = textX - horizontalPadding;
            float topPadding = visibleIndex == 0 ? 6f : 3.5f;
            float bottomPadding = visibleIndex == visibleCount - 1 ? 6f : 3.5f;
            float effectiveHeight = (fontHeight + topPadding + bottomPadding) * entry.progress;
            float textY = listY + topPadding;

            while (moduleListRenderEntryPool.size() <= visibleIndex)
                moduleListRenderEntryPool.add(new ModuleListRenderEntry());
            ModuleListRenderEntry renderEntry = moduleListRenderEntryPool.get(visibleIndex);
            renderEntry.update(
                    entry,
                    leftX,
                    listY,
                    rightX - leftX,
                    effectiveHeight,
                    textX,
                    textY,
                    alpha,
                    visibleIndex,
                    visibleCount,
                    colorTimeMillis
            );
            renderEntries.add(renderEntry);
            if (moduleListRows.length < (moduleListRowCount + 1) * 3)
                moduleListRows = Arrays.copyOf(moduleListRows, moduleListRows.length * 2);
            moduleListRows[moduleListRowCount * 3] = leftX;
            moduleListRows[moduleListRowCount * 3 + 1] = listY;
            moduleListRows[moduleListRowCount * 3 + 2] = listY + effectiveHeight;
            moduleListRowCount++;
            listY += effectiveHeight;
            visibleIndex++;
        }

        for (int i = 0, n = renderEntries.size(); i < n; i++) {
            ModuleListRenderEntry entry = renderEntries.get(i);
            float radius = Math.min(NanoVGTheme.RADIUS_HUD, entry.height / 2f);
            ConnectedHudRect previous = i > 0 ? renderEntries.get(i - 1) : null;
            ConnectedHudRect next = i + 1 < n ? renderEntries.get(i + 1) : null;
            entry.updateCornerRadii(
                    getExposedHudCornerRadius(previous, entry.x, radius),
                    getExposedHudCornerRadius(previous, entry.right(), radius),
                    getExposedHudCornerRadius(next, entry.right(), radius),
                    getExposedHudCornerRadius(next, entry.x, radius)
            );
        }

        return renderEntries;
    }

    private static void renderModuleListEffects(NVGU vg, List<ModuleListRenderEntry> renderEntries) {
        if (renderEntries.isEmpty()) return;

        float effectAlpha = 0f;
        for (ModuleListRenderEntry entry : renderEntries)
            effectAlpha = Math.max(effectAlpha, entry.alpha / 255f);
        NanoVGTheme.renderConnectedEffects(vg, renderEntries, NanoVGTheme.RADIUS_HUD, effectAlpha);
    }

    private static final class ModuleListGlyphColour implements NVGU.GlyphColour {
        private int index;
        private int count;
        private int alpha;
        private long timeMillis;
        private float originX;

        private void update(ModuleListRenderEntry entry) {
            this.index = entry.colorIndex;
            this.count = entry.colorCount;
            this.alpha = entry.alpha;
            this.timeMillis = entry.colorTimeMillis;
            this.originX = entry.right();
        }

        @Override
        public Color colourAt(float glyphCenterX) {
            return getFadedColor(index, count, alpha, timeMillis, (originX - glyphCenterX) / MODULE_LIST_HORIZONTAL_GRADIENT_SPAN);
        }
    }

    private final ModuleListGlyphColour moduleListGlyphColour = new ModuleListGlyphColour();

    private static final class WatermarkGlyphColour implements NVGU.GlyphColour {
        private long timeMillis;
        private float originX;
        private float startX;
        private float endX;
        private int fadeTarget = 255;

        private void update(String text, float x, float size, int fadeTarget) {
            update(text, x, size, fadeTarget, NVGFonts.INTER_MEDIUM.getWidth(text, size));
        }

        private void update(String text, float x, float size, int fadeTarget, float width) {
            this.fadeTarget = fadeTarget;
            this.timeMillis = System.currentTimeMillis();
            this.originX = x;
            if (text.isEmpty()) {
                this.startX = x;
                this.endX = x;
                return;
            }

            int firstEnd = text.offsetByCodePoints(0, 1);
            int lastStart = text.offsetByCodePoints(text.length(), -1);
            this.startX = x + NVGFonts.INTER_MEDIUM.getWidth(text.substring(0, firstEnd), size) * 0.5f;
            this.endX = x + width - NVGFonts.INTER_MEDIUM.getWidth(text.substring(lastStart), size) * 0.5f;
        }

        @Override
        public Color colourAt(float glyphCenterX) {
            Color rainbow = getFadedColor(0, 1, 255, timeMillis, (originX - glyphCenterX) / MODULE_LIST_HORIZONTAL_GRADIENT_SPAN);
            float progress = endX > startX ? Math.clamp((glyphCenterX - startX) / ((endX - startX) * WATERMARK_FADE_LENGTH), 0f, 1f) : 0f;
            float fade = progress * progress * (3f - 2f * progress);
            return new Color(
                    Math.round(rainbow.getRed() + (fadeTarget - rainbow.getRed()) * fade),
                    Math.round(rainbow.getGreen() + (fadeTarget - rainbow.getGreen()) * fade),
                    Math.round(rainbow.getBlue() + (fadeTarget - rainbow.getBlue()) * fade),
                    255
            );
        }
    }

    private final WatermarkGlyphColour watermarkGlyphColour = new WatermarkGlyphColour();

    private void renderModuleListBody(NVGU vg, List<ModuleListRenderEntry> renderEntries) {
        if (renderEntries.isEmpty()) return;

        NanoVGTheme.renderConnected(vg, renderEntries, NanoVGTheme.RADIUS_HUD, 1f);
        if (renderModuleListGlyphBatch(vg, renderEntries))
            return;

        for (ModuleListRenderEntry entry : renderEntries) {
            boolean clipAnimatedEntry = entry.alpha != 255;
            if (clipAnimatedEntry)
                vg.pushScissor(entry.x, entry.y, entry.width, entry.height);
            try {
                moduleListGlyphColour.update(entry);
                NVGFonts.INTER_MEDIUM.drawGradientText(entry.entry.text, entry.textX, entry.textY, MODULE_LIST_FONT_SIZE,
                        Alignment.LEFT_TOP, true, moduleListGlyphColour);
                if (entry.entry.tagText != null) {
                    NVGFonts.INTER.drawText(
                            entry.entry.tagText,
                            entry.textX + entry.entry.textWidth,
                            entry.textY,
                            MODULE_LIST_FONT_SIZE,
                            RenderColors.alphaColor(MODULE_LIST_TAG_COLOR.getRed(), MODULE_LIST_TAG_COLOR.getGreen(), MODULE_LIST_TAG_COLOR.getBlue(), entry.alpha),
                            Alignment.LEFT_TOP,
                            true
                    );
                }
            } finally {
                if (clipAnimatedEntry)
                    vg.popScissor();
            }
        }
    }

    private boolean renderModuleListGlyphBatch(NVGU vg, List<ModuleListRenderEntry> renderEntries) {
        if (!vg.beginGlyphBatch())
            return false;

        String font = NVGFonts.INTER_MEDIUM.getIdentifier();
        String tagFont = NVGFonts.INTER.getIdentifier();
        for (ModuleListRenderEntry entry : renderEntries) {
            boolean clip = entry.alpha != 255;
            float clipX = clip ? entry.x : 0f;
            float clipY = clip ? entry.y : 0f;
            float clipWidth = clip ? entry.width : Float.POSITIVE_INFINITY;
            float clipHeight = clip ? entry.height : Float.POSITIVE_INFINITY;
            moduleListGlyphColour.update(entry);
            boolean added = vg.addGlyphRun(entry.entry.text, entry.textX, entry.textY, font, MODULE_LIST_FONT_SIZE,
                    moduleListGlyphColour, null, true, NVGFont.SHADOW_OFFSET, NVGFont.SHADOW_OFFSET,
                    clipX, clipY, clipWidth, clipHeight);
            if (added && entry.entry.tagText != null) {
                added = vg.addGlyphRun(entry.entry.tagText, entry.textX + entry.entry.textWidth, entry.textY, tagFont, MODULE_LIST_FONT_SIZE,
                        null, RenderColors.alphaColor(MODULE_LIST_TAG_COLOR.getRed(), MODULE_LIST_TAG_COLOR.getGreen(), MODULE_LIST_TAG_COLOR.getBlue(), entry.alpha),
                        true, NVGFont.SHADOW_OFFSET, NVGFont.SHADOW_OFFSET, clipX, clipY, clipWidth, clipHeight);
            }
            if (!added) {
                vg.cancelGlyphBatch();
                return false;
            }
        }

        vg.flushGlyphBatch();
        return true;
    }

    private static int countVisibleModuleListEntries(List<ModuleListEntry> renderEntries, float rowHeight) {
        int visibleCount = 0;
        for (ModuleListEntry entry : renderEntries) {
            if (rowHeight * entry.progress > 0.5f)
                visibleCount++;
        }
        return visibleCount;
    }

    private static String getModuleListTagText(Module module) {
        String tag = module.tag();
        return tag != null && !tag.isEmpty() ? " " + tag : null;
    }

    private static float getModuleListWidth(Module module, float fontSize) {
        String tagText = getModuleListTagText(module);
        return NVGFonts.INTER_MEDIUM.getWidth(module.moduleName, fontSize) + (tagText != null ? NVGFonts.INTER.getWidth(tagText, fontSize) : 0f);
    }

    private void renderWatermark(NVGU vg) {
        String waterText;

        switch (waterMarkMode.get().toLowerCase(Locale.ROOT)) {
            case "simple":
                waterText = watermarkTitle();
                String simpleFpsText = mc.getFps() + " fps";
                float simpleTitleWidth = NVGFonts.INTER_MEDIUM.getWidth(waterText, 20f);
                float simpleTextWidth = simpleTitleWidth + WATERMARK_DIVIDER_GAP + NVGFonts.INTER_MEDIUM.getWidth(simpleFpsText, 20f);
                float boxWidth = simpleTextWidth + 21f;
                float boxHeight = NVGFonts.INTER.getHeight(20f) + 13f;
                NanoVGTheme.renderPanel(vg, 16f, 16f, boxWidth, boxHeight, NanoVGTheme.RADIUS_PANEL, 1f);
                watermarkGlyphColour.update(waterText + simpleFpsText, 26f, 20f, WATERMARK_SOFT_WHITE, simpleTextWidth);
                NVGFonts.INTER_MEDIUM.drawGradientText(waterText, 26f, 22f, 20f, Alignment.LEFT_TOP, true, watermarkGlyphColour);
                float dividerX = 26f + simpleTitleWidth + WATERMARK_DIVIDER_GAP / 2f;
                vg.line(dividerX, 16f + 8f, dividerX, 16f + boxHeight - 8f, 1f, NanoVGTheme.accent(60));
                NVGFonts.INTER_MEDIUM.drawGradientText(simpleFpsText, 26f + simpleTitleWidth + WATERMARK_DIVIDER_GAP, 22f, 20f, Alignment.LEFT_TOP, true, watermarkGlyphColour);
                break;

            case "bullshit":
                float x = 16f;
                float y = 16f;
                float padding = 12f;
                waterText = watermarkTitle();
                String fpsText = mc.getFps() + " fps";
                float titleWidth = NVGFonts.INTER_MEDIUM.getWidth(waterText, 20f);
                float fpsWidth = NVGFonts.INTER.getWidth(fpsText, 18f);
                float width = Math.max(titleWidth, fpsWidth) + padding * 2;
                float height = NVGFonts.INTER.getHeight(20f) + NVGFonts.INTER.getHeight(18f) + padding * 3;
                NanoVGTheme.renderPanel(vg, x, y, width, height - 6f, NanoVGTheme.RADIUS_MENU, 1f);
                watermarkGlyphColour.update(waterText, x + padding, 20f, 255);
                NVGFonts.INTER_MEDIUM.drawGradientText(waterText, x + padding, y + padding, 20f, Alignment.LEFT_TOP, true, watermarkGlyphColour);
                NVGFonts.INTER.drawText(fpsText, x + padding, y + padding + NVGFonts.INTER.getHeight(20f) + 6f, 18f, new Color(WATERMARK_SOFT_WHITE, WATERMARK_SOFT_WHITE, WATERMARK_SOFT_WHITE), Alignment.LEFT_TOP, true);
                break;
        }
    }

    public static void renderNotificationsOverlay(NVGU vg) {
        Interface module = ModuleManager.getModule(Interface.class);
        if (module == null || !module.tempEnabled || !module.notifications.get())
            return;

        Client.notificationManager.renderNotifications(vg);
    }

    private String watermarkTitle() {
        return waterMarkVersion.get() ? waterMarkText.get() + " " + Client.clientVersion : waterMarkText.get();
    }

    private void renderWatermarkEffects(NVGU vg) {
        String waterText;

        switch (waterMarkMode.get().toLowerCase(Locale.ROOT)) {
            case "simple":
                waterText = watermarkTitle();
                float boxWidth = NVGFonts.INTER_MEDIUM.getWidth(waterText, 20f) + WATERMARK_DIVIDER_GAP
                        + NVGFonts.INTER_MEDIUM.getWidth(mc.getFps() + " fps", 20f) + 21f;
                float boxHeight = NVGFonts.INTER.getHeight(20f) + 13f;
                NanoVGTheme.renderPanelEffects(vg, 16f, 16f, boxWidth, boxHeight, NanoVGTheme.RADIUS_PANEL, 1f);
                break;

            case "bullshit":
                float x = 16f;
                float y = 16f;
                float padding = 12f;
                waterText = watermarkTitle();
                String fpsText = mc.getFps() + " fps";
                float titleWidth = NVGFonts.INTER_MEDIUM.getWidth(waterText, 20f);
                float fpsWidth = NVGFonts.INTER.getWidth(fpsText, 18f);
                float width = Math.max(titleWidth, fpsWidth) + padding * 2;
                float height = NVGFonts.INTER.getHeight(20f) + NVGFonts.INTER.getHeight(18f) + padding * 3;
                NanoVGTheme.renderPanelEffects(vg, x, y, width, height - 6f, NanoVGTheme.RADIUS_MENU, 1f);
                break;
        }
    }

    private static String getRomanNumeral(int num) {
        return switch (num) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> String.valueOf(num);
        };
    }

    public static void reloadSortedModules() {
        sortedModulesDirty = true;
    }

    private void refreshSortedModules() {
        final float fontSize = MODULE_LIST_FONT_SIZE;
        List<ModuleSortEntry> entries = new ArrayList<>();
        moduleListSortWidthCache.clear();
        for (Module module : ModuleManager.allModules) {
            if (!module.showOnArray)
                continue;

            float width = getModuleListWidth(module, fontSize);
            moduleListSortWidthCache.put(module, width);
            entries.add(new ModuleSortEntry(module, width));
        }

        entries.sort((first, second) -> {
            int widthComparison = Float.compare(second.width, first.width);
            if (widthComparison != 0)
                return widthComparison;

            int nameComparison = String.CASE_INSENSITIVE_ORDER.compare(first.module.moduleName, second.module.moduleName);
            if (nameComparison != 0)
                return nameComparison;

            return first.module.moduleName.compareTo(second.module.moduleName);
        });

        List<Module> modules = new ArrayList<>(entries.size());
        for (int i = 0, n = entries.size(); i < n; i++) {
            modules.add(entries.get(i).module);
        }
        sortedModules = List.copyOf(modules);
        sortedModulesDirty = false;
    }

    @Override
    public void onKey(KeyboardEvent event) {
        if (isHandlingTabGuiKey(event.key, event.action))
            tabGuiPanel.onKey(event);
    }

    @Override
    public void onDisable() {
        targetHudPanel.reset();
        moduleListEntryBuffer.clear();
        moduleListEntryCache.clear();
        moduleListRenderEntryBuffer.clear();
        moduleListRenderEntryPool.clear();
        moduleInformationEntryBuffer.clear();
        informationEntryBuffer.clear();
        potionEntryBuffer.clear();
        connectionEntryBuffer.clear();
        PlayerListHud.clearEntries();
        tabGuiPanel.reset();
        lastRenderNanos = 0L;
        minimap.reset();
    }

    @Override
    public void onEnable() {
        lastRenderNanos = 0L;
        minimap.reset();
    }

    @Override
    public void onWorld(WorldEvent event) {
        targetHudPanel.reset();
        informationEntryBuffer.clear();
        potionEntryBuffer.clear();
        connectionEntryBuffer.clear();
        PlayerListHud.clearEntries();
        lastRenderNanos = 0L;
        minimap.reset();
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        targetHudPanel.update(event, targetHud.get());
    }

    @Override
    public void onRenderHud(RenderHudEvent event) {
        if (mc.player == null || mc.level == null || mc.gui.hud.isHidden()) return;

        if (targetHud.get() && !targetHudPanel.isEmpty()) {
            Client.nanoVgManager.loadWorldAnchored(targetHudPanel::render);
        } else {
            targetHudPanel.skipFrame();
        }

        VanillaHudStyle.loadHud(vg -> {
            PlayerListHud.beginFrame(playerList.get());
            long now = System.nanoTime();
            long deltaNanos = lastRenderNanos == 0L ? 16_666_667L : now - lastRenderNanos;
            lastRenderNanos = now;
            long deltaTime = Math.clamp(deltaNanos / 1_000_000L, 1L, 100L);

            float deltaSpeed = 0.16f * (deltaTime / 16f);
            deltaSpeed = Math.min(deltaSpeed, 1.0f);
            float interfaceAlpha = NanoVGManager.shouldRenderBelowDebugOverlay() && !styleDebugScreen() ? 0.2f : 1f;
            float finalDeltaSpeed = deltaSpeed;

            vg.globalAlpha(interfaceAlpha, () -> {
                if (playerList.get())
                    PlayerListHud.updateHeightAnimation(finalDeltaSpeed);
                else
                    PlayerListHud.resetHeight();

                List<ModuleListEntry> moduleListEntries = moduleList.get() ? prepareModuleListEntries(deltaTime) : Collections.emptyList();
                if (!moduleList.get())
                    moduleListRowCount = 0;
                List<ModuleListRenderEntry> moduleListRenderEntries = moduleList.get()
                        ? prepareModuleListRenderEntries(moduleListEntries)
                        : Collections.emptyList();
                SomeInformationRenderState someInformationState = someInformation.get() ? prepareSomeInformation() : null;
                if (moduleInformation.get())
                    prepareModuleInformationEntries(moduleInformationEntryBuffer, NanoVGManager.getScaledScreenHeight() / 2f - 300f, finalDeltaSpeed);
                else
                    moduleInformationEntryBuffer.clear();
                if (tabGui.get())
                    tabGuiPanel.update(finalDeltaSpeed, getTabGuiBaseY());
                else
                    tabGuiPanel.hide();
                boolean hudNotifications = notifications.get() && !NanoVGClickGuiScreen.isShowing();
                if (hudNotifications)
                    Client.notificationManager.prepareNotifications();

                vg.beginEffectBatch();
                if (waterMark.get())
                    renderWatermarkEffects(vg);
                if (moduleList.get())
                    renderModuleListEffects(vg, moduleListRenderEntries);
                if (playerList.get())
                    PlayerListHud.renderEffects(vg, getLeftHudX(), getLeftHudTopY());
                if (miniMap.get())
                    Minimap.renderEffects(vg, getLeftHudX(), getMinimapY());
                if (someInformationState != null)
                    renderSomeInformationEffects(vg, someInformationState);
                if (moduleInformation.get())
                    renderStyledTextEffects(vg, moduleInformationEntryBuffer);
                if (tabGui.get())
                    tabGuiPanel.renderEffects(vg, getLeftHudX(), getTabGuiBaseY());
                vg.flushEffectBatch();

                if (waterMark.get())
                    renderWatermark(vg);

                if (moduleList.get())
                    renderModuleListBody(vg, moduleListRenderEntries);

                if (playerList.get())
                    PlayerListHud.renderBody(vg, getLeftHudX(), getLeftHudTopY());

                if (miniMap.get())
                    minimap.render(vg, getLeftHudX(), getMinimapY(), deltaTime);

                if (someInformationState != null)
                    renderSomeInformationBody(vg, someInformationState);

                if (moduleInformation.get())
                    renderStyledTextBodies(vg, moduleInformationEntryBuffer);

                if (tabGui.get())
                    tabGuiPanel.renderBody(vg, getLeftHudX(), getTabGuiBaseY());

                if (hudNotifications) {
                    vg.beginEffectBatch();
                    Client.notificationManager.renderNotificationEffects(vg);
                    vg.flushEffectBatch();
                    Client.notificationManager.renderNotificationBodies(vg);
                }
            });
        });
    }
}
