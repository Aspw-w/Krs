package com.instrumentalist.krs.utils.navigation;

public interface NavGoal {
    double CARDINAL = 4.0D;
    double DIAGONAL = CARDINAL * 1.41421356D;
    double UP = 2.5D;
    double DOWN = 2.0D;

    boolean reached(int x, int y, int z);

    double heuristic(int x, int y, int z);

    double distance(double x, double y, double z);

    static double horizontal(int dx, int dz) {
        int ax = Math.abs(dx);
        int az = Math.abs(dz);
        int diagonal = Math.min(ax, az);
        return (ax + az - diagonal * 2) * CARDINAL + diagonal * DIAGONAL;
    }

    static double vertical(int dy) {
        return dy > 0 ? dy * UP : -dy * DOWN;
    }

    static double distanceToFeet(int x, int y, int z, double px, double py, double pz) {
        double dx = x + 0.5D - px;
        double dy = y - py;
        double dz = z + 0.5D - pz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    record Block(int x, int y, int z) implements NavGoal {
        @Override
        public boolean reached(int px, int py, int pz) {
            return px == x && py == y && pz == z;
        }

        @Override
        public double heuristic(int px, int py, int pz) {
            return horizontal(x - px, z - pz) + vertical(y - py);
        }

        @Override
        public double distance(double px, double py, double pz) {
            return distanceToFeet(x, y, z, px, py, pz);
        }
    }

    record Column(int x, int z) implements NavGoal {
        @Override
        public boolean reached(int px, int py, int pz) {
            return px == x && pz == z;
        }

        @Override
        public double heuristic(int px, int py, int pz) {
            return horizontal(x - px, z - pz);
        }

        @Override
        public double distance(double px, double py, double pz) {
            double dx = x + 0.5D - px;
            double dz = z + 0.5D - pz;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    record Level(int y) implements NavGoal {
        @Override
        public boolean reached(int px, int py, int pz) {
            return py == y;
        }

        @Override
        public double heuristic(int px, int py, int pz) {
            return vertical(y - py);
        }

        @Override
        public double distance(double px, double py, double pz) {
            return Math.abs(y - py);
        }
    }

    record Near(int x, int y, int z, int radius) implements NavGoal {
        @Override
        public boolean reached(int px, int py, int pz) {
            int dx = px - x;
            int dy = py - y;
            int dz = pz - z;
            return Math.abs(dy) <= 1 && dx * dx + dz * dz <= radius * radius;
        }

        @Override
        public double heuristic(int px, int py, int pz) {
            int dx = x - px;
            int dz = z - pz;
            int ax = Math.max(0, Math.abs(dx) - radius);
            int az = Math.max(0, Math.abs(dz) - radius);
            int dy = y - py;
            int ay = Math.abs(dy) <= 1 ? 0 : dy - Integer.signum(dy);
            return horizontal(ax, az) + vertical(ay);
        }

        @Override
        public double distance(double px, double py, double pz) {
            return distanceToFeet(x, y, z, px, py, pz);
        }
    }
}
