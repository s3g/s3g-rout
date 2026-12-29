package com.s3g.midixy;

import static com.s3g.midixy.RoutSampler.Control.*;

/** Source-independent factory settings. The user's file, trim, brush, envelopes and routing stay with the node. */
final class RoutSampleStarts {
    private static final RoutSampler.Control[] GRAIN = {
        ORIGIN, GRAIN_PROCESS, PROCESS_AMT, GRAIN_SIZE, DENSITY, HIT_TAIL, ATTACK_MIX,
        FIELD, TRAVEL, REGIONS, STEP_ORIGIN, QUALITY, WINDOW, SCATTER, SPRAY_BIAS, STEREO,
        PITCH_SPREAD, REVERSE_CHANCE, SIZE_VAR, LEVEL_VAR, TIME_SCATTER, WINDOW_SKEW
    };
    private static final RoutSampler.Control[] WAVES = {
        CYCLE_PROCESS, CYCLE_DEPTH, CYCLE_ORDER, CYCLE_ADVANCE, DETAIL, CYCLES, REPEATS,
        STRIDE, DIRECTION, PITCH_DROP, HIT_TAIL, CYCLE_JOIN, WANDER
    };
    static final RoutSampleStarts[] GRAINS = {
        new RoutSampleStarts("Paired rim", GRAIN)
                .set(GRAIN_PROCESS, 3).set(PROCESS_AMT, 78).set(GRAIN_SIZE, 13)
                .set(DENSITY, 47).set(HIT_TAIL, 270).set(ATTACK_MIX, 85)
                .set(FIELD, 48).set(TRAVEL, 105).set(STEP_ORIGIN, 1)
                .set(SCATTER, 9).set(STEREO, 38).set(PITCH_SPREAD, 1)
                .set(SIZE_VAR, 9).set(LEVEL_VAR, 8).set(WINDOW_SKEW, -32),
        new RoutSampleStarts("Shrinking spray", GRAIN)
                .set(ORIGIN, 2).set(GRAIN_PROCESS, 2).set(PROCESS_AMT, 91)
                .set(GRAIN_SIZE, 68).set(DENSITY, 84).set(HIT_TAIL, 390)
                .set(ATTACK_MIX, 48).set(FIELD, 52).set(QUALITY, 2)
                .set(WINDOW, 3).set(SCATTER, 27).set(SPRAY_BIAS, 1)
                .set(STEREO, 78).set(PITCH_SPREAD, 7).set(REVERSE_CHANCE, 32)
                .set(SIZE_VAR, 21).set(LEVEL_VAR, 12).set(TIME_SCATTER, 25)
                .set(WINDOW_SKEW, -52),
        new RoutSampleStarts("Sorted shaker", GRAIN)
                .set(ORIGIN, 3).set(GRAIN_PROCESS, 4).set(PROCESS_AMT, 100)
                .set(GRAIN_SIZE, 21).set(DENSITY, 40).set(HIT_TAIL, 620)
                .set(ATTACK_MIX, 30).set(FIELD, 78).set(REGIONS, 16)
                .set(STEP_ORIGIN, 1).set(WINDOW, 1).set(SCATTER, 2)
                .set(STEREO, 50).set(REVERSE_CHANCE, 12).set(SIZE_VAR, 6)
                .set(WINDOW_SKEW, 22),
        new RoutSampleStarts("Frozen foil", GRAIN)
                .set(ORIGIN, 0).set(GRAIN_PROCESS, 1).set(PROCESS_AMT, 84)
                .set(GRAIN_SIZE, 155).set(DENSITY, 35).set(HIT_TAIL, 870)
                .set(ATTACK_MIX, 18).set(FIELD, 38).set(TRAVEL, 0)
                .set(QUALITY, 2).set(WINDOW, 5).set(SCATTER, 37)
                .set(STEREO, 67).set(PITCH_SPREAD, 4).set(REVERSE_CHANCE, 56)
                .set(SIZE_VAR, 18).set(LEVEL_VAR, 12).set(TIME_SCATTER, 8)
                .set(WINDOW_SKEW, -15)
    };
    private static final RoutSampler.Control[] EPOCH = {
        BODY_POS, TRAVEL, FORM_TUNE, FORM_SHIFT, FORM_SMOOTH, WINDOW, FORM_OVERLAP, FORM_ROUGH, FORM_SUB, FORM_TRACE, FORM_GLIDE
    };
    static final RoutSampleStarts[] FORMANT = {
        new RoutSampleStarts("Held vowel", EPOCH).set(TRAVEL, 0),
        new RoutSampleStarts("Spectral trace", EPOCH).set(TRAVEL, 16).set(FORM_SMOOTH, 110)
                .set(FORM_OVERLAP, 320).set(FORM_TRACE, 78).set(FORM_GLIDE, 180),
        new RoutSampleStarts("Low choir", EPOCH).set(TRAVEL, 24).set(FORM_SHIFT, -7)
                .set(FORM_SUB, 35).set(FORM_OVERLAP, 310).set(FORM_SMOOTH, 75),
        new RoutSampleStarts("Reed flick", EPOCH).set(TRAVEL, 175).set(FORM_SHIFT, 9)
                .set(WINDOW, 4).set(FORM_OVERLAP, 150).set(FORM_ROUGH, 18),
        new RoutSampleStarts("Frayed wire", EPOCH).set(TRAVEL, -45).set(FORM_TUNE, 45)
                .set(FORM_SHIFT, 5).set(FORM_ROUGH, 78).set(FORM_SUB, 60).set(WINDOW, 5)
    };
    static final RoutSampleStarts[] WAVESETS = {
        new RoutSampleStarts("Recursive metal", WAVES)
                .set(CYCLE_PROCESS, 6).set(CYCLE_DEPTH, 76).set(CYCLE_ORDER, 3)
                .set(DETAIL, 2).set(REPEATS, 6).set(STRIDE, 2)
                .set(PITCH_DROP, 9).set(HIT_TAIL, 430).set(CYCLE_JOIN, 94)
                .set(WANDER, 4),
        new RoutSampleStarts("Cycle melt", WAVES)
                .set(CYCLE_PROCESS, 5).set(CYCLE_DEPTH, 95).set(CYCLE_ORDER, 2)
                .set(CYCLE_ADVANCE, 2).set(DETAIL, 3).set(CYCLES, 8)
                .set(REPEATS, 7).set(PITCH_DROP, 4).set(HIT_TAIL, 880)
                .set(CYCLE_JOIN, 91),
        new RoutSampleStarts("Folded skin", WAVES)
                .set(CYCLE_PROCESS, 4).set(CYCLE_DEPTH, 72).set(CYCLE_ADVANCE, 3)
                .set(DETAIL, 3).set(CYCLES, 3).set(REPEATS, 5)
                .set(PITCH_DROP, 17).set(HIT_TAIL, 265).set(CYCLE_JOIN, 98),
        new RoutSampleStarts("Broken contact", WAVES)
                .set(CYCLE_PROCESS, 1).set(CYCLE_DEPTH, 72).set(CYCLE_ORDER, 3)
                .set(CYCLE_ADVANCE, 2).set(DETAIL, 1).set(CYCLES, 8)
                .set(REPEATS, 2).set(STRIDE, 3).set(DIRECTION, 2)
                .set(PITCH_DROP, 2).set(HIT_TAIL, 375).set(CYCLE_JOIN, 88)
                .set(WANDER, 12)
    };

    final String name;
    private final RoutSampler.Control[] controls;
    private final java.util.EnumMap<RoutSampler.Control, Integer> overrides = new java.util.EnumMap<>(RoutSampler.Control.class);

    private RoutSampleStarts(String name, RoutSampler.Control[] controls) {
        this.name = name;
        this.controls = controls;
    }

    private RoutSampleStarts set(RoutSampler.Control control, int value) {
        overrides.put(control, value);
        return this;
    }

    static RoutSampleStarts[] forEngine(RoutSampler.Engine engine) {
        if (engine == RoutSampler.Engine.FORMANT) return FORMANT;
        return engine == RoutSampler.Engine.GRAINS ? GRAINS : WAVESETS;
    }

    void apply(RoutSampler sampler, int zone, RoutParameterClips clips, long now) {
        for (RoutSampler.Control control : controls) {
            int value = overrides.getOrDefault(control, control.initial);
            int id = sampler.parameter(zone, control);
            int previous = sampler.value(zone, control, clips, now);
            if (previous != value) clips.record(id, now, previous, value);
            sampler.set(zone, control, value);
        }
    }
}
