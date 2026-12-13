package com.instrumentalist.krs.utils.navigation;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class NavSearch {
    static final double STEP_HEIGHT = 0.6D;
    static final double JUMP_HEIGHT = 1.2D;
    static final double TALL_STAND = 0.2D;

    private static final int NONE = Integer.MIN_VALUE;
    private static final int FEET = 1;
    private static final int HEAD = 2;
    private static final int MAX_EXPANDED = 180_000;
    private static final int STALL_LIMIT = 18_000;
    private static final int MAX_TICKS = 120;
    private static final double WEIGHT = 1.3D;
    private static final double HURT = 250.0D;
    private static final double HURT_PER_POINT = 40.0D;
    private static final double WALK = NavGoal.CARDINAL;
    private static final double DIAGONAL = NavGoal.DIAGONAL;
    private static final double STEP = 1.0D;
    private static final double JUMP = 2.5D;
    private static final double FALL = 2.0D;
    private static final double SWIM = 5.0D;
    private static final double SUBMERGED = 6.0D;
    private static final double BRIDGE = 20.0D;
    private static final double PILLAR = 12.0D;
    private static final double SWIM_VERTICAL = 8.0D;
    private static final double CLIMB = 6.0D;
    private static final double CLIMB_DOWN = 7.0D;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};
    private static final int[] DDX = {1, 1, -1, -1};
    private static final int[] DDZ = {1, -1, 1, -1};

    private final NavWorld world;
    private final NavGoal goal;
    private final Node start;
    private final Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>(16384);
    private Node[] heap = new Node[2048];
    private int heapSize;
    private Node best;
    private Node end;
    private int expanded;
    private int sinceImprovement;
    private int ticks;
    private boolean done;
    private boolean reached;
    private boolean exhausted;
    private float landDamage;

    public NavSearch(NavWorld world, BlockPos from, double stand, boolean support, NavGoal goal) {
        this.world = world;
        this.goal = goal;
        this.start = new Node(from.getX(), from.getY(), from.getZ());
        start.g = 0.0D;
        start.h = goal.heuristic(start.x, start.y, start.z);
        start.f = start.h * WEIGHT;
        start.stand = stand;
        start.support = support;
        nodes.put(BlockPos.asLong(start.x, start.y, start.z), start);
        push(start);
        best = start;
    }

    public boolean step(long budgetNanos) {
        if (done)
            return true;

        ticks++;
        long deadline = System.nanoTime() + budgetNanos;
        int counter = 0;
        while (heapSize > 0) {
            Node node = pop();
            node.closed = true;
            if (goal.reached(node.x, node.y, node.z)) {
                end = node;
                reached = true;
                done = true;
                return true;
            }

            if (node.h < best.h - 0.01D) {
                best = node;
                sinceImprovement = 0;
            } else {
                sinceImprovement++;
            }

            expand(node);
            expanded++;
            if (expanded >= MAX_EXPANDED || sinceImprovement >= STALL_LIMIT && best != start)
                break;

            if ((++counter & 15) == 0 && System.nanoTime() >= deadline) {
                if (ticks < MAX_TICKS)
                    return false;
                break;
            }
        }

        exhausted = heapSize == 0;
        done = true;
        end = best != start && best.h < start.h - 1.0D ? best : null;
        return true;
    }

    public boolean reachedGoal() {
        return reached;
    }

    public boolean exhausted() {
        return exhausted;
    }

    public List<NavMove> moves() {
        List<NavMove> moves = new ArrayList<>();
        for (Node node = end; node != null && node.parent != null; node = node.parent)
            moves.add(new NavMove(new BlockPos(node.parent.x, node.parent.y, node.parent.z), new BlockPos(node.x, node.y, node.z), node.type, node.hurt));
        Collections.reverse(moves);
        return moves;
    }

    private void expand(Node node) {
        int x = node.x;
        int y = node.y;
        int z = node.z;
        boolean feetClear = (node.cleared & FEET) != 0;
        NavBlock feet = world.block(x, y, z);
        boolean inWater = !feetClear && feet.water;
        boolean climbing = !feetClear && feet.climbable;
        boolean headWater = (node.cleared & HEAD) == 0 && world.water(x, y + 1, z);
        boolean surfaced = inWater && !headWater;
        boolean grounded = !Double.isNaN(node.stand);
        double stand = grounded ? node.stand : 0.0D;

        for (int i = 0; i < 4; i++) {
            int dx = DX[i];
            int dz = DZ[i];
            int exit = NavBlock.exit(dx, dz);
            int entry = NavBlock.entry(dx, dz);
            float leave = body(node, exit, stand);
            if (leave == NavWorld.BLOCKED)
                continue;

            straight(node, x + dx, y, z + dz, entry, leave, stand, grounded, inWater, climbing);
            if (grounded || surfaced)
                ascend(node, x + dx, y, z + dz, exit, entry, leave, stand, inWater);
        }

        if (grounded || inWater) {
            for (int i = 0; i < 4; i++)
                diagonal(node, DDX[i], DDZ[i], stand, inWater);
        }

        vertical(node, feet, feetClear, stand, grounded, inWater, climbing, headWater);
    }

    private void straight(Node node, int nx, int y, int nz, int entry, float leave, double stand, boolean grounded, boolean inWater, boolean climbing) {
        NavBlock dest = world.block(nx, y, nz);
        float feet = dest.lowFloor ? NavWorld.FREE : world.through(nx, y, nz, entry);
        float head = world.through(nx, y + 1, nz, entry);
        if (feet == NavWorld.BLOCKED || head == NavWorld.BLOCKED)
            return;

        boolean destWater = feet == NavWorld.WATER;
        double destStand = feet > 0.0F ? world.floorBelow(nx, y, nz) : world.stand(nx, y, nz);
        double base = WALK + leave + cost(feet) + cost(head) + water(inWater, destWater, head == NavWorld.WATER);
        int cleared = (feet > 0.0F ? FEET : 0) | (head > 0.0F ? HEAD : 0);

        if (!Double.isNaN(destStand)) {
            double extra = 0.0D;
            if (destStand > TALL_STAND) {
                float top = world.through(nx, y + 2, nz, entry);
                if (top == NavWorld.BLOCKED)
                    return;
                extra += cost(top);
            }

            double rise = destStand - stand;
            if (rise > JUMP_HEIGHT || rise > STEP_HEIGHT && inWater && !grounded)
                return;
            if (rise > STEP_HEIGHT) {
                float up = above(node, NavBlock.CENTER | NavBlock.exit(nx - node.x, nz - node.z));
                if (up == NavWorld.BLOCKED)
                    return;
                extra += JUMP + cost(up);
            }
            relax(node, nx, y, nz, base + extra, NavMove.Type.WALK, false, destStand, cleared, 0.0F);
            return;
        }

        if (destWater) {
            relax(node, nx, y, nz, base, NavMove.Type.WALK, false, Double.NaN, cleared, 0.0F);
            return;
        }

        int land = landing(nx, y - 1, nz, y + stand);
        if (land != NONE)
            relax(node, nx, land, nz, base + FALL * (y - land), NavMove.Type.DESCEND, false, world.stand(nx, land, nz), 0, landDamage);

        if (world.allowPlace && grounded && !inWater && !climbing && feet <= 0.0F && head <= 0.0F
                && (node.support || world.supported(nx, y - 1, nz))) {
            float vacate = world.vacate(nx, y - 1, nz);
            if (vacate != NavWorld.BLOCKED)
                relax(node, nx, y, nz, base + BRIDGE + vacate, NavMove.Type.BRIDGE, true, 0.0D, 0, 0.0F);
        }
    }

    private void ascend(Node node, int nx, int y, int nz, int exit, int entry, float leave, double stand, boolean inWater) {
        int up = y + 1;
        NavBlock dest = world.block(nx, up, nz);
        double floor = world.floorBelow(nx, up, nz);
        if (dest.climbable && !dest.lowFloor && Double.isNaN(floor))
            return;

        float feet = dest.lowFloor ? NavWorld.FREE : world.through(nx, up, nz, entry);
        float head = world.through(nx, up + 1, nz, entry);
        if (feet == NavWorld.BLOCKED || head == NavWorld.BLOCKED || feet == NavWorld.WATER)
            return;

        double destStand = dest.lowFloor ? dest.top : floor;
        if (Double.isNaN(destStand))
            return;

        double extra = 0.0D;
        if (destStand > TALL_STAND) {
            float top = world.through(nx, up + 2, nz, entry);
            if (top == NavWorld.BLOCKED)
                return;
            extra += cost(top);
        }

        double rise = 1.0D + destStand - stand;
        if (rise > JUMP_HEIGHT || inWater && rise > 1.01D)
            return;

        if (rise > STEP_HEIGHT || inWater) {
            float clearance = above(node, NavBlock.CENTER | exit);
            if (clearance == NavWorld.BLOCKED || clearance == NavWorld.WATER)
                return;
            extra += JUMP + cost(clearance);
        } else {
            extra += STEP;
        }

        int cleared = (feet > 0.0F ? FEET : 0) | (head > 0.0F ? HEAD : 0);
        relax(node, nx, up, nz, WALK + leave + cost(feet) + cost(head) + extra, NavMove.Type.ASCEND, false, destStand, cleared, 0.0F);
    }

    private void diagonal(Node node, int dx, int dz, double stand, boolean inWater) {
        int x = node.x;
        int y = node.y;
        int z = node.z;
        int nx = x + dx;
        int nz = z + dz;
        if (!open(nx, y, z) || !open(x, y, nz) || !open(nx, y + 1, z) || !open(x, y + 1, nz))
            return;
        if (body(node, NavBlock.exit(dx, dz), stand) != NavWorld.FREE)
            return;

        NavBlock dest = world.block(nx, y, nz);
        float feet = dest.lowFloor ? NavWorld.FREE : world.pass(nx, y, nz);
        float head = world.pass(nx, y + 1, nz);
        if (feet > 0.0F || head > 0.0F)
            return;

        boolean destWater = feet == NavWorld.WATER;
        double destStand = world.stand(nx, y, nz);
        if (Double.isNaN(destStand)) {
            if (!destWater)
                return;
        } else if (Math.abs(destStand - stand) > STEP_HEIGHT || destStand > TALL_STAND) {
            return;
        }

        double cost = DIAGONAL + water(inWater, destWater, head == NavWorld.WATER) * 1.41421356D;
        relax(node, nx, y, nz, cost, NavMove.Type.WALK, false, destStand, 0, 0.0F);
    }

    private boolean open(int x, int y, int z) {
        float space = world.pass(x, y, z);
        return space == NavWorld.FREE || space == NavWorld.WATER;
    }

    private void vertical(Node node, NavBlock feet, boolean feetClear, double stand, boolean grounded, boolean inWater, boolean climbing, boolean headWater) {
        int x = node.x;
        int y = node.y;
        int z = node.z;

        if (world.allowPlace && grounded && !inWater && !climbing) {
            float vacate = NavWorld.FREE;
            double base = stand;
            if (!feetClear) {
                vacate = world.vacate(x, y, z);
                if (feet.lowFloor)
                    base = world.floorBelow(x, y, z);
                else if ((feet.mask & NavBlock.CENTER) != 0)
                    vacate = NavWorld.BLOCKED;
            }

            float sight = (node.cleared & HEAD) != 0 ? NavWorld.FREE : world.clearColumn(x, y + 1, z);
            if (vacate != NavWorld.BLOCKED && sight != NavWorld.BLOCKED && Math.abs(base) < 0.07D) {
                float clearance = above(node, NavBlock.CENTER);
                if (clearance != NavWorld.BLOCKED && clearance != NavWorld.WATER)
                    relax(node, x, y + 1, z, PILLAR + vacate + sight + cost(clearance), NavMove.Type.PILLAR, true, 0.0D, clearance > 0.0F ? HEAD : 0, 0.0F);
            }
        }

        if (climbing && world.climbable(x, y + 1, z)) {
            float clearance = above(node, NavBlock.CENTER);
            if (clearance != NavWorld.BLOCKED)
                relax(node, x, y + 1, z, CLIMB + cost(clearance), NavMove.Type.CLIMB_UP, false, 0.0D, clearance > 0.0F ? HEAD : 0, 0.0F);
        }

        if (inWater && headWater) {
            float clearance = above(node, NavBlock.CENTER);
            if (clearance <= 0.0F)
                relax(node, x, y + 1, z, SWIM_VERTICAL, NavMove.Type.SWIM_UP, false, world.stand(x, y + 1, z), 0, 0.0F);
        }

        NavBlock below = world.block(x, y - 1, z);
        if (below.water) {
            relax(node, x, y - 1, z, SWIM_VERTICAL, NavMove.Type.DOWN, false, world.stand(x, y - 1, z), 0, 0.0F);
            return;
        }

        if (below.climbable) {
            relax(node, x, y - 1, z, CLIMB_DOWN, NavMove.Type.DOWN, false, world.stand(x, y - 1, z), 0, 0.0F);
            return;
        }

        if (!grounded || node.support || climbing || !below.floor)
            return;

        boolean lowFeet = !feetClear && feet.lowFloor;
        if (!lowFeet && stand > 0.01D)
            return;

        float dig = world.through(x, y - 1, z, NavBlock.ALL);
        if (dig <= 0.0F || dig == NavWorld.BLOCKED)
            return;

        double work = dig;
        double top = y + stand;
        if (lowFeet) {
            float soft = world.dig(x, y, z);
            if (soft == NavWorld.BLOCKED)
                return;
            work += soft;
            top = y - 1 + below.top;
        }

        NavBlock under = world.block(x, y - 2, z);
        if (under.floor) {
            relax(node, x, y - 1, z, work + FALL, NavMove.Type.DOWN, false, under.top - 1.0D, lowFeet ? FEET | HEAD : FEET, 0.0F);
            return;
        }

        int land = landing(x, y - 2, z, top);
        if (land != NONE)
            relax(node, x, land, z, work + FALL * (y - land), NavMove.Type.DOWN, false, world.stand(x, land, z), 0, landDamage);
    }

    private float body(Node node, int need, double stand) {
        int x = node.x;
        int y = node.y;
        int z = node.z;
        NavBlock feetBlock = world.block(x, y, z);
        float feet = (node.cleared & FEET) != 0 || feetBlock.lowFloor || feetBlock.climbable ? NavWorld.FREE : world.through(x, y, z, need);
        float head = (node.cleared & HEAD) != 0 ? NavWorld.FREE : world.through(x, y + 1, z, need);
        if (feet == NavWorld.BLOCKED || head == NavWorld.BLOCKED)
            return NavWorld.BLOCKED;

        float total = Math.max(feet, 0.0F) + Math.max(head, 0.0F);
        if (stand > TALL_STAND) {
            float top = world.through(x, y + 2, z, need);
            if (top == NavWorld.BLOCKED)
                return NavWorld.BLOCKED;
            total += Math.max(top, 0.0F);
        }
        return total;
    }

    private float above(Node node, int need) {
        return world.through(node.x, node.y + 2, node.z, need);
    }

    private int landing(int x, int y, int z, double top) {
        landDamage = 0.0F;
        for (int feetY = y; feetY >= world.minY && top - feetY <= world.dropLimit + 1.0D; feetY--) {
            NavBlock cell = world.block(x, feetY, z);
            if (cell == NavBlock.UNLOADED || cell.hazard)
                return NONE;
            if (cell.water || cell.climbable)
                return feetY;
            if (cell.lowFloor)
                return land(feetY, top - (feetY + cell.top));
            if ((cell.mask & NavBlock.CENTER) != 0)
                return NONE;

            NavBlock floor = world.block(x, feetY - 1, z);
            if (floor.floor)
                return land(feetY, top - (feetY - 1 + floor.top));
        }
        return NONE;
    }

    private int land(int feetY, double drop) {
        landDamage = world.fallDamage(drop);
        return landDamage > world.damageBudget ? NONE : feetY;
    }

    private static double cost(float space) {
        return space > 0.0F ? space : 0.0D;
    }

    private static double water(boolean fromWater, boolean destWater, boolean submerged) {
        double cost = fromWater || destWater ? SWIM : 0.0D;
        return submerged ? cost + SUBMERGED : cost;
    }

    private void relax(Node parent, int x, int y, int z, double cost, NavMove.Type type, boolean support, double stand, int cleared, float hurt) {
        if (!(cost < Double.POSITIVE_INFINITY))
            return;

        float damage = parent.damage;
        if (hurt > 0.0F) {
            damage += hurt;
            if (damage > world.damageBudget)
                return;
            cost += HURT + HURT_PER_POINT * hurt;
        }

        if (world.avoided(x, y, z) && !goal.reached(x, y, z))
            return;

        long key = BlockPos.asLong(x, y, z);
        Node node = nodes.get(key);
        if (node == null) {
            node = new Node(x, y, z);
            node.h = goal.heuristic(x, y, z);
            nodes.put(key, node);
        } else if (node.closed) {
            return;
        }

        double g = parent.g + cost + world.danger(x, y, z);
        if (g >= node.g)
            return;

        node.g = g;
        node.f = g + node.h * WEIGHT;
        node.parent = parent;
        node.type = type;
        node.support = support;
        node.stand = stand;
        node.cleared = cleared;
        node.damage = damage;
        node.hurt = hurt;
        if (node.heapIndex < 0)
            push(node);
        else
            siftUp(node.heapIndex);
    }

    private void push(Node node) {
        if (heapSize == heap.length) {
            Node[] grown = new Node[heap.length * 2];
            System.arraycopy(heap, 0, grown, 0, heapSize);
            heap = grown;
        }
        heap[heapSize] = node;
        node.heapIndex = heapSize;
        siftUp(heapSize++);
    }

    private Node pop() {
        Node top = heap[0];
        Node last = heap[--heapSize];
        heap[heapSize] = null;
        top.heapIndex = -1;
        if (heapSize > 0) {
            heap[0] = last;
            last.heapIndex = 0;
            siftDown(0);
        }
        return top;
    }

    private void siftUp(int index) {
        Node node = heap[index];
        while (index > 0) {
            int parentIndex = (index - 1) >>> 1;
            Node parent = heap[parentIndex];
            if (parent.f <= node.f)
                break;
            heap[index] = parent;
            parent.heapIndex = index;
            index = parentIndex;
        }
        heap[index] = node;
        node.heapIndex = index;
    }

    private void siftDown(int index) {
        Node node = heap[index];
        int half = heapSize >>> 1;
        while (index < half) {
            int child = index * 2 + 1;
            int right = child + 1;
            if (right < heapSize && heap[right].f < heap[child].f)
                child = right;
            if (node.f <= heap[child].f)
                break;
            heap[index] = heap[child];
            heap[index].heapIndex = index;
            index = child;
        }
        heap[index] = node;
        node.heapIndex = index;
    }

    private static final class Node {
        private final int x;
        private final int y;
        private final int z;
        private double g = Double.POSITIVE_INFINITY;
        private double h;
        private double f;
        private double stand = Double.NaN;
        private boolean support;
        private int cleared;
        private float damage;
        private float hurt;
        private Node parent;
        private NavMove.Type type;
        private int heapIndex = -1;
        private boolean closed;

        private Node(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
