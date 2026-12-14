package com.instrumentalist.krs.hacks.features.dev;

import com.instrumentalist.krs.events.features.ReceivedPacketEvent;
import com.instrumentalist.krs.events.features.TickEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.value.BooleanValue;
import com.instrumentalist.krs.utils.value.FloatValue;
import com.instrumentalist.krs.utils.value.IntValue;
import com.instrumentalist.krs.utils.value.ListValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderLerpSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDelayPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDistancePacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.network.protocol.game.ClientboundTickingStepPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public class DevFeatures extends Module {
    private static final String SERVER = "Server";
    private static final String[] PAGES = {"Time", "Weather", "Tick", "Border", "Game", "Abilities", "Attributes", "Effects", "Stats", "Entities", "Blocks"};
    private static final int GHOST_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final int MAX_GHOST_BLOCKS = 65536;
    private static final int MAX_GHOST_CHANGES = 8192;
    private static final double NEUTRAL_EPSILON = 1.0E-4;
    private static final int ABILITY_MAYFLY = 1;
    private static final int ABILITY_FLYING = 1 << 1;
    private static final int ABILITY_FLY_SPEED = 1 << 2;
    private static final int ABILITY_INSTABUILD = 1 << 3;
    private static final int ABILITY_INVULNERABLE = 1 << 4;
    private static final int ABILITY_MAY_BUILD = 1 << 5;
    private static final Identifier FAKE_ABSORPTION_ID = Identifier.fromNamespaceAndPath("krs", "dev_features/fake_absorption");

    private static final Set<Class<?>> OVERRIDDEN_BY_PACKETS = Set.of(
            ClientboundPlayerAbilitiesPacket.class, ClientboundGameEventPacket.class, ClientboundRespawnPacket.class,
            ClientboundLoginPacket.class, ClientboundTickingStatePacket.class, ClientboundTickingStepPacket.class,
            ClientboundInitializeBorderPacket.class, ClientboundSetBorderCenterPacket.class, ClientboundSetBorderLerpSizePacket.class,
            ClientboundSetBorderSizePacket.class, ClientboundSetBorderWarningDelayPacket.class, ClientboundSetBorderWarningDistancePacket.class,
            ClientboundSetHealthPacket.class, ClientboundSetExperiencePacket.class, ClientboundSetDefaultSpawnPositionPacket.class
    );

    @Setting
    private static final ListValue page = new ListValue("Page", PAGES, "Time");

    @Setting
    private static final ListValue timeMode = new ListValue("Time Mode", new String[]{SERVER, "Fixed", "Offset", "Frozen", "Cycle"}, SERVER, () -> onPage("Time"));

    @Setting
    private static final IntValue fixedTime = new IntValue("Time Of Day", 6000, 0, 23999, "t", () -> onPage("Time") && timeIs("Fixed"));

    @Setting
    private static final IntValue moonPhase = new IntValue("Moon Phase", 0, 0, 7, () -> onPage("Time") && timeIs("Fixed"));

    @Setting
    private static final IntValue timeOffset = new IntValue("Time Offset", 0, -24000, 24000, "t", () -> onPage("Time") && timeIs("Offset"));

    @Setting
    private static final FloatValue cycleSpeed = new FloatValue("Cycle Speed", 10f, 0f, 200f, "x", () -> onPage("Time") && timeIs("Cycle"));

    @Setting
    private static final ListValue weatherMode = new ListValue("Weather", new String[]{SERVER, "Clear", "Rain", "Thunder", "Custom"}, SERVER, () -> onPage("Weather"));

    @Setting
    private static final FloatValue rainStrength = new FloatValue("Rain Strength", 1f, 0f, 1f, () -> onPage("Weather") && weatherIs("Custom"));

    @Setting
    private static final FloatValue thunderStrength = new FloatValue("Thunder Strength", 0f, 0f, 1f, () -> onPage("Weather") && weatherIs("Custom"));

    @Setting
    private static final ListValue precipitation = new ListValue("Precipitation", new String[]{SERVER, "Rain", "Snow", "None"}, SERVER, () -> onPage("Weather"));

    @Setting
    private static final BooleanValue fakeLightning = new BooleanValue("Fake Lightning", false, () -> onPage("Weather"));

    @Setting
    private static final IntValue lightningInterval = new IntValue("Lightning Interval", 40, 1, 400, "t", () -> onPage("Weather") && fakeLightningEnabled());

    @Setting
    private static final IntValue lightningRadius = new IntValue("Lightning Radius", 48, 0, 160, () -> onPage("Weather") && fakeLightningEnabled());

    @Setting
    private static final BooleanValue freezeWorld = new BooleanValue("Freeze World", false, () -> onPage("Tick"));

    @Setting
    private static final IntValue stepInterval = new IntValue("Step Interval", 0, 0, 100, "t", () -> onPage("Tick") && freezeWorldEnabled());

    @Setting
    private static final BooleanValue customTickRate = new BooleanValue("Custom Tick Rate", false, () -> onPage("Tick"));

    @Setting
    private static final FloatValue tickRate = new FloatValue("Tick Rate", 20f, 1f, 200f, "tps", () -> onPage("Tick") && customTickRateEnabled());

    @Setting
    private static final ListValue borderMode = new ListValue("Border", new String[]{SERVER, "Remove", "Custom"}, SERVER, () -> onPage("Border"));

    @Setting
    private static final IntValue borderSize = new IntValue("Border Size", 1000, 1, 1000000, () -> onPage("Border") && borderIs("Custom"));

    @Setting
    private static final ListValue borderCenter = new ListValue("Border Center", new String[]{SERVER, "Origin", "Anchor", "Follow"}, SERVER, () -> onPage("Border") && borderIs("Custom"));

    @Setting
    private static final BooleanValue noBorderWarning = new BooleanValue("No Border Warning", false, () -> onPage("Border"));

    @Setting
    private static final ListValue gameModeSpoof = new ListValue("Game Mode", new String[]{SERVER, "Survival", "Creative", "Adventure", "Spectator"}, SERVER, () -> onPage("Game"));

    @Setting
    private static final ListValue difficultySpoof = new ListValue("Difficulty", new String[]{SERVER, "Peaceful", "Easy", "Normal", "Hard"}, SERVER, () -> onPage("Game"));

    @Setting
    private static final ListValue hardcoreSpoof = new ListValue("Hardcore Hearts", new String[]{SERVER, "On", "Off"}, SERVER, () -> onPage("Game"));

    @Setting
    private static final ListValue permissionSpoof = new ListValue("Permission Level", new String[]{SERVER, "None", "Moderator", "Gamemaster", "Admin", "Owner"}, SERVER, () -> onPage("Game"));

    @Setting
    private static final ListValue forcedPose = new ListValue("Forced Pose", new String[]{"Off", "Standing", "Crouching", "Swimming", "Gliding", "Spin Attack", "Sleeping"}, "Off", () -> onPage("Game"));

    @Setting
    private static final ListValue compassTarget = new ListValue("Compass Target", new String[]{SERVER, "Origin", "Anchor"}, SERVER, () -> onPage("Game"));

    @Setting
    private static final BooleanValue fullDebugInfo = new BooleanValue("Full Debug Info", false, () -> onPage("Game"));

    @Setting
    private static final BooleanValue instantRespawn = new BooleanValue("Instant Respawn", false, () -> onPage("Game"));

    @Setting
    private static final BooleanValue allowFlight = new BooleanValue("Allow Flight", false, () -> onPage("Abilities"));

    @Setting
    private static final BooleanValue forceFlying = new BooleanValue("Force Flying", false, () -> onPage("Abilities"));

    @Setting
    private static final BooleanValue customFlySpeed = new BooleanValue("Custom Fly Speed", false, () -> onPage("Abilities"));

    @Setting
    private static final FloatValue flySpeed = new FloatValue("Fly Speed", 0.05f, 0.01f, 1f, () -> onPage("Abilities") && customFlySpeedEnabled());

    @Setting
    private static final BooleanValue instabuild = new BooleanValue("Instabuild", false, () -> onPage("Abilities"));

    @Setting
    private static final BooleanValue invulnerable = new BooleanValue("Invulnerable", false, () -> onPage("Abilities"));

    @Setting
    private static final ListValue buildPermission = new ListValue("Build Permission", new String[]{SERVER, "Allow", "Deny"}, SERVER, () -> onPage("Abilities"));

    @Setting
    private static final FloatValue movementSpeedScale = new FloatValue("Movement Speed", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue sneakSpeedScale = new FloatValue("Sneak Speed", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue jumpStrengthScale = new FloatValue("Jump Strength", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue gravityScale = new FloatValue("Gravity", 1f, -5f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue stepHeightScale = new FloatValue("Step Height", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue scaleScale = new FloatValue("Scale", 1f, 0.1f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue blockReachScale = new FloatValue("Block Reach", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue entityReachScale = new FloatValue("Entity Reach", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue breakSpeedScale = new FloatValue("Break Speed", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue submergedMiningScale = new FloatValue("Submerged Mining", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue safeFallScale = new FloatValue("Safe Fall Distance", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue fallDamageScale = new FloatValue("Fall Damage", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue attackSpeedScale = new FloatValue("Attack Speed", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue frictionScale = new FloatValue("Friction", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue airDragScale = new FloatValue("Air Drag", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue cameraDistanceScale = new FloatValue("Camera Distance", 1f, 0f, 8f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue burningTimeScale = new FloatValue("Burning Time", 1f, 0f, 10f, "x", () -> onPage("Attributes"));

    @Setting
    private static final FloatValue miningEfficiencyBonus = new FloatValue("Mining Efficiency", 0f, 0f, 100f, () -> onPage("Attributes"));

    @Setting
    private static final FloatValue waterMovementBonus = new FloatValue("Water Movement", 0f, 0f, 1f, () -> onPage("Attributes"));

    @Setting
    private static final FloatValue movementEfficiencyBonus = new FloatValue("Movement Efficiency", 0f, 0f, 1f, () -> onPage("Attributes"));

    @Setting
    private static final FloatValue bouncinessBonus = new FloatValue("Bounciness", 0f, 0f, 1f, () -> onPage("Attributes"));

    @Setting
    private static final FloatValue oxygenBonus = new FloatValue("Oxygen Bonus", 0f, 0f, 100f, () -> onPage("Attributes"));

    @Setting
    private static final FloatValue maxHealthBonus = new FloatValue("Max Health Bonus", 0f, 0f, 1000f, () -> onPage("Attributes"));

    @Setting
    private static final FloatValue armorBonus = new FloatValue("Armor Bonus", 0f, 0f, 30f, () -> onPage("Attributes"));

    @Setting
    private static final IntValue speedLevel = new IntValue("Speed", 0, 0, 10, () -> onPage("Effects"));

    @Setting
    private static final IntValue hasteLevel = new IntValue("Haste", 0, 0, 10, () -> onPage("Effects"));

    @Setting
    private static final IntValue jumpBoostLevel = new IntValue("Jump Boost", 0, 0, 10, () -> onPage("Effects"));

    @Setting
    private static final IntValue healthBoostLevel = new IntValue("Health Boost", 0, 0, 10, () -> onPage("Effects"));

    @Setting
    private static final IntValue levitationLevel = new IntValue("Levitation", 0, 0, 10, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue nightVision = new BooleanValue("Night Vision", false, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue conduitPower = new BooleanValue("Conduit Power", false, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue dolphinsGrace = new BooleanValue("Dolphins Grace", false, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue slowFalling = new BooleanValue("Slow Falling", false, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue waterBreathing = new BooleanValue("Water Breathing", false, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue fireResistance = new BooleanValue("Fire Resistance", false, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue stripHarmful = new BooleanValue("Strip Harmful", false, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue showEffectIcons = new BooleanValue("Show Effect Icons", true, () -> onPage("Effects"));

    @Setting
    private static final BooleanValue fakeHealth = new BooleanValue("Fake Health", false, () -> onPage("Stats"));

    @Setting
    private static final FloatValue healthValue = new FloatValue("Health", 20f, 0.5f, 1024f, () -> onPage("Stats") && fakeHealthEnabled());

    @Setting
    private static final BooleanValue fakeAbsorption = new BooleanValue("Fake Absorption", false, () -> onPage("Stats"));

    @Setting
    private static final FloatValue absorptionValue = new FloatValue("Absorption", 8f, 0f, 200f, () -> onPage("Stats") && fakeAbsorptionEnabled());

    @Setting
    private static final BooleanValue fakeHunger = new BooleanValue("Fake Hunger", false, () -> onPage("Stats"));

    @Setting
    private static final IntValue foodLevel = new IntValue("Food Level", 20, 0, 20, () -> onPage("Stats") && fakeHungerEnabled());

    @Setting
    private static final FloatValue saturationLevel = new FloatValue("Saturation", 5f, 0f, 20f, () -> onPage("Stats") && fakeHungerEnabled());

    @Setting
    private static final BooleanValue fakeExperience = new BooleanValue("Fake Experience", false, () -> onPage("Stats"));

    @Setting
    private static final IntValue experienceLevel = new IntValue("Experience Level", 30, 0, 10000, () -> onPage("Stats") && fakeExperienceEnabled());

    @Setting
    private static final FloatValue experienceProgress = new FloatValue("Experience Progress", 0f, 0f, 1f, () -> onPage("Stats") && fakeExperienceEnabled());

    @Setting
    private static final BooleanValue fakeAir = new BooleanValue("Fake Air", false, () -> onPage("Stats"));

    @Setting
    private static final IntValue airSupply = new IntValue("Air Supply", 300, 0, 300, () -> onPage("Stats") && fakeAirEnabled());

    @Setting
    private static final BooleanValue fakeScore = new BooleanValue("Fake Score", false, () -> onPage("Stats"));

    @Setting
    private static final IntValue scoreValue = new IntValue("Score", 1000, 0, 1000000, () -> onPage("Stats") && fakeScoreEnabled());

    @Setting
    private static final BooleanValue fakeFreezing = new BooleanValue("Fake Freezing", false, () -> onPage("Stats"));

    @Setting
    private static final IntValue frozenTicks = new IntValue("Frozen Ticks", 0, 0, 300, "t", () -> onPage("Stats") && fakeFreezingEnabled());

    @Setting
    private static final BooleanValue hideItems = new BooleanValue("Hide Items", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideExperienceOrbs = new BooleanValue("Hide XP Orbs", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideArmorStands = new BooleanValue("Hide Armor Stands", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideDecorations = new BooleanValue("Hide Decorations", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideProjectiles = new BooleanValue("Hide Projectiles", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideFallingBlocks = new BooleanValue("Hide Falling Blocks", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideTnt = new BooleanValue("Hide TNT", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideEndCrystals = new BooleanValue("Hide End Crystals", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideAreaClouds = new BooleanValue("Hide Area Clouds", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideVehicles = new BooleanValue("Hide Vehicles", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideDisplays = new BooleanValue("Hide Displays", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideLightning = new BooleanValue("Hide Lightning", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideOtherPlayers = new BooleanValue("Hide Players", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideMonsters = new BooleanValue("Hide Monsters", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hidePassiveMobs = new BooleanValue("Hide Passive Mobs", false, () -> onPage("Entities"));

    @Setting
    private static final BooleanValue hideDeadBodies = new BooleanValue("Hide Dead Bodies", false, () -> onPage("Entities"));

    @Setting
    private static final ListValue glowMode = new ListValue("Glow", new String[]{"Off", "Players", "Mobs", "Living", "All"}, "Off", () -> onPage("Entities"));

    @Setting
    private static final BooleanValue removeWater = new BooleanValue("Remove Water", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeLava = new BooleanValue("Remove Lava", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removePlants = new BooleanValue("Remove Plants", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeOceanPlants = new BooleanValue("Remove Ocean Plants", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeLeaves = new BooleanValue("Remove Leaves", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeSnow = new BooleanValue("Remove Snow", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeIce = new BooleanValue("Remove Ice", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeGlass = new BooleanValue("Remove Glass", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeCarpets = new BooleanValue("Remove Carpets", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeClimbables = new BooleanValue("Remove Climbables", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeCobwebs = new BooleanValue("Remove Cobwebs", false, () -> onPage("Blocks"));

    @Setting
    private static final BooleanValue removeFire = new BooleanValue("Remove Fire", false, () -> onPage("Blocks"));

    @Setting
    private static final ListValue ghostReplacement = new ListValue("Replace With", new String[]{"Air", "Glass", "Barrier"}, "Air", () -> onPage("Blocks"));

    @Setting
    private static final IntValue blockRadius = new IntValue("Block Radius", 12, 1, 32, () -> onPage("Blocks"));

    @Setting
    private static final IntValue blockHeight = new IntValue("Block Height", 8, 1, 32, () -> onPage("Blocks"));

    @Setting
    private static final IntValue scanInterval = new IntValue("Scan Interval", 10, 1, 100, "t", () -> onPage("Blocks"));

    private static final List<AttributeTweak> ATTRIBUTE_TWEAKS = List.of(
            AttributeTweak.scale("movement_speed", Attributes.MOVEMENT_SPEED, movementSpeedScale),
            AttributeTweak.scale("sneaking_speed", Attributes.SNEAKING_SPEED, sneakSpeedScale),
            AttributeTweak.scale("jump_strength", Attributes.JUMP_STRENGTH, jumpStrengthScale),
            AttributeTweak.scale("gravity", Attributes.GRAVITY, gravityScale),
            AttributeTweak.scale("step_height", Attributes.STEP_HEIGHT, stepHeightScale),
            AttributeTweak.scale("scale", Attributes.SCALE, scaleScale),
            AttributeTweak.scale("block_interaction_range", Attributes.BLOCK_INTERACTION_RANGE, blockReachScale),
            AttributeTweak.scale("entity_interaction_range", Attributes.ENTITY_INTERACTION_RANGE, entityReachScale),
            AttributeTweak.scale("block_break_speed", Attributes.BLOCK_BREAK_SPEED, breakSpeedScale),
            AttributeTweak.scale("submerged_mining_speed", Attributes.SUBMERGED_MINING_SPEED, submergedMiningScale),
            AttributeTweak.scale("safe_fall_distance", Attributes.SAFE_FALL_DISTANCE, safeFallScale),
            AttributeTweak.scale("fall_damage_multiplier", Attributes.FALL_DAMAGE_MULTIPLIER, fallDamageScale),
            AttributeTweak.scale("attack_speed", Attributes.ATTACK_SPEED, attackSpeedScale),
            AttributeTweak.scale("friction_modifier", Attributes.FRICTION_MODIFIER, frictionScale),
            AttributeTweak.scale("air_drag_modifier", Attributes.AIR_DRAG_MODIFIER, airDragScale),
            AttributeTweak.scale("camera_distance", Attributes.CAMERA_DISTANCE, cameraDistanceScale),
            AttributeTweak.scale("burning_time", Attributes.BURNING_TIME, burningTimeScale),
            AttributeTweak.bonus("mining_efficiency", Attributes.MINING_EFFICIENCY, miningEfficiencyBonus),
            AttributeTweak.bonus("water_movement_efficiency", Attributes.WATER_MOVEMENT_EFFICIENCY, waterMovementBonus),
            AttributeTweak.bonus("movement_efficiency", Attributes.MOVEMENT_EFFICIENCY, movementEfficiencyBonus),
            AttributeTweak.bonus("bounciness", Attributes.BOUNCINESS, bouncinessBonus),
            AttributeTweak.bonus("oxygen_bonus", Attributes.OXYGEN_BONUS, oxygenBonus),
            AttributeTweak.bonus("max_health", Attributes.MAX_HEALTH, maxHealthBonus),
            AttributeTweak.bonus("armor", Attributes.ARMOR, armorBonus)
    );

    private static final List<EffectOverride> EFFECT_OVERRIDES = List.of(
            new EffectOverride(MobEffects.SPEED, () -> speedLevel.get() - 1),
            new EffectOverride(MobEffects.HASTE, () -> hasteLevel.get() - 1),
            new EffectOverride(MobEffects.JUMP_BOOST, () -> jumpBoostLevel.get() - 1),
            new EffectOverride(MobEffects.HEALTH_BOOST, () -> healthBoostLevel.get() - 1),
            new EffectOverride(MobEffects.LEVITATION, () -> levitationLevel.get() - 1),
            new EffectOverride(MobEffects.NIGHT_VISION, () -> nightVision.get() ? 0 : -1),
            new EffectOverride(MobEffects.CONDUIT_POWER, () -> conduitPower.get() ? 0 : -1),
            new EffectOverride(MobEffects.DOLPHINS_GRACE, () -> dolphinsGrace.get() ? 0 : -1),
            new EffectOverride(MobEffects.SLOW_FALLING, () -> slowFalling.get() ? 0 : -1),
            new EffectOverride(MobEffects.WATER_BREATHING, () -> waterBreathing.get() ? 0 : -1),
            new EffectOverride(MobEffects.FIRE_RESISTANCE, () -> fireResistance.get() ? 0 : -1)
    );

    private static final List<BooleanValue> COUNTED_TOGGLES = List.of(
            fakeLightning, freezeWorld, customTickRate, noBorderWarning, fullDebugInfo, instantRespawn, stripHarmful,
            fakeHealth, fakeAbsorption, fakeHunger, fakeExperience, fakeAir, fakeScore, fakeFreezing,
            hideItems, hideExperienceOrbs, hideArmorStands, hideDecorations, hideProjectiles, hideFallingBlocks, hideTnt,
            hideEndCrystals, hideAreaClouds, hideVehicles, hideDisplays, hideLightning, hideOtherPlayers, hideMonsters,
            hidePassiveMobs, hideDeadBodies,
            removeWater, removeLava, removePlants, removeOceanPlants, removeLeaves, removeSnow, removeIce, removeGlass,
            removeCarpets, removeClimbables, removeCobwebs, removeFire
    );

    private static final List<ListValue> COUNTED_LISTS = List.of(
            timeMode, weatherMode, precipitation, borderMode, gameModeSpoof, difficultySpoof, hardcoreSpoof,
            permissionSpoof, forcedPose, compassTarget, glowMode
    );

    private static final Tracked<Float> tickRateTracked = new Tracked<>(
            () -> mc.level.tickRateManager().tickrate(),
            value -> mc.level.tickRateManager().setTickRate(value)
    );

    private static final Tracked<Boolean> frozenTracked = new Tracked<>(
            () -> mc.level.tickRateManager().isFrozen(),
            value -> mc.level.tickRateManager().setFrozen(value)
    );

    private static final Tracked<Double> borderSizeTracked = new Tracked<>(
            () -> mc.level.getWorldBorder().getSize(),
            value -> mc.level.getWorldBorder().setSize(value)
    );

    private static final Tracked<BorderCenter> borderCenterTracked = new Tracked<>(
            () -> new BorderCenter(mc.level.getWorldBorder().getCenterX(), mc.level.getWorldBorder().getCenterZ()),
            value -> mc.level.getWorldBorder().setCenter(value.x(), value.z())
    );

    private static final Tracked<Integer> borderWarningBlocksTracked = new Tracked<>(
            () -> mc.level.getWorldBorder().getWarningBlocks(),
            value -> mc.level.getWorldBorder().setWarningBlocks(value)
    );

    private static final Tracked<Integer> borderWarningTimeTracked = new Tracked<>(
            () -> mc.level.getWorldBorder().getWarningTime(),
            value -> mc.level.getWorldBorder().setWarningTime(value)
    );

    private static final Tracked<LevelData.RespawnData> spawnTracked = new Tracked<>(
            () -> mc.level.getLevelData().getRespawnData(),
            value -> mc.level.getLevelData().setSpawn(value)
    );

    private static final Tracked<GameType> gameModeTracked = new Tracked<>(
            () -> mc.gameMode.getPlayerMode(),
            value -> mc.gameMode.setLocalMode(value)
    );

    private static final Tracked<PermissionSet> permissionTracked = new Tracked<>(
            () -> mc.player.permissions(),
            value -> mc.player.setPermissions(value)
    );

    private static final Tracked<Boolean> reducedDebugTracked = new Tracked<>(
            () -> mc.player.isReducedDebugInfo(),
            value -> mc.player.setReducedDebugInfo(value)
    );

    private static final Tracked<Boolean> deathScreenTracked = new Tracked<>(
            () -> mc.player.shouldShowDeathScreen(),
            value -> mc.player.setShowDeathScreen(value)
    );

    private static final Tracked<Float> healthTracked = new Tracked<>(
            () -> mc.player.getHealth(),
            value -> mc.player.setHealth(value)
    );

    private static final Tracked<Float> absorptionTracked = new Tracked<>(
            () -> mc.player.getAbsorptionAmount(),
            value -> mc.player.setAbsorptionAmount(value)
    );

    private static final Tracked<Integer> foodTracked = new Tracked<>(
            () -> mc.player.getFoodData().getFoodLevel(),
            value -> mc.player.getFoodData().setFoodLevel(value)
    );

    private static final Tracked<Float> saturationTracked = new Tracked<>(
            () -> mc.player.getFoodData().getSaturationLevel(),
            value -> mc.player.getFoodData().setSaturation(value)
    );

    private static final Tracked<Integer> experienceLevelTracked = new Tracked<>(
            () -> mc.player.experienceLevel,
            value -> mc.player.experienceLevel = value
    );

    private static final Tracked<Float> experienceProgressTracked = new Tracked<>(
            () -> mc.player.experienceProgress,
            value -> mc.player.experienceProgress = value
    );

    private static final Tracked<Integer> airTracked = new Tracked<>(
            () -> mc.player.getAirSupply(),
            value -> mc.player.setAirSupply(value)
    );

    private static final Tracked<Integer> scoreTracked = new Tracked<>(
            () -> mc.player.getScore(),
            value -> mc.player.setScore(value)
    );

    private static final Tracked<Integer> frozenTicksTracked = new Tracked<>(
            () -> mc.player.getTicksFrozen(),
            value -> mc.player.setTicksFrozen(value)
    );

    private static final List<Tracked<?>> LEVEL_TRACKED = List.of(
            tickRateTracked, frozenTracked, borderSizeTracked, borderCenterTracked, borderWarningBlocksTracked,
            borderWarningTimeTracked, spawnTracked
    );

    private static final List<Tracked<?>> PLAYER_TRACKED = List.of(
            permissionTracked, reducedDebugTracked, deathScreenTracked, healthTracked, absorptionTracked, foodTracked,
            saturationTracked, experienceLevelTracked, experienceProgressTracked, airTracked, scoreTracked, frozenTicksTracked
    );

    private static final Map<BlockPos, GhostBlock> ghostBlocks = new HashMap<>();
    private static final Map<Block, Boolean> glassBlocks = new IdentityHashMap<>();
    private static final Map<Holder<MobEffect>, MobEffectInstance> appliedEffects = new HashMap<>();
    private static final Map<Holder<MobEffect>, StashedEffect> stashedEffects = new HashMap<>();

    private static boolean active;
    private static long clientTicks;
    private static ClientLevel trackedLevel;
    private static LocalPlayer trackedPlayer;

    private static String timeAnchorMode;
    private static boolean frozenClockSet;
    private static long frozenClock;
    private static double cycleClock = Double.NaN;

    private static BorderCenter borderAnchor;
    private static LevelData.RespawnData compassAnchor;
    private static boolean forceGhostScan;
    private static int fakeEntityId = -1_500_000;

    private static boolean abilitiesDirty;
    private static boolean abilitiesPacketPending;
    private static int forcedAbilities;
    private static AbilitySnapshot serverAbilities;
    private static AbilitySnapshot lastPacketAbilities;

    public DevFeatures() {
        super("Dev Features", ModuleCategory.Dev, Keys.KEY_UNKNOWN, false, true);
    }

    @Override
    public String description() {
        return "Rewrites the client side game and world state and keeps it over server updates";
    }

    @Override
    public String tag() {
        return String.valueOf(activeFeatureCount());
    }

    @Override
    public void onEnable() {
        clientTicks = 0L;
        resetTimeAnchors();
        borderAnchor = null;
        compassAnchor = null;
        forceGhostScan = true;
        active = true;
    }

    @Override
    public void onDisable() {
        active = false;
        restoreAll();
    }

    @Override
    public void onTick(TickEvent event) {
        clientTicks++;
        syncOwners();

        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        MultiPlayerGameMode gameMode = mc.gameMode;
        if (level == null || player == null || gameMode == null)
            return;

        tickTime();
        tickFrozenStep(level);
        applyOverrides(level, player, gameMode);
        tickGhostBlocks(level, player);
        tickLightning(level, player);
    }

    @Override
    public void onReceivedPacket(ReceivedPacketEvent event) {
        syncOwners();
        Packet<?> packet = event.packet;

        if (packet instanceof ClientboundPlayerAbilitiesPacket abilitiesPacket) {
            AbilitySnapshot snapshot = AbilitySnapshot.of(abilitiesPacket);
            lastPacketAbilities = snapshot;
            if (abilitiesDirty)
                serverAbilities = snapshot;
            abilitiesPacketPending = true;
            return;
        }

        LocalPlayer player = mc.player;
        if (packet instanceof ClientboundSetHealthPacket healthPacket && player != null && fakeHealth.get()
                && healthPacket.getHealth() > 0f && healthTracked.isActiveFor(player)) {
            event.cancel();
            healthTracked.observe(player, healthPacket.getHealth());
            if (fakeHunger.get() && foodTracked.isActiveFor(player)) {
                foodTracked.observe(player, healthPacket.getFood());
                saturationTracked.observe(player, healthPacket.getSaturation());
            } else {
                player.getFoodData().setFoodLevel(healthPacket.getFood());
                player.getFoodData().setSaturation(healthPacket.getSaturation());
            }
        }
    }

    public static void afterPacketHandled(Packet<?> packet) {
        if (!active || packet == null || !mc.isSameThread())
            return;

        if (packet instanceof ClientboundBundlePacket bundlePacket) {
            for (Packet<?> subPacket : bundlePacket.subPackets())
                afterPacketHandled(subPacket);
            return;
        }

        syncOwners();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        MultiPlayerGameMode gameMode = mc.gameMode;
        if (level == null || player == null || gameMode == null)
            return;

        refreshGhostsFromPacket(level, player, packet);
        if (overridesState(packet, level, player))
            applyOverrides(level, player, gameMode);
    }

    public static long modifyClockTime(long original) {
        if (!active)
            return original;

        String mode = timeMode.get();
        if (!mode.equals(timeAnchorMode)) {
            resetTimeAnchors();
            timeAnchorMode = mode;
        }

        return switch (mode) {
            case "Fixed" -> moonPhase.get() * 24000L + fixedTime.get();
            case "Offset" -> original + timeOffset.get();
            case "Frozen" -> {
                if (!frozenClockSet) {
                    frozenClock = original;
                    frozenClockSet = true;
                }
                yield frozenClock;
            }
            case "Cycle" -> {
                if (Double.isNaN(cycleClock))
                    cycleClock = original;
                yield (long) cycleClock;
            }
            default -> original;
        };
    }

    public static float modifyRainLevel(float original) {
        if (!active)
            return original;

        return switch (weatherMode.get()) {
            case "Clear" -> 0f;
            case "Rain", "Thunder" -> 1f;
            case "Custom" -> rainStrength.get();
            default -> original;
        };
    }

    public static float modifyThunderLevel(float original) {
        if (!active)
            return original;

        return switch (weatherMode.get()) {
            case "Clear", "Rain" -> 0f;
            case "Thunder" -> 1f;
            case "Custom" -> thunderStrength.get() * rainStrength.get();
            default -> original;
        };
    }

    public static Biome.Precipitation modifyPrecipitation(Biome.Precipitation original) {
        if (!active || !mc.isSameThread())
            return original;

        return switch (precipitation.get()) {
            case "Rain" -> Biome.Precipitation.RAIN;
            case "Snow" -> Biome.Precipitation.SNOW;
            case "None" -> Biome.Precipitation.NONE;
            default -> original;
        };
    }

    public static boolean modifyHasPrecipitation(boolean original) {
        if (!active || !mc.isSameThread())
            return original;

        return switch (precipitation.get()) {
            case "Rain", "Snow" -> true;
            case "None" -> false;
            default -> original;
        };
    }

    public static boolean modifyHardcore(boolean original) {
        if (!active)
            return original;

        return switch (hardcoreSpoof.get()) {
            case "On" -> true;
            case "Off" -> false;
            default -> original;
        };
    }

    public static Difficulty modifyDifficulty(Difficulty original) {
        if (!active)
            return original;

        return switch (difficultySpoof.get()) {
            case "Peaceful" -> Difficulty.PEACEFUL;
            case "Easy" -> Difficulty.EASY;
            case "Normal" -> Difficulty.NORMAL;
            case "Hard" -> Difficulty.HARD;
            default -> original;
        };
    }

    public static GameType modifyPlayerGameMode(AbstractClientPlayer player, GameType original) {
        if (!active || player != mc.player)
            return original;

        GameType spoof = spoofedGameType();
        return spoof != null ? spoof : original;
    }

    public static Pose modifyDesiredPose(Player player, Pose original) {
        if (!active || player != mc.player)
            return original;

        return switch (forcedPose.get()) {
            case "Standing" -> Pose.STANDING;
            case "Crouching" -> Pose.CROUCHING;
            case "Swimming" -> Pose.SWIMMING;
            case "Gliding" -> Pose.FALL_FLYING;
            case "Spin Attack" -> Pose.SPIN_ATTACK;
            case "Sleeping" -> Pose.SLEEPING;
            default -> original;
        };
    }

    public static boolean shouldHideEntity(Entity entity) {
        if (!active || entity == null || entity == mc.player)
            return false;

        if (entity instanceof ItemEntity)
            return hideItems.get();
        if (entity instanceof ExperienceOrb)
            return hideExperienceOrbs.get();
        if (entity instanceof ArmorStand)
            return hideArmorStands.get();
        if (entity instanceof HangingEntity)
            return hideDecorations.get();
        if (entity instanceof Projectile)
            return hideProjectiles.get();
        if (entity instanceof FallingBlockEntity)
            return hideFallingBlocks.get();
        if (entity instanceof PrimedTnt)
            return hideTnt.get();
        if (entity instanceof EndCrystal)
            return hideEndCrystals.get();
        if (entity instanceof AreaEffectCloud)
            return hideAreaClouds.get();
        if (entity instanceof VehicleEntity)
            return hideVehicles.get();
        if (entity instanceof Display)
            return hideDisplays.get();
        if (entity instanceof LightningBolt)
            return hideLightning.get();

        if (entity instanceof LivingEntity living) {
            if (hideDeadBodies.get() && living.isDeadOrDying())
                return true;
            if (living instanceof Player)
                return hideOtherPlayers.get();
            if (living instanceof Enemy)
                return hideMonsters.get();
            return living instanceof Mob && hidePassiveMobs.get();
        }

        return false;
    }

    public static boolean modifyGlowing(Entity entity, boolean original) {
        if (original || !active || entity == mc.player)
            return original;

        String mode = glowMode.get();
        if (mode.equals("Off") || !entity.level().isClientSide())
            return original;

        return switch (mode) {
            case "Players" -> entity instanceof Player;
            case "Mobs" -> entity instanceof Mob;
            case "Living" -> entity instanceof LivingEntity && !(entity instanceof ArmorStand);
            case "All" -> true;
            default -> original;
        };
    }

    private static boolean onPage(String name) {
        return page.get().equals(name);
    }

    private static boolean timeIs(String mode) {
        return timeMode.get().equals(mode);
    }

    private static boolean weatherIs(String mode) {
        return weatherMode.get().equals(mode);
    }

    private static boolean borderIs(String mode) {
        return borderMode.get().equals(mode);
    }

    private static boolean fakeLightningEnabled() {
        return fakeLightning.get();
    }

    private static boolean freezeWorldEnabled() {
        return freezeWorld.get();
    }

    private static boolean customTickRateEnabled() {
        return customTickRate.get();
    }

    private static boolean customFlySpeedEnabled() {
        return customFlySpeed.get();
    }

    private static boolean fakeHealthEnabled() {
        return fakeHealth.get();
    }

    private static boolean fakeAbsorptionEnabled() {
        return fakeAbsorption.get();
    }

    private static boolean fakeHungerEnabled() {
        return fakeHunger.get();
    }

    private static boolean fakeExperienceEnabled() {
        return fakeExperience.get();
    }

    private static boolean fakeAirEnabled() {
        return fakeAir.get();
    }

    private static boolean fakeScoreEnabled() {
        return fakeScore.get();
    }

    private static boolean fakeFreezingEnabled() {
        return fakeFreezing.get();
    }

    private static void syncOwners() {
        ClientLevel level = mc.level;
        if (level != trackedLevel) {
            trackedLevel = level;
            ghostBlocks.clear();
            resetTimeAnchors();
            borderAnchor = null;
            compassAnchor = null;
            forceGhostScan = true;
        }

        LocalPlayer player = mc.player;
        if (player != trackedPlayer) {
            trackedPlayer = player;
            appliedEffects.clear();
            stashedEffects.clear();
            abilitiesDirty = false;
            abilitiesPacketPending = false;
            forcedAbilities = 0;
            serverAbilities = null;
            lastPacketAbilities = null;
        }
    }

    private static boolean overridesState(Packet<?> packet, ClientLevel level, LocalPlayer player) {
        if (packet instanceof ClientboundSetEntityDataPacket dataPacket)
            return dataPacket.id() == player.getId();
        if (packet instanceof ClientboundUpdateAttributesPacket attributesPacket)
            return attributesPacket.getEntityId() == player.getId();
        if (packet instanceof ClientboundUpdateMobEffectPacket effectPacket)
            return effectPacket.getEntityId() == player.getId();
        if (packet instanceof ClientboundRemoveMobEffectPacket removePacket)
            return removePacket.entityId() == player.getId();
        if (packet instanceof ClientboundEntityEventPacket eventPacket)
            return eventPacket.getEntity(level) == player;
        return OVERRIDDEN_BY_PACKETS.contains(packet.getClass());
    }

    private static void applyOverrides(ClientLevel level, LocalPlayer player, MultiPlayerGameMode gameMode) {
        tickWorld(level, player);
        tickGame(player, gameMode);
        tickAttributes(player);
        tickEffects(player);
        tickStats(player);
    }

    private static void resetTimeAnchors() {
        timeAnchorMode = null;
        frozenClockSet = false;
        frozenClock = 0L;
        cycleClock = Double.NaN;
    }

    private static void tickTime() {
        if (timeIs("Cycle") && !Double.isNaN(cycleClock))
            cycleClock += cycleSpeed.get();
    }

    private static void tickFrozenStep(ClientLevel level) {
        int interval = stepInterval.get();
        TickRateManager tickRateManager = level.tickRateManager();
        if (freezeWorld.get() && interval > 0 && clientTicks % interval == 0 && tickRateManager.frozenTicksToRun() <= 0)
            tickRateManager.setFrozenTicksToRun(1);
    }

    private static void tickWorld(ClientLevel level, LocalPlayer player) {
        TickRateManager tickRateManager = level.tickRateManager();
        tickRateTracked.sync(tickRateManager, customTickRate.get(), tickRate.get());
        frozenTracked.sync(tickRateManager, freezeWorld.get(), true);

        WorldBorder border = level.getWorldBorder();
        boolean remove = borderIs("Remove");
        boolean custom = borderIs("Custom");
        borderSizeTracked.sync(border, remove || custom, remove ? WorldBorder.MAX_SIZE : (double) borderSize.get());

        BorderCenter center = remove ? new BorderCenter(0.0, 0.0) : custom ? customBorderCenter(player) : null;
        if (!custom || !borderCenter.get().equals("Anchor"))
            borderAnchor = null;
        borderCenterTracked.sync(border, center != null, center);

        boolean noWarning = noBorderWarning.get();
        borderWarningBlocksTracked.sync(border, noWarning, 0);
        borderWarningTimeTracked.sync(border, noWarning, 0);

        LevelData.RespawnData spawn = compassSpawn(level, player);
        spawnTracked.sync(level, spawn != null, spawn);
    }

    private static BorderCenter customBorderCenter(LocalPlayer player) {
        return switch (borderCenter.get()) {
            case "Origin" -> new BorderCenter(0.0, 0.0);
            case "Anchor" -> {
                if (borderAnchor == null)
                    borderAnchor = new BorderCenter(player.getX(), player.getZ());
                yield borderAnchor;
            }
            case "Follow" -> new BorderCenter(player.getX(), player.getZ());
            default -> null;
        };
    }

    private static LevelData.RespawnData compassSpawn(ClientLevel level, LocalPlayer player) {
        String mode = compassTarget.get();
        if (!mode.equals("Anchor"))
            compassAnchor = null;

        return switch (mode) {
            case "Origin" -> LevelData.RespawnData.of(level.dimension(), BlockPos.ZERO, 0f, 0f);
            case "Anchor" -> {
                if (compassAnchor == null)
                    compassAnchor = LevelData.RespawnData.of(level.dimension(), player.blockPosition(), player.getYRot(), 0f);
                yield compassAnchor;
            }
            default -> null;
        };
    }

    private static GameType spoofedGameType() {
        return switch (gameModeSpoof.get()) {
            case "Survival" -> GameType.SURVIVAL;
            case "Creative" -> GameType.CREATIVE;
            case "Adventure" -> GameType.ADVENTURE;
            case "Spectator" -> GameType.SPECTATOR;
            default -> null;
        };
    }

    private static PermissionSet spoofedPermissions() {
        return switch (permissionSpoof.get()) {
            case "None" -> PermissionSet.NO_PERMISSIONS;
            case "Moderator" -> LevelBasedPermissionSet.MODERATOR;
            case "Gamemaster" -> LevelBasedPermissionSet.GAMEMASTER;
            case "Admin" -> LevelBasedPermissionSet.ADMIN;
            case "Owner" -> LevelBasedPermissionSet.OWNER;
            default -> null;
        };
    }

    private static int abilityOverrideMask() {
        int mask = 0;
        if (allowFlight.get())
            mask |= ABILITY_MAYFLY;
        if (forceFlying.get())
            mask |= ABILITY_FLYING;
        if (customFlySpeed.get())
            mask |= ABILITY_FLY_SPEED;
        if (instabuild.get())
            mask |= ABILITY_INSTABUILD;
        if (invulnerable.get())
            mask |= ABILITY_INVULNERABLE;
        if (!buildPermission.get().equals(SERVER))
            mask |= ABILITY_MAY_BUILD;
        return mask;
    }

    private static void tickGame(LocalPlayer player, MultiPlayerGameMode gameMode) {
        GameType spoof = spoofedGameType();
        int forced = abilityOverrideMask();
        Abilities abilities = player.getAbilities();

        if (!abilitiesDirty && (spoof != null || forced != 0)) {
            serverAbilities = captureAbilities(abilities, gameMode);
            abilitiesDirty = true;
        }

        gameModeTracked.sync(gameMode, spoof != null, spoof);
        if (spoof != null && abilitiesPacketPending)
            spoof.updatePlayerAbilities(abilities);
        abilitiesPacketPending = false;

        applyAbilityOverrides(abilities, spoof, gameMode, forced);

        if (abilitiesDirty && spoof == null && forced == 0)
            restoreAbilities(abilities, gameMode);

        PermissionSet permissions = spoofedPermissions();
        permissionTracked.sync(player, permissions != null, permissions);
        reducedDebugTracked.sync(player, fullDebugInfo.get(), false);
        deathScreenTracked.sync(player, instantRespawn.get(), false);
    }

    private static AbilitySnapshot captureAbilities(Abilities abilities, MultiPlayerGameMode gameMode) {
        if (!gameModeTracked.isActiveFor(gameMode))
            return AbilitySnapshot.of(abilities);
        if (lastPacketAbilities != null)
            return lastPacketAbilities;

        Abilities real = new Abilities();
        real.setFlyingSpeed(abilities.getFlyingSpeed());
        real.setWalkingSpeed(abilities.getWalkingSpeed());
        gameModeTracked.real().updatePlayerAbilities(real);
        return AbilitySnapshot.of(real);
    }

    private static void applyAbilityOverrides(Abilities abilities, GameType spoof, MultiPlayerGameMode gameMode, int forced) {
        if (allowFlight.get())
            abilities.mayfly = true;
        if (forceFlying.get())
            abilities.flying = true;
        if (customFlySpeed.get())
            abilities.setFlyingSpeed(flySpeed.get());
        if (instabuild.get())
            abilities.instabuild = true;
        if (invulnerable.get())
            abilities.invulnerable = true;
        switch (buildPermission.get()) {
            case "Allow" -> abilities.mayBuild = true;
            case "Deny" -> abilities.mayBuild = false;
            default -> {
            }
        }

        int released = forcedAbilities & ~forced;
        forcedAbilities = forced;
        if (released == 0)
            return;

        Abilities base = baseAbilities(spoof, gameMode);
        if ((released & ABILITY_MAYFLY) != 0)
            abilities.mayfly = base.mayfly;
        if ((released & ABILITY_FLY_SPEED) != 0)
            abilities.setFlyingSpeed(base.getFlyingSpeed());
        if ((released & ABILITY_INSTABUILD) != 0)
            abilities.instabuild = base.instabuild;
        if ((released & ABILITY_INVULNERABLE) != 0)
            abilities.invulnerable = base.invulnerable;
        if ((released & ABILITY_MAY_BUILD) != 0)
            abilities.mayBuild = base.mayBuild;
        if ((released & (ABILITY_MAYFLY | ABILITY_FLYING)) != 0 && !abilities.mayfly)
            abilities.flying = false;
    }

    private static Abilities baseAbilities(GameType spoof, MultiPlayerGameMode gameMode) {
        Abilities base = new Abilities();
        if (serverAbilities != null)
            serverAbilities.apply(base);
        if (spoof != null)
            spoof.updatePlayerAbilities(base);
        else
            base.mayBuild = !gameMode.getPlayerMode().isBlockPlacingRestricted();
        return base;
    }

    private static void restoreAbilities(Abilities abilities, MultiPlayerGameMode gameMode) {
        if (serverAbilities != null)
            serverAbilities.apply(abilities);
        abilities.mayBuild = !gameMode.getPlayerMode().isBlockPlacingRestricted();
        abilitiesDirty = false;
        forcedAbilities = 0;
        serverAbilities = null;
    }

    private static void tickAttributes(LocalPlayer player) {
        for (AttributeTweak tweak : ATTRIBUTE_TWEAKS) {
            AttributeInstance instance = player.getAttribute(tweak.attribute());
            if (instance == null)
                continue;

            double amount = tweak.amount();
            if (Math.abs(amount) < NEUTRAL_EPSILON) {
                if (instance.getModifier(tweak.id()) != null)
                    instance.removeModifier(tweak.id());
                continue;
            }

            ensureModifier(instance, new AttributeModifier(tweak.id(), amount, tweak.operation()));
        }
    }

    private static void ensureModifier(AttributeInstance instance, AttributeModifier modifier) {
        AttributeModifier existing = instance.getModifier(modifier.id());
        if (existing == null || existing.amount() != modifier.amount() || existing.operation() != modifier.operation())
            instance.addOrUpdateTransientModifier(modifier);
    }

    private static void clearAttributes(LocalPlayer player) {
        for (AttributeTweak tweak : ATTRIBUTE_TWEAKS) {
            AttributeInstance instance = player.getAttribute(tweak.attribute());
            if (instance != null)
                instance.removeModifier(tweak.id());
        }

        AttributeInstance maxAbsorption = player.getAttribute(Attributes.MAX_ABSORPTION);
        if (maxAbsorption != null)
            maxAbsorption.removeModifier(FAKE_ABSORPTION_ID);
    }

    private static void ensureEffectModifiers(LocalPlayer player, Holder<MobEffect> effect, int amplifier) {
        AttributeMap attributes = player.getAttributes();
        effect.value().createModifiers(amplifier, (attribute, modifier) -> {
            AttributeInstance instance = attributes.getInstance(attribute);
            if (instance != null)
                ensureModifier(instance, modifier);
        });
    }

    private static void stripEffectModifiers(LocalPlayer player, Holder<MobEffect> effect) {
        effect.value().removeAttributeModifiers(player.getAttributes());
    }

    private static void tickEffects(LocalPlayer player) {
        boolean showIcons = showEffectIcons.get();
        for (EffectOverride override : EFFECT_OVERRIDES) {
            Holder<MobEffect> effect = override.effect();
            int amplifier = override.amplifier().getAsInt();
            MobEffectInstance ours = appliedEffects.get(effect);
            MobEffectInstance current = player.getEffect(effect);

            if (amplifier < 0) {
                if (ours != null) {
                    if (current == ours) {
                        player.removeEffectNoUpdate(effect);
                        stripEffectModifiers(player, effect);
                    }
                    appliedEffects.remove(effect);
                }
                continue;
            }

            if (current != null && current == ours && ours.getAmplifier() == amplifier && ours.showIcon() == showIcons) {
                ensureEffectModifiers(player, effect, amplifier);
                continue;
            }

            if (current != null && current != ours)
                stashedEffects.put(effect, new StashedEffect(current, clientTicks));

            MobEffectInstance created = new MobEffectInstance(effect, MobEffectInstance.INFINITE_DURATION, amplifier, false, false, showIcons);
            player.forceAddEffect(created, null);
            appliedEffects.put(effect, created);
            ensureEffectModifiers(player, effect, amplifier);
        }

        if (stripHarmful.get()) {
            for (MobEffectInstance instance : new ArrayList<>(player.getActiveEffects())) {
                Holder<MobEffect> effect = instance.getEffect();
                if (appliedEffects.get(effect) == instance || !isHarmful(effect))
                    continue;

                stashedEffects.put(effect, new StashedEffect(instance, clientTicks));
                player.removeEffectNoUpdate(effect);
            }

            for (Holder<MobEffect> effect : stashedEffects.keySet()) {
                if (isHarmful(effect) && !appliedEffects.containsKey(effect))
                    stripEffectModifiers(player, effect);
            }
        }

        restoreStashedEffects(player, false);
    }

    private static boolean isHarmful(Holder<MobEffect> effect) {
        return effect.value().getCategory() == MobEffectCategory.HARMFUL;
    }

    private static void restoreStashedEffects(LocalPlayer player, boolean all) {
        Iterator<Map.Entry<Holder<MobEffect>, StashedEffect>> iterator = stashedEffects.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Holder<MobEffect>, StashedEffect> entry = iterator.next();
            Holder<MobEffect> effect = entry.getKey();
            if (!all && (appliedEffects.containsKey(effect) || (stripHarmful.get() && isHarmful(effect))))
                continue;

            iterator.remove();
            if (player.hasEffect(effect))
                continue;

            MobEffectInstance instance = entry.getValue().instance();
            int duration;
            if (instance.isInfiniteDuration()) {
                duration = MobEffectInstance.INFINITE_DURATION;
            } else {
                duration = instance.getDuration() - (int) (clientTicks - entry.getValue().stashedAt());
                if (duration <= 0)
                    continue;
            }

            player.forceAddEffect(new MobEffectInstance(effect, duration, instance.getAmplifier(), instance.isAmbient(), instance.isVisible(), instance.showIcon()), null);
            ensureEffectModifiers(player, effect, instance.getAmplifier());
        }
    }

    private static void clearEffects(LocalPlayer player) {
        for (Map.Entry<Holder<MobEffect>, MobEffectInstance> entry : appliedEffects.entrySet()) {
            if (player.getEffect(entry.getKey()) == entry.getValue()) {
                player.removeEffectNoUpdate(entry.getKey());
                stripEffectModifiers(player, entry.getKey());
            }
        }
        appliedEffects.clear();
        restoreStashedEffects(player, true);
    }

    private static void tickStats(LocalPlayer player) {
        healthTracked.sync(player, fakeHealth.get() && player.getHealth() > 0f, healthValue.get());

        boolean absorption = fakeAbsorption.get();
        AttributeInstance maxAbsorption = player.getAttribute(Attributes.MAX_ABSORPTION);
        if (absorption && maxAbsorption != null)
            ensureModifier(maxAbsorption, new AttributeModifier(FAKE_ABSORPTION_ID, absorptionValue.get(), AttributeModifier.Operation.ADD_VALUE));
        absorptionTracked.sync(player, absorption, absorptionValue.get());
        if (!absorption && maxAbsorption != null && maxAbsorption.getModifier(FAKE_ABSORPTION_ID) != null)
            maxAbsorption.removeModifier(FAKE_ABSORPTION_ID);

        foodTracked.sync(player, fakeHunger.get(), foodLevel.get());
        saturationTracked.sync(player, fakeHunger.get(), saturationLevel.get());
        experienceLevelTracked.sync(player, fakeExperience.get(), experienceLevel.get());
        experienceProgressTracked.sync(player, fakeExperience.get(), experienceProgress.get());
        airTracked.sync(player, fakeAir.get(), airSupply.get());
        scoreTracked.sync(player, fakeScore.get(), scoreValue.get());
        frozenTicksTracked.sync(player, fakeFreezing.get(), frozenTicks.get());
    }

    private static void tickLightning(ClientLevel level, LocalPlayer player) {
        if (!fakeLightning.get() || clientTicks % Math.max(1, lightningInterval.get()) != 0)
            return;

        ThreadLocalRandom random = ThreadLocalRandom.current();
        double angle = random.nextDouble() * Math.PI * 2.0;
        double distance = random.nextDouble() * lightningRadius.get();
        int x = (int) Math.floor(player.getX() + Math.cos(angle) * distance);
        int z = (int) Math.floor(player.getZ() + Math.sin(angle) * distance);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);

        LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
        if (bolt == null)
            return;

        bolt.setId(fakeEntityId--);
        bolt.setVisualOnly(true);
        bolt.setPos(x + 0.5, y, z + 0.5);
        level.addEntity(bolt);
    }

    private static boolean anyGhostFilter() {
        return removeWater.get() || removeLava.get() || removePlants.get() || removeOceanPlants.get() || removeLeaves.get()
                || removeSnow.get() || removeIce.get() || removeGlass.get() || removeCarpets.get() || removeClimbables.get()
                || removeCobwebs.get() || removeFire.get();
    }

    private static boolean matchesFluidFilter(BlockState state) {
        if (removeWater.get() && (state.is(Blocks.WATER) || state.is(Blocks.BUBBLE_COLUMN)))
            return true;
        return removeLava.get() && state.is(Blocks.LAVA);
    }

    private static boolean matchesGhostFilter(BlockState state) {
        if (matchesFluidFilter(state))
            return true;
        if (removePlants.get() && isPlant(state))
            return true;
        if (removeOceanPlants.get() && isOceanPlant(state))
            return true;
        if (removeLeaves.get() && state.is(BlockTags.LEAVES))
            return true;
        if (removeSnow.get() && (state.is(Blocks.SNOW) || state.is(Blocks.POWDER_SNOW)))
            return true;
        if (removeIce.get() && state.is(BlockTags.ICE))
            return true;
        if (removeGlass.get() && isGlass(state))
            return true;
        if (removeCarpets.get() && (state.is(BlockTags.WOOL_CARPETS) || state.is(Blocks.MOSS_CARPET) || state.is(Blocks.PALE_MOSS_CARPET)))
            return true;
        if (removeClimbables.get() && state.is(BlockTags.CLIMBABLE))
            return true;
        if (removeCobwebs.get() && state.is(Blocks.COBWEB))
            return true;
        return removeFire.get() && state.is(BlockTags.FIRE);
    }

    private static boolean isPlant(BlockState state) {
        if (!state.getFluidState().isEmpty() || state.is(BlockTags.LEAVES))
            return false;
        if (state.is(BlockTags.FLOWERS) || state.is(BlockTags.SAPLINGS) || state.is(BlockTags.CROPS))
            return true;
        return state.is(BlockTags.REPLACEABLE) && !state.is(Blocks.SNOW) && !state.is(BlockTags.FIRE)
                && !state.is(Blocks.LIGHT) && !state.is(Blocks.STRUCTURE_VOID);
    }

    private static boolean isOceanPlant(BlockState state) {
        return state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT) || state.is(Blocks.SEAGRASS)
                || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.SEA_PICKLE);
    }

    private static boolean isGlass(BlockState state) {
        if (state.is(BlockTags.IMPERMEABLE))
            return true;
        return glassBlocks.computeIfAbsent(state.getBlock(), block -> BuiltInRegistries.BLOCK.getKey(block).getPath().contains("glass"));
    }

    private static BlockState ghostReplacement(BlockState original) {
        return switch (ghostReplacement.get()) {
            case "Glass" -> Blocks.GLASS.defaultBlockState();
            case "Barrier" -> Blocks.BARRIER.defaultBlockState();
            default -> {
                FluidState fluid = original.getFluidState();
                if (!fluid.isEmpty() && !matchesFluidFilter(original))
                    yield fluid.createLegacyBlock();
                yield Blocks.AIR.defaultBlockState();
            }
        };
    }

    private static boolean withinGhostRange(BlockPos pos, BlockPos center, int radius, int height) {
        return Math.abs(pos.getX() - center.getX()) <= radius
                && Math.abs(pos.getZ() - center.getZ()) <= radius
                && Math.abs(pos.getY() - center.getY()) <= height;
    }

    private static boolean ghost(ClientLevel level, BlockPos pos, BlockState original) {
        BlockState replacement = ghostReplacement(original);
        if (replacement == original)
            return false;

        ghostBlocks.put(pos, new GhostBlock(original, replacement));
        level.setBlock(pos, replacement, GHOST_FLAGS);
        return true;
    }

    private static void tickGhostBlocks(ClientLevel level, LocalPlayer player) {
        if (!anyGhostFilter()) {
            restoreGhostBlocks(level);
            return;
        }

        if (!forceGhostScan && clientTicks % Math.max(1, scanInterval.get()) != 0)
            return;
        forceGhostScan = false;

        BlockPos center = player.blockPosition();
        int radius = blockRadius.get();
        int height = blockHeight.get();

        Iterator<Map.Entry<BlockPos, GhostBlock>> iterator = ghostBlocks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, GhostBlock> entry = iterator.next();
            BlockPos pos = entry.getKey();
            GhostBlock ghost = entry.getValue();
            if (level.getBlockState(pos) != ghost.placed()) {
                iterator.remove();
                continue;
            }

            if (!matchesGhostFilter(ghost.original()) || !withinGhostRange(pos, center, radius, height)
                    || ghostReplacement(ghost.original()) != ghost.placed()) {
                if (level.isLoaded(pos))
                    level.setBlock(pos, ghost.original(), GHOST_FLAGS);
                iterator.remove();
            }
        }

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minY = Math.max(level.getMinY(), center.getY() - height);
        int maxY = Math.min(level.getMaxY(), center.getY() + height);
        int changes = 0;

        for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
            for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir() || ghostBlocks.containsKey(cursor) || !matchesGhostFilter(state))
                        continue;
                    if (ghostBlocks.size() >= MAX_GHOST_BLOCKS)
                        return;
                    if (ghost(level, cursor.immutable(), state) && ++changes >= MAX_GHOST_CHANGES)
                        return;
                }
            }
        }
    }

    private static void refreshGhostsFromPacket(ClientLevel level, LocalPlayer player, Packet<?> packet) {
        if (packet instanceof ClientboundBlockUpdatePacket blockPacket) {
            refreshGhostBlock(level, player, blockPacket.getPos());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket sectionPacket) {
            sectionPacket.runUpdates((pos, state) -> refreshGhostBlock(level, player, pos.immutable()));
        } else if (packet instanceof ClientboundLevelChunkWithLightPacket chunkPacket) {
            forgetGhostChunk(chunkPacket.x(), chunkPacket.z());
            forceGhostScan = true;
        } else if (packet instanceof ClientboundForgetLevelChunkPacket forgetPacket) {
            forgetGhostChunk(forgetPacket.pos().x(), forgetPacket.pos().z());
        }
    }

    private static void refreshGhostBlock(ClientLevel level, LocalPlayer player, BlockPos pos) {
        ghostBlocks.remove(pos);
        if (!anyGhostFilter() || ghostBlocks.size() >= MAX_GHOST_BLOCKS
                || !withinGhostRange(pos, player.blockPosition(), blockRadius.get(), blockHeight.get()))
            return;

        BlockState state = level.getBlockState(pos);
        if (!state.isAir() && matchesGhostFilter(state))
            ghost(level, pos, state);
    }

    private static void restoreGhostBlocks(ClientLevel level) {
        if (ghostBlocks.isEmpty())
            return;

        if (level != null && level == trackedLevel) {
            for (Map.Entry<BlockPos, GhostBlock> entry : ghostBlocks.entrySet()) {
                BlockPos pos = entry.getKey();
                GhostBlock ghost = entry.getValue();
                if (level.isLoaded(pos) && level.getBlockState(pos) == ghost.placed())
                    level.setBlock(pos, ghost.original(), GHOST_FLAGS);
            }
        }
        ghostBlocks.clear();
    }

    private static void forgetGhostChunk(int chunkX, int chunkZ) {
        ghostBlocks.keySet().removeIf(pos -> (pos.getX() >> 4) == chunkX && (pos.getZ() >> 4) == chunkZ);
    }

    private static void restoreAll() {
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        MultiPlayerGameMode gameMode = mc.gameMode;
        boolean samePlayer = player != null && player == trackedPlayer;

        Object tickOwner = level != null ? level.tickRateManager() : null;
        tickRateTracked.release(tickOwner);
        frozenTracked.release(tickOwner);

        Object borderOwner = level != null ? level.getWorldBorder() : null;
        borderSizeTracked.release(borderOwner);
        borderCenterTracked.release(borderOwner);
        borderWarningBlocksTracked.release(borderOwner);
        borderWarningTimeTracked.release(borderOwner);
        spawnTracked.release(level);

        gameModeTracked.release(gameMode != null && player != null ? gameMode : null);

        for (Tracked<?> tracked : PLAYER_TRACKED)
            tracked.release(player);

        if (player != null) {
            if (samePlayer && abilitiesDirty && gameMode != null)
                restoreAbilities(player.getAbilities(), gameMode);
            clearAttributes(player);
            if (samePlayer)
                clearEffects(player);
        }

        restoreGhostBlocks(level);

        for (Tracked<?> tracked : LEVEL_TRACKED)
            tracked.forget();
        for (Tracked<?> tracked : PLAYER_TRACKED)
            tracked.forget();
        gameModeTracked.forget();

        appliedEffects.clear();
        stashedEffects.clear();
        abilitiesDirty = false;
        abilitiesPacketPending = false;
        forcedAbilities = 0;
        serverAbilities = null;
        lastPacketAbilities = null;
        borderAnchor = null;
        compassAnchor = null;
        forceGhostScan = false;
        resetTimeAnchors();
        trackedLevel = null;
        trackedPlayer = null;
    }

    private static int activeFeatureCount() {
        int count = Integer.bitCount(abilityOverrideMask());
        for (ListValue value : COUNTED_LISTS) {
            if (value.getCurrentIndex() != 0)
                count++;
        }
        for (BooleanValue value : COUNTED_TOGGLES) {
            if (value.get())
                count++;
        }
        for (AttributeTweak tweak : ATTRIBUTE_TWEAKS) {
            if (Math.abs(tweak.amount()) >= NEUTRAL_EPSILON)
                count++;
        }
        for (EffectOverride override : EFFECT_OVERRIDES) {
            if (override.amplifier().getAsInt() >= 0)
                count++;
        }
        return count;
    }

    private record BorderCenter(double x, double z) {
    }

    private record GhostBlock(BlockState original, BlockState placed) {
    }

    private record StashedEffect(MobEffectInstance instance, long stashedAt) {
    }

    private record EffectOverride(Holder<MobEffect> effect, IntSupplier amplifier) {
    }

    private record AttributeTweak(Identifier id, Holder<Attribute> attribute, AttributeModifier.Operation operation, FloatValue value) {
        private static AttributeTweak scale(String path, Holder<Attribute> attribute, FloatValue value) {
            return new AttributeTweak(Identifier.fromNamespaceAndPath("krs", "dev_features/" + path), attribute, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, value);
        }

        private static AttributeTweak bonus(String path, Holder<Attribute> attribute, FloatValue value) {
            return new AttributeTweak(Identifier.fromNamespaceAndPath("krs", "dev_features/" + path), attribute, AttributeModifier.Operation.ADD_VALUE, value);
        }

        private double amount() {
            return operation == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL ? value.get() - 1.0 : value.get();
        }
    }

    private record AbilitySnapshot(boolean invulnerable, boolean flying, boolean mayfly, boolean instabuild, float flyingSpeed, float walkingSpeed) {
        private static AbilitySnapshot of(Abilities abilities) {
            return new AbilitySnapshot(abilities.invulnerable, abilities.flying, abilities.mayfly, abilities.instabuild,
                    abilities.getFlyingSpeed(), abilities.getWalkingSpeed());
        }

        private static AbilitySnapshot of(ClientboundPlayerAbilitiesPacket packet) {
            return new AbilitySnapshot(packet.isInvulnerable(), packet.isFlying(), packet.canFly(), packet.canInstabuild(),
                    packet.getFlyingSpeed(), packet.getWalkingSpeed());
        }

        private void apply(Abilities abilities) {
            abilities.invulnerable = invulnerable;
            abilities.flying = flying;
            abilities.mayfly = mayfly;
            abilities.instabuild = instabuild;
            abilities.setFlyingSpeed(flyingSpeed);
            abilities.setWalkingSpeed(walkingSpeed);
        }
    }

    private static final class Tracked<T> {
        private final Supplier<T> getter;
        private final Consumer<T> setter;
        private Object owner;
        private boolean tracking;
        private T real;
        private T applied;

        private Tracked(Supplier<T> getter, Consumer<T> setter) {
            this.getter = getter;
            this.setter = setter;
        }

        private void sync(Object currentOwner, boolean enabled, T target) {
            if (currentOwner != owner) {
                owner = currentOwner;
                tracking = false;
            }
            if (currentOwner == null)
                return;
            if (!enabled || target == null) {
                restore();
                return;
            }

            T current = getter.get();
            if (!tracking) {
                real = current;
                tracking = true;
            } else if (!Objects.equals(current, applied)) {
                real = current;
            }

            if (!Objects.equals(current, target)) {
                setter.accept(target);
                current = getter.get();
            }
            applied = current;
        }

        private void release(Object currentOwner) {
            sync(currentOwner, false, null);
        }

        private void observe(Object currentOwner, T value) {
            if (tracking && owner == currentOwner)
                real = value;
        }

        private void restore() {
            if (!tracking)
                return;

            tracking = false;
            if (Objects.equals(getter.get(), applied))
                setter.accept(real);
        }

        private boolean isActiveFor(Object currentOwner) {
            return tracking && owner == currentOwner;
        }

        private T real() {
            return real;
        }

        private void forget() {
            owner = null;
            tracking = false;
            real = null;
            applied = null;
        }
    }
}
