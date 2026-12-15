package com.s3g.midixy;

import com.s3g.midixy.TonePages.Parameter;

/** Controls for the single Scanned string on a SYNTH path. */
final class ScannedPatch {
    static final int EXCITE = 0, PICK = 1, HIT = 2, MOTION = 3, DAMP = 4, BRIGHT = 5,
            DRIVE = 6, TOUCH = 7, PROFILE = 8, MASS = 9, TENSION = 10, ANCHOR = 11, FREEZE = 12,
            MODEL = 13, DECAY = 14, DISPERSION = 15;

    static final TonePages PAGES = new TonePages(0, new String[]{"EXCITE", "BODY"},
            new int[][] {
                {MODEL, EXCITE, PICK, HIT, BRIGHT, DRIVE, TOUCH, FREEZE},
                {MOTION, DAMP, PROFILE, MASS, TENSION, ANCHOR, DECAY, DISPERSION}
            }, new Parameter[] {
                choice("NOTE EXCITER", "EXC", 0, "PLUCK", "STRIKE", "NOISE"),
                percent("STRIKE POSITION", "PICK", 1, 99, 24),
                percent("INITIAL EXCITATION", "HIT", 0, 100, 79),
                new Parameter("MOTION RATE", "RATE", 5, 600, 120, 1, 100, "Hz", true),
                percent("DAMPING", "DAMP", 0, 100, 12),
                percent("BRIGHTNESS", "BRIT", 0, 100, 75),
                percent("SUSTAINED DRIVE", "DRIV", 0, 100, 15),
                percent("TOUCH DRIVE", "TCH", 0, 100, 24),
                choice("BODY PROFILE", "BODY", 1, "EVEN", "RAMP", "COSINE", "IRREGULAR"),
                percent("MASS VARIATION", "MASS", 0, 100, 30),
                percent("TENSION VARIATION", "TENS", 0, 100, 25),
                percent("ANCHOR STIFFNESS", "ANCH", 0, 100, 15),
                choice("FREEZE SHAPE", "FRZ", 0, "OFF", "ON"),
                choice("MODEL", "MOD", 0, "SCAN", "STRING"),
                new Parameter("STRING DECAY", "DEC", 180, 12000, 4400, 20, 1, "ms", true),
                percent("STRING DISPERSION", "DISP", 0, 100, 16)
            }, (field, values) -> {
                boolean string = values.applyAsInt(MODEL) == 1;
                boolean frozen = !string && values.applyAsInt(FREEZE) != 0;
                switch (field) {
                    case PICK: return values.applyAsInt(EXCITE) != 2;
                    case FREEZE: return !string;
                    case DECAY: case DISPERSION: return string;
                    case DRIVE: case TOUCH: case DAMP: return !frozen;
                    case MOTION: case PROFILE: case ANCHOR: return !string && !frozen;
                    case MASS: case TENSION: return !string && !frozen && values.applyAsInt(PROFILE) != 0;
                    default: return true;
                }
            }, MODEL, EXCITE, PROFILE, FREEZE);

    private static Parameter choice(String label, String abbreviation, int initial, String... choices) {
        return new Parameter(label, abbreviation, 0, choices.length - 1, initial, 1, 1, "", false, choices);
    }

    private static Parameter percent(String label, String abbreviation, int min, int max, int initial) {
        return new Parameter(label, abbreviation, min, max, initial, 1, 1, "%", false);
    }

    private ScannedPatch() {}
}
