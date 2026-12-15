package com.s3g.midixy;

import com.s3g.midixy.TonePages.Parameter;

/** Per-junction tuning and impact for the PERC bank's shared body. */
final class MediumPatch {
    static final int TUNE = 0, DECAY = 1, DAMP = 2, COUPLE = 3, HARD = 4, FORCE = 5, RADIATION = 6, MODAL = 7, MATERIAL = 8;

    static final TonePages PAGES = new TonePages(0, new String[]{"BODY", "STRIKE"},
            new int[][] {{MATERIAL, MODAL, RADIATION, COUPLE, TUNE, DECAY, DAMP}, {HARD, FORCE}}, new Parameter[] {
                new Parameter("TUNE", "TUNE", 45, 620, 124, 1, 1, "Hz", true),
                new Parameter("DECAY", "DEC", 90, 3200, 760, 10, 1, "ms", true),
                percent("DAMPING", "DAMP", 40),
                percent("COUPLING", "CPL", 65),
                percent("STRIKE HARDNESS", "HARD", 56),
                percent("STRIKE FORCE", "FORC", 76),
                percent("RADIATION", "RAD", 28),
                percent("MODAL BLEND", "MOD", 42),
                new Parameter("MATERIAL", "MAT", 0, MediumMaterial.NAMES.length - 1,
                        MediumMaterial.STEEL.ordinal(), 1, 1, "", false, MediumMaterial.NAMES)
            }, (field, values) -> field != MATERIAL || values.applyAsInt(MODAL) != 0, MODAL);

    private static Parameter percent(String label, String abbreviation, int initial) {
        return new Parameter(label, abbreviation, 0, 100, initial, 1, 1, "%", false);
    }

    private MediumPatch() {}
}
