package com.s3g.midixy;

import com.s3g.midixy.TonePages.Parameter;

/** The parameter order of each voice also defines its native and Control Clip field order. */
final class ClubPatches {
    private ClubPatches() {}

    static final TonePages LADDER = pages("OSCILLATORS", "LADDER",
            percent("SAW TO PULSE", "WAVE", 12), percent("OSC 2 LEVEL", "OSC2", 70),
            semitones("OSC 2 TUNE", "TUNE", -12, 12, 0), number("OSC 2 FINE", "FINE", -35, 35, 5, "ct"),
            percent("SUB OCTAVE", "SUB", 52), percent("INPUT DRIVE", "DRV", 40),
            cutoff(420), percent("LADDER RESONANCE", "RES", 33), percent("KEY FOLLOW", "KEY", 55),
            semitones("FILTER SWEEP", "ENV", -24, 48, 26), time("SWEEP DECAY", "DEC", 185),
            percent("CLEAN SUB RETURN", "LOW", 28));

    static final TonePages CIRCUIT = pages("OSCILLATORS", "FILTER",
            percent("OSC 1 SAW TO PULSE", "WAVE", 40), percent("OSC 1 TO OSC 2", "MIX", 40),
            semitones("OSC 2 TUNE", "TUNE", -12, 12, 0), percent("PULSE MOD DEPTH", "PWM", 32),
            rate("PULSE MOD RATE", "RATE", 15), percent("SQUARE SUB", "SUB", 48),
            cutoff(690), percent("FILTER RESONANCE", "RES", 54),
            choice("FILTER RESPONSE", "MODE", "LP 12", "LP 24", "BAND", "HIGH"),
            percent("FILTER OVERDRIVE", "DRV", 45), semitones("FILTER SWEEP", "ENV", -24, 48, 21),
            time("SWEEP DECAY", "DEC", 145));

    static final TonePages CLUB_STACK = pages("STACK", "ARTICULATION",
            percent("CLEAN FUNDAMENTAL", "LOW", 50), percent("BRASS LEVEL", "BRAS", 70),
            percent("REED LEVEL", "REED", 60), choice("REED INTERVAL", "INT", "UNISON", "FIFTH", "OCTAVE"),
            number("BRASS DETUNE", "FINE", 0, 36, 9, "ct"), number("REED PULSE WIDTH", "PW", 12, 50, 26, "%"),
            semitones("ATTACK BEND", "BEND", -12, 12, -3), time("BEND TIME", "TIME", 60),
            number("VIBRATO DEPTH", "VIB", 0, 80, 10, "ct"), rate("VIBRATO RATE", "RATE", 54),
            percent("UPPER DRIVE", "DRV", 28), time("REED DECAY", "DEC", 190));

    private static TonePages pages(String first, String second, Parameter... controls) {
        return new TonePages(0, new String[]{first, second}, new int[][]{{0,1,2,3,4,5},{6,7,8,9,10,11}},
                controls, (field, values) -> true);
    }
    private static Parameter number(String label, String shortLabel, int min, int max, int initial, String unit) {
        return new Parameter(label, shortLabel, min, max, initial, 1, 1, unit, false);
    }
    private static Parameter percent(String label, String shortLabel, int initial) {
        return number(label, shortLabel, 0, 100, initial, "%");
    }
    private static Parameter semitones(String label, String shortLabel, int min, int max, int initial) {
        return number(label, shortLabel, min, max, initial, "st");
    }
    private static Parameter cutoff(int initial) {
        return new Parameter("ENGINE CUTOFF", "FREQ", 45, 14000, initial, 1, 1, "Hz", true);
    }
    private static Parameter time(String label, String shortLabel, int initial) {
        return new Parameter(label, shortLabel, 10, 2400, initial, 1, 1, "ms", true);
    }
    private static Parameter rate(String label, String shortLabel, int initial) {
        return new Parameter(label, shortLabel, 1, 120, initial, 1, 10, "Hz", true);
    }
    private static Parameter choice(String label, String shortLabel, String... values) {
        return new Parameter(label, shortLabel, 0, values.length-1, 0, 1, 1, "", false, values);
    }
}
