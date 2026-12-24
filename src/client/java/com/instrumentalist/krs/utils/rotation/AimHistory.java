package com.instrumentalist.krs.utils.rotation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class AimHistory {
    public static final int REQUIRED_FLICKS = 10;
    private static final int MAX_FLICKS = 100;
    private static final int MAX_FLICK_TICKS = 20;
    private static final float MIN_DEGREES_PER_TICK = 5.0f;
    private static final double DEGREES_PER_MOUSE_UNIT = 0.15;

    private final List<List<Float>> flicks = new ArrayList<>();
    private final List<Float> recording = new ArrayList<>();
    private double mouseYaw;
    private double mousePitch;
    private int replayFlick;
    private int replayTick;
    private boolean replayed;
    private float averageSpeed;
    private float peakSpeed;

    public void addMouseMovement(double deltaYaw, double deltaPitch) {
        mouseYaw += deltaYaw * DEGREES_PER_MOUSE_UNIT;
        mousePitch += deltaPitch * DEGREES_PER_MOUSE_UNIT;
    }

    public void tick(boolean record) {
        advanceReplay();

        float speed = (float) Math.hypot(mouseYaw, mousePitch);
        mouseYaw = 0.0;
        mousePitch = 0.0;

        if (!record) {
            recording.clear();
            return;
        }

        boolean fastEnough = speed >= MIN_DEGREES_PER_TICK;
        if (fastEnough)
            recording.add(speed);
        if (!fastEnough || recording.size() >= MAX_FLICK_TICKS)
            finishFlick();
    }

    public int recordedFlicks() {
        return flicks.size();
    }

    public boolean isReady() {
        return flicks.size() >= REQUIRED_FLICKS;
    }

    public float speed() {
        replayed = true;
        return flicks.get(replayFlick).get(replayTick);
    }

    public float relativeSpeed() {
        return speed() / peakSpeed;
    }

    public float averageSpeed() {
        return averageSpeed;
    }

    private void advanceReplay() {
        if (replayed && ++replayTick >= flicks.get(replayFlick).size()) {
            replayTick = 0;
            replayFlick = (replayFlick + 1) % flicks.size();
        }
        replayed = false;
    }

    private void finishFlick() {
        if (recording.isEmpty())
            return;

        flicks.add(List.copyOf(recording));
        recording.clear();
        if (flicks.size() > MAX_FLICKS)
            dropOldestFlick();

        var speeds = flicks.stream().flatMap(List::stream).mapToDouble(Float::doubleValue).summaryStatistics();
        averageSpeed = (float) speeds.getAverage();
        peakSpeed = (float) speeds.getMax();
    }

    private void dropOldestFlick() {
        flicks.removeFirst();
        if (replayFlick > 0)
            replayFlick--;
        else
            replayTick = 0;
    }

    private static void recordFlick(AimHistory history, double... degrees) {
        for (double speed : degrees) {
            history.addMouseMovement(-speed * 0.8 / DEGREES_PER_MOUSE_UNIT, speed * 0.6 / DEGREES_PER_MOUSE_UNIT);
            history.tick(true);
        }
        history.tick(true);
    }

    public static void main(String[] args) {
        AimHistory history = new AimHistory();
        for (int i = 0; i < REQUIRED_FLICKS; i++) {
            assert !history.isReady();
            recordFlick(history, 40, 20 + i * 0.1, 30, 40, 4, 4, 4, 4, 4);
        }
        assert history.isReady();
        assert history.averageSpeed() > 32.5f && history.averageSpeed() < 35.0f;

        for (int i = 0; i < REQUIRED_FLICKS * 2; i++) {
            float[] expected = {40.0f, 20.0f + i % REQUIRED_FLICKS * 0.1f, 30.0f, 40.0f};
            for (float speed : expected) {
                history.tick(false);
                history.tick(false);
                assert Math.abs(history.speed() - speed) < 1.0e-3f;
                assert Math.abs(history.relativeSpeed() - speed / 40.0f) < 1.0e-3f;
            }
        }

        for (int i = 0; i < MAX_FLICKS * 3; i++) {
            recordFlick(history, 40, 20, 30, 40);
            assert history.recordedFlicks() == Math.min(REQUIRED_FLICKS + i + 1, MAX_FLICKS);
            assert history.speed() >= MIN_DEGREES_PER_TICK;
        }

        AimHistory ignored = new AimHistory();
        for (int i = 0; i < 200; i++) {
            recordFlick(ignored, 2, 4, 4, 4, 2);
            ignored.addMouseMovement(400, 100);
            ignored.tick(false);
        }
        assert ignored.flicks.isEmpty();

        AimHistory counted = new AimHistory();
        recordFlick(counted, 40);
        assert counted.recordedFlicks() == 1;
        double[] twoSeconds = new double[MAX_FLICK_TICKS * 2];
        Arrays.fill(twoSeconds, 20);
        recordFlick(counted, twoSeconds);
        assert counted.recordedFlicks() == 3;
    }
}
