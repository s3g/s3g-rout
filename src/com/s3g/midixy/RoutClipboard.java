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

    static final int SOUND = 1, MIX = 2, SENDS = 4;

    /** Base settings of one channel, captured independently of its paths, clips and mute state. */
    private static final class Strip {
        final boolean synth;
        final int level, pan, delay, reverb, duck, localBus;
        final RoutMixerEq.Settings eq;
        final RoutInsert insert;

        Strip(GestureEngine bank, int slot) {
            synth = bank.synthMode();
            if (synth) {
                RoutSynth path = bank.synth;
                int[] mix = path.mix[slot];
                level = mix[RoutSynth.Mix.LEVEL.ordinal()];
                pan = mix[RoutSynth.Mix.PAN.ordinal()];
                delay = mix[RoutSynth.Mix.DELAY.ordinal()];
                reverb = mix[RoutSynth.Mix.REVERB.ordinal()];
                duck = path.duckKeys[slot];
                localBus = path.ensembleSends[slot];
                eq = path.equalizers[slot];
                insert = path.inserts[slot];
            } else {
                RoutPercussion node = bank.percussion;
                int[] sends = node.sends[slot];
                level = node.levels[slot];
                pan = node.pans[slot];
                delay = sends[RoutPercussionMix.Bus.DELAY.ordinal()];
                reverb = sends[RoutPercussionMix.Bus.REVERB.ordinal()];
                duck = sends[RoutPercussionMix.Bus.DUCK.ordinal()];
                localBus = sends[RoutPercussionMix.Bus.DRUM.ordinal()];
                eq = node.equalizers[slot];
                insert = node.inserts[slot];
            }
        }

        boolean differs(Strip to, int parts) {
            if ((parts & MIX) != 0) {
                if (!insert.equals(to.insert) || level != to.level || pan != to.pan || eq.midStep != to.eq.midStep) return true;
                for (RoutMixerEq.Band band : RoutMixerEq.BANDS) {
                    if (eq.gain(band) != to.eq.gain(band)) return true;
                }
            }
            return (parts & SENDS) != 0 && (delay != to.delay || reverb != to.reverb
                    || duck != to.duck || (synth == to.synth && localBus != to.localBus));
        }

        void paste(GestureEngine bank, int slot, int parts) {
            if (bank.synthMode()) {
                RoutSynth path = bank.synth;
                int[] mix = path.mix[slot];
                if ((parts & MIX) != 0) {
                    mix[RoutSynth.Mix.LEVEL.ordinal()] = level;
                    mix[RoutSynth.Mix.PAN.ordinal()] = pan;
                    path.equalizers[slot] = eq;
                    path.inserts[slot] = insert;
                }
                if ((parts & SENDS) != 0) {
                    mix[RoutSynth.Mix.DELAY.ordinal()] = delay;
                    mix[RoutSynth.Mix.REVERB.ordinal()] = reverb;
                    path.duckKeys[slot] = duck;
                    if (synth) path.ensembleSends[slot] = localBus;
                }
                path.updateMix(slot);
            } else {
                RoutPercussion node = bank.percussion;
                if ((parts & MIX) != 0) {
                    node.levels[slot] = level;
                    node.pans[slot] = pan;
                    node.equalizers[slot] = eq;
                    node.inserts[slot] = insert;
                }
                if ((parts & SENDS) != 0) {
                    int[] sends = node.sends[slot];
                    sends[RoutPercussionMix.Bus.DELAY.ordinal()] = delay;
                    sends[RoutPercussionMix.Bus.REVERB.ordinal()] = reverb;
                    sends[RoutPercussionMix.Bus.DUCK.ordinal()] = duck;
                    if (!synth) sends[RoutPercussionMix.Bus.DRUM.ordinal()] = localBus;
                }
                node.updateMix(slot);
            }
        }
    }

    static final class Sound extends RoutClipboard {
        private final Strip strip;
        final boolean melodic;
        final boolean followsBankWav;
        final int[] brush;
        final RoutSampler.Engine sampleEngine;
        final RoutSampler.Source sampleSource;
        final RoutDrumPatch patch;
        final String name;

        Sound(String source, GestureEngine bank, int slot) {
            super("SOUND " + source);
            strip = new Strip(bank, slot);
            melodic = bank.synthMode();
            RoutSampler sampler = melodic && bank.synth.sampleVoice(slot) ? bank.synth.sampleKit.sampler
                    : bank.sampleMode() ? bank.percussion.sampler : null;
            brush = sampler == null ? null : new int[RoutSampler.CONTROLS.length];
            if (sampler != null) for (RoutSampler.Control control : RoutSampler.CONTROLS) {
                brush[control.ordinal()] = sampler.get(slot, control);
            }
            followsBankWav = sampler != null && !sampler.hasNodeSource(slot);
            sampleEngine = sampler == null ? null : sampler.engine(slot);
            sampleSource = sampler == null ? null : sampler.source(slot);
            patch = brush != null ? null : melodic ? bank.synth.patches[slot] : bank.percussion.patches[slot];
            name = melodic ? bank.synth.soundNames[slot] : null;
        }

        Sound(String label, boolean melodic, RoutDrumPatch patch, String name) {
            super("SOUND " + label);
            strip = null;
            this.melodic = melodic;
            this.patch = patch;
            this.name = melodic ? name : null;
            brush = null;
            sampleEngine = null;
            sampleSource = null;
            followsBankWav = false;
        }

        private Sound(Sound original, RoutDrumPatch patch, int[] brush) {
            super(original.source);
            strip = original.strip;
            this.brush = brush;
            melodic = original.melodic;
            this.patch = patch;
            name = original.name;
            sampleEngine = original.sampleEngine;
            sampleSource = original.sampleSource;
            followsBankWav = original.followsBankWav;
        }

        static double near(double position, int percent, java.util.Random random) {
            double range = percent * .01;
            double lo = Math.max(0, position - range), hi = Math.min(1, position + range);
            return lo + random.nextDouble() * (hi - lo);
        }

        Sound variation(java.util.Random random, int percent) {
            if (percent <= 0) return this;
            if (brush != null) {
                int[] values = brush.clone();
                for (RoutSampler.Control c : RoutSampler.CONTROLS) {
                    int at = c.ordinal(), value = brush[at];
                    switch (c) {
                        case TRAVEL:
                            if (sampleEngine != RoutSampler.Engine.FORMANT && sampleEngine != RoutSampler.Engine.GRAINS) continue;
                            break;
                        case FORM_SHIFT: case FORM_SMOOTH: case FORM_TUNE: case FORM_OVERLAP: case FORM_ROUGH: case FORM_SUB: case FORM_GLIDE: case FORM_TRACE:
                            if (sampleEngine != RoutSampler.Engine.FORMANT) continue;
                            break;
                        case PROCESS_AMT: case FIELD: case REVERSE_CHANCE: case STEREO:
                        case SIZE_VAR: case LEVEL_VAR: case TIME_SCATTER: case WINDOW_SKEW:
                        case ATTACK_MIX: case GRAIN_SIZE: case DENSITY: case SCATTER: case PITCH_SPREAD:
                            if (sampleEngine != RoutSampler.Engine.GRAINS) continue;
                            break;
                        case CYCLE_DEPTH: case PITCH_DROP: case CYCLE_JOIN: case WANDER:
                            if (sampleEngine != RoutSampler.Engine.WAVESETS) continue;
                            break;
                        case HIT_TAIL: case PATH_DEPTH: case BODY_POS:
                            if (!sampleEngine.strikeEngine()) continue;
                            break;
                        case LOOP_TIME:
                            if (sampleEngine.strikeEngine()) continue;
                            if (brush[RoutSampler.Control.MODE.ordinal()] != RoutSampler.Mode.LOOP.ordinal()) continue;
                            break;
                        case FILTER_AMOUNT:
                            if (brush[RoutSampler.Control.PEAK_CUTOFF.ordinal()] != 0) continue;
                            break;
                        case CUTOFF:
                            if (value == c.max) continue;
                            break;
                        case PEAK_CUTOFF: case GATE:
                            if (value == 0) continue;
                            break;
                        case SPEED: case AMP_ATTACK: case AMP_DECAY: case AMP_SUSTAIN: case AMP_RELEASE:
                        case AMP_CURVE: case FILTER_ATTACK: case FILTER_DECAY: case FILTER_SUSTAIN:
                        case FILTER_RELEASE: case FILTER_CURVE: case RESONANCE: break;
                        default: continue; // Keep the slice, markers, exact trims and brush gestures.
                    }
                    double pos = (value - c.min) / (double)(c.max - c.min);
                    boolean curved = c.curvedSlider();
                    double varied = near(curved ? Math.sqrt(pos) : pos, percent, random);
                    int raw = c.min + (int)Math.round((c.max - c.min) * (curved ? varied * varied : varied));
                    values[at] = c == RoutSampler.Control.PEAK_CUTOFF || c == RoutSampler.Control.GATE ? Math.max(1, raw) : raw;
                }
                return new Sound(this, null, values);
            }
            if (patch == null) return this; // Basic has no stored engine parameters.
            return new Sound(this, patch.variation(random, percent, melodic), null);
        }

        private RoutSampler.Source nodeSourceFor(RoutSampler target) {
            return followsBankWav && (sampleSource == target.shared || sampleSource != null && sampleSource.same(target.shared))
                    ? null : sampleSource;
        }

        boolean changes(GestureEngine bank, int slot) {
            if (!canPaste(bank)) return false;
            if (melodic && bank.synth.sampleVoice(slot) != (brush != null)) return true;
            if (brush == null) {
                RoutDrumPatch old = melodic ? bank.synth.patches[slot] : bank.percussion.patches[slot];
                return !(patch == old || patch != null && patch.sameSound(old))
                        || melodic && !java.util.Objects.equals(name, bank.synth.soundNames[slot]);
            }
            RoutSampler target = melodic ? bank.synth.sampleKit.sampler : bank.percussion.sampler;
            RoutSampler.Source node = nodeSourceFor(target);
            if (sampleEngine != target.engine(slot) || target.hasNodeSource(slot) != (node != null)
                    || node != null && !node.same(target.source(slot))) return true;
            for (RoutSampler.Control c : RoutSampler.CONTROLS) if (brush[c.ordinal()] != target.get(slot,c)) return true;
            return false;
        }

        Sound varied(java.util.Random random, int percent) {
            return variation(random, percent);
        }

        boolean hasStrip() { return strip != null; }

        boolean hasVariation() { return patch != null || brush != null; }

        boolean canPaste(GestureEngine bank, int parts) {
            return parts != 0 && bank.noteMode()
                    && ((parts & SOUND) == 0 || canPaste(bank))
                    && ((parts & (MIX | SENDS)) == 0 || hasStrip());
        }

        boolean changes(GestureEngine bank, int slot, int parts) {
            if (!canPaste(bank, parts)) return false;
            return ((parts & SOUND) != 0 && changes(bank, slot))
                    || ((parts & (MIX | SENDS)) != 0 && strip.differs(new Strip(bank, slot), parts));
        }

        void paste(GestureEngine bank, int slot, int parts) {
            if (!canPaste(bank, parts)) return;
            if ((parts & SOUND) != 0) paste(bank, slot);
            if ((parts & (MIX | SENDS)) != 0) strip.paste(bank, slot, parts);
        }

        boolean canPaste(GestureEngine bank) {
            return melodic ? bank.synthMode() : bank.percussionMode() && (brush != null) == bank.sampleMode();
        }

        void paste(GestureEngine bank, int slot) {
            if (brush != null) {
                if (melodic) bank.synth.assignSample(slot, sampleEngine);
                RoutSampler target = melodic ? bank.synth.sampleKit.sampler : bank.percussion.sampler;
                target.setEngine(slot, sampleEngine);
                target.setSource(slot, nodeSourceFor(target));
                for (RoutSampler.Control control : RoutSampler.CONTROLS) target.set(slot, control, brush[control.ordinal()]);
            } else if (melodic) {
                bank.synth.clearSample(slot);
                bank.synth.patches[slot] = patch;
                bank.synth.soundNames[slot] = name;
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
