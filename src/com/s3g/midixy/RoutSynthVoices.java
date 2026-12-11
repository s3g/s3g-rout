package com.s3g.midixy;

import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** One sustained voice per path, mixed before the shared master. */
final class RoutSynthVoices {
    static final int COUNT = GestureEngine.MIDI_BANKS * GestureEngine.LANES;
    static final int PREVIEW = COUNT, SLOTS = COUNT + 1;
    private static final int CONTACT_MASK = 127, VELOCITY_SHIFT = 7, NOTE_SHIFT = 14;
    private static final int NOTE_MASK = 255, ARTICULATION_SHIFT = 22;
    private static final float HEADROOM = .08f;
    private static final float[] SINE = new float[1024];
    static {
        for (int i = 0; i < SINE.length; i++) {
            SINE[i] = (float) Math.sin(i * (2 * Math.PI / SINE.length));
        }
    }

    private final AtomicIntegerArray targets;
    private final AtomicReferenceArray<RoutPercussion.Route> routes;
    private final Voice[] voices;
    private final RoutNativeDrums nativePool;
    private final AtomicReferenceArray<RoutSynthBankFx.Settings> effectSettings;
    private final RoutSynthBankFx[] bankEffects = new RoutSynthBankFx[GestureEngine.MIDI_BANKS];
    private final AtomicReferenceArray<RoutDrumPatch> patches;
    private final float[] nativeSamples = new float[2 * RoutPercussionMix.BLOCK];
    private final int rate, replacementFade;
    private int seed = 0x71e58329;
    private final float release, toneSlew, mixSlew, biteDecay;
    private final float[] increments = new float[128];

    RoutSynthVoices(int rate, AtomicIntegerArray targets, AtomicReferenceArray<RoutPercussion.Route> routes) {
        this(rate, targets, routes, null, null);
    }

    RoutSynthVoices(int rate, AtomicIntegerArray targets, AtomicReferenceArray<RoutPercussion.Route> routes,
                    AtomicReferenceArray<RoutDrumPatch> patches, RoutNativeDrums nativePool) {
        this(rate, targets, routes, patches, nativePool, null);
    }

    RoutSynthVoices(int rate, AtomicIntegerArray targets, AtomicReferenceArray<RoutPercussion.Route> routes,
                    AtomicReferenceArray<RoutDrumPatch> patches, RoutNativeDrums nativePool,
                    AtomicReferenceArray<RoutSynthBankFx.Settings> effectSettings) {
        this.rate = rate;
        this.effectSettings = effectSettings;
        if (effectSettings != null) {
            for (int i = 0; i < bankEffects.length; i++) {
                bankEffects[i] = new RoutSynthBankFx(rate, RoutPercussionMix.BLOCK);
            }
        }
        this.targets = targets;
        this.routes = routes;
        this.nativePool = nativePool;
        this.patches = patches;
        voices = new Voice[targets.length()];
        replacementFade = Math.max(1, rate / 300);
        release = HEADROOM / (rate * .025f);
        toneSlew = 1f / (rate * .012f);
        mixSlew = 200f / rate;
        biteDecay = 1 - 1f / (rate * .035f);
        RoutMixerEq.Table eq = new RoutMixerEq.Table(rate);
        for (int i = 0; i < voices.length; i++) voices[i] = new Voice(eq);
        for (int note = 0; note < increments.length; note++) {
            increments[note] = (float) (440 * Math.pow(2, (note - 69) / 12d) * SINE.length / rate);
        }
    }

    static int target(int previous, int note, int velocity, float contact) {
        return target(previous, note, velocity, contact, 0);
    }

    static int target(int previous, int note, int velocity, float contact, int articulation) {
        if (note < 0) return 0;
        int index = note + 1;
        if (note(previous) == note && articulation(previous) == articulation) {
            velocity = (previous >>> VELOCITY_SHIFT) & 127;
        }
        return articulation << ARTICULATION_SHIFT | index << NOTE_SHIFT | velocity << VELOCITY_SHIFT
                | Math.round(CONTACT_MASK * GestureEngine.clamp(contact));
    }

    private static int note(int state) { return ((state >>> NOTE_SHIFT) & NOTE_MASK) - 1; }

    private static int articulation(int state) { return state >>> ARTICULATION_SHIFT;
    }

    boolean prepare() {
        boolean wet = false;
        for (int slot = 0; slot < voices.length; slot++) {
            Voice voice = voices[slot];
            voice.effects = slot == PREVIEW ? null : bankEffects[slot / GestureEngine.LANES];
            voice.state = targets.get(slot);
            voice.nextPatch = patches == null ? null : patches.get(slot);
            if (voice.state == 0 && voice.level == 0) continue;
            RoutPercussion.Route route = routes.get(slot);
            voice.route = route == null ? RoutPercussion.Route.PREVIEW : route;
            if (voice.level == 0) voice.eq.reset(voice.route.eq);
            else voice.eq.prepare(voice.route.eq);
            wet |= voice.route.hasSends() || voice.sends[RoutPercussionMix.DELAY] > .0001f
                    || voice.sends[RoutPercussionMix.REVERB] > .0001f;
        }
        return wet;
    }

    void mix(float[] stereo, int start, int end, RoutPercussionMix effects) {
        if (effectSettings != null) {
            for (int bank = 0; bank < bankEffects.length; bank++) {
                RoutSynthBankFx.Settings settings = effectSettings.get(bank);
                bankEffects[bank].begin(settings == null ? RoutSynthBankFx.Settings.DEFAULT : settings, end - start);
            }
        }
        for (int slot = 0; slot < voices.length; slot++) {
            Voice voice = voices[slot];
            if (voice.state == 0 && voice.level == 0) continue;
            int pitch = note(voice.state);
            float strike = ((voice.state >>> VELOCITY_SHIFT) & 127) / 127f;
            float size = (voice.state & CONTACT_MASK) / (float) CONTACT_MASK;
            if (voice.patch == null && voice.nextPatch == null) {
                mixBasic(voice, stereo, start, start, end, pitch, strike, size, effects);
            } else {
                mixPatched(slot, voice, stereo, start, end, pitch, strike, size, effects);
            }
        }
        if (effectSettings != null) {
            for (RoutSynthBankFx bank : bankEffects) bank.mixDrive(stereo, start, end, effects);
        }
    }

    void mixEnsemble(float[] stereo, int start, int end) {
        if (effectSettings != null) {
            for (RoutSynthBankFx bank : bankEffects) bank.mixEnsemble(stereo, start, end);
        }
    }

    private void mixBasic(Voice voice, float[] stereo, int start, int first, int end, int pitch, float strike,
                          float size, RoutPercussionMix effects) {
        float level = strike * HEADROOM;
        if (pitch != voice.pitch || articulation(voice.state) != voice.articulation) {
            voice.pitch = pitch;
            voice.articulation = articulation(voice.state);
            if (pitch >= 0) {
                voice.increment = increments[pitch];
                voice.attack = level / (rate * (.015f - .010f * strike));
                voice.bite = .45f * strike * strike;
            }
        }
        float tone = pitch < 0 ? voice.tone : .06f + .66f * size;
        for (int frame = first; frame < end; frame++) {
            voice.level = Math.max(voice.level - release, Math.min(level, voice.level + voice.attack));
            if (voice.level == 0) break;
            voice.tone += toneSlew * (tone - voice.tone);
            voice.bite *= biteDecay;
            float sample = basic(voice);
            if (!Float.isNaN(voice.route.cutoff) || voice.cutoffPosition < .999f) {
                if ((voice.filterTick++ & 15) == 0) tuneFilter(voice, RoutModulation.MAX_CUTOFF, 0, 1f);
                sample = voice.lowPass.tick(sample);
            }
            add(voice, stereo, start, frame, sample * voice.level, effects);
        }
    }

    private float basic(Voice voice) {
        float sample = (sine(voice.phase) + (voice.tone + voice.bite) * sine(2 * voice.phase)) / 1.30f;
        voice.phase += voice.increment;
        if (voice.phase >= SINE.length) voice.phase -= SINE.length;
        return sample;
    }

    private void mixPatched(int slot, Voice voice, float[] stereo, int start, int end, int pitch,
                            float strike, float size, RoutPercussionMix effects) {
        int frame = start;
        if (pitch >= 0 && (pitch != voice.pitch || articulation(voice.state) != voice.articulation
                || voice.nextPatch != voice.patch || voice.releaseAge >= 0)) {
            if (voice.level > 0) {
                if (voice.fadeLeft == 0) {
                    voice.fadeLeft = replacementFade;
                    voice.fadeStep = voice.level / replacementFade;
                }
                int count = Math.min(end - frame, voice.fadeLeft);
                if (voice.patch != null) nativePool.render(nativeSlot(slot), nativeSamples, count);
                for (int i = 0; i < count; i++) {
                    voice.level = Math.max(0, voice.level - voice.fadeStep);
                    float sample = voice.patch == null ? basic(voice) : voice.lowPass.tick(nativeSample(i));
                    add(voice, stereo, start, frame++, sample * voice.level, effects);
                }
                voice.fadeLeft -= count;
                if (voice.fadeLeft > 0) return;
            }
            startVoice(slot, voice, pitch, strike, size);
        } else {
            voice.fadeLeft = 0;
        }
        if (frame >= end) return;
        if (voice.patch == null) {
            mixBasic(voice, stereo, start, frame, end, pitch, strike, size, effects);
            return;
        }
        if (pitch < 0 && voice.releaseAge < 0) {
            voice.releaseAge = 0;
            voice.releaseLevel = voice.level;
            voice.filterRelease = voice.filterEnvelope;
            voice.fadeLeft = 0;
        }
        if (voice.level == 0 && voice.releaseAge >= 0) {
            voice.patch = null;
            voice.pitch = RoutSynth.REST;
            return;
        }
        int nativeStart = frame;
        nativePool.render(nativeSlot(slot), nativeSamples, end - frame);
        RoutDrumPatch patch = voice.patch;
        float ampReleaseFrames = Math.max(rate * .005f, patch.amp.release * rate * .001f);
        float filterReleaseFrames = Math.max(1, patch.filter.release * rate * .001f);
        float millis = 1000f / rate;
        for (; frame < end; frame++) {
            if (voice.releaseAge >= 0) {
                voice.level = voice.releaseLevel * Math.max(0, 1 - voice.releaseAge / ampReleaseFrames);
                voice.filterEnvelope = voice.filterRelease * Math.max(0, 1 - voice.releaseAge / filterReleaseFrames);
                voice.releaseAge++;
            } else {
                voice.level = voice.levelScale * patch.amp.held(voice.age * millis * voice.attackScale);
                voice.filterEnvelope = patch.filter.held(voice.age * millis);
            }
            voice.contact += (size - voice.contact) * toneSlew;
            if ((voice.filterTick++ & 15) == 0) {
                float sweep = (float) Math.exp(patch.filterDepth * voice.filterEnvelope);
                tuneFilter(voice, patch.cutoff, patch.resonance, sweep * (.64f + 1.12f * voice.contact));
            }
            float signal = voice.lowPass.tick(nativeSample(frame - nativeStart));
            add(voice, stereo, start, frame, signal * voice.level, effects);
            if (voice.age < 8 * rate) voice.age++;
            if (voice.releaseAge >= 0 && voice.level == 0) {
                voice.patch = null;
                voice.pitch = RoutSynth.REST;
                break;
            }
        }
    }

    private void tuneFilter(Voice voice, float base, int resonance, float scale) {
        float cutoff = voice.route.cutoff;
        if (Float.isNaN(cutoff) && !voice.cutoffMoving) {
            voice.lowPass.tune(base * scale, resonance, rate);
            return;
        }
        float target = Float.isNaN(cutoff) ? RoutModulation.cutoffPosition(base) : cutoff;
        voice.cutoffPosition += Math.min(1f, 16f * toneSlew) * (target - voice.cutoffPosition);
        voice.cutoffMoving = !Float.isNaN(cutoff) || Math.abs(target - voice.cutoffPosition) > .0001f;
        voice.lowPass.tune(RoutModulation.cutoffHz(voice.cutoffPosition) * scale, resonance, rate);
    }

    private void startVoice(int slot, Voice voice, int pitch, float strike, float size) {
        voice.patch = voice.nextPatch;
        voice.pitch = pitch;
        voice.articulation = articulation(voice.state);
        voice.age = voice.filterTick = 0;
        voice.releaseAge = -1;
        voice.level = 0;
        voice.contact = size;
        voice.levelScale = .23f * strike;
        voice.attackScale = .76f + .48f * strike;
        voice.lowPass.reset();
        float base = voice.patch == null ? RoutModulation.MAX_CUTOFF : voice.patch.cutoff;
        voice.cutoffMoving = !Float.isNaN(voice.route.cutoff);
        voice.cutoffPosition = voice.cutoffMoving ? voice.route.cutoff : RoutModulation.cutoffPosition(base);
        if (voice.patch == null) {
            voice.increment = increments[pitch];
            voice.attack = strike * HEADROOM / (rate * (.015f - .010f * strike));
            voice.bite = .45f * strike * strike;
            return;
        }
        int tuned = pitch + voice.patch.tune;
        float frequency = (float) Math.min(rate * .42, 440 * Math.pow(2, (tuned - 69) / 12d));
        nativePool.strike(nativeSlot(slot), voice.patch, seed += 0x9e3779b9, frequency);
    }

    private int nativeSlot(int slot) { return RoutDrumSynth.VOICES + slot; }

    private float nativeSample(int frame) {
        return (nativeSamples[frame * 2] + nativeSamples[frame * 2 + 1]) * .5f;
    }

    private void add(Voice voice, float[] stereo, int start, int frame, float sample, RoutPercussionMix effects) {
        voice.left += mixSlew * (voice.route.left - voice.left);
        voice.right += mixSlew * (voice.route.right - voice.right);
        float shaped = voice.eq.mono(sample);
        float left = shaped * voice.left, right = shaped * voice.right;
        RoutSynthBankFx bank = voice.effects;
        if (bank != null) {
            voice.ensemble += mixSlew * (voice.route.ensemble - voice.ensemble);
            bank.feedEnsemble(2 * (frame - start), left, right, voice.ensemble);
            if (bank.driving()) {
                voice.route.smoothSends(voice.sends, mixSlew);
                bank.feedDrive(2 * (frame - start), left, right,
                        voice.sends[RoutPercussionMix.DELAY], voice.sends[RoutPercussionMix.REVERB]);
                return;
            }
        }
        if (effects == null) {
            stereo[2 * frame] += left;
            stereo[2 * frame + 1] += right;
        } else {
            voice.route.smoothSends(voice.sends, mixSlew);
            effects.add(frame - start, left, right, voice.sends);
        }
    }

    private static float sine(float phase) {
        int step = (int) phase;
        int index = step & (SINE.length - 1);
        float a = SINE[index], b = SINE[(index + 1) & (SINE.length - 1)];
        return a + (b - a) * (phase - step);
    }

    private static final class Voice {
        int pitch = RoutSynth.REST, articulation, state, age, filterTick, releaseAge = -1, fadeLeft;
        float level, phase, increment, tone, bite, attack, left, right, fadeStep;
        float contact, filterEnvelope, releaseLevel, filterRelease, levelScale, attackScale;
        float cutoffPosition = 1f;
        boolean cutoffMoving;
        RoutDrumPatch patch, nextPatch;
        final LowPass lowPass = new LowPass();
        final RoutMixerEq.Filter eq;
        RoutPercussion.Route route;
        RoutSynthBankFx effects;
        float ensemble;
        final float[] sends = new float[RoutPercussionMix.BUSES.length];

        Voice(RoutMixerEq.Table table) {
            eq = new RoutMixerEq.Filter(table);
        }
    }

    private static final class LowPass {
        private float a1, a2, a3, band, low;

        void reset() { band = low = 0; }

        void tune(float cutoff, int resonance, int rate) {
            float g = (float) Math.tan(Math.PI * Math.max(40, Math.min(rate * .43f, cutoff)) / rate);
            float damping = 1.42f - resonance * .0122f;
            a1 = 1 / (1 + g * (g + damping));
            a2 = g * a1;
            a3 = g * a2;
        }

        float tick(float value) {
            float v = value - low;
            float nextBand = a1 * band + a2 * v;
            float nextLow = low + a2 * band + a3 * v;
            band = 2 * nextBand - band;
            low = 2 * nextLow - low;
            return nextLow;
        }
    }

}
