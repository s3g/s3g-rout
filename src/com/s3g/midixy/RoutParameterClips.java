package com.s3g.midixy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/** Scene-local automation. The saved settings stay independent of the playhead. */
final class RoutParameterClips {
    static final int DEFAULT_LENGTH = 4000;
    static final int SLOTS = 4, MIN_MS = 250, MAX_MS = 30_000, TICKS = 4096;
    private static final int MAX_POINTS = 2048, MIX_STRIDE = 4;
    static final int LEVEL = 0, PAN = 1, DELAY = 2, REVERB = 3;
    private static final String[] MIX_LABELS = {"LEVEL", "PAN", "DELAY SEND", "REVERB SEND"};
    private static final int BRUSH = GestureEngine.LANES * MIX_STRIDE * 2;
    private static final int BRUSH_EXTENDED = BRUSH + GestureEngine.LANES * RoutSampler.LEGACY_CONTROLS;
    private static final int LEGACY_PARAMETERS = BRUSH + GestureEngine.LANES * RoutSampler.FIRST_WEIGHTED_BRUSH;
    private static final int SOUND = 256, ENGINE_STRIDE = 128, STRIP_STRIDE = 16 * ENGINE_STRIDE;
    // Preserve all legacy brush and engine lane IDs. New brush lanes use the upper half of the 16-bit space.
    private static final int WEIGHTED_BRUSH = 0x8000;
    private static final int WEIGHTED_BRUSH_END = WEIGHTED_BRUSH
            + GestureEngine.LANES * (RoutSampler.CONTROLS.length - RoutSampler.FIRST_WEIGHTED_BRUSH);
    private static final int SYNTH_SAMPLE = 0x9000;
    static int sampleVoice(int path, RoutSampler.Control control) {
        return SYNTH_SAMPLE + control.ordinal() * GestureEngine.LANES + path;
    }

    static final int SOUND_TONE_OFFSET = 32;
    private final Clip[] slots = new Clip[SLOTS];
    private final BitSet written = new BitSet();
    private final RoutDrumPatch[] soundReadback = new RoutDrumPatch[2 * GestureEngine.LANES];
    int selected;
    boolean playing, recording;
    private long origin, suspendedAt = -1;

    static int mix(boolean synth, int strip, int control) {
        return ((synth ? GestureEngine.LANES : 0) + strip) * MIX_STRIDE + control;
    }

    static int brush(int zone, RoutSampler.Control control) {
        int ordinal = control.ordinal();
        if (ordinal < RoutSampler.LEGACY_CONTROLS) return BRUSH + zone * RoutSampler.LEGACY_CONTROLS + ordinal;
        if (ordinal >= RoutSampler.FIRST_WEIGHTED_BRUSH) {
            return WEIGHTED_BRUSH + GestureEngine.LANES * (ordinal - RoutSampler.FIRST_WEIGHTED_BRUSH) + zone;
        }
        return BRUSH_EXTENDED + GestureEngine.LANES * (ordinal - RoutSampler.LEGACY_CONTROLS) + zone;
    }

    static int sound(boolean synth, int strip, RoutDrumPatch.Engine engine, boolean tone, int field) {
        return SOUND + (strip + (synth ? GestureEngine.LANES : 0)) * STRIP_STRIDE
                + engine.ordinal() * ENGINE_STRIDE + (tone ? SOUND_TONE_OFFSET : 0) + field;
    }

    boolean hasSound() {
        for (Clip slot : slots) {
            Integer first = slot.values.ceilingKey(SOUND);
            if (first != null && first < WEIGHTED_BRUSH) return true;
        }
        return false;
    }

    boolean hasClubSound() {
        for (Clip slot : slots) {
            for (int id : slot.values.subMap(SOUND, true, WEIGHTED_BRUSH, false).keySet()) {
                if (soundEngine(id).clubVoice()) return true;
            }
        }
        return false;
    }

    boolean hasPhysicalSound() {
        for (Clip slot : slots) {
            for (int id : slot.values.subMap(SOUND, true, WEIGHTED_BRUSH, false).keySet()) {
                if (RoutDrumPatch.physicalEngine(soundEngine(id))) return true;
            }
        }
        return false;
    }

    boolean hasSynthSampleFrom(RoutSampler.Control control) {
        int first = sampleVoice(0, control);
        for (Clip slot : slots) if (!slot.values.subMap(first, true, INSERT, false).isEmpty()) return true;
        return false;
    }

    boolean hasSynthSample() {
        for (Clip slot : slots) if (!slot.values.subMap(SYNTH_SAMPLE, true, INSERT, false).isEmpty()) return true;
        return false;
    }

    boolean hasWeightedBrush() {
        for (Clip slot : slots) if (!slot.values.subMap(WEIGHTED_BRUSH, true, INSERT, false).isEmpty()) return true;
        return false;
    }

    boolean hasStrikeSamples() {
        int first = brush(0, RoutSampler.Control.BODY_POS);
        for (Clip slot : slots) if (!slot.values.subMap(first, true, INSERT, false).isEmpty()) return true;
        return false;
    }

    boolean hasSamplePlayback() {
        int first = brush(0, RoutSampler.Control.RETRIGGER);
        for (Clip slot : slots) if (!slot.values.subMap(first, true, INSERT, false).isEmpty()) return true;
        return false;
    }

    RoutDrumPatch soundPatch(boolean synth, int strip, RoutDrumPatch patch, double at) {
        if (!playing || patch == null) return patch;
        int group = sound(synth, strip, patch.engine, false, 0);
        Integer first = slots[selected].values.ceilingKey(group);
        if (first == null || first >= group + ENGINE_STRIDE) return patch;
        int cacheIndex = strip + (synth ? GestureEngine.LANES : 0);
        RoutDrumPatch result = patch.automate(this, synth, strip, at, soundReadback[cacheIndex]);
        soundReadback[cacheIndex] = result;
        return result;
    }

    Iterable<Map.Entry<Integer, TreeMap<Integer, Integer>>> soundCurves(int group) {
        if (!playing) return Collections.emptyList();
        return slots[selected].values.subMap(group, true, group + ENGINE_STRIDE, false).entrySet();
    }

    RoutParameterClips() { Arrays.setAll(slots, i -> new Clip()); }

    boolean hasState() {
        if (selected != 0 || playing) return true;
        for (Clip slot : slots) if (slot.length != 4000 || slot.points != 0) return true;
        return false;
    }

    void select(int slot, long now) {
        if (selected == slot) return;
        selected = slot;
        recording = false;
        resetClock(now);
    }

    void play(long now) {
        if (playing) return;
        playing = true;
        resetClock(now);
    }

    void stop() {
        playing = recording = false;
        suspendedAt = -1;
    }

    void suspend(long now) {
        if (!playing || suspendedAt >= 0) return;
        recording = false;
        suspendedAt = now;
    }

    void resume(long now) {
        if (suspendedAt < 0) return;
        origin += Math.max(0, now - suspendedAt);
        suspendedAt = -1;
    }

    private void resetClock(long now) {
        clockOffset = 0;
        origin = now;
        if (suspendedAt >= 0) suspendedAt = now;
    }

    void startRecording(long now) {
        resetClock(now);
        playing = true;
        written.clear();
        recording = true;
    }

    void finishRecording(long now) {
        if (recording) restart(now);
    }

    void restart(long now) {
        resetClock(now);
        recording = false;
    }

    boolean running() { return playing && suspendedAt < 0 && (recording || points(selected) > 0); }

    int length() { return slots[selected].length; }
    void setLength(int length, long now) { slots[selected].length = length; resetClock(now); }
    int points(int slot) { return slots[slot].points; }

    SortedMap<Integer, SortedMap<Integer, Integer>> curveSnapshot() {
        SortedMap<Integer, SortedMap<Integer, Integer>> curves = new TreeMap<>();
        slots[selected].values.forEach((id, curve) -> curves.put(id, new TreeMap<>(curve)));
        return curves;
    }
    void clear() {
        Clip clip = slots[selected];
        clip.values.clear();
        clip.points = 0;
        written.clear();
    }

    // Optional host period, in milliseconds. Never change the project's length.
    private double clockPeriod, clockOffset;
    void tempoPeriod(double period, long now) {
        if (period == clockPeriod) return;
        double elapsed = Math.max(0, (suspendedAt >= 0 ? suspendedAt : now) - origin);
        double cycles = (elapsed + clockOffset) / (clockPeriod > 0 ? clockPeriod : length());
        clockOffset = (cycles - Math.floor(cycles)) * (period > 0 ? period : length()) - elapsed;
        clockPeriod = period;
    }

    int phase(double time) {
        double elapsed = Math.max(0, (suspendedAt >= 0 ? Math.min(suspendedAt, time) : time) - origin);
        double period = clockPeriod > 0 ? clockPeriod : length();
        return Math.min(TICKS - 1, (int) (((elapsed + clockOffset) % period + period) % period * TICKS / period));
    }

    boolean has(int parameter) { return playing && slots[selected].values.containsKey(parameter); }

    int value(int parameter, double time, int fallback) {
        if (!playing) return fallback;
        return value(parameter, slots[selected].values.get(parameter), time, fallback);
    }

    int value(int parameter, TreeMap<Integer, Integer> lane, double time, int fallback) {
        if (lane == null) return fallback;
        int tick = phase(time);
        Map.Entry<Integer, Integer> lower = lane.floorEntry(tick);
        Map.Entry<Integer, Integer> upper = lane.higherEntry(tick);
        if (lower == null) return lane.firstEntry().getValue();
        if (upper == null || discrete(parameter)) return lower.getValue();
        float fraction = (tick - lower.getKey()) / (float) (upper.getKey() - lower.getKey());
        return Math.round(lower.getValue() + (upper.getValue() - lower.getValue()) * fraction);
    }

    void record(int parameter, long now, int previous, int value) {
        if (!recording || previous == value) return;
        Clip clip = slots[selected];
        TreeMap<Integer, Integer> lane = clip.values.get(parameter);
        int tick = phase(now);
        if (!written.get(parameter) || lane == null) {
            int remaining = clip.points - (lane == null ? 0 : lane.size());
            if (remaining > MAX_POINTS - 3) return;
            lane = new TreeMap<>();
            lane.put(0, previous);
            if (tick > 1) lane.put(tick - 1, previous);
            clip.points = remaining + lane.size();
            clip.values.put(parameter, lane);
            written.set(parameter);
        }
        if (clip.points < MAX_POINTS || lane.containsKey(tick)) {
            if (lane.put(tick, value) == null) clip.points++;
        }
    }

    void migrateCellAutomation() {
        for (Clip clip : slots) {
            for (int path = 0; path < GestureEngine.LANES; path++) {
                for (RoutSampler.Control control : RoutSampler.CONTROLS) {
                    TreeMap<Integer, Integer> curve = clip.values.remove(brush(path, control));
                    if (curve != null) clip.values.put(sampleVoice(path, control), curve);
                }
            }
            for (int id = 0; id < GestureEngine.LANES * MIX_STRIDE; id++) {
                TreeMap<Integer, Integer> curve = clip.values.remove(id);
                if (curve != null) {
                    TreeMap<Integer, Integer> replaced = clip.values.put(id + GestureEngine.LANES * MIX_STRIDE, curve);
                    if (replaced != null) clip.points -= replaced.size();
                }
            }
        }
    }

    RoutParameterClips copy() {
        RoutParameterClips copy = new RoutParameterClips();
        copy.selected = selected;
        copy.playing = playing;
        for (int i = 0; i < SLOTS; i++) {
            Clip to = copy.slots[i];
            to.length = slots[i].length;
            to.points = slots[i].points;
            slots[i].values.forEach((id, lane) -> to.values.put(id, new TreeMap<>(lane)));
        }
        return copy;
    }

    boolean same(RoutParameterClips other) {
        if (selected != other.selected || playing != other.playing) return false;
        for (int i = 0; i < SLOTS; i++) {
            if (slots[i].length != other.slots[i].length || !slots[i].values.equals(other.slots[i].values)) return false;
        }
        return true;
    }

    void write(DataOutputStream out, boolean extended) throws IOException {
        out.writeByte(selected);
        out.writeBoolean(playing);
        for (Clip clip : slots) {
            out.writeShort(clip.length);
            out.writeShort(clip.points);
            for (Map.Entry<Integer, TreeMap<Integer, Integer>> lane : clip.values.entrySet()) {
                for (Map.Entry<Integer, Integer> point : lane.getValue().entrySet()) {
                    if (extended) out.writeShort(lane.getKey());
                    else out.writeByte(lane.getKey());
                    out.writeShort(point.getKey());
                    if (extended) out.writeInt(point.getValue());
                    else out.writeShort(point.getValue());
                }
            }
        }
    }

    static RoutParameterClips read(DataInputStream in, boolean extended) throws IOException {
        RoutParameterClips clips = new RoutParameterClips();
        clips.selected = in.readUnsignedByte();
        clips.playing = in.readBoolean();
        if (clips.selected >= SLOTS) throw new IOException("Invalid clip slot");
        for (Clip clip : clips.slots) {
            clip.length = in.readUnsignedShort();
            int points = in.readUnsignedShort();
            if (clip.length < MIN_MS || clip.length > MAX_MS || points > MAX_POINTS) {
                throw new IOException("Invalid clip length or point count");
            }
            for (int i = 0; i < points; i++) {
                int id = extended ? in.readUnsignedShort() : in.readUnsignedByte();
                int tick = in.readUnsignedShort();
                int value = extended ? in.readInt() : in.readShort();
                if (tick >= TICKS || !valid(id, value)
                        || clip.values.computeIfAbsent(id, ignored -> new TreeMap<>()).put(tick, value) != null) {
                    throw new IOException("Invalid clip point");
                }
                clip.points++;
            }
        }
        return clips;
    }

    private static final int INSERT = 0xa000;
    private static final int INSERT_END = INSERT + 20 * GestureEngine.LANES;

    static int insert(boolean synth, int strip, RoutInsert.Type type, int field) {
        return INSERT + ((synth ? type.pathClip : type.nodeClip) * 2 + field) * GestureEngine.LANES + strip;
    }

    boolean hasInsertsFrom(RoutInsert.Type first) {
        int start = insert(false, 0, first, 0);
        for (Clip slot : slots) if (slot.values.ceilingKey(start) != null) return true;
        return false;
    }

    private static RoutInsert.Type insertType(int id) {
        int block = (id - INSERT) / (2 * GestureEngine.LANES);
        for (RoutInsert.Type type : RoutInsert.TYPES) {
            if (block == type.nodeClip || block == type.pathClip) return type;
        }
        throw new IllegalArgumentException("Unknown insert address " + id);
    }

    private static int insertField(int id) { return (id - INSERT) / GestureEngine.LANES % 2; }

    static boolean discrete(int id) {
        if (id >= INSERT) return false;
        if (id >= WEIGHTED_BRUSH) return brushControl(id).discrete;
        if (id < SOUND) return id >= BRUSH && brushControl(id).discrete;
        RoutDrumPatch.Parameter parameter = soundParameter(id);
        return parameter.choices != null || "SEED".equals(parameter.label);
    }

    static int targetChannel(int id) {
        if (id >= INSERT) return (id - INSERT) % GestureEngine.LANES;
        if (id >= SYNTH_SAMPLE) return (id - SYNTH_SAMPLE) % GestureEngine.LANES;
        if (id >= WEIGHTED_BRUSH) return (id - WEIGHTED_BRUSH) % GestureEngine.LANES;
        if (id >= SOUND) return (id - SOUND) / STRIP_STRIDE % GestureEngine.LANES;
        if (id < BRUSH) return id / MIX_STRIDE % GestureEngine.LANES;
        return id < BRUSH_EXTENDED ? (id - BRUSH) / RoutSampler.LEGACY_CONTROLS
                : (id - BRUSH_EXTENDED) % GestureEngine.LANES;
    }

    static String targetLabel(int id) {
        if (id >= INSERT) {
            int strip = targetChannel(id);
            RoutInsert.Type type = insertType(id);
            int block = (id - INSERT) / (2 * GestureEngine.LANES);
            String name = block == type.pathClip ? RoutPercussion.pathName(strip) : RoutPercussion.nodeName(strip);
            return name + " " + type.label() + " " + type.fields[insertField(id)].label;
        }
        boolean sampleVoice = id >= SYNTH_SAMPLE;
        int channel = targetChannel(id);
        if (id < BRUSH) {
            boolean synth = id / MIX_STRIDE >= GestureEngine.LANES;
            return (synth ? RoutPercussion.pathName(channel) : RoutPercussion.nodeName(channel))
                    + " " + MIX_LABELS[id % MIX_STRIDE];
        }
        if (id >= SOUND && id < WEIGHTED_BRUSH) {
            int field = (id - SOUND) % ENGINE_STRIDE;
            String prefix = field >= SOUND_TONE_OFFSET ? ""
                    : field < RoutDrumPatch.TUNE || field == RoutDrumPatch.AMP_ATTACK_CURVE ? "AMP "
                    : field == RoutDrumPatch.TUNE ? "" : "FILTER ";
            return prefix + soundParameter(id).label;
        }
        RoutSampler.Control control = brushControl(id);
        int ordinal = control.ordinal();
        String prefix = ordinal >= RoutSampler.Control.AMP_ATTACK.ordinal()
                && ordinal <= RoutSampler.Control.AMP_CURVE.ordinal() ? "AMP "
                : ordinal >= RoutSampler.Control.FILTER_ATTACK.ordinal()
                && ordinal <= RoutSampler.Control.FILTER_CURVE.ordinal() ? "FILTER " : "";
        if (control == RoutSampler.Control.GRAIN_PROCESS) prefix = "GRAIN ";
        if (control == RoutSampler.Control.CYCLE_PROCESS) prefix = "WAVESET ";
        String slot = sampleVoice ? RoutPercussion.pathName(channel) : RoutPercussion.nodeName(channel);
        String label = sampleVoice && control == RoutSampler.Control.HIT_TAIL ? "BEND TIME" : control.label;
        return slot + " " + prefix + label;
    }

    static String targetScope(int id) {
        if (id < SOUND || id >= WEIGHTED_BRUSH) return "";
        int target = targetChannel(id);
        String channel = (id - SOUND) / STRIP_STRIDE >= GestureEngine.LANES
                ? RoutPercussion.pathName(target) : RoutPercussion.nodeName(target);
        return channel + " " + soundEngine(id).label;
    }

    static String targetValue(int id, int value) {
        if (id >= INSERT) return RoutInsert.format(insertType(id), insertField(id), value);
        if (id >= SOUND && id < WEIGHTED_BRUSH) return soundParameter(id).value(value);
        if (id >= BRUSH) return brushControl(id).format(value);
        if (id % MIX_STRIDE == PAN) return value == 0 ? "C" : (value < 0 ? "L " : "R ") + Math.abs(value);
        return value + "%";
    }

    private static boolean valid(int id, int value) {
        if (id >= INSERT_END) return false;
        if (id >= INSERT) {
            RoutPercussionMix.Parameter p = insertType(id).fields[insertField(id)];
            return value >= p.min && value <= p.max;
        }
        if (id < BRUSH) return value >= (id % MIX_STRIDE == PAN ? -100 : 0) && value <= 100;
        if (id < LEGACY_PARAMETERS || id >= WEIGHTED_BRUSH && id < WEIGHTED_BRUSH_END
                || id >= SYNTH_SAMPLE && id < SYNTH_SAMPLE + GestureEngine.LANES * RoutSampler.CONTROLS.length) {
            RoutSampler.Control control = brushControl(id);
            return value >= control.min && value <= control.max;
        }
        if (id < SOUND || id >= WEIGHTED_BRUSH) return false;
        RoutDrumPatch.Parameter parameter = soundParameter(id);
        return parameter != null && value >= parameter.min && value <= parameter.max;
    }

    private static RoutDrumPatch.Engine soundEngine(int id) {
        int index = (id - SOUND) % STRIP_STRIDE / ENGINE_STRIDE;
        return index < RoutDrumPatch.ALL_ENGINES.length ? RoutDrumPatch.ALL_ENGINES[index] : null;
    }

    private static RoutDrumPatch.Parameter soundParameter(int id) {
        int strip = (id - SOUND) / STRIP_STRIDE;
        if (strip >= 2 * GestureEngine.LANES) return null;
        RoutDrumPatch.Engine engine = soundEngine(id);
        boolean synth = strip >= GestureEngine.LANES;
        if (engine == null || synth && (engine.pages == null || engine == RoutDrumPatch.Engine.MEMBRANE_KICK
                || engine == RoutDrumPatch.Engine.MEDIUM)
                || !synth && engine.synthOnly()) return null;
        int field = (id - SOUND) % ENGINE_STRIDE;
        if (field < SOUND_TONE_OFFSET) {
            return engine != RoutDrumPatch.Engine.MEDIUM && field < RoutDrumPatch.SHAPE.length
                    ? RoutDrumPatch.SHAPE[field] : null;
        }
        field -= SOUND_TONE_OFFSET;
        return field < engine.parameters.length ? engine.parameters[field] : null;
    }

    private static RoutSampler.Control brushControl(int id) {
        if (id >= SYNTH_SAMPLE) return RoutSampler.CONTROLS[(id - SYNTH_SAMPLE) / GestureEngine.LANES];
        if (id >= WEIGHTED_BRUSH) {
            return RoutSampler.CONTROLS[RoutSampler.FIRST_WEIGHTED_BRUSH + (id - WEIGHTED_BRUSH) / GestureEngine.LANES];
        }
        int ordinal = id < BRUSH_EXTENDED ? (id - BRUSH) % RoutSampler.LEGACY_CONTROLS
                : RoutSampler.LEGACY_CONTROLS + (id - BRUSH_EXTENDED) / GestureEngine.LANES;
        return RoutSampler.CONTROLS[ordinal];
    }

    private static final class Clip {
        final TreeMap<Integer, TreeMap<Integer, Integer>> values = new TreeMap<>();
        int length = DEFAULT_LENGTH, points;
    }
}
