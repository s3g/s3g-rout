package com.s3g.midixy;

import java.util.Arrays;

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
    final int[] duckKeys = new int[GestureEngine.LANES];
    final int[] ensembleSends = new int[GestureEngine.LANES];
    RoutSynthBankFx.Settings effects = RoutSynthBankFx.Settings.DEFAULT;
    final RoutPercussion.Route[] routes = new RoutPercussion.Route[GestureEngine.LANES];
    final RoutInsert[] inserts = RoutInsert.slots();
    final RoutMixerEq.Settings[] equalizers = new RoutMixerEq.Settings[GestureEngine.LANES];
    final RoutDrumPatch[] patches = new RoutDrumPatch[GestureEngine.LANES];
    final String[] soundNames = new String[GestureEngine.LANES];
    final int[] lastNote = new int[GestureEngine.LANES];
    final int[] lastArticulation = new int[GestureEngine.LANES];
    final double[] noteStart = new double[GestureEngine.LANES];
    int bankLevel = 100, muteMask, soloMask;
    private boolean bankMuted;

    void setBankMuted(boolean mute) {
        if (bankMuted == mute) return;
        bankMuted = mute;
        updateMix();
    }

    boolean enabled, keyboard;
    int nextKeyPath = -1;
    final int[] grids = new int[GestureEngine.LANES];
    final RoutPercLink[] links = new RoutPercLink[GestureEngine.LANES];
    int root, scale = 2, octave = 3, octaves = MAX_OCTAVES;
    float aspect = 16f / 9;
    RoutMidiNotes.Output output = RoutMidiNotes.Output.INTERNAL;

    RoutSynth() {
        Arrays.fill(links, RoutPercLink.OFF);
        java.util.Arrays.fill(cellX, DEFAULT_SITE);
        java.util.Arrays.fill(cellY, DEFAULT_SITE);
        java.util.Arrays.fill(lastNote, REST);
        java.util.Arrays.fill(equalizers, RoutMixerEq.Settings.FLAT);
        for (int path = 0; path < mix.length; path++) setMix(path, Mix.LEVEL, 100);
    }

    // Allocated only for banks that have used a WAV-backed voice. Its channels feed the synth strips.
    RoutPercussion sampleKit;
    int samplePaths;

    boolean sampleVoice(int path) { return (samplePaths & (1 << path)) != 0; }

    RoutPercussion ensureSampleKit() {
        if (sampleKit == null) {
            sampleKit = new RoutPercussion();
            sampleKit.sampler.enabled = true;
            sampleKit.sampler.synthParameters = true;
            sampleKit.sampler.setCells(true);
            for (RoutPercussion.Channel channel : sampleKit.mix) channel.synthPath = true;
        }
        return sampleKit;
    }

    void assignSample(int path, RoutSampler.Engine family) {
        ensureSampleKit().sampler.setEngine(path, family);
        samplePaths |= 1 << path;
    }

    void clearSample(int path) {
        if (sampleVoice(path)) sampleKit.sampler.liftCell(path);
        samplePaths &= ~(1 << path);
    }

    boolean playSample(int bank, GestureEngine.Lane lane, int note, int velocity, RoutPercussion.Route route,
                       long now, RoutParameterClips clips, RoutPercussion.HitSink outputSink) {
        int path = lane.index;
        if (!sampleVoice(path)) return false;
        sampleKit.mix[path].bank = bank;
        sampleKit.mix[path].route = route;
        int pitch = output.internal() && !bankMuted && audible(path) ? note : REST;
        sampleKit.sampler.playCell(sampleKit, path, pitch, velocity, lane.articulation(), lane.current, now, clips, outputSink);
        return true;
    }

    RoutSynth copy() {
        RoutSynth result = new RoutSynth();
        result.applySettings(this);
        return result;
    }

    boolean sameSettings(RoutSynth other) {
        if (other == null) return false;
        for (int p = 0; p < links.length; p++) if (!links[p].same(other.links[p])) return false;
        return samplePaths == other.samplePaths && (sampleKit == null ? other.sampleKit == null
                : other.sampleKit != null && sampleKit.sampler.same(other.sampleKit.sampler))
                && enabled == other.enabled && keyboard == other.keyboard
                && root == other.root && scale == other.scale && octave == other.octave && octaves == other.octaves
                && output == other.output && bankLevel == other.bankLevel && muteMask == other.muteMask
                && soloMask == other.soloMask && Arrays.equals(grids, other.grids)
                && Arrays.equals(cellX, other.cellX) && Arrays.equals(cellY, other.cellY)
                && Arrays.equals(cellSize, other.cellSize) && Arrays.deepEquals(mix, other.mix)
                && effects.equals(other.effects) && Arrays.equals(ensembleSends, other.ensembleSends)
                && Arrays.equals(duckKeys, other.duckKeys)
                && Arrays.equals(inserts, other.inserts) && Arrays.equals(equalizers, other.equalizers) && Arrays.equals(patches, other.patches)
                && Arrays.equals(soundNames, other.soundNames);
    }

    void applySettings(RoutSynth source) {
        if (keyboard != source.keyboard) nextKeyPath = -1;
        if (source.sampleKit == null) {
            if (sampleKit != null) sampleKit.sampler.releaseCells();
            sampleKit = null;
        } else {
            for (int path = 0; path < mix.length; path++) if (!source.sampleVoice(path)) clearSample(path);
            ensureSampleKit().sampler.apply(source.sampleKit.sampler);
        }
        samplePaths = source.samplePaths;
        enabled = source.enabled;
        keyboard = source.keyboard;
        bankLevel = source.bankLevel;
        effects = source.effects;
        System.arraycopy(source.duckKeys, 0, duckKeys, 0, duckKeys.length);
        System.arraycopy(source.ensembleSends, 0, ensembleSends, 0, ensembleSends.length);
        System.arraycopy(source.links, 0, links, 0, links.length);
        System.arraycopy(source.grids, 0, grids, 0, grids.length);
        root = source.root;
        scale = source.scale;
        octave = source.octave;
        octaves = source.octaves;
        System.arraycopy(source.cellX, 0, cellX, 0, FIELD_CELLS);
        System.arraycopy(source.cellY, 0, cellY, 0, FIELD_CELLS);
        System.arraycopy(source.cellSize, 0, cellSize, 0, FIELD_CELLS);
        geometryRevision++;
        aspect = source.aspect;
        output = source.output;
        muteMask = source.muteMask;
        soloMask = source.soloMask;
        System.arraycopy(source.patches, 0, patches, 0, patches.length);
        System.arraycopy(source.soundNames, 0, soundNames, 0, soundNames.length);
        System.arraycopy(source.inserts, 0, inserts, 0, inserts.length);
        System.arraycopy(source.equalizers, 0, equalizers, 0, equalizers.length);
        for (int path = 0; path < mix.length; path++) {
            System.arraycopy(source.mix[path], 0, mix[path], 0, MIX.length);
        }
        updateMix();
    }

    void setMix(int path, Mix parameter, int value) {
        int[] strip = mix[path];
        strip[parameter.ordinal()] = value;
        updateMix(path);
    }

    void setDuckKey(int path, int value) {
        duckKeys[path] = Math.max(0, Math.min(100, value));
        updateMix(path);
    }

    void setEnsembleSend(int path, int value) {
        ensembleSends[path] = value;
        updateMix(path);
    }

    boolean hasBankEffects() {
        if (!effects.equals(RoutSynthBankFx.Settings.DEFAULT)) return true;
        for (int send : ensembleSends) if (send != 0) return true;
        return false;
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

    void updateMix(int path) {
        int[] strip = mix[path];
        routes[path] = mixRoute(path, strip[Mix.LEVEL.ordinal()] * .01f, strip[Mix.PAN.ordinal()] * .01f,
                strip[Mix.DELAY.ordinal()] * .01f, strip[Mix.REVERB.ordinal()] * .01f, Float.NaN);
    }

    RoutPercussion.Route mixRoute(int path, float level, float pan, float delay, float reverb, float cutoff) {
        level = !bankMuted && audible(path) ? level * bankLevel * .01f : 0f;
        return new RoutPercussion.Route(level * (float) Math.sqrt(.5f - .5f * pan),
                level * (float) Math.sqrt(.5f + .5f * pan), 0, duckKeys[path] * .01f, delay, reverb,
                equalizers[path], cutoff, .01f * ensembleSends[path]);
    }

    int baseCutoff(int path) {
        RoutDrumPatch patch = patches[path];
        return patch == null ? (int) RoutModulation.MAX_CUTOFF : patch.cutoff;
    }

    RoutDrumPatch editPatch(int path) {
        return patches[path] == null ? RoutSynthPresets.DEFAULT : patches[path];
    }

    String soundName(int path) {
        if (sampleVoice(path)) return sampleKit.sampler.engine(path).label;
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
