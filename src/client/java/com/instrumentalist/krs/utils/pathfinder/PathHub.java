package com.instrumentalist.krs.utils.pathfinder;

import java.util.ArrayList;
import java.util.Collections;
import net.minecraft.world.phys.Vec3;

public class PathHub {
    private final Vec3 loc;
    private final PathHub parentPathHub;
    private final PathHub neighbourPathHub;
    private final double sqDist;
    private final double currentCost;
    private final double score;
    private final long sequence;
    private boolean closed;

    public PathHub(final Vec3 loc, final PathHub parentPathHub, final PathHub neighbourPathHub, final double sqDist,
                   final double currentCost, final double score, final long sequence) {
        this.loc = loc;
        this.parentPathHub = parentPathHub;
        this.neighbourPathHub = neighbourPathHub;
        this.sqDist = sqDist;
        this.currentCost = currentCost;
        this.score = score;
        this.sequence = sequence;
    }

    public Vec3 getLoc() {
        return this.loc;
    }

    public PathHub getParentPathHub() {
        return this.parentPathHub;
    }

    public PathHub getNeighbourPathHub() {
        return this.neighbourPathHub;
    }

    public ArrayList<Vec3> getPathway() {
        ArrayList<Vec3> pathway = new ArrayList<>();
        for (PathHub hub = this; hub != null; hub = hub.parentPathHub) {
            pathway.add(hub.loc);
        }
        Collections.reverse(pathway);
        return pathway;
    }

    public double getSqDist() {
        return this.sqDist;
    }

    public double getCurrentCost() {
        return this.currentCost;
    }

    public double getScore() {
        return this.score;
    }

    public long getSequence() {
        return this.sequence;
    }

    public boolean isClosed() {
        return this.closed;
    }

    public void close() {
        this.closed = true;
    }
}
