package com.s3g.midixy;

/** A copy holds its own snapshot, independent of later edits to the source. */
abstract class RoutClipboard {
    final String source;

    private RoutClipboard(String source) { this.source = source; }

    static final class Path extends RoutClipboard {
        final GestureEngine.Take take;
        final int grid;
        final boolean noteMode;

        Path(String source, GestureEngine bank, GestureEngine.Lane lane) {
            super("PATH " + source);
            take = bank.snapshot(lane);
            grid = bank.laneGrid(lane);
            noteMode = bank.noteMode();
        }

        boolean canPaste(GestureEngine bank, GestureEngine.Lane lane) {
            return take != null && bank.canGeneratePath(lane) && (take.keys == null || bank.synthMode());
        }

        void paste(GestureEngine bank, GestureEngine.Lane lane, long now) {
            bank.pastePath(lane, take, now);
            if (noteMode && bank.noteMode()) bank.setLaneGrid(lane, grid, now);
        }
    }

    static final class Sound extends RoutClipboard {
        final boolean melodic;
        final int[] brush;
        final RoutSampler.Engine sampleEngine;
        final RoutSampler.Source sampleSource;
        final RoutDrumPatch patch;
        final String name;

        Sound(String source, GestureEngine bank, int slot) {
            super("SOUND " + source);
            melodic = bank.synthMode();
            brush = bank.sampleMode() ? new int[RoutSampler.CONTROLS.length] : null;
            if (brush != null) {
                for (RoutSampler.Control control : RoutSampler.CONTROLS) {
                    brush[control.ordinal()] = bank.percussion.sampler.get(slot, control);
                }
            }
            sampleEngine = bank.sampleMode() ? bank.percussion.sampler.engine(slot) : null;
            sampleSource = bank.sampleMode() ? bank.percussion.sampler.source(slot) : null;
            patch = melodic ? bank.synth.patches[slot] : brush == null ? bank.percussion.patches[slot] : null;
            name = melodic ? bank.synth.soundNames[slot] : null;
        }

        boolean canPaste(GestureEngine bank) {
            return melodic ? bank.synthMode() : bank.percussionMode() && (brush != null) == bank.sampleMode();
        }

        void paste(GestureEngine bank, int slot) {
            if (melodic) {
                bank.synth.patches[slot] = patch;
                bank.synth.soundNames[slot] = name;
            } else if (brush != null) {
                bank.percussion.sampler.setEngine(slot, sampleEngine);
                bank.percussion.sampler.setSource(slot, sampleSource);
                for (RoutSampler.Control control : RoutSampler.CONTROLS) {
                    bank.percussion.sampler.set(slot, control, brush[control.ordinal()]);
                }
            } else {
                bank.percussion.patches[slot] = patch;
            }
        }
    }

    static final class Bank extends RoutClipboard {
        final GestureScenes.Scene state;

        Bank(String source, GestureScenes.Scene state) {
            super("BANK " + source);
            this.state = state;
        }
    }
}
