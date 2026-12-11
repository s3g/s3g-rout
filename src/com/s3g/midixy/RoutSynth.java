package com.s3g.midixy;

/** Scale and editable pitch cells for one melodic bank. */
final class RoutSynth {
    static final int REST = -1;
    static final String[] ROOTS = {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};
    // Keep names, order and pitch classes in step with s3g TRKR's Pattern.
    static final String[] SCALES = {
        "MINOR", "MAJOR", "MINOR PENTATONIC", "CHROMATIC", "MAJOR PENTATONIC",
        "DORIAN", "PHRYGIAN", "LYDIAN", "MIXOLYDIAN", "LOCRIAN",
        "HARMONIC MINOR", "MELODIC MINOR", "WHOLE TONE", "BLUES"
    };
    private static final int[][] INTERVALS = {
        {0, 2, 3, 5, 7, 8, 10}, {0, 2, 4, 5, 7, 9, 11}, {0, 3, 5, 7, 10},
        {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}, {0, 2, 4, 7, 9},
        {0, 2, 3, 5, 7, 9, 10}, {0, 1, 3, 5, 7, 8, 10}, {0, 2, 4, 6, 7, 9, 11},
        {0, 2, 4, 5, 7, 9, 10}, {0, 1, 3, 5, 6, 8, 10},
        {0, 2, 3, 5, 7, 8, 11}, {0, 2, 3, 5, 7, 9, 11}, {0, 2, 4, 6, 8, 10},
        {0, 3, 5, 6, 7, 10}
    };
    static final int MIN_OCTAVES = 2, MAX_OCTAVES = 4, CELLS = MAX_OCTAVES * 12;
    static final int FIELD_CELLS = CELLS + 4 + 2 * (MAX_OCTAVES - 1);
    static final float DEFAULT_SITE = -1;
    static final int MAX_KEY_NOTES = GestureEngine.MAX_CAPTURE_MS / 8;

    static final class Key {
        final GestureEngine.Sample strike;
        final int end, note, velocity;

        Key(GestureEngine.Sample strike, int end, int note, int velocity) {
            this.strike = strike;
            this.end = end;
            this.note = note;
            this.velocity = velocity;
        }
    }

    enum Mix { LEVEL, PAN, DELAY, REVERB }
    static final Mix[] MIX = Mix.values();
    final RoutSynthGeometry geometry = new RoutSynthGeometry();
    final float[] cellX = new float[FIELD_CELLS], cellY = new float[FIELD_CELLS];
    final int[] cellSize = new int[FIELD_CELLS];
    int geometryRevision;
    final int[][] mix = new int[GestureEngine.LANES][MIX.length];
    final RoutPercussion.Route[] routes = new RoutPercussion.Route[GestureEngine.LANES];
    final RoutMixerEq.Settings[] equalizers = new RoutMixerEq.Settings[GestureEngine.LANES];
    final RoutDrumPatch[] patches = new RoutDrumPatch[GestureEngine.LANES];
    final String[] soundNames = new String[GestureEngine.LANES];
    final int[] lastNote = new int[GestureEngine.LANES];
    final int[] lastArticulation = new int[GestureEngine.LANES];
    final double[] noteStart = new double[GestureEngine.LANES];
    int bankLevel = 100, muteMask, soloMask;

    boolean enabled, keyboard;
    int nextKeyPath = -1;
    final int[] grids = new int[GestureEngine.LANES];
    int root, scale = 2, octave = 3, octaves = MAX_OCTAVES;
    float aspect = 16f / 9;
    RoutMidiNotes.Output output = RoutMidiNotes.Output.INTERNAL;

    RoutSynth() {
        java.util.Arrays.fill(cellX, DEFAULT_SITE);
        java.util.Arrays.fill(cellY, DEFAULT_SITE);
        java.util.Arrays.fill(lastNote, REST);
        java.util.Arrays.fill(equalizers, RoutMixerEq.Settings.FLAT);
        for (int path = 0; path < mix.length; path++) setMix(path, Mix.LEVEL, 100);
    }

    RoutSynth copy() {
        RoutSynth copy = new RoutSynth();
        copy.enabled = enabled;
        copy.keyboard = keyboard;
        copy.bankLevel = bankLevel;
        System.arraycopy(grids, 0, copy.grids, 0, grids.length);
        copy.root = root;
        copy.scale = scale;
        copy.octave = octave;
        copy.octaves = octaves;
        System.arraycopy(cellX, 0, copy.cellX, 0, FIELD_CELLS);
        System.arraycopy(cellY, 0, copy.cellY, 0, FIELD_CELLS);
        System.arraycopy(cellSize, 0, copy.cellSize, 0, FIELD_CELLS);
        copy.aspect = aspect;
        copy.output = output;
        copy.muteMask = muteMask;
        copy.soloMask = soloMask;
        System.arraycopy(patches, 0, copy.patches, 0, patches.length);
        System.arraycopy(soundNames, 0, copy.soundNames, 0, soundNames.length);
        for (int path = 0; path < mix.length; path++) {
            System.arraycopy(mix[path], 0, copy.mix[path], 0, MIX.length);
            copy.routes[path] = routes[path];
            copy.equalizers[path] = equalizers[path];
        }
        return copy;
    }

    void setMix(int path, Mix parameter, int value) {
        int[] strip = mix[path];
        strip[parameter.ordinal()] = value;
        updateMix(path);
    }

    void setEq(int path, RoutMixerEq.Settings settings) {
        equalizers[path] = settings;
        updateMix(path);
    }

    void setBankLevel(int level) {
        bankLevel = level;
        updateMix();
    }

    boolean audible(int path) {
        int bit = 1 << path;
        return (muteMask & bit) == 0 && (soloMask == 0 || (soloMask & bit) != 0);
    }

    void updateMix() {
        for (int path = 0; path < mix.length; path++) updateMix(path);
    }

    private void updateMix(int path) {
        int[] strip = mix[path];
        float level = audible(path) ? strip[Mix.LEVEL.ordinal()] * bankLevel * .0001f : 0;
        float pan = strip[Mix.PAN.ordinal()] * .01f;
        routes[path] = new RoutPercussion.Route(level * (float) Math.sqrt(.5f - .5f * pan),
                level * (float) Math.sqrt(.5f + .5f * pan), 0, 0,
                strip[Mix.DELAY.ordinal()] * .01f, strip[Mix.REVERB.ordinal()] * .01f, equalizers[path]);
    }

    RoutDrumPatch editPatch(int path) {
        return patches[path] == null ? RoutSynthPresets.DEFAULT : patches[path];
    }

    String soundName(int path) {
        if (patches[path] == null) return "BASIC";
        return soundNames[path] == null ? patches[path].engine.label : soundNames[path];
    }

    boolean updateNote(int path, int note, int articulation, long now) {
        boolean samePitch = lastNote[path] == note;
        if (samePitch && lastArticulation[path] == articulation) return false;
        lastNote[path] = note;
        lastArticulation[path] = articulation;
        if (note != REST) noteStart[path] = now;
        return samePitch && note != REST;
    }

    int rows() { return INTERVALS[scale].length; }
    int interval(int row) { return INTERVALS[scale][row]; }
    int note(int cell) { return cell < 0 || cell >= CELLS ? REST : (octave + 1) * 12 + root + cell; }
    String cellLabel(int cell) {
        int pitch = note(cell);
        return pitch == REST ? "REST" : name(pitch);
    }
    int maxOctave() { return 8 - octaves; }

    int noteAt(float x, float y) {
        geometry.update(this);
        int cell = geometry.cellAt(x, y);
        return note(cell);
    }

    void resizeCell(int cell, int size) {
        if (cellSize[cell] == size) return;
        cellSize[cell] = size;
        geometryRevision++;
    }

    void resetCell(int cell) {
        cellX[cell] = cellY[cell] = DEFAULT_SITE;
        cellSize[cell] = 0;
        geometryRevision++;
    }

    static String name(int note) { return ROOTS[note % 12] + (note / 12 - 1); }

    int velocity(GestureEngine.Sample point) {
        float vx = point.vx * aspect;
        float speed = (float) Math.sqrt(vx * vx + point.vy * point.vy);
        return Math.max(1, Math.round(127 * RoutPercussion.strikeVelocity(speed, point.z)));
    }
}
