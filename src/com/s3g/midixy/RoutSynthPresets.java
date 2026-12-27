package com.s3g.midixy;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.s3g.midixy.RoutDrumPatch.Engine.*;

final class RoutSynthPresets {
    static final int LEAD = 2;
    static final String[] CATEGORIES = {"Bass", "Pad", "Lead"};
    static final RoutDrumPatch.Engine[] ENGINES = {FM_FULL, LOWFORM, NOISE_FULL, RESON_FULL, WT_FULL, SCANNED, LADDER_BASS, CIRCUIT_BASS, CLUB_STACK};
    static final int AUDITION_MS = 1200;

    // Start from TRKR's FULL patches and supply ADSRs for finger- and path-held gates.
    static final List<RoutDrumPresets.Preset> FACTORY = Collections.unmodifiableList(Arrays.asList(
        bass("FM Bass", "Low two-operator tone with feedback", FM_FULL,
                FullFmPatch.ALGORITHM, 0, FullFmPatch.TUNE, -120, FullFmPatch.INDEX1, 300,
                FullFmPatch.FEEDBACK, 15, FullFmPatch.HARM, -25, FullFmPatch.CUTOFF, 6000,
                FullFmPatch.DECAY1, 350, FullFmPatch.END1, 35, FullFmPatch.END2, 0),
        bass("Soft FM Bass", "Round carrier and a subdued second operator", FM_FULL,
                FullFmPatch.RATIO1, 10000, FullFmPatch.INDEX1, 95, FullFmPatch.FEEDBACK, 4,
                FullFmPatch.END1, 60, FullFmPatch.CUTOFF, 3200),
        pad("FM Pad", "Detuned operators with a slow rise in modulation", FM_FULL,
                FullFmPatch.ALGORITHM, 1, FullFmPatch.RATIO2, 5000, FullFmPatch.INDEX1, 200,
                FullFmPatch.INDEX2, 100, FullFmPatch.ATTACK1, 800, FullFmPatch.ATTACK2, 1500,
                FullFmPatch.DECAY1, 1200, FullFmPatch.DECAY2, 1800, FullFmPatch.END1, 80,
                FullFmPatch.END2, 50, FullFmPatch.DETUNE, 90, FullFmPatch.HARM, 20),
        pad("Glass FM", "Soft upper partials with a slow second operator", FM_FULL,
                FullFmPatch.ALGORITHM, 2, FullFmPatch.RATIO2, 30000, FullFmPatch.INDEX1, 105,
                FullFmPatch.INDEX2, 180, FullFmPatch.ATTACK2, 580, FullFmPatch.END2, 75),
        bass("Lowform Acid", "Resonant ladder bass with a short sweep", LOWFORM,
                LowformPatch.BODY, 2, LowformPatch.CUTOFF, 900,
                LowformPatch.FILTER_ENV, 30, LowformPatch.FILTER_DECAY, 220),
        bass("Lowform Rave", "Folded bass over a clean foundation", LOWFORM,
                LowformPatch.BODY, 3, LowformPatch.CUTOFF, 1600, LowformPatch.PUNCH, 12),
        pad("Lowform Swarm", "Seven-voice body with a slow amp rise", LOWFORM,
                LowformPatch.BODY, 1, LowformPatch.CUTOFF, 2600, LowformPatch.PUNCH, 0, LowformPatch.FILTER_ENV, 4),
        pad("Lowform Throat", "Formant body with a sustained low foundation", LOWFORM,
                LowformPatch.BODY, 4, LowformPatch.CUTOFF, 6000, LowformPatch.PUNCH, 0,
                LowformPatch.FILTER_ENV, 2),
        bass("Noise Sub", "Narrow harmonic noise bands around the played pitch", NOISE_FULL,
                FullNoisePatch.COUNT_BANDS, 30, FullNoisePatch.FIRST + 9, 13,
                FullNoisePatch.FIRST + 4, 2, FullNoisePatch.FIRST + 10, -120),
        bass("Grain Bass", "Low odd bands with a soft layer of noise", NOISE_FULL,
                FullNoisePatch.COUNT_BANDS, 40, FullNoisePatch.STYLE, 1,
                FullNoisePatch.FIRST + 9, 20, FullNoisePatch.FIRST + 14, 8),
        pad("Air Pad", "Harmonic noise with slow movement", NOISE_FULL,
                FullNoisePatch.COUNT_BANDS, 100, FullNoisePatch.FIRST + 4, 1, FullNoisePatch.FIRST + 9, 24,
                FullNoisePatch.FIRST + 12, 19, FullNoisePatch.FIRST + 13, 34),
        pad("Mist Pad", "Wide odd bands behind a slow envelope", NOISE_FULL,
                FullNoisePatch.COUNT_BANDS, 120, FullNoisePatch.STYLE, 1,
                FullNoisePatch.FIRST + 4, 1, FullNoisePatch.FIRST + 9, 36, FullNoisePatch.FIRST + 10, -85),
        bass("Reson Bass", "Low harmonic body with a dark attack", RESON_FULL,
                FullResonPatch.MODEL, 7, FullResonPatch.BRIGHTNESS, 35,
                FullResonPatch.DAMPING, 66, FullResonPatch.MASS, 73, FullResonPatch.TUNE, -120),
        bass("Wood Bass", "Damped resonator with a clear fundamental", RESON_FULL,
                FullResonPatch.MODEL, 0, FullResonPatch.BRIGHTNESS, 30,
                FullResonPatch.DAMPING, 54, FullResonPatch.COUPLING, 9),
        pad("Reson Open Pad", "TRKR’s open body with a slow gated envelope", RESON_FULL,
                FullResonPatch.HIT, 0, FullResonPatch.PUNCH, 0, FullResonPatch.DECAY, 1800,
                FullResonPatch.COUPLING, 15, FullResonPatch.DAMPING, 35),
        pad("Reson Glass Pad", "Bright body with softened upper modes", RESON_FULL,
                FullResonPatch.MODEL, 4, FullResonPatch.HIT, 0, FullResonPatch.BRIGHTNESS, 65,
                FullResonPatch.DAMPING, 33, FullResonPatch.POSITION, 47),
        bass("Table Sub Wave", "Triangle oscillator with a sub octave", WT_FULL,
                FullTablePatch.SHAPE, 1, FullTablePatch.SUB, 20),
        bass("Table Pulse Bass", "Pulse with a resonant filter sweep", WT_FULL,
                FullTablePatch.SHAPE, 3, FullTablePatch.PULSE, 330, FullTablePatch.SUB, 22,
                FullTablePatch.CUTOFF, 8500),
        pad("Table Spline Drift", "Eight-point spline with slow drift", WT_FULL,
                FullTablePatch.TYPE, 1, FullTablePatch.POINTS, 80, FullTablePatch.DRIFT, 65,
                FullTablePatch.DYNAMICS, 34),
        pad("Table Soft Pad", "Soft triangle, light detune and an extended release", WT_FULL,
                FullTablePatch.SHAPE, 1, FullTablePatch.DETUNE, 90, FullTablePatch.CUTOFF, 3400),
        bass("Scanned Wire", "Plucked string with uneven tension", SCANNED,
                ScannedPatch.PICK, 22, ScannedPatch.DAMP, 24, ScannedPatch.BRIGHT, 76),
        bass("Scanned Hammer", "Struck string with a quicker body motion", SCANNED,
                ScannedPatch.EXCITE, 1, ScannedPatch.MOTION, 245, ScannedPatch.ANCHOR, 36),
        pad("Scanned Drift", "Slow string motion with touch-driven sustain", SCANNED,
                ScannedPatch.PROFILE, 2, ScannedPatch.MOTION, 72, ScannedPatch.DRIVE, 34, ScannedPatch.TOUCH, 62),
        pad("Scanned Erosion", "Noise excites a slowly evolving uneven body", SCANNED,
                ScannedPatch.EXCITE, 2, ScannedPatch.PROFILE, 3, ScannedPatch.MASS, 68,
                ScannedPatch.TENSION, 60, ScannedPatch.DAMP, 8, ScannedPatch.DRIVE, 44),
        bass("Wound String", "Karplus–Strong pluck with a dark winding tail", SCANNED,
                ScannedPatch.MODEL, 1, ScannedPatch.PICK, 21, ScannedPatch.DAMP, 27, ScannedPatch.DRIVE, 17),
        bass("Brittle Wire", "Hard attack with brighter, dispersed partials", SCANNED,
                ScannedPatch.MODEL, 1, ScannedPatch.EXCITE, 1, ScannedPatch.BRIGHT, 84,
                ScannedPatch.DAMP, 10, ScannedPatch.DISPERSION, 62, ScannedPatch.DECAY, 3950),
        pad("Driven Strings", "Noise-excited string with contact-driven sustain", SCANNED,
                ScannedPatch.MODEL, 1, ScannedPatch.EXCITE, 2, ScannedPatch.BRIGHT, 62,
                ScannedPatch.DAMP, 36, ScannedPatch.DRIVE, 48, ScannedPatch.TOUCH, 68, ScannedPatch.DECAY, 6500),
        lead("FM Snap", "A short burst of upper partials over a sustained pitch", FM_FULL,
                FullFmPatch.INDEX1, 245, FullFmPatch.RATIO1, 20000, FullFmPatch.DECAY1, 160, FullFmPatch.END1, 16),
        lead("Lowform Bark", "A resonant attack and a narrow vowel", LOWFORM,
                LowformPatch.BODY, 4, LowformPatch.CUTOFF, 3100, LowformPatch.FILTER_ENV, 19),
        lead("Reed Noise", "A pitched column of harmonic noise", NOISE_FULL,
                FullNoisePatch.COUNT_BANDS, 55, FullNoisePatch.FIRST + 4, 1),
        lead("Reson Chime", "A bright struck edge above a held resonator", RESON_FULL,
                FullResonPatch.BRIGHTNESS, 75),
        lead("Pulse Call", "A bright pulse with a stable center", WT_FULL,
                FullTablePatch.SHAPE, 3, FullTablePatch.PULSE, 280),
        lead("Wire Call", "Firm pluck with touch-driven sustain", SCANNED,
                ScannedPatch.BRIGHT, 68, ScannedPatch.DRIVE, 38, ScannedPatch.TOUCH, 68),

        bass("Cellar Weight", "Detuned saws with a clean sub beneath the ladder", LADDER_BASS),
        bass("Round Knock", "Short filter punch with the second oscillator down an octave", LADDER_BASS,
                2,-12, 3,0, 6,260, 7,44, 9,32, 10,95, 11,16),
        lead("Bent Brass", "Fifth-tuned saws through a driven ladder", LADDER_BASS,
                1,42, 2,7, 4,14, 5,55, 6,1300, 9,16, 11,4),
        pad("Slow Copper", "Close detuning and a long downward sweep", LADDER_BASS,
                0,46, 3,11, 4,18, 6,1150, 7,20, 9,12, 10,1450),

        bass("Switch Bass", "Resonant twin pulses with a square sub", CIRCUIT_BASS),
        bass("Needle Bass", "Fast overdriven sweep through the steep low-pass", CIRCUIT_BASS,
                0,65, 1,62, 6,370, 7,74, 8,1, 9,70, 10,31, 11,110),
        lead("Relay Whistle", "Narrow band-pass pulse with an octave above", CIRCUIT_BASS,
                1,55, 2,12, 3,54, 6,1180, 7,74, 8,2, 10,10),
        pad("Pulse Wash", "Wide, slow pulse movement", CIRCUIT_BASS,
                0,90, 2,7, 3,78, 4,4, 5,8, 6,2100, 7,16, 10,6),

        bass("Floor Drop", "Clean low fundamental with a short downward pitch drop", CLUB_STACK,
                0,100, 1,14, 2,27, 4,2, 6,9, 7,68, 8,0, 11,90),
        bass("Rubber Knock", "A low scoop into a short octave reed", CLUB_STACK,
                0,90, 1,28, 2,68, 3,2, 6,-5, 7,42, 8,0, 11,82),
        lead("Rowhouse Horn", "Detuned brass, a fifth reed and a quick scoop", CLUB_STACK,
                0,24, 1,96, 2,73, 3,1, 4,14, 5,22, 6,-4, 7,65, 8,16, 11,170),
        lead("Answer Stab", "A clipped octave attack that settles into one pitch", CLUB_STACK,
                0,36, 1,45, 2,100, 3,2, 4,5, 6,2, 7,35, 8,3, 11,74),
        pad("Horn Choir", "Held brass with slow vibrato", CLUB_STACK,
                0,31, 1,78, 2,48, 3,1, 4,18, 6,0, 8,26, 9,35, 11,740)
    ));

    static final RoutDrumPatch DEFAULT = defaults(WT_FULL, 0);

    static RoutDrumPatch defaults(RoutDrumPatch.Engine engine, int category) {
        for (RoutDrumPresets.Preset preset : FACTORY) {
            if (preset.patch.engine == engine && preset.patch.sound == category) return preset.patch;
        }
        throw new IllegalArgumentException("Unsupported SYNTH engine or category");
    }

    private static RoutDrumPresets.Preset bass(String name, String detail, RoutDrumPatch.Engine engine,
                                             int... tone) {
        return preset(name, detail, engine, 0, 8, 245, 75, 126, 1350, 3200, tone);
    }

    private static RoutDrumPresets.Preset lead(String name, String detail, RoutDrumPatch.Engine engine,
                                             int... tone) {
        return preset(name, detail, engine, LEAD, 3, 170, 65, 108, 4200, 9200, tone);
    }

    private static RoutDrumPresets.Preset pad(String name, String detail, RoutDrumPatch.Engine engine,
                                            int... tone) {
        return preset(name, detail, engine, 1, 440, 730, 78, 770, 2400, 6200, tone);
    }

    private static RoutDrumPresets.Preset preset(String name, String detail, RoutDrumPatch.Engine engine,
            int category, int attack, int decay, int sustain, int release, int cutoff, int peak, int... tone) {
        RoutDrumPatch patch = RoutDrumPatch.fullPreset(category, engine, tone);
        int[] shape = {attack, decay, sustain, release, AUDITION_MS, 0,
                attack, decay, 44, release, cutoff, 14, peak, 0};
        for (int i = 0; i < shape.length; i++) patch = patch.editShape(i, shape[i]);
        return new RoutDrumPresets.Preset(name, detail, patch);
    }
}
