package com.s3g.midixy;

import java.io.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class RoutInsertTest {
    private static final int RATE = 48000, BANK = 6, FRAMES = 24000;

    private static void check(boolean condition, String text) {
        if (!condition) throw new AssertionError(text);
    }

    private static void set(RoutDrumSynth renderer, boolean melodic, RoutInsert effect, RoutPercussion.Route route) {
        boolean enabled = effect.type != RoutInsert.Type.OFF;
        renderer.inserts.controls.set(BANK, 0, melodic, effect, route,
                enabled ? effect.value(0) : 0, enabled ? effect.value(1) : 0);
    }

    private static float[] render(RoutInsert effect, int bank, int strip, boolean synth, RoutSliceSample wav,
                                  boolean sends) {
        RoutPercussion kit = new RoutPercussion();
        RoutPercussion.Channel channel = kit.mix[strip];
        channel.synthPath = synth;
        channel.bank = bank;
        channel.route = new RoutPercussion.Route(.7f, .65f, 0, 0, sends ? 1 : 0, sends ? .6f : 0);
        RoutSynthVoices voices = null;
        if (synth && wav == null) {
            AtomicIntegerArray notes = new AtomicIntegerArray(RoutSynthVoices.COUNT);
            AtomicReferenceArray<RoutPercussion.Route> routes = new AtomicReferenceArray<>(notes.length());
            int path = bank * GestureEngine.LANES + strip;
            routes.set(path, channel.route);
            notes.set(path, RoutSynthVoices.target(0, 48, 111, .7f));
            voices = new RoutSynthVoices(RATE, notes, routes);
        }
        RoutDrumSynth renderer = new RoutDrumSynth(RATE, null, voices);
        set(renderer, synth, effect, channel.route);
        if (wav != null) {
            RoutPercussion.Generation generation = new RoutPercussion.Generation();
            RoutPercussion.Hit hit = new RoutPercussion.Hit(strip, kit.patches[strip], .9f, .6f, channel, 0,
                    generation, generation);
            renderer.strike(hit.withSlice(0, new RoutSampler.Trigger(wav, 0, wav.frames(),
                    RoutSampler.Mode.SHOT, 1, 0)));
        } else if (!synth) renderer.strike(RoutDrumPatch.preset(1, RoutDrumPatch.Engine.NOISE), .9f, .6f, channel);
        float[] audio = new float[2 * FRAMES];
        renderer.render(audio, 0, FRAMES);
        return audio;
    }

    private static double difference(float[] a, float[] b, int first) {
        double sum = 0;
        for (int i = 2 * first; i < a.length; i++) {
            check(Float.isFinite(a[i]) && Float.isFinite(b[i]), "finite stereo output");
            sum += Math.abs(a[i] - b[i]);
        }
        return sum;
    }

    static void samples(RoutSliceSample wav) {
        for (boolean melodic : new boolean[]{false, true}) {
            float[] dry = render(RoutInsert.OFF, BANK, 0, melodic, wav, false);
            for (RoutInsert.Type type : new RoutInsert.Type[]{RoutInsert.Type.CHORUS, RoutInsert.Type.COMB, RoutInsert.Type.ENV_FILTER}) {
                float[] processed = render(RoutInsert.select(type), BANK, 0, melodic, wav, false);
                check(difference(dry, processed, 0) > .1, type + " on " + (melodic ? "sample synth path" : "sample node"));
            }
        }
    }

    private static void scenes() throws Exception {
        GestureEngine engine = new GestureEngine(BANK);
        engine.setPercussion(true, 0);
        RoutInsert effect = RoutInsert.select(RoutInsert.Type.PHASER).edit(4, 1432).bypassed(true);
        for (boolean used : new boolean[]{false, true}) {
            if (used) engine.percussion.inserts[0] = effect;
            int id = RoutParameterClips.insert(false, 0, effect.type, RoutInsert.PRIMARY);
            if (used) {
                engine.clips.startRecording(100);
                engine.clips.record(id, 160, 45, 208);
                engine.clips.finishRecording(350);
            }
            GestureScenes.Scene snapshot = new GestureScenes.Scene(engine.snapshot(), 40, engine.snapshotGroupMotions(),
                    engine.snapshotGroupBlends(), engine.percussion, engine.synth, engine.modulation, false, engine.clips);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            GestureScenes.write(new DataOutputStream(bytes), snapshot);
            byte[] data = bytes.toByteArray();
            check(used == (data[7] == 55), "only require new reader for insert content");
            GestureScenes.Scene restored = GestureScenes.read(new DataInputStream(new ByteArrayInputStream(data)));
            check(restored.percussion.inserts[0].equals(used ? effect : RoutInsert.OFF), "node settings recall");
            check(restored.percussion.inserts[1] == RoutInsert.OFF, "neighbor defaults off");
            if (used) {
                restored.clips.play(0);
                check(restored.clips.has(id) && restored.clips.value(id, 62, -1) == 208, "rate clip recall");
                check(RoutParameterClips.targetLabel(id).contains("PHASER RATE"), "clip label");
            }
        }
        engine.setPercussion(false, 0);
        engine.setSynth(true, 0);
        engine.synth.inserts[5] = RoutInsert.select(RoutInsert.Type.ROTARY).edit(0, 123);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), new GestureScenes.Scene(engine.snapshot(), 40,
                engine.snapshotGroupMotions(), engine.snapshotGroupBlends(), engine.percussion, engine.synth));
        GestureScenes.Scene restored = GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(restored.synth.inserts[5].equals(engine.synth.inserts[5]), "synth strip recall");
    }

    private static void switching() {
        RoutInsertRack rack = new RoutInsertRack(RATE);
        RoutPercussion.Route route = RoutPercussion.Route.PREVIEW;
        for (RoutInsert.Type type : RoutInsert.TYPES) {
            if (type == RoutInsert.Type.OFF) continue;
            RoutInsert effect = RoutInsert.select(type);
            rack.controls.set(BANK, 0, false, effect, route, effect.value(0), effect.value(1));
            for (int n = 0; n < 50; n++) {
                rack.begin(192);
                RoutInsertRack.Strip strip = rack.get(BANK, 0, false);
                check(rack.get(BANK, 0, true) == null && rack.get(BANK, 1, false) == null, "strip ownership");
                for (int f = 0; f < 192; f++) strip.add(f, .1f, -.2f);
                rack.process(strip, 192);
                check(strip.key[0] == .1f && strip.key[1] == -.2f, "dry key tap");
            }
        }
        rack.controls.set(BANK, 0, false, RoutInsert.OFF, null, 0, 0);
        for (int n = 0; n < 40; n++) {
            rack.begin(192);
            if (rack.count != 0) rack.process(rack.active[0], 192);
        }
        check(rack.count == 0, "off releases processor");
    }

    private static void tunedComb(int note) {
        RoutInsert fx = RoutInsert.select(RoutInsert.Type.COMB).edit(0, note).edit(1, 100).edit(3, 0);
        RoutInsertDsp dsp = new RoutInsertDsp(RATE);
        float[] audio = new float[2 * 9600];
        dsp.process(audio, 9600, fx, note, 100);
        audio[0] = .5f;
        dsp.process(audio, 9600, fx, note, 100);
        int period = (int)Math.round(RATE / RoutInsert.hz(note));
        for (int echo = 1; echo <= 2; echo++) {
            int at = (int)Math.round(echo * RATE / RoutInsert.hz(note));
            float sum = 0;
            for (int i = at - 2; i <= at + 2; i++) sum += audio[2 * i];
            check(sum > .2f, "comb echo at tuned period " + period);
        }
        for (int i = 1; i < period - 2; i++) check(audio[2 * i] == 0, "early comb echo");
        for (int i = 1; i < audio.length; i += 2) check(audio[i] == 0, "comb stereo separation");
    }

    private static double filterEnergy(int amount) {
        RoutInsert fx = RoutInsert.select(RoutInsert.Type.ENV_FILTER).edit(1, amount);
        RoutInsertDsp dsp = new RoutInsertDsp(RATE);
        float[] audio = new float[2 * FRAMES];
        for (int f = 0; f < FRAMES; f++)
            audio[2 * f] = audio[2 * f + 1] = (float)(.25 * Math.sin(f * 2 * Math.PI * 2500 / RATE));
        dsp.process(audio, FRAMES, fx, fx.value(0), amount);
        double energy = 0;
        for (int i = FRAMES; i < audio.length; i++) energy += audio[i] * audio[i];
        return energy;
    }

    private static void newClipTargets() throws IOException {
        int base = RoutParameterClips.insert(false, 0, RoutInsert.Type.ROTARY, 0);
        check(RoutParameterClips.insert(true, 0, RoutInsert.Type.ROTARY, 0) == base + 36, "legacy path clip ID");
        check(RoutParameterClips.insert(false, 0, RoutInsert.Type.CHORUS, 0) == base + 24, "legacy node clip ID");
        java.util.HashSet<Integer> ids = new java.util.HashSet<>();
        for (RoutInsert.Type type : RoutInsert.TYPES) {
            if (type == RoutInsert.Type.OFF) continue;
            for (boolean synth : new boolean[]{false, true}) {
                for (int strip = 0; strip < GestureEngine.LANES; strip++) {
                    for (int field = 0; field <= RoutInsert.SECONDARY; field++) {
                        int id = RoutParameterClips.insert(synth, strip, type, field);
                        check(ids.add(id), "unique clip address");
                        check(RoutParameterClips.targetLabel(id).endsWith(type.label() + " " + type.fields[field].label),
                                "correct insert target");
                    }
                }
            }
        }
        GestureEngine engine = new GestureEngine(BANK);
        engine.setPercussion(true, 0);
        int env = RoutParameterClips.insert(false, 0, RoutInsert.Type.ENV_FILTER, RoutInsert.SECONDARY);
        engine.clips.startRecording(100);
        engine.clips.record(env, 160, 0, -75);
        engine.clips.finishRecording(350);
        for (boolean assigned : new boolean[]{false, true}) {
            if (assigned) {
                engine.percussion.inserts[0] = RoutInsert.select(RoutInsert.Type.ENV_FILTER).edit(1, -75).edit(5, 1);
                engine.percussion.inserts[1] = RoutInsert.select(RoutInsert.Type.COMB).edit(0, 45);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            GestureScenes.write(new DataOutputStream(bytes), new GestureScenes.Scene(engine.snapshot(), 40,
                    engine.snapshotGroupMotions(), engine.snapshotGroupBlends(), engine.percussion, engine.synth,
                    engine.modulation, false, engine.clips));
            byte[] saved = bytes.toByteArray();
            check(saved[7] == 56, "new insert/clip reader version");
            GestureScenes.Scene scene = GestureScenes.read(new DataInputStream(new ByteArrayInputStream(saved)));
            check(Arrays.equals(scene.percussion.inserts, engine.percussion.inserts), "new effect recall");
            scene.clips.play(0);
            check(scene.clips.has(env) && scene.clips.value(env, 62, 0) == -75, "bipolar automation recall");
        }
    }

    public static void main(String[] args) throws Exception {
        tunedComb(45);
        tunedComb(57);
        double flat = filterEnergy(0);
        check(filterEnergy(100) > 4 * flat && filterEnergy(-100) < .25 * flat, "signed envelope response");
        newClipTargets();
        scenes();
        switching();
        for (RoutInsert.Type type : RoutInsert.TYPES) {
            if (type == RoutInsert.Type.OFF) continue;
            RoutInsert fx = RoutInsert.select(type);
            float[] dry = render(RoutInsert.OFF, BANK, 0, false, null, false);
            float[] processed = render(fx, BANK, 0, false, null, false);
            check(difference(dry, processed, 0) > 1, "audible " + type);
            check(Arrays.equals(dry, render(fx, BANK, 1, false, null, false)), "neighbor untouched");
            check(Arrays.equals(dry, render(fx, BANK - 1, 0, false, null, false)), "other bank untouched");
            check(Arrays.equals(dry, render(fx.bypassed(true), BANK, 0, false, null, false)), "bypass transparent");
            check(difference(render(fx, BANK, 0, false, null, true), processed, FRAMES / 2) > .1, "send return");
            check(difference(render(RoutInsert.OFF, BANK, 0, true, null, false),
                    render(fx, BANK, 0, true, null, false), 0) > 1, "synth " + type);
        }
        System.out.println("Strip inserts passed: DSP, isolation, send returns, dry key, switching, bypass, scenes and clips.");
    }
}
