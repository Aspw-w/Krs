package com.instrumentalist.krs.utils.navigation;

import com.instrumentalist.krs.Client;
import com.instrumentalist.krs.events.EventListener;
import com.instrumentalist.krs.events.features.CancelBlockBreakingEvent;
import com.instrumentalist.krs.events.features.HandleInputEvent;
import com.instrumentalist.krs.events.features.Render3DEvent;
import com.instrumentalist.krs.events.features.WorldEvent;
import com.instrumentalist.krs.events.features.WorldLeaveEvent;
import com.instrumentalist.krs.hacks.features.player.Freecam;
import com.instrumentalist.krs.utils.ChatUtil;
import com.instrumentalist.krs.utils.entity.PlayerUtil;
import com.instrumentalist.krs.utils.move.InputUtil;
import com.instrumentalist.krs.utils.render.BlockHighlight;
import com.instrumentalist.krs.utils.render.PathLines;
import com.instrumentalist.krs.utils.render.RenderColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class Navigator implements EventListener {
    private static final Navigator INSTANCE = new Navigator();
    private static final String USAGE = "Usage: goto <x> <y> <z> | goto <x> <z> | goto y <y> | goto <player> | goto follow <player> | goto stop";
    private static final long IDLE_BUDGET_NANOS = 15_000_000L;
    private static final long BUSY_BUDGET_NANOS = 4_000_000L;
    private static final int EXTEND_AT = 40;
    private static final int LOOKAHEAD = 4;
    private static final int HIGHLIGHT_LIMIT = 64;
    private static final int HIGHLIGHT_MOVES = 160;
    private static final float AIM_TOLERANCE = 2.0F;
    private static final int STALL_JUMP = 30;
    private static final int STALL_REPLAN = 70;
    private static final int IDLE_WORK_LIMIT = 80;
    private static final int WORK_LIMIT = 900;
    private static final int MAX_REPLANS = 10;
    private static final int MAX_EMPTY_SEARCHES = 3;
    private static final int RETRY_DELAY = 20;
    private static final int FOLLOW_RADIUS = 2;
    private static final int RETARGET_DISTANCE_SQR = 9;
    private static final int RETARGET_COOLDOWN = 10;
    private static final int INTERACT_COOLDOWN = 8;
    private static final int PLACE_COOLDOWN = 4;
    private static final int PLACE_LIMIT = 120;
    private static final int AVOID_LIMIT = 512;
    private static final int VACATE = -1;
    private static final int SIGHT = -2;
    private static final int JUMP_REPRESS = 8;
    private static final double TURN_RATE = 30.0D;
    private static final double MAX_TURN_SPEED = 1800.0D;
    private static final float WALK_PITCH = 12.0F;
    private static final Direction[] PLACE_ORDER = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP};
    private static final double[] FACE_OFFSETS = {0.0D, 1.0D, -1.0D};
    private static final double FACE_SPREAD = 0.35D;

    private enum SearchKind {
        FULL,
        EXTEND,
        SPLICE
    }

    private record Need(BlockPos pos, int mask, boolean work) {
    }

    private boolean active;
    private boolean controlling;
    private boolean registered;
    private NavGoal goal;
    private String label = "";
    private boolean follow;
    private UUID targetId;
    private BlockPos plannedTarget;
    private boolean lost;
    private boolean retarget;
    private int retargetCooldown;
    private List<NavMove> path;
    private int index;
    private boolean complete;
    private boolean extensionFailed;
    private NavSearch search;
    private SearchKind searchKind = SearchKind.FULL;
    private int searchAnchor;
    private int emptySearches;
    private int retryDelay;
    private int replans;
    private boolean walked;
    private double bestDistance;
    private int stallTicks;
    private int idleWorkTicks;
    private int workTicks;
    private int placeTicks;
    private BlockPos workPos;
    private int interactCooldown;
    private int placeCooldown;
    private String phase = "";
    private final BlockHighlight mineHighlight = new BlockHighlight(0.25F, RenderColors.BREAKER);
    private final BlockHighlight placeHighlight = new BlockHighlight(0.25F, RenderColors.SCAFFOLD);
    private boolean aimSettled;
    private boolean internalStop;
    private boolean hasAim;
    private float aimYaw;
    private float aimPitch;
    private long lastFrameNanos;
    private int framesSinceTick;
    private int renderTicks;
    private int ticks;
    private int lastJumpPress = -100;
    private NavMove warnedDrop;
    private final LongOpenHashSet avoided = new LongOpenHashSet();
    private boolean jumpHeld;
    private boolean breaking;
    private NavWorld live;
    private boolean forward;
    private boolean backward;
    private boolean left;
    private boolean right;
    private boolean jump;
    private boolean sneak;
    private boolean sprint;

    private Navigator() {
    }

    public static String command(String arguments) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        MultiPlayerGameMode gameMode = mc.gameMode;
        if (player == null || level == null || gameMode == null)
            return "player is null";

        String trimmed = arguments == null ? "" : arguments.trim();
        if (trimmed.isEmpty())
            return INSTANCE.active ? INSTANCE.status() : USAGE;

        String[] parts = trimmed.split("\\s+");
        String first = parts[0].toLowerCase(Locale.ROOT);
        if (parts.length == 1 && (first.equals("stop") || first.equals("cancel"))) {
            if (!INSTANCE.active)
                return "Goto is not running";
            INSTANCE.halt(null);
            return "Goto stopped";
        }

        if (parts.length == 1 && first.equals("status"))
            return INSTANCE.active ? INSTANCE.status() : "Goto is not running";

        if (first.equals("follow")) {
            if (parts.length != 2)
                return USAGE;

            Player target = findPlayer(level, player, parts[1]);
            if (target == null)
                return "Player " + parts[1] + " was not found nearby";

            INSTANCE.begin(near(target), target.getName().getString(), target, true);
            return "Following " + INSTANCE.label;
        }

        Vec3 origin = Freecam.commandOrigin(player.position());
        try {
            if (first.equals("y") && parts.length == 2) {
                int y = coordinate(parts[1], origin.y);
                String error = checkY(level, y);
                if (error != null)
                    return error;

                INSTANCE.begin(new NavGoal.Level(y), "Y " + y, null, false);
                return "Going to Y " + y + distanceText(player, INSTANCE.goal);
            }

            if (parts.length == 3) {
                int x = coordinate(parts[0], origin.x);
                int y = coordinate(parts[1], origin.y);
                int z = coordinate(parts[2], origin.z);
                String error = checkY(level, y);
                if (error != null)
                    return error;

                int standY = standY(player, level, gameMode, x, y, z);
                INSTANCE.begin(new NavGoal.Block(x, standY, z), x + " " + standY + " " + z, null, false);
                String note = standY != y ? " (on top of the block at " + x + " " + y + " " + z + ")" : "";
                return "Going to " + INSTANCE.label + note + distanceText(player, INSTANCE.goal);
            }

            if (parts.length == 2) {
                int x = coordinate(parts[0], origin.x);
                int z = coordinate(parts[1], origin.z);
                INSTANCE.begin(new NavGoal.Column(x, z), x + " " + z, null, false);
                return "Going to " + INSTANCE.label + distanceText(player, INSTANCE.goal);
            }
        } catch (NumberFormatException ignored) {
            return USAGE;
        }

        if (parts.length != 1)
            return USAGE;

        Player target = findPlayer(level, player, parts[0]);
        if (target == null)
            return "Player " + parts[0] + " was not found nearby";

        INSTANCE.begin(near(target), target.getName().getString(), target, false);
        return "Going to " + INSTANCE.label + distanceText(player, INSTANCE.goal);
    }

    public static boolean suppressManualMining() {
        return INSTANCE.active && INSTANCE.controlling;
    }

    public static boolean isControlling() {
        return INSTANCE.active && INSTANCE.controlling;
    }

    public static boolean applyInput(ClientInput input) {
        Navigator navigator = INSTANCE;
        if (!navigator.active || !navigator.controlling || input == null)
            return false;

        InputUtil.applyInput(input, new Input(navigator.forward, navigator.backward, navigator.left, navigator.right, navigator.jump, navigator.sneak, navigator.sprint));
        return true;
    }

    private static int coordinate(String token, double origin) {
        String value = token.toLowerCase(Locale.ROOT);
        if (!value.startsWith("~"))
            return Mth.floor(Double.parseDouble(value));

        String offset = value.substring(1);
        return Mth.floor(origin + (offset.isEmpty() ? 0.0D : Double.parseDouble(offset)));
    }

    private static String checkY(ClientLevel level, int y) {
        int min = level.getMinY();
        int max = level.getMinY() + level.getHeight() - 1;
        return y < min || y > max ? "Y must be between " + min + " and " + max : null;
    }

    private static String distanceText(LocalPlayer player, NavGoal goal) {
        return " (" + Math.round(goal.distance(player.getX(), player.getY(), player.getZ())) + " blocks)";
    }

    private static int standY(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, int x, int y, int z) {
        if (!level.hasChunk(x >> 4, z >> 4))
            return y;

        NavWorld world = NavWorld.live(player, level, gameMode);
        NavBlock target = world.block(x, y, z);
        if (target == NavBlock.UNLOADED || target.lowFloor || (target.mask & NavBlock.CENTER) == 0)
            return y;

        NavBlock above = world.block(x, y + 1, z);
        return target.floor && above != NavBlock.UNLOADED && (above.mask & NavBlock.CENTER) == 0 ? y + 1 : y;
    }

    private static Player findPlayer(ClientLevel level, LocalPlayer self, String name) {
        Player prefix = null;
        int matches = 0;
        String lower = name.toLowerCase(Locale.ROOT);
        for (Player other : level.players()) {
            if (other == self)
                continue;

            String otherName = other.getName().getString();
            if (otherName.equalsIgnoreCase(name))
                return other;
            if (otherName.toLowerCase(Locale.ROOT).startsWith(lower)) {
                prefix = other;
                matches++;
            }
        }
        return matches == 1 ? prefix : null;
    }

    private static NavGoal near(Player target) {
        BlockPos pos = feetOf(target);
        return new NavGoal.Near(pos.getX(), pos.getY(), pos.getZ(), FOLLOW_RADIUS);
    }

    private static BlockPos feetOf(Entity entity) {
        return BlockPos.containing(entity.getX(), entity.getY() + 0.5D, entity.getZ());
    }

    private void begin(NavGoal goal, String label, Player target, boolean follow) {
        if (active)
            halt(null);

        this.goal = goal;
        this.label = label;
        this.follow = follow;
        this.targetId = target == null ? null : target.getUUID();
        this.plannedTarget = target == null ? null : feetOf(target);
        this.lost = false;
        this.retarget = false;
        this.retargetCooldown = 0;
        this.emptySearches = 0;
        this.retryDelay = 0;
        this.replans = 0;
        this.walked = false;
        this.renderTicks = 0;
        this.avoided.clear();
        this.phase = "searching";
        this.active = true;
        resetPath();
        setRegistered(true);
    }

    private void halt(String message) {
        MultiPlayerGameMode gameMode = mc.gameMode;
        if (gameMode != null)
            stopBreaking(gameMode);

        active = false;
        controlling = false;
        breaking = false;
        hasAim = false;
        jumpHeld = false;
        targetId = null;
        follow = false;
        phase = "";
        resetPath();
        clearControls();
        PathLines.hide(this, this);
        mineHighlight.release();
        placeHighlight.release();
        setRegistered(false);
        if (message != null) {
            ChatUtil.printChat(message);
            if (Client.notificationManager != null)
                Client.notificationManager.addNotification("Goto", message);
        }
    }

    private void notify(String message) {
        ChatUtil.printChat(message);
        if (Client.notificationManager != null)
            Client.notificationManager.addNotification("Goto", message);
    }

    private String status() {
        LocalPlayer player = mc.player;
        long distance = player == null ? 0L : Math.round(goal.distance(player.getX(), player.getY(), player.getZ()));
        String mode = follow ? "Following " : "Going to ";
        return mode + label + " | " + distance + " blocks left | " + phase;
    }

    private void resetPath() {
        path = null;
        index = 0;
        complete = false;
        search = null;
        extensionFailed = false;
        resetProgress();
    }

    private void resetProgress() {
        bestDistance = Double.MAX_VALUE;
        stallTicks = 0;
        idleWorkTicks = 0;
        workTicks = 0;
        placeTicks = 0;
        workPos = null;
    }

    private void setRegistered(boolean state) {
        if (registered == state || Client.eventManager == null)
            return;

        registered = state;
        if (state)
            Client.eventManager.register(this);
        else
            Client.eventManager.unregister(this);
    }

    private void clearControls() {
        forward = false;
        backward = false;
        left = false;
        right = false;
        jump = false;
        sneak = false;
        sprint = false;
    }

    @Override
    public void onWorld(WorldEvent event) {
        if (active)
            halt("Goto stopped: world changed");
    }

    @Override
    public void onWorldLeave(WorldLeaveEvent event) {
        if (active)
            halt(null);
    }

    @Override
    public void onCancelBlockBreaking(CancelBlockBreakingEvent event) {
        if (active && controlling && breaking && !internalStop)
            event.cancel();
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        long now = System.nanoTime();
        double seconds = lastFrameNanos == 0L ? 0.0D : Math.min(0.1D, (now - lastFrameNanos) / 1.0E9D);
        lastFrameNanos = now;
        framesSinceTick++;

        LocalPlayer player = mc.player;
        if (active && controlling && hasAim && player != null && seconds > 0.0D)
            turn(player, seconds);
    }

    @Override
    public void onHandleInput(HandleInputEvent event) {
        if (!active)
            return;

        ticks++;
        boolean rendered = framesSinceTick > 0;
        framesSinceTick = 0;
        controlling = false;
        aimSettled = hasAim && mc.player != null
                && Math.abs(Mth.wrapDegrees(aimYaw - mc.player.getYRot())) <= AIM_TOLERANCE
                && Math.abs(aimPitch - mc.player.getXRot()) <= AIM_TOLERANCE;
        hasAim = false;
        clearControls();

        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        MultiPlayerGameMode gameMode = mc.gameMode;
        if (player == null || level == null || gameMode == null) {
            halt(null);
            return;
        }

        if (!player.isAlive()) {
            halt("Goto stopped: you died");
            return;
        }

        if (player.isSpectator() || player.isPassenger() || player.isFallFlying()) {
            stopBreaking(gameMode);
            jumpHeld = false;
            phase = "paused";
            return;
        }

        Abilities abilities = player.getAbilities();
        if (abilities.flying) {
            abilities.flying = false;
            player.onUpdateAbilities();
        }

        controlling = true;
        if (interactCooldown > 0)
            interactCooldown--;
        if (placeCooldown > 0)
            placeCooldown--;

        live = NavWorld.live(player, level, gameMode);
        updateTarget(level);

        BlockPos feet = feetOf(player);
        boolean settled = settled(player);
        if (settled && goal.reached(feet.getX(), feet.getY(), feet.getZ())) {
            if (!follow) {
                halt(lost ? "Arrived at the last known position of " + label : "Arrived at " + label);
                return;
            }

            resetPath();
            phase = lost ? "waiting for " + label : "following";
            hold(player, gameMode);
            finish(player, rendered);
            return;
        }

        tickSearch(player, level, gameMode, feet, settled);
        if (!active)
            return;

        if (path == null || index >= path.size()) {
            hold(player, gameMode);
            finish(player, rendered);
            return;
        }

        drive(player, level, gameMode, feet, settled);
        if (!active)
            return;

        finish(player, rendered);
        showPath(player);
    }

    private static boolean settled(LocalPlayer player) {
        return player.onGround() || player.isInWater() || player.onClimbable();
    }

    private void finish(LocalPlayer player, boolean rendered) {
        if (!sprint && player.isSprinting())
            player.setSprinting(false);

        if (jump && !jumpHeld) {
            boolean canStart = player.onGround() || player.isInWater() || player.isInLava() || player.onClimbable();
            boolean creativeToggle = player.getAbilities().mayfly && ticks - lastJumpPress < JUMP_REPRESS;
            if (!canStart || creativeToggle)
                jump = false;
            else
                lastJumpPress = ticks;
        }
        jumpHeld = jump;

        if (!rendered && hasAim)
            turn(player, 0.05D);
    }

    private void hold(LocalPlayer player, MultiPlayerGameMode gameMode) {
        stopBreaking(gameMode);
        if (player.isInWater() && !player.onGround())
            jump = true;
        else if (player.onClimbable() && !player.onGround())
            sneak = true;
    }

    private void updateTarget(ClientLevel level) {
        if (targetId == null)
            return;

        if (retargetCooldown > 0)
            retargetCooldown--;

        Player target = level.getPlayerByUUID(targetId);
        if (target == null || !target.isAlive()) {
            if (!lost) {
                lost = true;
                notify("Goto: lost sight of " + label + ", heading to the last known position");
            }
            return;
        }

        if (lost) {
            lost = false;
            notify("Goto: found " + label + " again");
        }

        BlockPos pos = feetOf(target);
        if (plannedTarget != null && pos.distSqr(plannedTarget) <= RETARGET_DISTANCE_SQR || retargetCooldown > 0)
            return;

        plannedTarget = pos;
        retargetCooldown = RETARGET_COOLDOWN;
        goal = new NavGoal.Near(pos.getX(), pos.getY(), pos.getZ(), FOLLOW_RADIUS);
        retarget = true;
    }

    private void tickSearch(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, BlockPos feet, boolean settled) {
        boolean moving = path != null && index < path.size();
        if (retarget) {
            retarget = false;
            search = null;
            extensionFailed = false;
            if (moving) {
                startSearch(player, level, gameMode, SearchKind.SPLICE, index, path.get(index).to());
                return;
            }
            retryDelay = 0;
            emptySearches = 0;
        }

        if (search != null) {
            if (!moving)
                phase = "searching";
            if (search.step(moving ? BUSY_BUDGET_NANOS : IDLE_BUDGET_NANOS))
                finishSearch(player);
            return;
        }

        if (!moving) {
            if (retryDelay > 0) {
                retryDelay--;
                return;
            }
            if (!settled)
                return;

            phase = "searching";
            startSearch(player, level, gameMode, SearchKind.FULL, -1, feet);
            if (search.step(IDLE_BUDGET_NANOS))
                finishSearch(player);
            return;
        }

        if (!complete && !extensionFailed && path.size() - index <= EXTEND_AT)
            startSearch(player, level, gameMode, SearchKind.EXTEND, path.size() - 1, path.get(path.size() - 1).to());
    }

    private void startSearch(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, SearchKind kind, int anchor, BlockPos from) {
        NavWorld world = NavWorld.snapshot(player, level, gameMode);
        world.avoid(avoided);
        double stand;
        boolean support = false;
        if (kind == SearchKind.FULL) {
            stand = world.stand(from);
            if (Double.isNaN(stand)) {
                if (player.onClimbable()) {
                    stand = 0.0D;
                } else if (player.onGround()) {
                    stand = Math.clamp(player.getY() - from.getY(), -0.5D, 0.45D);
                    support = true;
                }
            }
        } else {
            NavMove last = path.get(anchor);
            stand = world.stand(from);
            if (Double.isNaN(stand))
                stand = world.floorBelow(from.getX(), from.getY(), from.getZ());
            if (Double.isNaN(stand) && (last.type() == NavMove.Type.BRIDGE || last.type() == NavMove.Type.PILLAR)) {
                stand = 0.0D;
                support = true;
            }
        }

        search = new NavSearch(world, from, stand, support, goal);
        searchKind = kind;
        searchAnchor = anchor;
    }

    private void finishSearch(LocalPlayer player) {
        List<NavMove> moves = search.moves();
        boolean reached = search.reachedGoal();
        boolean exhausted = search.exhausted();
        SearchKind kind = searchKind;
        int anchor = searchAnchor;
        search = null;

        if (kind == SearchKind.FULL) {
            if (moves.isEmpty()) {
                emptySearch(player, exhausted);
                return;
            }

            emptySearches = 0;
            path = new ArrayList<>(moves);
            index = 0;
            complete = reached;
            extensionFailed = false;
            resetProgress();
            return;
        }

        if (path == null || anchor >= path.size() || index > anchor + 1) {
            if (kind == SearchKind.SPLICE)
                retarget = true;
            return;
        }

        if (kind == SearchKind.EXTEND) {
            if (anchor != path.size() - 1)
                return;
            if (moves.isEmpty()) {
                extensionFailed = true;
            } else {
                path.addAll(moves);
                complete = reached;
            }
            return;
        }

        List<NavMove> spliced = new ArrayList<>(path.subList(0, anchor + 1));
        if (moves.isEmpty()) {
            complete = false;
            extensionFailed = true;
        } else {
            spliced.addAll(moves);
            complete = reached;
            extensionFailed = false;
        }
        path = spliced;
    }

    private void emptySearch(LocalPlayer player, boolean exhausted) {
        if (follow) {
            retryDelay = RETRY_DELAY;
            phase = "waiting for a way to " + label;
            return;
        }

        emptySearches++;
        if (!exhausted && emptySearches < MAX_EMPTY_SEARCHES) {
            retryDelay = RETRY_DELAY;
            return;
        }

        long distance = Math.round(goal.distance(player.getX(), player.getY(), player.getZ()));
        String note = live != null && live.allowBreak && !live.allowPlace ? ", no placeable blocks in the hotbar" : "";
        if (walked)
            halt("Goto stopped: can't get any closer to " + label + " (" + distance + " blocks away" + note + ")");
        else
            halt("Goto stopped: no path to " + label + " (" + distance + " blocks away" + note + ")");
    }

    private void replan(MultiPlayerGameMode gameMode) {
        stopBreaking(gameMode);
        resetPath();
        clearControls();
        if (++replans > MAX_REPLANS)
            halt("Goto stopped: stuck on the way to " + label);
    }

    private void drive(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, BlockPos feet, boolean settled) {
        advance(player, feet, settled);
        if (index >= path.size()) {
            hold(player, gameMode);
            return;
        }

        NavMove move = path.get(index);
        if (settled && offPath(feet, move)) {
            replan(gameMode);
            return;
        }

        if (settled && move.damage() > 0.0F && feet.equals(move.from()) && !braceFor(player, move, gameMode))
            return;

        if (!clear(player, level, gameMode, move))
            return;

        stopBreaking(gameMode);
        workPos = null;
        workTicks = 0;
        idleWorkTicks = 0;

        if (move.type() == NavMove.Type.BRIDGE && Double.isNaN(live.floorBelow(move.to().getX(), move.to().getY(), move.to().getZ()))) {
            phase = "bridging";
            bridge(player, level, gameMode, move);
            return;
        }

        if (move.type() == NavMove.Type.PILLAR && Double.isNaN(live.floorBelow(move.to().getX(), move.to().getY(), move.to().getZ()))) {
            phase = "pillaring";
            pillar(player, level, gameMode, move);
            return;
        }

        step(player, move);
        watchdog(player, move, gameMode);
    }

    private boolean braceFor(LocalPlayer player, NavMove move, MultiPlayerGameMode gameMode) {
        if (move.damage() > NavWorld.survivable(player)) {
            warnedDrop = null;
            replan(gameMode);
            return false;
        }

        if (warnedDrop != move) {
            warnedDrop = move;
            int drop = move.from().getY() - move.to().getY();
            notify("Goto: no damage-free way, dropping " + drop + " blocks (-" + Math.round(move.damage()) + " HP)");
        }
        return true;
    }

    private void advance(LocalPlayer player, BlockPos feet, boolean settled) {
        if (!settled)
            return;

        int last = Math.min(path.size() - 1, index + LOOKAHEAD);
        for (int i = last; i >= index; i--) {
            NavMove move = path.get(i);
            if (!reached(player, feet, move))
                continue;
            if (i == index && !ready(player, move))
                return;

            index = i + 1;
            walked = true;
            replans = 0;
            resetProgress();
            return;
        }
    }

    private boolean reached(LocalPlayer player, BlockPos feet, NavMove move) {
        BlockPos to = move.to();
        boolean column = feet.getX() == to.getX() && feet.getZ() == to.getZ();
        return switch (move.type()) {
            case SWIM_UP, CLIMB_UP -> column && feet.getY() >= to.getY();
            case DOWN -> column && feet.getY() <= to.getY();
            case DESCEND -> column && (feet.getY() == to.getY() || player.isInWater() && feet.getY() < to.getY());
            case PILLAR -> feet.equals(to) && player.onGround();
            default -> feet.equals(to);
        };
    }

    private boolean ready(LocalPlayer player, NavMove move) {
        if (!move.horizontal() || index + 1 >= path.size())
            return true;

        NavMove next = path.get(index + 1);
        if (lenient(move, next))
            return true;

        return horizontalDistance(player, Vec3.atBottomCenterOf(move.to())) <= 0.3D;
    }

    private boolean lenient(NavMove move, NavMove next) {
        switch (next.type()) {
            case DOWN, PILLAR, SWIM_UP, CLIMB_UP, BRIDGE -> {
                return true;
            }
            default -> {
            }
        }

        if (next.dx() == move.dx() && next.dz() == move.dz())
            return true;
        if (next.type() != NavMove.Type.WALK || next.diagonal() || move.diagonal() || next.to().getY() != move.to().getY())
            return false;

        int cx = move.from().getX() + next.dx();
        int cy = move.to().getY();
        int cz = move.from().getZ() + next.dz();
        return live.pass(cx, cy, cz) == NavWorld.FREE && live.pass(cx, cy + 1, cz) == NavWorld.FREE && !Double.isNaN(live.stand(cx, cy, cz));
    }

    private boolean offPath(BlockPos feet, NavMove move) {
        BlockPos from = move.from();
        BlockPos to = move.to();
        if (feet.equals(from) || feet.equals(to))
            return false;
        if (feet.getX() == to.getX() && feet.getZ() == to.getZ() && feet.getY() < to.getY() && live.water(feet))
            return false;

        if (feet.getY() < Math.min(from.getY(), to.getY()) - 1 || feet.getY() > Math.max(from.getY(), to.getY()) + 1)
            return true;

        double ax = from.getX();
        double az = from.getZ();
        double bx = to.getX() - ax;
        double bz = to.getZ() - az;
        double px = feet.getX() - ax;
        double pz = feet.getZ() - az;
        double lengthSqr = bx * bx + bz * bz;
        double t = lengthSqr < 1.0E-6D ? 0.0D : Math.clamp((px * bx + pz * bz) / lengthSqr, 0.0D, 1.0D);
        double ox = px - bx * t;
        double oz = pz - bz * t;
        return ox * ox + oz * oz > 1.5D * 1.5D;
    }

    private boolean clear(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, NavMove move) {
        List<Need> needs = needs(move, player);
        List<BlockPos> targets = null;
        for (Need need : needs) {
            float space = space(need);
            if (space <= 0.0F)
                continue;

            if (space == NavWorld.BLOCKED || !need.work()) {
                replan(gameMode);
                return false;
            }

            if (opens(need)) {
                phase = "opening";
                stopBreaking(gameMode);
                if (!working(need.pos()))
                    return false;
                open(player, level, gameMode, need.pos());
                return false;
            }

            if (move.type() == NavMove.Type.DOWN && !centered(player, move.from(), 0.2D)) {
                phase = "digging";
                stopBreaking(gameMode);
                if (!working(need.pos()))
                    return false;
                idleWorkTicks++;
                centerOn(player, move.from());
                return false;
            }

            if (targets == null) {
                targets = new ArrayList<>(needs.size());
                for (Need other : needs) {
                    float otherSpace = space(other);
                    if (other.work() && otherSpace > 0.0F && otherSpace != NavWorld.BLOCKED && !opens(other))
                        targets.add(other.pos());
                }
            }

            phase = "mining";
            if (!working(need.pos()))
                return false;
            mine(player, level, gameMode, move, need.pos(), targets);
            return false;
        }
        return true;
    }

    private static int creativeSlot(LocalPlayer player, ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (player.getMainHandItem().canDestroyBlock(state, level, pos, player))
            return -1;

        Inventory inventory = player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inventory.getItem(i).canDestroyBlock(state, level, pos, player))
                return i;
        }
        return -1;
    }

    private float space(Need need) {
        return switch (need.mask()) {
            case VACATE -> live.vacate(need.pos());
            case SIGHT -> live.clearColumn(need.pos());
            default -> live.through(need.pos(), need.mask());
        };
    }

    private boolean opens(Need need) {
        return need.mask() >= 0 && live.needsOpen(need.pos(), need.mask());
    }

    private boolean working(BlockPos pos) {
        if (!pos.equals(workPos)) {
            workPos = pos;
            workTicks = 0;
            idleWorkTicks = 0;
        }

        stallTicks = 0;
        bestDistance = Double.MAX_VALUE;
        if (++workTicks > WORK_LIMIT || idleWorkTicks > IDLE_WORK_LIMIT) {
            avoid(pos);
            replan(mc.gameMode);
            return false;
        }
        return true;
    }

    private List<Need> needs(NavMove move, LocalPlayer player) {
        List<Need> list = new ArrayList<>(10);
        BlockPos from = move.from();
        BlockPos to = move.to();
        int dx = move.dx();
        int dz = move.dz();
        switch (move.type()) {
            case WALK, BRIDGE, DESCEND -> {
                if (move.diagonal()) {
                    int exit = NavBlock.exit(dx, dz);
                    body(list, from, exit, standFrom(player, from), false);
                    BlockPos cornerX = new BlockPos(to.getX(), from.getY(), from.getZ());
                    BlockPos cornerZ = new BlockPos(from.getX(), from.getY(), to.getZ());
                    list.add(new Need(cornerX.above(), NavBlock.ALL, false));
                    list.add(new Need(cornerX, NavBlock.ALL, false));
                    list.add(new Need(cornerZ.above(), NavBlock.ALL, false));
                    list.add(new Need(cornerZ, NavBlock.ALL, false));
                    body(list, to, NavBlock.ALL, live.stand(to), false);
                    return list;
                }

                int exit = NavBlock.exit(dx, dz);
                int entry = NavBlock.entry(dx, dz);
                BlockPos side = new BlockPos(to.getX(), from.getY(), to.getZ());
                double fromStand = standFrom(player, from);
                if (move.type() == NavMove.Type.WALK && standAt(to) - fromStand > NavSearch.STEP_HEIGHT)
                    list.add(new Need(from.above(2), NavBlock.CENTER | exit, true));
                body(list, from, exit, fromStand, true);
                body(list, side, entry, standAt(side), true);
                if (move.type() == NavMove.Type.DESCEND)
                    column(list, to.getX(), from.getY() - 1, to.getY(), to.getZ());
                if (move.type() == NavMove.Type.BRIDGE && Double.isNaN(live.floorBelow(to.getX(), to.getY(), to.getZ())))
                    list.add(new Need(to.below(), VACATE, true));
            }
            case ASCEND -> {
                int exit = NavBlock.exit(dx, dz);
                int entry = NavBlock.entry(dx, dz);
                double fromStand = standFrom(player, from);
                double rise = 1.0D + standAt(to) - fromStand;
                if (rise > NavSearch.STEP_HEIGHT || live.water(from))
                    list.add(new Need(from.above(2), NavBlock.CENTER | exit, true));
                body(list, to, entry, standAt(to), true);
                body(list, from, exit, fromStand, true);
            }
            case PILLAR -> {
                if (Double.isNaN(live.floorBelow(to.getX(), to.getY(), to.getZ()))) {
                    list.add(new Need(from, VACATE, true));
                    list.add(new Need(from.above(), SIGHT, true));
                }
                list.add(new Need(from.above(2), NavBlock.CENTER, true));
            }
            case CLIMB_UP -> list.add(new Need(from.above(2), NavBlock.CENTER, true));
            case SWIM_UP -> list.add(new Need(from.above(2), NavBlock.CENTER, false));
            case DOWN -> {
                BlockPos below = from.below();
                if (!live.water(below) && !live.climbable(below.getX(), below.getY(), below.getZ())) {
                    if (live.lowFloor(from.getX(), from.getY(), from.getZ()))
                        list.add(new Need(from, NavBlock.SOLID, true));
                    list.add(new Need(below, NavBlock.ALL, true));
                }
                column(list, from.getX(), from.getY() - 2, to.getY(), from.getZ());
            }
        }
        return list;
    }

    private void column(List<Need> list, int x, int top, int bottom, int z) {
        for (int y = top; y >= bottom; y--) {
            if (y == bottom && live.lowFloor(x, y, z))
                continue;
            list.add(new Need(new BlockPos(x, y, z), NavBlock.CENTER, false));
        }
    }

    private void body(List<Need> list, BlockPos feet, int mask, double stand, boolean work) {
        if (!Double.isNaN(stand) && stand > NavSearch.TALL_STAND)
            list.add(new Need(feet.above(2), mask, work));
        list.add(new Need(feet.above(), mask, work));
        if (!live.lowFloor(feet.getX(), feet.getY(), feet.getZ()) && !live.climbable(feet.getX(), feet.getY(), feet.getZ()))
            list.add(new Need(feet, mask, work));
    }

    private double standAt(BlockPos pos) {
        double stand = live.stand(pos);
        return Double.isNaN(stand) ? live.floorBelow(pos.getX(), pos.getY(), pos.getZ()) : stand;
    }

    private double standFrom(LocalPlayer player, BlockPos from) {
        if (player.onGround() && feetOf(player).equals(from))
            return player.getY() - from.getY();

        double stand = standAt(from);
        return Double.isNaN(stand) ? 0.0D : stand;
    }

    private void step(LocalPlayer player, NavMove move) {
        Vec3 dest = Vec3.atBottomCenterOf(move.to());
        boolean water = player.isInWater();
        boolean climbing = player.onClimbable();
        switch (move.type()) {
            case WALK, BRIDGE -> {
                phase = water ? "swimming" : "walking";
                Vec3 target = lookahead(move);
                steer(player, target);
                moveToward(player, target, move.type() == NavMove.Type.WALK && !water && !climbing && canSprint(player) && straight(move));
                if (water && !player.onGround())
                    jump = player.getY() < move.to().getY() + 0.3D;
                else if (player.onGround() && rise(player, move) > NavSearch.STEP_HEIGHT && horizontalDistance(player, dest) < 1.2D)
                    jump = true;
                if (climbing && !jump)
                    sneak = true;
                if (move.type() == NavMove.Type.BRIDGE)
                    sneak = true;
            }
            case ASCEND -> {
                phase = climbing ? "climbing" : water ? "swimming" : "walking";
                steer(player, dest);
                moveToward(player, dest, false);
                if (climbing || water)
                    jump = true;
                else if (player.onGround() && rise(player, move) > NavSearch.STEP_HEIGHT
                        && (horizontalDistance(player, dest) < 1.25D || player.horizontalCollision))
                    jump = true;
            }
            case DESCEND -> {
                phase = "walking";
                steer(player, dest);
                if (player.onGround() || water || climbing || horizontalDistance(player, dest) > 0.25D)
                    moveToward(player, dest, false);
                if (water && !player.onGround())
                    jump = player.getY() < move.to().getY() + 0.3D;
            }
            case DOWN -> {
                phase = water ? "swimming" : climbing ? "climbing" : "dropping";
                if (!centered(player, move.from(), 0.2D) && player.onGround()) {
                    centerOn(player, move.from());
                    return;
                }
                centerOn(player, move.to());
                if (water || live.water(move.from().below()))
                    sneak = true;
                if (climbing)
                    sneak = false;
            }
            case SWIM_UP -> {
                phase = "swimming";
                centerOn(player, move.to());
                jump = true;
            }
            case CLIMB_UP -> {
                phase = "climbing";
                centerOn(player, move.to());
                sneak = false;
                jump = true;
            }
            case PILLAR -> {
            }
        }
    }

    private double rise(LocalPlayer player, NavMove move) {
        double to = standAt(move.to());
        if (Double.isNaN(to))
            to = 0.0D;
        return move.to().getY() - move.from().getY() + to - standFrom(player, move.from());
    }

    private boolean canSprint(LocalPlayer player) {
        return player.getAbilities().mayfly || player.getFoodData().getFoodLevel() > 6;
    }

    private boolean straight(NavMove move) {
        if (move.diagonal() || index + 1 >= path.size())
            return false;

        NavMove next = path.get(index + 1);
        return next.type() == NavMove.Type.WALK && next.dx() == move.dx() && next.dz() == move.dz() && next.to().getY() == move.to().getY();
    }

    private Vec3 lookahead(NavMove move) {
        NavMove target = move;
        if (move.type() == NavMove.Type.WALK && !move.diagonal()) {
            for (int i = index + 1; i < path.size() && i <= index + 3; i++) {
                NavMove next = path.get(i);
                if (next.type() != NavMove.Type.WALK || next.dx() != move.dx() || next.dz() != move.dz() || next.to().getY() != move.to().getY())
                    break;
                target = next;
            }
        }
        return Vec3.atBottomCenterOf(target.to());
    }

    private void watchdog(LocalPlayer player, NavMove move, MultiPlayerGameMode gameMode) {
        double distance = player.position().distanceTo(Vec3.atBottomCenterOf(move.to()));
        if (distance < bestDistance - 0.05D) {
            bestDistance = distance;
            stallTicks = 0;
            return;
        }

        stallTicks++;
        if (stallTicks >= STALL_JUMP && stallTicks < STALL_JUMP + 6 && player.onGround() && move.damage() <= 0.0F
                && move.type() != NavMove.Type.BRIDGE && move.type() != NavMove.Type.DOWN)
            jump = true;
        if (stallTicks >= STALL_REPLAN) {
            if (!goal.reached(move.to().getX(), move.to().getY(), move.to().getZ()))
                avoid(move.to());
            replan(gameMode);
        }
    }

    private void mine(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, NavMove move, BlockPos pos, List<BlockPos> targets) {
        BlockState state = level.getBlockState(pos);
        Inventory inventory = player.getInventory();
        int slot = live.creative ? creativeSlot(player, level, pos) : NavWorld.bestToolSlot(inventory, state, state.getDestroySpeed(level, pos));
        if (slot >= 0 && slot != inventory.getSelectedSlot())
            inventory.setSelectedSlot(slot);

        Vec3 eye = player.getEyePosition();
        double reach = player.blockInteractionRange();
        BlockHitResult look = look(player, level, eye, reach);
        boolean acted = false;
        if (look != null && !player.isUsingItem()) {
            BlockPos hit = look.getBlockPos();
            if (hit.equals(pos) || aimSettled && (targets.contains(hit) || live.loose(hit))) {
                if (gameMode.continueDestroyBlock(hit, look.getDirection())) {
                    PlayerUtil.INSTANCE.swingHand(InteractionHand.MAIN_HAND);
                    acted = true;
                    breaking = true;
                }
            }
        }

        if (acted) {
            idleWorkTicks = 0;
        } else {
            stopBreaking(gameMode);
            idleWorkTicks++;
        }

        Vec3 aim = surfaceAim(player, level, pos, state, eye, reach);
        rotateTo(player, aim);
        if (eye.distanceTo(aim) > reach - 0.3D)
            moveToward(player, aim, false);
        if (player.isInWater() && !player.onGround())
            jump = player.getY() < move.from().getY() + 0.3D;
        if (player.onClimbable() && !player.onGround())
            sneak = true;
    }

    private void open(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Vec3 eye = player.getEyePosition();
        double reach = player.blockInteractionRange();
        Vec3 aim = surfaceAim(player, level, pos, state, eye, reach);
        rotateTo(player, aim);
        if (eye.distanceTo(aim) > reach - 0.3D)
            moveToward(player, aim, false);

        if (interactCooldown > 0 || !aimSettled || player.isShiftKeyDown() || player.isUsingItem()) {
            idleWorkTicks++;
            return;
        }

        BlockHitResult look = look(player, level, eye, reach);
        if (look == null || !sameOpenable(level, look.getBlockPos(), pos, state)) {
            idleWorkTicks++;
            return;
        }

        if (gameMode.useItemOn(player, InteractionHand.MAIN_HAND, look).consumesAction())
            PlayerUtil.INSTANCE.swingHand(InteractionHand.MAIN_HAND);
        interactCooldown = INTERACT_COOLDOWN;
        idleWorkTicks = 0;
    }

    private static boolean sameOpenable(ClientLevel level, BlockPos hit, BlockPos pos, BlockState state) {
        if (hit.equals(pos))
            return true;
        if (!(state.getBlock() instanceof DoorBlock) || hit.getX() != pos.getX() || hit.getZ() != pos.getZ() || Math.abs(hit.getY() - pos.getY()) != 1)
            return false;
        return level.getBlockState(hit).getBlock() == state.getBlock();
    }

    private Vec3 surfaceAim(LocalPlayer player, ClientLevel level, BlockPos pos, BlockState state, Vec3 eye, double reach) {
        VoxelShape shape = state.getShape(level, pos);
        AABB box = shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos);
        Vec3 center = box.getCenter();
        if (visible(player, level, eye, center, pos, null, reach))
            return center;

        double hx = Math.max(0.0D, box.getXsize() * 0.5D - 0.05D);
        double hy = Math.max(0.0D, box.getYsize() * 0.5D - 0.05D);
        double hz = Math.max(0.0D, box.getZsize() * 0.5D - 0.05D);
        Vec3[] candidates = {
                center.add(0.0D, hy, 0.0D), center.add(0.0D, -hy, 0.0D),
                center.add(hx, 0.0D, 0.0D), center.add(-hx, 0.0D, 0.0D),
                center.add(0.0D, 0.0D, hz), center.add(0.0D, 0.0D, -hz)
        };
        for (Vec3 candidate : candidates) {
            if (visible(player, level, eye, candidate, pos, null, reach))
                return candidate;
        }
        return center;
    }

    private boolean prepareBlock(LocalPlayer player, MultiPlayerGameMode gameMode, BlockPos target) {
        Inventory inventory = player.getInventory();
        int slot = NavWorld.throwawaySlot(inventory);
        if (slot < 0) {
            replan(gameMode);
            return false;
        }
        if (!live.replaceable(target)) {
            avoid(target);
            replan(gameMode);
            return false;
        }

        if (inventory.getSelectedSlot() != slot)
            inventory.setSelectedSlot(slot);
        return true;
    }

    private void tryPlace(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, BlockPos target, Vec3 eye, double reach) {
        if (placeCooldown > 0 || player.isUsingItem())
            return;

        BlockHitResult look = look(player, level, eye, reach);
        if (look == null)
            return;

        BlockPos hit = look.getBlockPos();
        boolean replace = hit.equals(target) && live.replaceable(target);
        boolean against = hit.relative(look.getDirection()).equals(target) && live.placeAgainst(hit, player.isShiftKeyDown());
        if (!replace && !against)
            return;

        if (gameMode.useItemOn(player, InteractionHand.MAIN_HAND, look).consumesAction())
            PlayerUtil.INSTANCE.swingHand(InteractionHand.MAIN_HAND);
        placeCooldown = PLACE_COOLDOWN;
    }

    private void bridge(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, NavMove move) {
        BlockPos target = move.to().below();
        if (!prepareBlock(player, gameMode, target) || !progressBusy(target))
            return;

        Vec3 eye = player.getEyePosition();
        double reach = player.blockInteractionRange();
        Vec3 aim = player.getBoundingBox().intersects(new AABB(target)) ? null : placeAim(player, level, target, eye, reach);
        sneak = true;
        if (aim != null) {
            rotateTo(player, aim);
            if (aimSettled)
                tryPlace(player, level, gameMode, target, eye, reach);
            return;
        }

        BlockPos from = move.from();
        BlockPos to = move.to();
        float yaw = (float) Math.toDegrees(Math.atan2(-(from.getX() - to.getX()), from.getZ() - to.getZ()));
        rotate(yaw, 80.0F);
        moveToward(player, Vec3.atBottomCenterOf(to), false);
    }

    private void pillar(LocalPlayer player, ClientLevel level, MultiPlayerGameMode gameMode, NavMove move) {
        BlockPos target = move.from();
        if (!prepareBlock(player, gameMode, target) || !progressBusy(target))
            return;

        sneak = true;
        rotate(player.getYRot(), 90.0F);
        if (!centered(player, target, 0.2D)) {
            centerOn(player, target);
            return;
        }

        if (player.onGround())
            jump = true;
        if (!player.getBoundingBox().intersects(new AABB(target)))
            tryPlace(player, level, gameMode, target, player.getEyePosition(), player.blockInteractionRange());
    }

    private boolean progressBusy(BlockPos target) {
        stallTicks = 0;
        bestDistance = Double.MAX_VALUE;
        if (++placeTicks <= PLACE_LIMIT)
            return true;

        avoid(target);
        replan(mc.gameMode);
        return false;
    }

    private void avoid(BlockPos pos) {
        if (avoided.size() >= AVOID_LIMIT)
            avoided.clear();
        avoided.add(pos.asLong());
    }

    private Vec3 placeAim(LocalPlayer player, ClientLevel level, BlockPos target, Vec3 eye, double reach) {
        if (live.replaceable(target)) {
            VoxelShape shape = level.getBlockState(target).getShape(level, target);
            if (!shape.isEmpty()) {
                AABB box = shape.bounds().move(target);
                Vec3 center = box.getCenter();
                Vec3[] points = {center, new Vec3(center.x, box.maxY - 0.01D, center.z)};
                for (Vec3 point : points) {
                    if (visible(player, level, eye, point, target, null, reach))
                        return point;
                }
            }
        }

        boolean sneaking = player.isShiftKeyDown();
        for (Direction direction : PLACE_ORDER) {
            BlockPos support = target.relative(direction);
            if (!live.placeAgainst(support, sneaking))
                continue;

            VoxelShape shape = level.getBlockState(support).getShape(level, support);
            if (shape.isEmpty())
                continue;

            AABB box = shape.bounds().move(support);
            Direction face = direction.getOpposite();
            Direction.Axis axis = face.getAxis();
            double plane = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(axis) : box.min(axis);
            Vec3 center = box.getCenter();
            double hx = box.getXsize() * FACE_SPREAD;
            double hy = box.getYsize() * FACE_SPREAD;
            double hz = box.getZsize() * FACE_SPREAD;
            for (double u : FACE_OFFSETS) {
                for (double v : FACE_OFFSETS) {
                    Vec3 point = switch (axis) {
                        case X -> new Vec3(plane, center.y + u * hy, center.z + v * hz);
                        case Y -> new Vec3(center.x + u * hx, plane, center.z + v * hz);
                        case Z -> new Vec3(center.x + u * hx, center.y + v * hy, plane);
                    };
                    if (visible(player, level, eye, point, support, face, reach))
                        return point;
                }
            }
        }
        return null;
    }

    private boolean visible(LocalPlayer player, ClientLevel level, Vec3 eye, Vec3 point, BlockPos pos, Direction face, double reach) {
        Vec3 delta = point.subtract(eye);
        double length = delta.length();
        if (length > reach || length < 1.0E-4D)
            return false;

        Vec3 end = point.add(delta.scale(0.2D / length));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) && (face == null || hit.getDirection() == face);
    }

    private BlockHitResult look(LocalPlayer player, ClientLevel level, Vec3 eye, double reach) {
        Vec3 direction = Entity.calculateViewVector(player.getXRot(), player.getYRot());
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(direction.scale(reach)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    private void stopBreaking(MultiPlayerGameMode gameMode) {
        if (!breaking || gameMode == null)
            return;

        internalStop = true;
        try {
            gameMode.stopDestroyBlock();
        } finally {
            internalStop = false;
        }
        breaking = false;
    }

    private static double horizontalDistance(LocalPlayer player, Vec3 point) {
        double dx = point.x - player.getX();
        double dz = point.z - player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static boolean centered(LocalPlayer player, BlockPos pos, double tolerance) {
        return horizontalDistance(player, Vec3.atBottomCenterOf(pos)) <= tolerance;
    }

    private void centerOn(LocalPlayer player, BlockPos pos) {
        Vec3 center = Vec3.atBottomCenterOf(pos);
        if (horizontalDistance(player, center) < 0.08D)
            return;

        if (player.onGround() && !player.isInWater())
            sneak = true;
        moveToward(player, center, false);
    }

    private void steer(LocalPlayer player, Vec3 dest) {
        double dx = dest.x - player.getX();
        double dz = dest.z - player.getZ();
        float yaw = dx * dx + dz * dz > 0.09D ? (float) Math.toDegrees(Math.atan2(-dx, dz)) : player.getYRot();
        rotate(yaw, WALK_PITCH);
    }

    private void moveToward(LocalPlayer player, Vec3 dest, boolean wantSprint) {
        double dx = dest.x - player.getX();
        double dz = dest.z - player.getZ();
        if (dx * dx + dz * dz < 0.05D * 0.05D)
            return;

        float diff = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - player.getYRot());
        float abs = Math.abs(diff);
        forward = abs <= 67.5F;
        backward = abs >= 112.5F;
        boolean side = abs > 22.5F && abs < 157.5F;
        right = side && diff > 0.0F;
        left = side && diff < 0.0F;
        sprint = wantSprint && abs <= 22.5F;
    }

    private void rotateTo(LocalPlayer player, Vec3 aim) {
        Vec3 eye = player.getEyePosition();
        double dx = aim.x - eye.x;
        double dy = aim.y - eye.y;
        double dz = aim.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = horizontal < 1.0E-3D ? player.getYRot() : (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        rotate(yaw, pitch);
    }

    private void rotate(float yaw, float pitch) {
        aimYaw = yaw;
        aimPitch = Math.clamp(pitch, -90.0F, 90.0F);
        hasAim = true;
    }

    private void turn(LocalPlayer player, double seconds) {
        double sensitivity = mc.options.sensitivity().get() * 0.6D + 0.2D;
        double unit = sensitivity * sensitivity * sensitivity * 8.0D * 0.15D;
        if (unit <= 0.0D || !Double.isFinite(unit))
            return;

        double ease = 1.0D - Math.exp(-seconds * TURN_RATE);
        double limit = MAX_TURN_SPEED * seconds;
        float yawStep = mouseStep(Mth.wrapDegrees(aimYaw - player.getYRot()), ease, limit, unit);
        float pitchStep = mouseStep(aimPitch - player.getXRot(), ease, limit, unit);
        float pitch = Math.clamp(player.getXRot() + pitchStep, -90.0F, 90.0F);
        pitchStep = pitch - player.getXRot();

        player.setYRot(player.getYRot() + yawStep);
        player.setXRot(pitch);
        player.yRotO += yawStep;
        player.xRotO = Math.clamp(player.xRotO + pitchStep, -90.0F, 90.0F);
    }

    private static float mouseStep(float diff, double ease, double limit, double unit) {
        double wanted = Math.clamp(diff * ease, -limit, limit);
        long counts = Math.round(wanted / unit);
        if (counts == 0L && Math.abs(diff) > unit * 0.5D)
            counts = diff > 0.0F ? 1L : -1L;
        return (float) (counts * unit);
    }

    private void showPath(LocalPlayer player) {
        if (renderTicks++ % 5 != 0 || path == null || index >= path.size())
            return;

        List<Vec3> points = new ArrayList<>();
        List<BlockPos> mines = new ArrayList<>();
        List<BlockPos> places = new ArrayList<>();
        int lastDx = 0;
        int lastDy = 0;
        int lastDz = 0;
        for (int i = index; i < path.size(); i++) {
            NavMove move = path.get(i);
            int dx = move.to().getX() - move.from().getX();
            int dy = move.to().getY() - move.from().getY();
            int dz = move.to().getZ() - move.from().getZ();
            if (i > index && dx == lastDx && dy == lastDy && dz == lastDz && !points.isEmpty())
                points.remove(points.size() - 1);
            points.add(Vec3.atBottomCenterOf(move.to()));
            lastDx = dx;
            lastDy = dy;
            lastDz = dz;

            if (i - index >= HIGHLIGHT_MOVES)
                continue;

            if (mines.size() < HIGHLIGHT_LIMIT) {
                for (Need need : needs(move, player)) {
                    if (!need.work() || mines.contains(need.pos()) || mines.size() >= HIGHLIGHT_LIMIT)
                        continue;
                    float space = space(need);
                    if (space > 0.0F && space != NavWorld.BLOCKED && !opens(need))
                        mines.add(need.pos());
                }
            }

            if (places.size() < HIGHLIGHT_LIMIT) {
                BlockPos placeAt = switch (move.type()) {
                    case BRIDGE -> move.to().below();
                    case PILLAR -> move.from();
                    default -> null;
                };
                if (placeAt != null && Double.isNaN(live.floorBelow(move.to().getX(), move.to().getY(), move.to().getZ())) && !places.contains(placeAt))
                    places.add(placeAt);
            }
        }

        PathLines.show(this, this, player.position(), points, RenderColors.PATH_FINDER);
        mineHighlight.setTargets(mines);
        placeHighlight.setTargets(places);
    }
}
