package com.s3g.midixy;

import java.util.Arrays;

/** Saved reference for one SYNTH path. The observed groove belongs to live playback only. */
final class RoutPercLink {
    static final int MAX_CYCLES = 32;
    static final int MAX_CAPTURE_MS = 240_000;
    static final int DRAW_POINT_BUDGET = 10_000;
    static final RoutPercLink OFF = new RoutPercLink(-1, 1, -1, 50);
    final int source, cycles, node, pull;

    RoutPercLink(int source, int cycles, int node, int pull) {
        this.source = source;
        this.cycles = cycles;
        this.node = node;
        this.pull = pull;
    }

    static boolean legacyCycles(int value) {
        return value == 1 || value == 2 || value == 4;
    }

    boolean same(RoutPercLink other) {
        return source == other.source && cycles == other.cycles && node == other.node && pull == other.pull;
    }

    /** Hits have scheduled deadlines, which can be out of order across paths and grids. */
    static final class History {
        private static final int CAPACITY = 4096;
        final double since;
        private final RoutPercussion.Hit[] events = new RoutPercussion.Hit[CAPACITY];
        private final byte[] paths = new byte[CAPACITY];
        private int write, count;

        History(double now) { since = now; }

        void add(int path, RoutPercussion.Hit hit) {
            events[write] = hit;
            paths[write] = (byte) path;
            write = (write + 1) % CAPACITY;
            count = Math.min(CAPACITY, count + 1);
        }

        void read(Player player, double start, double end, RoutPercLink link) {
            player.hitCount = 0;
            if (start + 1 < since || start >= end) return;
            for (int i = 0; i < count; i++) {
                RoutPercussion.Hit hit = events[i];
                if (hit.at < start || hit.at >= end || !hit.valid()) continue;
                if (link.node < 0 ? paths[i] != link.source % GestureEngine.LANES : hit.pad != link.node) continue;
                if (player.hitCount == player.hits.length) player.hits = Arrays.copyOf(player.hits, player.hitCount * 2);
                player.hits[player.hitCount++] = (hit.at - start) / (end - start);
            }
            Arrays.sort(player.hits, 0, player.hitCount);
        }
    }

    static final class Player {
        private History history;
        private int source = -1, cycles, node;
        private long pass = Long.MIN_VALUE;
        private double boundary, previousPhase = -1;
        private double[] hits = new double[16];
        private int hitCount;
        // Actual pitch-cell entries observed on the previous traversal of the transformed DRAW path.
        private double[] entries = new double[16], collecting = new double[16];
        private int entryCount, collected, previousNote;
        double phase, period, radius, strength;
        long cycle;

        void clear() {
            history = null;
            pass = Long.MIN_VALUE;
            hitCount = entryCount = collected = 0;
            previousPhase = -1;
        }

        void advance(RoutPercLink link, History stream, double origin, double duration, double now, float bpm) {
            period = duration;
            double position = Math.max(0, (now - origin) / duration);
            cycle = (long) Math.floor(position);
            phase = position - cycle;
            double start = origin + cycle * duration;
            if (history != stream || source != link.source || cycles != link.cycles || node != link.node) {
                clear();
                history = stream;
                source = link.source;
                cycles = link.cycles;
                node = link.node;
            }
            if (cycle != pass || Math.abs(start - boundary) > 1) {
                boolean consecutive = cycle == pass + 1 && start > boundary;
                double[] old = entries;
                entries = collecting;
                collecting = old;
                entryCount = consecutive ? collected : 0;
                collected = 0;
                previousPhase = -1;
                stream.read(this, consecutive ? boundary : start - period, start, link);
                boundary = start;
                pass = cycle;
            }
            strength = link.pull / 100d;
            radius = Math.min(.125, Math.min(75, 7500d / bpm) / period);
        }

        // Midpoints between neighbouring note entries keep short pickups in their original order.
        double attack(double at, double lower, double upper) {
            if (hitCount == 0 || strength == 0 || at <= 0 || at >= 1) return at;
            int p = Arrays.binarySearch(hits, 0, hitCount, at);
            if (p >= 0) return at;
            p = -p - 1;
            double hit = p == hitCount || p > 0 && at - hits[p - 1] <= hits[p] - at ? hits[p - 1] : hits[p];
            if (Math.abs(hit - at) > radius) return at;
            return at + strength * (Math.max(lower, Math.min(upper, hit)) - at);
        }

        private double mapped(int i) {
            double at = entries[i];
            double prev = i == 0 ? 0 : entries[i - 1];
            double next = i + 1 == entryCount ? 1 : entries[i + 1];
            return attack(at, at - .49 * (at - prev), at + .49 * (next - at));
        }

        /** Map the reference clock back into the original stroke. Both drawing and sound read this position. */
        double drawnPhase() {
            if (hitCount == 0 || entryCount == 0 || strength == 0) return phase;
            int lo = 0, hi = entryCount;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (mapped(mid) <= phase) lo = mid + 1;
                else hi = mid;
            }
            double from = lo == 0 ? 0 : entries[lo - 1], to = lo == entryCount ? 1 : entries[lo];
            double a = lo == 0 ? 0 : mapped(lo - 1), b = lo == entryCount ? 1 : mapped(lo);
            return from + (phase - a) * (to - from) / (b - a);
        }

        void observe(GestureEngine bank, GestureEngine.Lane lane, double readPhase, int note) {
            if (previousPhase >= 0 && previousPhase < readPhase && previousNote != note && collected < 4096) {
                double a = previousPhase, b = readPhase;
                for (int i = 0; i < 6; i++) {
                    double middle = (a + b) * .5;
                    if (bank.linkDrawPitch(lane, middle) == previousNote) a = middle;
                    else b = middle;
                }
                if (b > 0 && b < 1 && (collected == 0 || b > collecting[collected - 1])) {
                    if (collected == collecting.length) collecting = Arrays.copyOf(collecting, collected * 2);
                    collecting[collected++] = b;
                }
            }
            previousNote = note;
            previousPhase = readPhase;
        }
    }
}
