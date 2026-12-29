package com.s3g.midixy;

import java.io.*;
import java.util.Arrays;
import java.util.Locale;
import static com.s3g.midixy.RoutPercussionMix.Parameter;

/** One scene-owned insert per strip. The first two parameter indices are stable Control Clip targets. */
final class RoutInsert {
    static final int PRIMARY = 0, SECONDARY = 1;
    enum Type {
        OFF(-1, -1),
        ROTARY(0, 3, rate(80), percent("MIX", 65), percent("DEPTH", 70), percent("SPREAD", 100),
                new Parameter("RAMP", 20, 4000, 650), new Parameter("BALANCE", -100, 100, 0),
                new Parameter("CROSSOVER", 100, 2400, 800)),
        PHASER(1, 4, rate(35), percent("MIX", 50), percent("DEPTH", 75), percent("SPREAD", 60),
                new Parameter("CENTER", 150, 2200, 750), new Parameter("FEEDBACK", 0, 78, 30)),
        CHORUS(2, 5, rate(65), percent("MIX", 45), percent("DEPTH", 65), percent("SPREAD", 90),
                new Parameter("DELAY", 5, 25, 14), new Parameter("FEEDBACK", 0, 65, 12)),
        COMB(6, 7, new Parameter("TUNE", 24, 96, 48), percent("MIX", 55),
                new Parameter("DECAY", 20, 1800, 380), percent("DAMP", 30)),
        ENV_FILTER(8, 9, new Parameter("CUTOFF", 280, 1270, 600), new Parameter("ENV AMOUNT", -100, 100, 70),
                percent("RESONANCE", 35), new Parameter("ATTACK", 1, 250, 8),
                new Parameter("RELEASE", 10, 1500, 160), new Parameter("MODE", 0, "LP", "BP"), percent("MIX", 100));

        private static Parameter rate(int initial) { return new Parameter("RATE", 5, 1000, initial); }
        private static Parameter percent(String label, int initial) { return new Parameter(label, 0, 100, initial); }

        final Parameter[] fields;
        // Stable blocks in recorded Control Clip addresses, including the original six blocks.
        final int nodeClip, pathClip;
        Type(int nodeClip, int pathClip, Parameter... fields) {
            this.nodeClip = nodeClip;
            this.pathClip = pathClip;
            this.fields = fields;
        }
        String label() { return this == ENV_FILTER ? "ENV FILTER" : name(); }
    }

    static final Type[] TYPES = Type.values();
    static final RoutInsert OFF = new RoutInsert(Type.OFF, false, new int[0]);
    final Type type;
    final boolean bypass;
    private final int[] values;

    private RoutInsert(Type type, boolean bypass, int[] values) {
        this.type = type;
        this.bypass = bypass;
        this.values = values;
    }

    static RoutInsert select(Type type) {
        if (type == Type.OFF) return OFF;
        int[] values = new int[type.fields.length];
        for (int i = 0; i < values.length; i++) values[i] = type.fields[i].initial;
        return new RoutInsert(type, false, values);
    }

    RoutInsert bypassed(boolean value) { return new RoutInsert(type, value, values); }
    int value(int i) { return values[i]; }
    RoutInsert edit(int i, int value) {
        Parameter field = type.fields[i];
        if (value < field.min || value > field.max) throw new IllegalArgumentException(field.label);
        if (values[i] == value) return this;
        int[] copy = values.clone();
        copy[i] = value;
        return new RoutInsert(type, bypass, copy);
    }
    static double hz(double note) { return 440 * Math.pow(2, (note - 69) / 12); }

    int wetPercent(int secondary) { return type == Type.ENV_FILTER ? value(6) : secondary; }

    static String format(Type type, int i, int value) {
        if (type == Type.COMB) {
            if (i == PRIMARY) return RoutSynth.name(value) + " / " + Math.round(hz(value)) + " Hz";
            return i == 2 ? value + " ms" : value + "%";
        }
        if (type == Type.ENV_FILTER) {
            if (i == PRIMARY) return Math.round(hz(value * .1)) + " Hz";
            if (i == SECONDARY && value > 0) return "+" + value + "%";
            if (i == 3 || i == 4) return value + " ms";
            if (i == 5) return type.fields[i].choices[value];
            return value + "%";
        }
        if (i == PRIMARY) return String.format(Locale.US, "%.2f Hz", value * .01f);
        if (type == Type.ROTARY && i == 4 || type == Type.CHORUS && i == 4) return value + " ms";
        if (type == Type.ROTARY && i == 6 || type == Type.PHASER && i == 4) return value + " Hz";
        return value + "%";
    }
    @Override public boolean equals(Object other) {
        if (!(other instanceof RoutInsert)) return false;
        RoutInsert s = (RoutInsert)other;
        return type == s.type && bypass == s.bypass && Arrays.equals(values, s.values);
    }
    @Override public int hashCode() { return 31 * (31 * type.ordinal() + (bypass ? 1 : 0)) + Arrays.hashCode(values); }

    static RoutInsert[] slots() {
        RoutInsert[] slots = new RoutInsert[GestureEngine.LANES];
        Arrays.fill(slots, OFF);
        return slots;
    }
    static boolean usedFrom(RoutInsert[] slots, Type first) {
        for (RoutInsert s : slots) if (s.type.ordinal() >= first.ordinal()) return true;
        return false;
    }
    static void write(DataOutputStream out, RoutInsert[] slots) throws IOException {
        for (RoutInsert s : slots) {
            out.writeByte(s.type.ordinal());
            if (s.type == Type.OFF) continue;
            out.writeBoolean(s.bypass);
            for (int value : s.values) out.writeShort(value);
        }
    }
    static void read(DataInputStream in, RoutInsert[] slots) throws IOException {
        for (int i = 0; i < slots.length; i++) {
            int id = in.readUnsignedByte();
            if (id >= TYPES.length) throw new IOException("Unknown strip insert");
            Type type = TYPES[id];
            if (type == Type.OFF) { slots[i] = OFF; continue; }
            boolean bypass = in.readBoolean();
            int[] values = new int[type.fields.length];
            for (int j = 0; j < values.length; j++) {
                Parameter p = type.fields[j];
                values[j] = in.readShort();
                if (values[j] < p.min || values[j] > p.max) throw new IOException("Invalid insert " + p.label);
            }
            slots[i] = new RoutInsert(type, bypass, values);
        }
    }
}
