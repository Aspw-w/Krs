package com.instrumentalist.krs.utils.command;

import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public final class ChatCommandTree {
    private static final Command<SuggestionContext> NOOP = context -> Command.SINGLE_SUCCESS;
    private static final int MAX_SCANCODE = 512;
    private static CommandDispatcher<SuggestionContext> dispatcher;
    private static SuggestionBox suggestionBox;
    private static List<String> keyNames;

    private static final SuggestionProvider<SuggestionContext> TOGGLE_MODULES =
            (context, builder) -> SuggestionContext.suggest(moduleNames(ModuleManager.modules.stream().filter(module -> !module.isLocked()).toList()), builder);
    private static final SuggestionProvider<SuggestionContext> ALL_MODULES =
            (context, builder) -> SuggestionContext.suggest(moduleNames(ModuleManager.allModules.stream().filter(Module::isBindable).toList()), builder);
    private static final SuggestionProvider<SuggestionContext> KEYS =
            (context, builder) -> SuggestionContext.suggest(keyNames(), builder);
    private static final SuggestionProvider<SuggestionContext> TP_TARGETS =
            (context, builder) -> {
                List<String> targets = new ArrayList<>();
                BlockPos looking = lookingBlock();
                if (looking != null)
                    targets.add(looking.getX() + " " + looking.getY() + " " + looking.getZ());
                targets.add("~ ~ ~");
                targets.add("~");
                targets.addAll(playerNames());
                return SuggestionContext.suggest(targets, builder);
            };
    private static final SuggestionProvider<SuggestionContext> GOTO_TARGETS =
            (context, builder) -> {
                List<String> targets = new ArrayList<>();
                BlockPos stand = lookingStand();
                if (stand != null)
                    targets.add(stand.getX() + " " + stand.getY() + " " + stand.getZ());
                targets.add("~ ~ ~");
                targets.addAll(playerNames());
                return SuggestionContext.suggest(targets, builder);
            };
    private static final SuggestionProvider<SuggestionContext> GOTO_Y =
            (context, builder) -> {
                List<String> values = new ArrayList<>();
                BlockPos stand = lookingStand();
                if (stand != null)
                    values.add(stand.getY() + " " + stand.getZ());
                values.add("~ ~");
                values.add("~");
                return SuggestionContext.suggest(values, builder);
            };
    private static final SuggestionProvider<SuggestionContext> GOTO_Z =
            (context, builder) -> {
                List<String> values = new ArrayList<>();
                BlockPos stand = lookingStand();
                if (stand != null)
                    values.add(String.valueOf(stand.getZ()));
                values.add("~");
                return SuggestionContext.suggest(values, builder);
            };
    private static final SuggestionProvider<SuggestionContext> GOTO_LEVEL =
            (context, builder) -> {
                List<String> values = new ArrayList<>();
                BlockPos stand = lookingStand();
                if (stand != null)
                    values.add(String.valueOf(stand.getY()));
                values.add("~");
                return SuggestionContext.suggest(values, builder);
            };
    private static final SuggestionProvider<SuggestionContext> PLAYERS =
            (context, builder) -> SuggestionContext.suggest(playerNames(), builder);
    private static final SuggestionProvider<SuggestionContext> TP_Y =
            (context, builder) -> {
                List<String> values = new ArrayList<>();
                BlockPos looking = lookingBlock();
                if (looking != null)
                    values.add(looking.getY() + " " + looking.getZ());
                values.add("~ ~");
                values.add("~");
                return SuggestionContext.suggest(values, builder);
            };
    private static final SuggestionProvider<SuggestionContext> TP_Z =
            (context, builder) -> {
                List<String> values = new ArrayList<>();
                BlockPos looking = lookingBlock();
                if (looking != null)
                    values.add(String.valueOf(looking.getZ()));
                values.add("~");
                return SuggestionContext.suggest(values, builder);
            };

    private ChatCommandTree() {
    }

    public static CommandDispatcher<SuggestionContext> dispatcher() {
        if (dispatcher == null)
            dispatcher = build();
        return dispatcher;
    }

    public static SuggestionBox suggestionBox() {
        if (suggestionBox == null)
            suggestionBox = new SuggestionBox(dispatcher());
        return suggestionBox;
    }

    private static CommandDispatcher<SuggestionContext> build() {
        CommandDispatcher<SuggestionContext> commands = new CommandDispatcher<>();

        for (String name : List.of("help", "commands", "binds", "ign", "name", "crash", "copynbt", "pl", "plugins", "transaction", "session"))
            commands.register(literal(name).executes(NOOP));

        commands.register(literal("say")
                .then(argument("message", StringArgumentType.greedyString()).executes(NOOP)));

        for (String name : List.of("t", "toggle"))
            commands.register(literal(name)
                    .then(argument("module", StringArgumentType.word()).suggests(TOGGLE_MODULES).executes(NOOP)));

        commands.register(literal("bind")
                .then(argument("module", StringArgumentType.word()).suggests(ALL_MODULES)
                        .then(argument("key", StringArgumentType.word()).suggests(KEYS).executes(NOOP))));

        commands.register(literal("tp")
                .then(argument("player|x", TokenArgument.token()).suggests(TP_TARGETS).executes(NOOP)
                        .then(argument("y", TokenArgument.token()).suggests(TP_Y)
                                .then(argument("z", TokenArgument.token()).suggests(TP_Z).executes(NOOP)))));

        commands.register(literal("goto").executes(NOOP)
                .then(literal("stop").executes(NOOP))
                .then(literal("status").executes(NOOP))
                .then(literal("follow")
                        .then(argument("player", TokenArgument.token()).suggests(PLAYERS).executes(NOOP)))
                .then(literal("y")
                        .then(argument("y", TokenArgument.token()).suggests(GOTO_LEVEL).executes(NOOP)))
                .then(argument("player|x", TokenArgument.token()).suggests(GOTO_TARGETS).executes(NOOP)
                        .then(argument("y|z", TokenArgument.token()).suggests(GOTO_Y).executes(NOOP)
                                .then(argument("z", TokenArgument.token()).suggests(GOTO_Z).executes(NOOP)))));

        commands.register(literal("vclip")
                .then(argument("height", DoubleArgumentType.doubleArg()).executes(NOOP)));

        commands.register(literal("notify")
                .then(argument("title", TokenArgument.token())
                        .then(argument("message", TokenArgument.token()).executes(NOOP))));

        commands.register(literal("server").executes(NOOP)
                .then(argument("address", StringArgumentType.greedyString()).executes(NOOP)));

        return commands;
    }

    private static LiteralArgumentBuilder<SuggestionContext> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static <T> RequiredArgumentBuilder<SuggestionContext, T> argument(String name, com.mojang.brigadier.arguments.ArgumentType<T> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    private static Collection<String> moduleNames(Collection<Module> modules) {
        List<String> names = new ArrayList<>(modules.size());
        for (Module module : modules)
            names.add(module.moduleName.replace(" ", ""));
        return names;
    }

    private static BlockPos lookingBlock() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK)
            return hit.getBlockPos();
        return null;
    }

    private static BlockPos lookingStand() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK)
            return null;

        BlockPos pos = hit.getBlockPos().relative(hit.getDirection());
        if (hit.getDirection() == Direction.UP)
            return pos;

        for (int i = 0; i < 4; i++) {
            BlockPos below = pos.below();
            if (!minecraft.level.getBlockState(below).getCollisionShape(minecraft.level, below).isEmpty())
                break;
            pos = below;
        }
        return pos;
    }

    private static Collection<String> playerNames() {
        Minecraft minecraft = Minecraft.getInstance();
        List<String> names = new ArrayList<>();
        if (minecraft.level == null)
            return names;

        for (Player player : minecraft.level.players()) {
            if (player != minecraft.player)
                names.add(player.getName().getString());
        }
        return names;
    }

    private static List<String> keyNames() {
        if (keyNames != null)
            return keyNames;

        LinkedHashSet<String> names = new LinkedHashSet<>();
        names.add("none");
        String prefix = "key.keyboard.";
        for (int scancode = 1; scancode < MAX_SCANCODE; scancode++) {
            String name = InputConstants.Type.KEYBOARD.getOrCreate(scancode).getName();
            if (!name.startsWith(prefix))
                continue;

            String shortName = name.substring(prefix.length()).toLowerCase(Locale.ROOT);
            if (shortName.length() > 1 && shortName.chars().allMatch(Character::isDigit))
                continue;
            names.add(shortName);
        }

        keyNames = List.copyOf(names);
        return keyNames;
    }
}
