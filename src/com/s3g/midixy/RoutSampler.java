package com.s3g.midixy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** A SAMPLE bank. Nodes have independent engines and can share the bank's WAV. */
final class RoutSampler {
    enum Engine {
        ONESHOT("Oneshot"), SLICER("Slicer"), GRAINS("Grains"), WAVESETS("Wavesets"), FORMANT("Formant");

        boolean strikeEngine() { return this == GRAINS || this == WAVESETS || this == FORMANT; }
        final String label;
        Engine(String label) { this.label = label; }
    }

    enum Mode {
        SHOT("Forward"), LOOP("Loop"), REVERSE("Reverse");
        final String label;
        Mode(String label) { this.label = label; }
    }

    // Append controls to preserve scene, preset and automation IDs.
    enum Control {
        SLICE("SLICE", 1, 128, 1, true),
        MODE("PLAY", 0, 2, 0, true),
        SPEED("SPEED", 25, 400, 100, false),
        RANDOM("JITTER", 0, 24, 0, false),
        HITS("HITS", 1, 8, 1, true),
        SPACING("SPACING", 10, 250, 45, false),
        STUTTER("STUTTER", 0, 250, 0, false),
        LOOP_TIME("LOOP TIME", 20, 4000, 350, false),
        FX_CHANCE("FX CHANCE", 0, 100, 100, false),
        START("START", 0, 999, 0, false),
        LENGTH("LENGTH", 1, 1000, 1000, false),
        LOOP_FROM("LOOP FROM", 0, 999, 0, false),
        AMP_ATTACK("ATTACK", 0, 1000, 0, false),
        AMP_DECAY("DECAY", 0, 4000, 80, false),
        AMP_SUSTAIN("SUSTAIN", 0, 100, 100, false),
        AMP_RELEASE("RELEASE", 0, 4000, 0, false),
        AMP_CURVE("ATTACK CURVE", -100, 100, 0, false),
        GATE("GATE", 0, 30000, 0, false),
        FILTER_ATTACK("ATTACK", 0, 1000, 0, false),
        FILTER_DECAY("DECAY", 0, 4000, 90, false),
        FILTER_SUSTAIN("SUSTAIN", 0, 100, 0, false),
        FILTER_RELEASE("RELEASE", 0, 4000, 60, false),
        FILTER_CURVE("ATTACK CURVE", -100, 100, 0, false),
        CUTOFF("CUTOFF", 0, 1000, 1000, false),
        RESONANCE("RESONANCE", 0, 100, 0, false),
        PEAK_CUTOFF("PEAK CUTOFF", 0, 1001, 0, false),
        FILTER_AMOUNT("ENV AMOUNT", -100, 100, 0, false),
        SPACING_DIVISION("DIVISION", 0, 7, 0, true),
        BURST_WEIGHT("BURST WEIGHT", 0, 100, 100, false),
        STUTTER_WEIGHT("STUTTER WEIGHT", 0, 100, 100, false),
        JITTER_WEIGHT("JITTER WEIGHT", 0, 100, 100, false),
        SLICE_WALK("WALK", 0, 3, 0, true),
        WALK_WEIGHT("WALK WEIGHT", 0, 100, 100, false),
        ACCENT("ACCENT", -100, 100, 0, false),
        ACCENT_WEIGHT("ACCENT WEIGHT", 0, 100, 100, false),
        FLIP("FLIP", 0, 2, 0, true),
        FLIP_WEIGHT("FLIP WEIGHT", 0, 100, 100, false),
        RETRIGGER("RETRIGGER", 0, 1, 0, true),
        CHOKE("CHOKE", 0, 4, 0, true),
        JOIN("JOIN", 0, 100, 0, false),
        PRE_ROLL("PRE-ROLL", 0, 30, 0, false),
        ADVANCE("ADVANCE", 0, 2, 0, true),
        ADVANCE_SPAN("SPAN", 0, RoutSliceSample.MAX_SLICES, 0, true),
        TRIM_START("WAVE START", -1, RoutSliceSample.MAX_SECONDS * 96000, -1, true),
        TRIM_END("WAVE END", -1, RoutSliceSample.MAX_SECONDS * 96000, -1, true),
        TRIM_LOOP("WAVE LOOP", -1, RoutSliceSample.MAX_SECONDS * 96000, -1, true),
        BODY_POS("POSITION", 0, 100, 20, false),
        HIT_TAIL("TAIL", 12, 4000, 190, false),
        PATH_DEPTH("PATH DEPTH", 0, 100, 40, false),
        SEED("SEED", 1, 999, 1, true),
        ATTACK_MIX("ATTACK MIX", 0, 100, 70, false),
        GRAIN_SIZE("GRAIN SIZE", 3, 1000, 17, false),
        DENSITY("DENSITY", 1, 150, 80, false),
        SCATTER("SCATTER", 0, 100, 14, false),
        PITCH_SPREAD("PITCH SPREAD", 0, 24, 2, false),
        WINDOW("WINDOW", 0, 6, 0, true),
        CYCLES("CYCLES", 1, 32, 4, true),
        REPEATS("REPEATS", 1, 16, 4, true),
        STRIDE("STRIDE", 1, 16, 1, true),
        DIRECTION("DIRECTION", 0, 2, 0, true),
        PITCH_DROP("PITCH DROP", 0, 24, 7, false),
        CYCLE_JOIN("JOIN", 0, 100, 90, false),
        WANDER("WANDER", 0, 100, 0, false),
        ORIGIN("ORIGIN", 1, "Freeze", "Scan", "Cloud", "Slice"),
        TRAVEL("TRAVEL", -400, 400, 100, false),
        FIELD("FIELD", 1, 100, 100, false),
        REGIONS("REGIONS", 1, 64, 8, true),
        GRAIN_PROCESS("PROCESS", 0, "Ordinary", "Stutter", "Shrink", "Doublets", "Sorter"),
        PROCESS_AMT("AMOUNT", 0, 100, 65, false),
        STEP_ORIGIN("ADVANCE", 0, "Scan", "Per grain"),
        QUALITY("VOICES", 1, "4", "8", "16"),
        SPRAY_BIAS("SPRAY BIAS", 0, "Around", "Ahead", "Behind"),
        REVERSE_CHANCE("REVERSE", 0, 100, 0, false),
        SIZE_VAR("SIZE VAR", 0, 100, 0, false),
        LEVEL_VAR("LEVEL VAR", 0, 100, 0, false),
        STEREO("STEREO", 0, 100, 0, false),
        TIME_SCATTER("TIME SCATTER", 0, 100, 0, false),
        WINDOW_SKEW("WIN SKEW", -95, 95, 0, false),
        CYCLE_PROCESS("PROCESS", 0, "Repeat", "Omit", "Replace", "Envelope", "Multiply", "Interpolate",
                "Fractal", "Harmonic", "Group reverse", "Cycle reverse"),
        CYCLE_DEPTH("DEPTH", 0, 100, 70, false),
        CYCLE_ORDER("CYCLE ORDER", 0, "Forward", "Reverse", "Pendulum", "Shuffle"),
        CYCLE_ADVANCE("ADVANCE", 1, "Cycle stride", "Stretch", "Preserve", "Hold"),
        DETAIL("DETAIL", 0, "Raw", "8 kHz", "4 kHz", "1 kHz", "250 Hz"),
        FORM_SHIFT("FORM SHIFT", -24, 24, 0, false),
        FORM_TUNE("NOTE LOCK", 0, 100, 100, false),
        FORM_OVERLAP("OVERLAP", 100, 400, 200, false),
        FORM_SMOOTH("PERIOD SLEW", 0, 160, 20, false),
        FORM_ROUGH("ROUGH", 0, 100, 0, false),
        FORM_SUB("SUB", 0, 100, 0, false),
        FORM_GLIDE("GLIDE", 0, 1200, 0, false),
        FORM_TRACE("TRACE", 0, 100, 0, false);

        final String label;
        final int min, max, initial;
        final boolean discrete;

        private final String[] choices;

        Control(String label, int initial, String... choices) {
            this.label = label;
            this.min = 0;
            this.max = choices.length - 1;
            this.initial = initial;
            this.discrete = true;
            this.choices = choices;
        }

        Control(String label, int min, int max, int initial, boolean discrete) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.initial = initial;
            this.discrete = discrete;
            this.choices = null;
        }

        boolean curvedSlider() {
            switch (this) {
                case AMP_ATTACK: case AMP_DECAY: case AMP_RELEASE: case GATE:
                case FILTER_ATTACK: case FILTER_DECAY: case FILTER_RELEASE: case HIT_TAIL: case GRAIN_SIZE: case FORM_GLIDE: return true;
                default: return false;
            }
        }

        String format(int value) {
            if (choices != null) return choices[value];
            switch (this) {
                case FORM_SHIFT: return (value > 0 ? "+" : "") + value + " st";
                case FORM_TUNE: case FORM_ROUGH: case FORM_SUB: case FORM_TRACE: return value + "%";
                case FORM_GLIDE: return value == 0 ? "OFF" : value + " ms";
                case FORM_OVERLAP: return String.format(java.util.Locale.ROOT, "%.2f×", value * .01);
                case FORM_SMOOTH: return value + " ms";
                case MODE: return MODES[value].label;
                case WINDOW: return WINDOWS[value];
                case DIRECTION: return DIRECTIONS[value];
                case GRAIN_SIZE: case HIT_TAIL: return value + " ms";
                case DENSITY: return value + " Hz";
                case PITCH_SPREAD: return "±" + value + " st";
                case PITCH_DROP: return value + " st";
                case ATTACK_MIX: case SCATTER: case BODY_POS: case PATH_DEPTH:
                case TRAVEL: case FIELD: case PROCESS_AMT: case REVERSE_CHANCE: case SIZE_VAR: case LEVEL_VAR:
                case STEREO: case TIME_SCATTER: case WINDOW_SKEW: case CYCLE_DEPTH: case CYCLE_JOIN: case WANDER: return value + "%";
                case SPACING_DIVISION: return DIVISIONS[value];
                case SLICE_WALK: return WALKS[value].name();
                case FLIP: return FLIPS[value].name();
                case RETRIGGER: return value == 0 ? "RESTART" : "OVERLAP";
                case CHOKE: return value == 0 ? "OFF" : Integer.toString(value);
                case ADVANCE: return value == 0 ? "OFF" : WALKS[value].name();
                case ADVANCE_SPAN: return value == 0 ? "TO END" : Integer.toString(value);
                case JOIN: case PRE_ROLL: return value == 0 ? "OFF" : value + " ms";
                case TRIM_START: case TRIM_END: case TRIM_LOOP: return value < 0 ? "SLIDER" : value + " fr";
                case SPEED: case FX_CHANCE: case AMP_SUSTAIN: case FILTER_SUSTAIN:
                case BURST_WEIGHT: case STUTTER_WEIGHT: case JITTER_WEIGHT:
                case WALK_WEIGHT: case ACCENT_WEIGHT: case FLIP_WEIGHT:
                case RESONANCE: case FILTER_AMOUNT: return value + "%";
                case ACCENT: return value == 0 ? "FLAT" : (value > 0 ? "RISE " : "FALL ") + Math.abs(value) + "%";
                case AMP_CURVE: case FILTER_CURVE:
                    return value == 0 ? "LINEAR" : (value > 0 ? "FAST " : "SLOW ") + Math.abs(value) + "%";
                case CUTOFF: return value == max ? "OPEN" : Math.round(RoutModulation.cutoffHz(value * .001f)) + " Hz";
                case PEAK_CUTOFF:
                    return value == 0 ? "OFF" : Math.round(RoutModulation.cutoffHz((value - 1) * .001f)) + " Hz";
                case GATE: return value == 0 ? "FULL" : value + " ms";
                case START: case LENGTH: case LOOP_FROM:
                    return (value / 10) + "." + (value % 10) + "%";
                case RANDOM: return "±" + value + " st";
                case STUTTER: if (value == 0) return "OFF";
                case SPACING: case LOOP_TIME: case AMP_ATTACK: case AMP_DECAY: case AMP_RELEASE:
                case FILTER_ATTACK: case FILTER_DECAY: case FILTER_RELEASE: return value + " ms";
                default: return Integer.toString(value);
            }
        }

        boolean hasChoices() {
            return choices != null || this == MODE || this == WINDOW || this == DIRECTION || this == SPACING_DIVISION || this == SLICE_WALK || this == FLIP
                    || this == RETRIGGER || this == CHOKE || this == ADVANCE;
        }
    }

    private enum Walk {
        SAME, NEXT, PREV, RAND;

        int next(int slice, int count, ThreadLocalRandom random) {
            switch (this) {
                case NEXT: return (slice + 1) % count;
                case PREV: return (slice + count - 1) % count;
                case RAND: return count == 1 ? slice : (slice + 1 + random.nextInt(count - 1)) % count;
                default: return slice;
            }
        }
    }

    private enum Flip {
        KEEP, ALT, LAST;

        Mode mode(Mode base, int index, int hits) {
            boolean flip = index > 0 && (this == ALT && (index & 1) != 0 || this == LAST && index == hits - 1);
            return !flip ? base : base == Mode.REVERSE ? Mode.SHOT : Mode.REVERSE;
        }
    }

    static final Control[] CONTROLS = Control.values();
    private static final Engine[] ENGINES = Engine.values();
    private static final Mode[] MODES = Mode.values();
    private static final Walk[] WALKS = Walk.values();
    private static final Flip[] FLIPS = Flip.values();
    private static final String[] WINDOWS = {"Hann", "Triangle", "Tukey", "Parzen", "Sine", "Gaussian", "Bell"};
    private static final String[] DIRECTIONS = {"Forward", "Backward", "Pendulum"};
    static final int FIRST_TRACE = Control.FORM_GLIDE.ordinal();
    static final int FIRST_FORMANT = Control.FORM_SHIFT.ordinal();
    static final int FIRST_PROCESS = Control.ORIGIN.ordinal();
    static final int FIRST_STRIKE = Control.BODY_POS.ordinal();
    private static final String[] DIVISIONS = {"MS", "1/64", "1/32T", "1/32", "1/16T", "1/16", "1/8T", "1/8"};
    private static final double[] DIVISION_BEATS = {0, 1d / 16, 1d / 12, 1d / 8, 1d / 6, 1d / 4, 1d / 3, 1d / 2};
    static final int LEGACY_CONTROLS = 8;
    static final int FIRST_WEIGHTED_BRUSH = Control.SPACING_DIVISION.ordinal();
    static final int FIRST_PLAYBACK = Control.RETRIGGER.ordinal();
    private static final int FIRST_CONTOUR = Control.AMP_ATTACK.ordinal();
    private static final int DEFAULT_GRID = 16, FILE_MARKERS = 0, TRANSIENTS = 129, EDITED = 130;
    static final int BANK_SOURCE = -1;
    private final int[][] brushes = new int[RoutPercussion.PADS][CONTROLS.length];
    boolean cells;
    private final Engine[] cellEngines = new Engine[RoutPercussion.PADS];
    private final CellGate[] gates = new CellGate[RoutPercussion.PADS];
    private final Engine[] engines = new Engine[RoutPercussion.PADS];
    private final Source[] nodeSources = new Source[RoutPercussion.PADS];
    private final RoutPercussion.Generation[] generations = new RoutPercussion.Generation[RoutPercussion.PADS];
    private final SliceCursor[] cursors = new SliceCursor[RoutPercussion.PADS];
    Source shared;
    boolean enabled;

    RoutSampler() {
        Arrays.fill(engines, Engine.ONESHOT);
        Arrays.setAll(generations, i -> new RoutPercussion.Generation());
        Arrays.setAll(cursors, i -> new SliceCursor());
        for (int zone = 0; zone < brushes.length; zone++) {
            for (Control control : CONTROLS) set(zone, control, initial(zone, control));
        }
    }

    static int initial(int zone, Control control) { return control == Control.SLICE ? zone + 1 : control.initial; }
    int get(int zone, Control control) { return brushes[zone][control.ordinal()]; }
    void set(int zone, Control control, int value) {
        if (get(zone, control) != value
                && (control == Control.SLICE || control == Control.ADVANCE || control == Control.ADVANCE_SPAN)) {
            cursors[zone].direction = -1;
        }
        brushes[zone][control.ordinal()] = value;
    }
    Engine engine(int zone) {
        if (!cells) return engines[zone];
        if (cellEngines[zone] != null) return cellEngines[zone];
        return engines[zone].strikeEngine() ? engines[zone] : (synthParameters ? Engine.WAVESETS : Engine.GRAINS);
    }

    boolean hasCellLayout() {
        if (cells) return true;
        for (Engine type : cellEngines) if (type != null) return true;
        return false;
    }

    void releaseCells() {
        for (int path = 0; path < gates.length; path++) liftCell(path);
    }

    void liftCell(int path) {
        if (gates[path] != null) gates[path].released = true;
        gates[path] = null;
    }

    void setCells(boolean active) {
        if (active == cells) return;
        releaseCells();
        for (int path = 0; path < engines.length; path++) {
            if (active && cellEngines[path] == null)
                cellEngines[path] = engines[path].strikeEngine() ? engines[path] : (synthParameters ? Engine.WAVESETS : Engine.GRAINS);
            generations[path].cancel();
        }
        cells = active;
    }
    void setEngine(int zone, Engine engine) {
        if (cells && !engine.strikeEngine()) throw new IllegalArgumentException("Choose a pitched WAV engine");
        if (engine(zone) != engine) generations[zone].cancel();
        if (cells) cellEngines[zone] = engine;
        else engines[zone] = engine;
    }
    boolean hasNodeSource(int zone) { return nodeSources[zone] != null; }
    Source source(int zone) { return nodeSources[zone] != null ? nodeSources[zone] : shared; }

    void resetAdvance() {
        for (SliceCursor cursor : cursors) cursor.direction = -1;
    }

    void setSource(int zone, Source source) {
        if (zone == BANK_SOURCE) {
            if (shared != source) {
                for (int node = 0; node < nodeSources.length; node++) {
                    if (nodeSources[node] == null) {
                        generations[node].cancel();
                        if (!sameSample(shared, source)) clearTrim(node);
                    }
                }
            }
            shared = source;
        } else {
            if (nodeSources[zone] != source) {
                generations[zone].cancel();
                if (!sameSample(source(zone), source == null ? shared : source)) clearTrim(zone);
            }
            nodeSources[zone] = source;
        }
    }

    private static boolean sameSample(Source a, Source b) {
        return a == b || a != null && b != null && a.sample.id.equals(b.sample.id);
    }

    private void clearTrim(int zone) {
        set(zone, Control.TRIM_START, -1);
        set(zone, Control.TRIM_END, -1);
        set(zone, Control.TRIM_LOOP, -1);
    }

    void load(int zone, RoutSliceSample sample, String name) { setSource(zone, new Source(sample, name)); }

    int assignSlices(Source source, boolean sharedMap, int firstSlice, int firstNode, int count) {
        if (cells) return 0;
        int assigned = Math.min(count, Math.min(source.count() - firstSlice, engines.length - firstNode));
        if (assigned < 1) return 0;
        if (sharedMap) setSource(BANK_SOURCE, source);
        for (int i = 0; i < assigned; i++) {
            int node = firstNode + i;
            setSource(node, sharedMap ? null : source);
            setEngine(node, Engine.SLICER);
            set(node, Control.SLICE, firstSlice + i + 1);
        }
        return assigned;
    }

    boolean hasState() {
        if (enabled || shared != null || hasCellLayout()) return true;
        for (int zone = 0; zone < brushes.length; zone++) {
            if (engines[zone] != Engine.ONESHOT || nodeSources[zone] != null || hasBrush(zone)) return true;
        }
        return false;
    }

    private boolean hasBrush(int zone) {
        for (Control control : CONTROLS) if (get(zone, control) != initial(zone, control)) return true;
        return false;
    }

    boolean hasWeightedBrush() {
        return hasControlsFrom(FIRST_WEIGHTED_BRUSH);
    }

    boolean hasStrikeSettings() {
        for (Engine engine : engines) if (engine.strikeEngine()) return true;
        return hasControlsFrom(FIRST_STRIKE);
    }

    boolean hasFormantTrace() { return hasControlsFrom(FIRST_TRACE); }

    boolean hasFormant() {
        for (Engine type : cellEngines) if (type == Engine.FORMANT) return true;
        for (Engine type : engines) if (type == Engine.FORMANT) return true;
        return hasControlsFrom(FIRST_FORMANT);
    }

    boolean hasPlayback() {
        return hasControlsFrom(FIRST_PLAYBACK);
    }

    private boolean hasControlsFrom(int first) {
        for (int[] node : brushes) {
            for (int i = first; i < CONTROLS.length; i++) {
                if (node[i] != CONTROLS[i].initial) return true;
            }
        }
        return false;
    }

    void apply(RoutSampler other) {
        enabled = other.enabled;
        for (int node = 0; node < nodeSources.length; node++) {
            if (cells != other.cells || engine(node) != other.engine(node) || !sameSource(source(node), other.source(node))) {
                generations[node].cancel();
            }
        }
        cells = other.cells;
        System.arraycopy(other.cellEngines, 0, cellEngines, 0, cellEngines.length);
        shared = other.shared;
        System.arraycopy(other.engines, 0, engines, 0, engines.length);
        System.arraycopy(other.nodeSources, 0, nodeSources, 0, nodeSources.length);
        for (int zone = 0; zone < brushes.length; zone++) {
            System.arraycopy(other.brushes[zone], 0, brushes[zone], 0, CONTROLS.length);
        }
        resetAdvance();
    }

    boolean same(RoutSampler other) {
        return enabled == other.enabled && cells == other.cells && Arrays.equals(cellEngines, other.cellEngines) && sameSource(shared, other.shared)
                && sameNodes(other) && Arrays.deepEquals(brushes, other.brushes);
    }

    private boolean sameNodes(RoutSampler other) {
        if (!Arrays.equals(engines, other.engines)) return false;
        for (int zone = 0; zone < nodeSources.length; zone++) {
            if (!sameSource(nodeSources[zone], other.nodeSources[zone])) return false;
        }
        return true;
    }

    private static boolean sameSource(Source a, Source b) { return a == b || a != null && a.same(b); }

    boolean synthParameters;
    int parameter(int zone, Control control) {
        return synthParameters ? RoutParameterClips.sampleVoice(zone, control) : RoutParameterClips.brush(zone, control);
    }

    int value(int zone, Control control, RoutParameterClips clips, double time) {
        return clips.value(parameter(zone, control), time, get(zone, control));
    }

    int rangeStart(int zone, Source source, RoutParameterClips clips, double time) {
        if (engine(zone) == Engine.SLICER) return source.boundary(slice(zone, source, clips, time));
        int exact = value(zone, Control.TRIM_START, clips, time);
        if (exact >= 0) return Math.min(source.sample.frames() - 1, exact);
        return Math.min(source.sample.frames() - 1, (int) ((long) source.sample.frames()
                * value(zone, Control.START, clips, time) / 1000));
    }

    int rangeEnd(int zone, Source source, RoutParameterClips clips, double time, int start) {
        if (engine(zone) == Engine.SLICER) return source.boundary(slice(zone, source, clips, time) + 1);
        int exact = value(zone, Control.TRIM_END, clips, time);
        if (exact >= 0) return Math.max(start + 1, Math.min(source.sample.frames(), exact));
        int length = (int) ((long) source.sample.frames() * value(zone, Control.LENGTH, clips, time) / 1000);
        return Math.min(source.sample.frames(), start + Math.max(1, length));
    }

    int rangeLoop(int zone, RoutParameterClips clips, double time, int start, int end) {
        int exact = value(zone, Control.TRIM_LOOP, clips, time);
        if (exact >= 0) return Math.max(start, Math.min(end - 1, exact));
        return start + (int) ((long) (end - start) * value(zone, Control.LOOP_FROM, clips, time) / 1000);
    }

    private int slice(int zone, Source source, RoutParameterClips clips, double time) {
        return Math.min(source.count(), value(zone, Control.SLICE, clips, time)) - 1;
    }

    // Written once per connected pitch change and published atomically to the audio reader.
    static final class Bend {
        final double speed;
        final int milliseconds;
        Bend(double speed, int milliseconds) {
            this.speed = speed;
            this.milliseconds = milliseconds;
        }
    }

    static final class CellGate {
        int note;
        final int articulation, revision, kitRevision;
        volatile Bend bend;
        volatile int tracePercent;
        volatile boolean released;
        CellGate(int note, int articulation, int revision, int kitRevision) {
            this.note = note;
            this.articulation = articulation;
            this.revision = revision;
            this.kitRevision = kitRevision;
        }
    }

    void playCell(RoutPercussion kit, int path, int note, int velocity, int articulation,
                  GestureEngine.Sample point, double now, RoutParameterClips clips, RoutPercussion.HitSink output) {
        Source source = source(path);
        if (!cells || note == RoutSynth.REST || source == null) { liftCell(path); return; }
        CellGate previous = gates[path];
        if (previous != null && previous.articulation == articulation && previous.revision == generations[path].value
                && previous.kitRevision == kit.kitGeneration.value) {
            boolean formant = engine(path) == Engine.FORMANT;
            if (formant) {
                int trace = value(path, Control.FORM_TRACE, clips, now);
                if (trace != previous.tracePercent) previous.tracePercent = trace;
            }
            if (previous.note == note) return;
            if (!previous.released && formant) {
                int glide = value(path, Control.FORM_GLIDE, clips, now);
                if (glide > 0) {
                    previous.note = note;
                    previous.bend = new Bend(cellSpeed(path, note, clips, now), glide);
                    return;
                }
            }
        }
        liftCell(path);
        CellGate gate = new CellGate(note, articulation, generations[path].value, kit.kitGeneration.value);
        gates[path] = gate;
        startCell(kit, path, note, velocity, point, now, clips, output, gate, source);
    }

    CellGate auditionCell(RoutPercussion kit, int path, double now, RoutParameterClips clips, RoutPercussion.HitSink output) {
        Source source = source(path);
        if (source == null) return null;
        CellGate gate = new CellGate(60, 0, generations[path].value, kit.kitGeneration.value);
        startCell(kit, path, 60, 104, new GestureEngine.Sample(0, .5f, .5f, .6f, 0, 0), now, clips, output, gate, source);
        return gate;
    }

    private float cellSpeed(int path, int note, RoutParameterClips clips, double now) {
        return (float)(value(path, Control.SPEED, clips, now) * .01 * Math.pow(2, (note - 60) / 12d));
    }

    private void startCell(RoutPercussion kit, int path, int note, int velocity, GestureEngine.Sample point,
                           double now, RoutParameterClips clips, RoutPercussion.HitSink output, CellGate gate, Source source) {
        RoutPercussion.Hit hit = kit.cellHit(path, now, velocity / 127f, point);
        int lo = rangeStart(path, source, clips, now), hi = rangeEnd(path, source, clips, now, lo);
        float speed = cellSpeed(path, note, clips, now);
        int[] shape = contourBuffer();
        readContour(path, clips, now, shape);
        int bendTime = value(path, Control.HIT_TAIL, clips, now);
        RoutSampleStrike.Settings strike = new RoutSampleStrike.Settings(this, path, clips, now, hit);
        if (strike.formant != null) gate.tracePercent = strike.formant.tracePercent;
        Trigger trigger = new Trigger(source.sample, lo, hi, lo, Mode.SHOT, speed, bendTime, generations[path],
                new Contour(shape, bendTime), true, 0, 0, strike, 0, gate);
        output.accept(hit.withSlice(now, trigger));
    }

    void strike(RoutPercussion.Hit hit, RoutParameterClips clips, float bpm, RoutPercussion.HitSink output) {
        strike(hit, clips, bpm, output, true);
    }

    void audition(RoutPercussion.Hit hit, RoutParameterClips clips, float bpm, RoutPercussion.HitSink output) {
        strike(hit, clips, bpm, output, false);
    }

    private void strike(RoutPercussion.Hit hit, RoutParameterClips clips, float bpm, RoutPercussion.HitSink output,
                        boolean playing) {
        int zone = hit.pad;
        Source source = source(zone);
        if (source == null || !hit.valid()) return;
        double at = hit.at;
        Mode baseMode = MODES[value(zone, Control.MODE, clips, at)];
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        boolean effects = roll(value(zone, Control.FX_CHANCE, clips, at), rng);
        int random = effects && roll(value(zone, Control.JITTER_WEIGHT, clips, at), rng)
                ? value(zone, Control.RANDOM, clips, at) : 0;
        float speed = value(zone, Control.SPEED, clips, at) * .01f;
        int hits = effects && roll(value(zone, Control.BURST_WEIGHT, clips, at), rng)
                ? value(zone, Control.HITS, clips, at) : 1;
        int division = value(zone, Control.SPACING_DIVISION, clips, at);
        double spacing = division == 0 ? value(zone, Control.SPACING, clips, at) : 60000d / bpm * DIVISION_BEATS[division];
        int stutter = effects && roll(value(zone, Control.STUTTER_WEIGHT, clips, at), rng)
                ? value(zone, Control.STUTTER, clips, at) : 0;
        boolean sliced = engine(zone) == Engine.SLICER;
        boolean varyRepeats = sliced && hits > 1;
        Walk walk = varyRepeats && roll(value(zone, Control.WALK_WEIGHT, clips, at), rng)
                ? WALKS[value(zone, Control.SLICE_WALK, clips, at)] : Walk.SAME;
        int accent = varyRepeats && roll(value(zone, Control.ACCENT_WEIGHT, clips, at), rng)
                ? value(zone, Control.ACCENT, clips, at) : 0;
        Flip flip = varyRepeats && roll(value(zone, Control.FLIP_WEIGHT, clips, at), rng)
                ? FLIPS[value(zone, Control.FLIP, clips, at)] : Flip.KEEP;
        int loopTime = value(zone, Control.LOOP_TIME, clips, at);
        int currentSlice = sliced ? slice(zone, source, clips, at) : 0;
        if (sliced && playing) {
            int direction = value(zone, Control.ADVANCE, clips, at);
            int span = value(zone, Control.ADVANCE_SPAN, clips, at);
            int available = source.count() - currentSlice;
            int count = span == 0 ? available : Math.min(available, span);
            currentSlice = cursors[zone].take(currentSlice, count, direction, generations[zone].value, hit.kitVersion());
        }
        int windowStart = sliced ? source.boundary(currentSlice) : rangeStart(zone, source, clips, at);
        int windowEnd = sliced ? source.boundary(currentSlice + 1) : rangeEnd(zone, source, clips, at, windowStart);
        int preRoll = sliced ? preRollFrames(zone, source.sample, clips, at) : 0;
        int join = value(zone, Control.JOIN, clips, at);
        int choke = playing ? value(zone, Control.CHOKE, clips, at) : 0;
        boolean overlap = playing && value(zone, Control.RETRIGGER, clips, at) != 0;
        int[] shape = contourBuffer();
        readContour(zone, clips, at, shape);
        boolean shaped = Contour.hasAmp(shape) || Contour.hasFilter(shape);
        RoutSampleStrike.Settings strikeSettings = engine(zone).strikeEngine()
                ? new RoutSampleStrike.Settings(this, zone, clips, at, hit) : null;
        for (int i = 0; i < hits; i++) {
            double jitter = random == 0 ? 0 : rng.nextDouble(-random, random);
            float rate = (float) (speed * Math.pow(2, jitter / 12));
            int start = windowStart, end = windowEnd;
            if (i > 0 && walk != Walk.SAME) {
                currentSlice = walk.next(currentSlice, source.count(), rng);
                start = source.boundary(currentSlice);
                end = source.boundary(currentSlice + 1);
            }
            if (strikeSettings != null) {
                int duration = value(zone, Control.HIT_TAIL, clips, at);
                if (stutter > 0) duration = Math.min(duration, stutter);
                Contour contour = shaped ? new Contour(shape, duration) : null;
                Trigger trigger = new Trigger(source.sample, start, end, start, Mode.SHOT, rate, duration,
                        generations[zone], contour, overlap, choke, 0, strikeSettings, i);
                output.accept(hit.withSlice(at + i * spacing, trigger, 1));
                continue;
            }
            Mode mode = flip.mode(baseMode, i, hits);
            int sliceStart = start;
            if (mode == Mode.REVERSE) end = Math.min(source.sample.frames(), end + preRoll);
            else start = Math.max(0, start - preRoll);
            int duration = baseMode == Mode.LOOP && i < hits - 1
                    ? Math.min(loopTime, (int) Math.round(spacing)) : loopTime;
            int trim = stutter;
            // A flipped loop repeat is a reverse shot with the same maximum gate.
            if (baseMode == Mode.LOOP && mode == Mode.REVERSE) trim = trim == 0 ? duration : Math.min(trim, duration);
            if (trim > 0) {
                int frames = Math.max(1, Math.round(trim * .001f * source.sample.rate * rate));
                if (mode == Mode.REVERSE) start = Math.max(start, end - frames);
                else end = Math.min(end, start + frames);
            }
            int loop = sliced ? Math.min(sliceStart, end - 1) : rangeLoop(zone, clips, at, start, end);
            Contour contour = shaped ? new Contour(shape, playbackMs(source.sample, start, end, mode, rate, duration)) : null;
            Trigger trigger = new Trigger(source.sample, start, end, loop, mode, rate, duration, generations[zone],
                    contour, overlap, choke, join);
            float gain = 1;
            if (accent != 0) {
                int quietSteps = accent > 0 ? hits - 1 - i : i;
                gain -= .0085f * Math.abs(accent) * quietSteps / (hits - 1);
            }
            output.accept(hit.withSlice(at + i * spacing, trigger, gain));
        }
    }

    int preRollFrames(int zone, RoutSliceSample sample, RoutParameterClips clips, double at) {
        return value(zone, Control.PRE_ROLL, clips, at) * sample.rate / 1000;
    }

    private static final class SliceCursor {
        private int first, count, direction = -1, position, generation, kit;

        int take(int start, int span, int order, int revision, int kitVersion) {
            if (first != start || count != span || direction != order || generation != revision || kit != kitVersion) {
                first = start;
                count = span;
                direction = order;
                generation = revision;
                kit = kitVersion;
                position = 0;
            }
            int slice = first + position;
            if (order != 0) position = (position + count + (order == 1 ? 1 : -1)) % count;
            return slice;
        }
    }

    private static boolean roll(int chance, ThreadLocalRandom random) {
        return chance == 100 || chance > 0 && random.nextInt(100) < chance;
    }

    int previewDuration(int zone, RoutParameterClips clips, double at) {
        Source source = source(zone);
        if (source == null) return 500;
        if (engine(zone).strikeEngine()) return value(zone, Control.HIT_TAIL, clips, at);
        int start = rangeStart(zone, source, clips, at);
        int end = rangeEnd(zone, source, clips, at, start);
        Mode mode = MODES[value(zone, Control.MODE, clips, at)];
        if (engine(zone) == Engine.SLICER) {
            int lead = preRollFrames(zone, source.sample, clips, at);
            if (mode == Mode.REVERSE) end = Math.min(source.sample.frames(), end + lead);
            else start = Math.max(0, start - lead);
        }
        return playbackMs(source.sample, start, end, mode, value(zone, Control.SPEED, clips, at) * .01f,
                value(zone, Control.LOOP_TIME, clips, at));
    }

    private static int playbackMs(RoutSliceSample sample, int start, int end, Mode mode, float speed, int duration) {
        return mode == Mode.LOOP ? duration : Math.max(1, (int) Math.ceil(1000d * (end - start) / (sample.rate * speed)));
    }

    int[] contourBuffer() { return new int[FIRST_WEIGHTED_BRUSH - FIRST_CONTOUR]; }

    void readContour(int zone, RoutParameterClips clips, double at, int[] target) {
        for (int i = FIRST_CONTOUR; i < FIRST_WEIGHTED_BRUSH; i++) target[i - FIRST_CONTOUR] = value(zone, CONTROLS[i], clips, at);
    }

    static final class Contour {
        final RoutDrumPatch.Envelope amp, filter;
        final float cutoff, resonance, depth;
        final boolean ampEnabled, filterEnabled;
        final int duration;

        Contour(int[] shape, int duration) {
            int gate = get(shape, Control.GATE);
            int release = get(shape, Control.AMP_RELEASE);
            int filterRelease = get(shape, Control.FILTER_RELEASE);
            int ampGate = gateAt(gate, duration, release);
            int filterGate = gateAt(gate, duration, filterRelease);
            int ampFade = release == 0 && ampGate < duration ? 2 : release;
            amp = new RoutDrumPatch.Envelope(get(shape, Control.AMP_ATTACK), get(shape, Control.AMP_DECAY),
                    get(shape, Control.AMP_SUSTAIN), ampFade, ampGate, get(shape, Control.AMP_CURVE));
            filter = new RoutDrumPatch.Envelope(get(shape, Control.FILTER_ATTACK), get(shape, Control.FILTER_DECAY),
                    get(shape, Control.FILTER_SUSTAIN), filterRelease, filterGate, get(shape, Control.FILTER_CURVE));
            cutoff = RoutModulation.cutoffHz(get(shape, Control.CUTOFF) * .001f);
            resonance = get(shape, Control.RESONANCE);
            int peak = get(shape, Control.PEAK_CUTOFF);
            depth = peak == 0 ? (float) (Math.log(2) * .04 * get(shape, Control.FILTER_AMOUNT))
                    : (float) Math.log(RoutModulation.cutoffHz((peak - 1) * .001f) / cutoff);
            ampEnabled = hasAmp(shape);
            filterEnabled = hasFilter(shape);
            this.duration = duration;
        }

        // With Full gate, each contour starts releasing in time to fit the end of the source.
        private static int gateAt(int gate, int duration, int release) {
            return gate > 0 ? Math.min(duration, gate) : Math.max(1, duration - release);
        }

        float cutoffAt(float milliseconds) {
            return GestureEngine.bounded((float) (cutoff * Math.exp(depth * filter.level(milliseconds))), 40, 20000);
        }

        private static int get(int[] shape, Control control) { return shape[control.ordinal() - FIRST_CONTOUR]; }

        static boolean hasAmp(int[] shape) {
            return get(shape, Control.AMP_ATTACK) > 0 || get(shape, Control.AMP_SUSTAIN) != 100
                    || get(shape, Control.AMP_RELEASE) > 0 || get(shape, Control.GATE) > 0;
        }

        static boolean hasFilter(int[] shape) {
            return get(shape, Control.CUTOFF) < Control.CUTOFF.max || get(shape, Control.PEAK_CUTOFF) > 0
                    || get(shape, Control.RESONANCE) > 0 || get(shape, Control.FILTER_AMOUNT) != 0;
        }
    }

    Preset preset(int zone) {
        return new Preset(engine(zone), brushes[zone].clone(), source(zone));
    }

    void loadPreset(int zone, Preset preset) {
        setEngine(zone, preset.engine);
        if (preset.source != null) setSource(zone, preset.source);
        System.arraycopy(preset.values, 0, brushes[zone], 0, CONTROLS.length);
    }

    static final class Preset {
        private static final int LEGACY_MAGIC = 0x52535031, WEIGHTED_MAGIC = 0x52535032, PLAYBACK_MAGIC = 0x52535033, STRIKE_MAGIC = 0x52535034, PROCESS_MAGIC = 0x52535035, FORMANT_MAGIC = 0x52535036, MAGIC = 0x52535037;
        final Engine engine;
        private final int[] values;
        private final Source source;

        private Preset(Engine engine, int[] values, Source source) {
            this.engine = engine;
            this.values = values;
            this.source = source;
        }

        void write(DataOutputStream out) throws IOException {
            boolean extended = engine.strikeEngine();
            for (int i = FIRST_STRIKE; i < values.length && !extended; i++) extended = values[i] != CONTROLS[i].initial;
            boolean formant = engine == Engine.FORMANT;
            for (int i = FIRST_FORMANT; i < values.length && !formant; i++) formant = values[i] != CONTROLS[i].initial;
            boolean trace = values[Control.FORM_TRACE.ordinal()] != 0 || values[Control.FORM_GLIDE.ordinal()] != 0;
            out.writeInt(trace ? MAGIC : formant ? FORMANT_MAGIC : extended ? PROCESS_MAGIC : PLAYBACK_MAGIC);
            out.writeByte(engine.ordinal());
            writeBrush(out, values, trace ? CONTROLS.length : formant ? FIRST_TRACE : extended ? FIRST_FORMANT : FIRST_STRIKE);
            writeSource(out, null, source);
        }

        static Preset read(DataInputStream in, RoutSliceSample.Store store) throws IOException {
            int magic = in.readInt();
            if (magic != MAGIC && magic != FORMANT_MAGIC && magic != PROCESS_MAGIC && magic != STRIKE_MAGIC && magic != PLAYBACK_MAGIC && magic != WEIGHTED_MAGIC && magic != LEGACY_MAGIC) throw new IOException("Unsupported sample preset");
            Engine engine = readEngine(in);
            int[] values = new int[CONTROLS.length];
            for (int i = FIRST_WEIGHTED_BRUSH; i < CONTROLS.length; i++) values[i] = CONTROLS[i].initial;
            readBrush(in, values, magic == MAGIC ? CONTROLS.length : magic == FORMANT_MAGIC ? FIRST_TRACE : magic == PROCESS_MAGIC ? FIRST_FORMANT : magic == STRIKE_MAGIC ? FIRST_PROCESS : magic == PLAYBACK_MAGIC ? FIRST_STRIKE
                    : magic == WEIGHTED_MAGIC ? FIRST_PLAYBACK : FIRST_WEIGHTED_BRUSH);
            if (magic == STRIKE_MAGIC && engine.strikeEngine()) legacyStrike(values);
            Source source = readSource(in, store);
            if (in.read() != -1) throw new IOException("Unexpected sample preset data");
            return new Preset(engine, values, source);
        }
    }

    void write(DataOutputStream out, RoutSliceSample.Portable portable, boolean weightedBrush, boolean playback, boolean strikeEngines, boolean processes) throws IOException {
        out.writeBoolean(enabled);
        writeSource(out, portable, shared);
        for (int zone = 0; zone < brushes.length; zone++) {
            int count = processes ? FIRST_FORMANT : strikeEngines ? FIRST_PROCESS : playback ? FIRST_STRIKE : weightedBrush ? FIRST_PLAYBACK : FIRST_WEIGHTED_BRUSH;
            writeBrush(out, brushes[zone], count);
            out.writeByte(engines[zone].ordinal());
            writeSource(out, portable, nodeSources[zone]);
        }
    }

    void writeFormantSettings(DataOutputStream out, boolean trace) throws IOException {
        int end = trace ? CONTROLS.length : FIRST_TRACE;
        for (int[] values : brushes)
            for (int i = FIRST_FORMANT; i < end; i++) out.writeShort(values[i]);
    }

    void readFormantSettings(DataInputStream in, boolean trace) throws IOException {
        int end = trace ? CONTROLS.length : FIRST_TRACE;
        for (int[] values : brushes) {
            for (int i = FIRST_FORMANT; i < end; i++) {
                int value = in.readShort();
                if (value < CONTROLS[i].min || value > CONTROLS[i].max) throw new IOException("Invalid Formant setting");
                values[i] = value;
            }
        }
    }

    void writeCellLayout(DataOutputStream out) throws IOException {
        out.writeBoolean(cells);
        for (Engine type : cellEngines) out.writeByte(type == null ? 0 : type.ordinal());
    }

    void readCellLayout(DataInputStream in) throws IOException {
        cells = in.readBoolean();
        for (int i = 0; i < cellEngines.length; i++) {
            int id = in.readUnsignedByte();
            if (id == 0 && !cells) cellEngines[i] = null;
            else if (id < ENGINES.length && ENGINES[id].strikeEngine()) cellEngines[i] = ENGINES[id];
            else throw new IOException("Unknown sample cell engine");
        }
    }

    private static void writeSource(DataOutputStream out, RoutSliceSample.Portable portable, Source source)
            throws IOException {
        out.writeBoolean(source != null);
        if (source == null) return;
        out.writeUTF(source.name);
        out.writeUTF(source.sample.id);
        if (portable == null) out.writeInt(0);
        else portable.write(out, source.sample.id);
        out.writeByte(source.map);
        out.writeBoolean(source.snapped);
        if (source.map == EDITED) writeMarkers(out, source.markers);
    }

    private static void writeMarkers(DataOutputStream out, List<RoutWavCues.Cue> markers) throws IOException {
        out.writeByte(markers.size());
        for (RoutWavCues.Cue marker : markers) {
            out.writeInt(marker.frame);
            out.writeUTF(marker.name);
        }
    }

    void read(DataInputStream in, RoutSliceSample.Store store, boolean expanded, boolean sampleEngines,
              boolean contour, boolean weightedBrush, boolean playback, boolean strikeEngines, boolean processes) throws IOException {
        enabled = in.readBoolean();
        if (sampleEngines) {
            shared = readSource(in, store);
            for (int zone = 0; zone < brushes.length; zone++) {
                int count = processes ? FIRST_FORMANT : strikeEngines ? FIRST_PROCESS : playback ? FIRST_STRIKE : weightedBrush ? FIRST_PLAYBACK
                        : contour ? FIRST_WEIGHTED_BRUSH : FIRST_CONTOUR;
                readBrush(in, zone, count);
                engines[zone] = readEngine(in);
                if (strikeEngines && !processes && engines[zone].strikeEngine()) legacyStrike(brushes[zone]);
                nodeSources[zone] = readSource(in, store);
            }
            return;
        }

        String name = in.readBoolean() ? in.readUTF() : null;
        RoutSliceSample sample = name == null ? null : readSample(in, store, name);
        int map = in.readUnsignedByte();
        for (int zone = 0; zone < brushes.length; zone++) readBrush(in, zone, expanded ? 9 : LEGACY_CONTROLS);
        List<RoutWavCues.Cue> markers = expanded ? readMarkers(in, map == EDITED, sample) : Collections.emptyList();
        if (sample != null) shared = decodedSource(sample, name, map, false, markers);
        else if (map < 1 || map > RoutSliceSample.MAX_SLICES) throw new IOException("Invalid slice map");
        boolean legacySlicer = enabled || sample != null;
        for (int zone = 0; zone < brushes.length; zone++) legacySlicer |= hasBrush(zone);
        if (legacySlicer) Arrays.fill(engines, Engine.SLICER);
    }

    private static void legacyStrike(int[] values) {
        values[Control.ORIGIN.ordinal()] = 0;
        values[Control.CYCLE_ADVANCE.ordinal()] = 0;
    }

    private static Engine readEngine(DataInputStream in) throws IOException {
        int engine = in.readUnsignedByte();
        if (engine >= ENGINES.length) throw new IOException("Invalid sample engine");
        return ENGINES[engine];
    }

    private void readBrush(DataInputStream in, int zone, int count) throws IOException {
        readBrush(in, brushes[zone], count);
    }

    private static void readBrush(DataInputStream in, int[] values, int count) throws IOException {
        for (int i = 0; i < count; i++) {
            Control control = CONTROLS[i];
            int value = i < FIRST_PLAYBACK ? in.readShort() : in.readInt();
            if (value < control.min || value > control.max) throw new IOException("Invalid brush setting");
            values[i] = value;
        }
    }

    private static void writeBrush(DataOutputStream out, int[] values, int count) throws IOException {
        for (int i = 0; i < count; i++) {
            if (i < FIRST_PLAYBACK) out.writeShort(values[i]);
            else out.writeInt(values[i]);
        }
    }

    private static Source readSource(DataInputStream in, RoutSliceSample.Store store) throws IOException {
        if (!in.readBoolean()) return null;
        String name = in.readUTF();
        RoutSliceSample sample = readSample(in, store, name);
        int map = in.readUnsignedByte();
        boolean snapped = in.readBoolean();
        List<RoutWavCues.Cue> markers = map == EDITED
                ? readMarkers(in, true, sample) : Collections.emptyList();
        return decodedSource(sample, name, map, snapped, markers);
    }

    private static RoutSliceSample readSample(DataInputStream in, RoutSliceSample.Store store, String name) throws IOException {
        if (name.length() > 128 || store == null) throw new IOException("Invalid sample reference");
        return store.read(in);
    }

    private static Source decodedSource(RoutSliceSample sample, String name, int map, boolean snapped,
                                        List<RoutWavCues.Cue> markers) throws IOException {
        if (map > EDITED || map == FILE_MARKERS && sample.markers.isEmpty()
                || map == TRANSIENTS && sample.transients.length < 2 || map == EDITED && markers.isEmpty()) {
            throw new IOException("Invalid slice map");
        }
        return new Source(sample, name, map, snapped, markers);
    }

    private static List<RoutWavCues.Cue> readMarkers(DataInputStream in, boolean edited, RoutSliceSample sample)
            throws IOException {
        int count = in.readUnsignedByte();
        if (!edited && count == 0) return Collections.emptyList();
        if (!edited || sample == null || count == 0 || count > RoutWavCues.MAX_CUES) {
            throw new IOException("Invalid edited slice map");
        }
        ArrayList<RoutWavCues.Cue> markers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) markers.add(new RoutWavCues.Cue(in.readInt(), in.readUTF()));
        RoutWavCues.validate(markers, sample.frames());
        return markers;
    }

    /** Immutable so an edit can replace a source while snapshots retain the previous map. */
    static final class Source {
        final RoutSliceSample sample;
        final String name;
        private final int map;
        private final boolean snapped;
        private final List<RoutWavCues.Cue> markers;

        Source(RoutSliceSample sample, String name) {
            this(sample, name, sample.markers.isEmpty() ? DEFAULT_GRID : FILE_MARKERS, true, Collections.emptyList());
        }

        private Source(RoutSliceSample sample, String name, int map, boolean snapped, List<RoutWavCues.Cue> edited) {
            this.sample = sample;
            this.name = name;
            this.map = map;
            this.snapped = snapped;
            if (map == EDITED) markers = Collections.unmodifiableList(new ArrayList<>(edited));
            else if (map == FILE_MARKERS) markers = sample.markers;
            else if (map == TRANSIENTS) markers = markersAt(sample.transients);
            else markers = grid(map, snapped);
        }

        Source withMarkers(List<RoutWavCues.Cue> next) { return new Source(sample, name, EDITED, snapped, next); }
        List<RoutWavCues.Cue> markers() { return markers; }
        int count() { return markers.size(); }
        int boundary(int index) { return index == markers.size() ? sample.frames() : markers.get(index).frame; }
        List<RoutWavCues.Cue> grid(int divisions) { return grid(divisions, true); }

        private List<RoutWavCues.Cue> grid(int divisions, boolean snap) {
            int count = Math.min(divisions, sample.frames());
            int[] starts = new int[count];
            int search = Math.min(sample.rate / 200, Math.max(0, (sample.frames() / count - 1) / 2));
            for (int i = 1; i < count; i++) {
                int frame = (int) ((long) i * sample.frames() / count);
                starts[i] = snap ? sample.nearZero(frame, search) : frame;
            }
            return markersAt(starts);
        }

        boolean same(Source other) {
            return other != null && name.equals(other.name) && sample.id.equals(other.sample.id)
                    && map == other.map && snapped == other.snapped && markers.equals(other.markers);
        }
    }

    static List<RoutWavCues.Cue> markersAt(int[] frames) {
        ArrayList<RoutWavCues.Cue> result = new ArrayList<>(frames.length);
        for (int frame : frames) result.add(new RoutWavCues.Cue(frame, ""));
        return Collections.unmodifiableList(result);
    }

    static final class Trigger {
        final RoutSliceSample sample;
        final int start, end, loop, milliseconds, choke, join;
        final boolean overlap;
        final Mode mode;
        final float speed;
        final Contour contour;
        final RoutSampleStrike.Settings strike;
        final int repeatIndex;
        final CellGate gate;
        private final RoutPercussion.Generation generation;
        private final int revision;

        Trigger(RoutSliceSample sample, int start, int end, Mode mode, float speed, int milliseconds) {
            this(sample, start, end, start, mode, speed, milliseconds, null, null, false, 0, 0);
        }

        Trigger(RoutSliceSample sample, int start, int end, int loop, Mode mode, float speed, int milliseconds,
                RoutPercussion.Generation generation, Contour contour, boolean overlap, int choke, int join) {
            this(sample, start, end, loop, mode, speed, milliseconds, generation, contour, overlap, choke, join, null, 0);
        }

        Trigger(RoutSliceSample sample, int start, int end, int loop, Mode mode, float speed, int milliseconds,
                RoutPercussion.Generation generation, Contour contour, boolean overlap, int choke, int join,
                RoutSampleStrike.Settings strike, int repeatIndex) {
            this(sample, start, end, loop, mode, speed, milliseconds, generation, contour, overlap, choke, join, strike, repeatIndex, null);
        }

        private Trigger(RoutSliceSample sample, int start, int end, int loop, Mode mode, float speed, int milliseconds,
                RoutPercussion.Generation generation, Contour contour, boolean overlap, int choke, int join,
                RoutSampleStrike.Settings strike, int repeatIndex, CellGate gate) {
            this.gate = gate;
            this.strike = strike;
            this.repeatIndex = repeatIndex;
            this.contour = contour;
            this.sample = sample;
            this.start = start;
            this.end = end;
            this.loop = loop;
            this.mode = mode;
            this.speed = speed;
            this.milliseconds = milliseconds;
            this.overlap = overlap;
            this.choke = choke;
            this.join = join;
            this.generation = generation;
            revision = generation == null ? 0 : generation.value;
        }

        boolean current() { return generation == null || generation.value == revision; }
    }
}
