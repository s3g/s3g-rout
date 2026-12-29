package com.s3g.midixy;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Strip sums live on the audio thread. The UI publishes immutable settings at control primary. */
final class RoutInsertRack {
    private static final int COUNT = GestureEngine.MIDI_BANKS * GestureEngine.LANES;

    static final class Config {
        final RoutInsert effect;
        final RoutPercussion.Route route;
        final boolean synth;
        final int primary, secondary;
        Config(RoutInsert effect, RoutPercussion.Route route, boolean synth, int primary, int secondary) {
            this.effect = effect;
            this.route = route;
            this.synth = synth;
            this.primary = primary;
            this.secondary = secondary;
        }
    }

    static final class Controls {
        final AtomicReferenceArray<Config> slots = new AtomicReferenceArray<>(COUNT);
        void set(int bank, int strip, boolean synth, RoutInsert effect, RoutPercussion.Route route, int primary, int secondary) {
            int index = bank * GestureEngine.LANES + strip;
            Config old = slots.get(index);
            if (effect.type == RoutInsert.Type.OFF) {
                if (old != null) slots.set(index, null);
            } else if (old == null || old.effect != effect || old.route != route || old.synth != synth
                    || old.primary != primary || old.secondary != secondary) {
                slots.set(index, new Config(effect, route, synth, primary, secondary));
            }
        }
    }

    static final class Strip {
        final RoutInsertDsp dsp;
        final float[] audio = new float[2 * RoutPercussionMix.BLOCK], key = new float[audio.length];
        final float[] sends = new float[4];
        final int bank;
        Config config;
        boolean capture, disabling, signal;
        int tail;
        float l, r, ensemble;
        Strip(int rate, int bank) { dsp = new RoutInsertDsp(rate); this.bank = bank; }
        void add(int frame, float left, float right) {
            int i = 2 * frame;
            audio[i] += left;
            audio[i + 1] += right;
            signal |= left != 0 || right != 0;
        }
    }

    Controls controls = new Controls();
    private final Strip[] slots = new Strip[COUNT];
    final Strip[] active = new Strip[COUNT];
    private final int tailFrames;
    int count;

    RoutInsertRack(int rate) {
        tailFrames = rate * 2;
        for (int i = 0; i < COUNT; i++) slots[i] = new Strip(rate, i / GestureEngine.LANES);
    }

    boolean begin(int frames) {
        count = 0;
        boolean wet = false;
        for (int i = 0; i < COUNT; i++) {
            Strip s = slots[i];
            Config next = controls.slots.get(i);
            if (next != null && s.config != null && next.synth != s.config.synth) {
                s.dsp.clear();
                s.config = null;
                s.tail = 0;
            }
            s.disabling = next == null || next.effect.bypass || next.effect.wetPercent(next.secondary) == 0;
            s.capture = !s.disabling || s.dsp.active();
            if (!s.capture) { s.config = null; continue; }
            if (s.config == null) {
                s.l = next.route.left;
                s.r = next.route.right;
                s.ensemble = next.route.ensemble;
                next.route.smoothSends(s.sends, 1);
            }
            if (next != null) s.config = next;
            Arrays.fill(s.audio, 0, 2 * frames, 0);
            s.signal = false;
            active[count++] = s;
            wet |= s.config.route.hasSends() || RoutDrumSynth.hasSends(s.sends);
        }
        return wet;
    }

    Strip get(int bank, int strip, boolean synth) {
        if (count == 0 || bank < 0 || strip < 0) return null;
        Strip s = slots[bank * GestureEngine.LANES + strip];
        return s.capture && s.config.synth == synth ? s : null;
    }

    boolean process(Strip s, int frames) {
        if (s.signal) s.tail = tailFrames;
        else if (s.tail <= 0 && !s.disabling) { s.dsp.clear(); return false; }
        else s.tail -= frames;
        System.arraycopy(s.audio, 0, s.key, 0, frames * 2);
        Config c = s.config;
        s.dsp.process(s.audio, frames, s.disabling ? RoutInsert.OFF : c.effect, c.primary, c.secondary);
        return true;
    }
}
