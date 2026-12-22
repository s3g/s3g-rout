package com.s3g.midixy;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;

public final class RoutBankGroupsTest {
    private static void check(boolean yes, String label) {
        if (!yes) throw new AssertionError(label);
    }

    private static GestureScenes.Scene recall(GestureScenes.Scene scene) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), scene);
        return GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    private static void sceneAndMidi() throws IOException {
        GestureEngine engine = new GestureEngine();
        GestureScenes.Scene scene = new GestureScenes.Scene(engine.snapshot(), 40,
                engine.snapshotGroupMotions(), engine.snapshotGroupBlends());
        check(recall(scene).groups.same(RoutBankGroups.DIRECT), "old scene opens direct");
        RoutBankGroups mix = RoutBankGroups.DIRECT.split().assign(7, 0).level(1, 75).level(2, 45).fade(true, 50);
        check(Math.abs(mix.gain(0) - .75 * Math.sqrt(.5)) < 1e-6 && mix.gain(7) == 1, "trim, curve, direct");
        check(mix.fade(false, 97).gain(4) == .45f && mix.fade(true,100).gain(0) == 0, "bypass and endpoints");
        GestureScenes.Scene saved = scene.withGroups(mix);
        check(!saved.sameEdit(scene) && mix.same(recall(saved).groups), "history and scene round trip");
        RoutBankGroups muted = mix.mute(1, true);
        check(muted.gain(0) == 0 && muted.gain(4) == mix.gain(4) && muted.gain(7) == 1f,
                "group mute isolates its assigned banks and spares direct audio");
        check(muted.level(1, 85).mute(1, false).same(mix.level(1, 85)), "unmute uses current fader position");
        check(recall(scene.withGroups(muted.mute(2,true))).groups.same(muted.mute(2,true)),
                "scene retains both group mutes");
        List<RoutModulation.Mapping> routes = new ArrayList<>();
        for (int t = RoutModulation.MIX_BASE; t <= RoutModulation.GROUP_MUTE_2; t++)
            routes.add(new RoutModulation.Mapping("Deck", 128 + t - RoutModulation.MIX_BASE, t, RoutModulation.Mode.RANGE, 100, 0, 50));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        RoutModulation.writeMappings(new DataOutputStream(bytes), routes, true);
        check(routes.equals(RoutModulation.readMappings(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), true)), "MIDI Learn persistence");
        bytes.reset();
        RoutModulation.writeMappings(new DataOutputStream(bytes), routes, false);
        try {
            RoutModulation.readMappings(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), false);
            throw new AssertionError("external mixer target accepted in an internal wire");
        } catch (IOException expected) { }
    }

    private static void render() {
        int rate = 48000, frames = RoutPercussionMix.BLOCK;
        AtomicIntegerArray notes = new AtomicIntegerArray(RoutSynthVoices.SLOTS);
        AtomicReferenceArray<RoutPercussion.Route> routes = new AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
        RoutSynth synth = new RoutSynth();
        int second = GestureEngine.LANES * 4;
        routes.set(0, synth.routes[0]);
        routes.set(second, synth.routes[0]);
        notes.set(0, RoutSynthVoices.target(0, 55, 110, .7f));
        notes.set(second, RoutSynthVoices.target(0, 67, 110, .7f));
        RoutDrumSynth audio = new RoutDrumSynth(rate, null, new RoutSynthVoices(rate, notes, routes));
        RoutDrumSynth.BankPeaks meters = new RoutDrumSynth.BankPeaks(rate);
        audio.meter(meters);
        float[] sound = new float[2 * frames];
        for (int endpoint : new int[]{0,100,0}) {
            audio.bankGroups = RoutBankGroups.DIRECT.split().fade(true,endpoint);
            for (int block=0; block<14; block++) {
                meters.begin();
                audio.render(sound,0,7);
                audio.render(sound,7,frames);
            }
            meters.clear();
            float[] peaks = meters.measure();
            int on = endpoint == 0 ? 0 : 4, off = 4-on;
            check(peaks[2*on] > .001f && peaks[2*off] == 0f, "held notes follow the crossfader");
            check(peaks[2*(GestureEngine.MIDI_BANKS + (endpoint == 0 ? 0 : 1))] == peaks[2*on], "group sum meter");
        }
        audio.bankGroups = RoutBankGroups.DIRECT.split().mute(1, true);
        for (int block = 0; block < 14; block++) {
            meters.begin();
            audio.render(sound, 0, frames);
        }
        meters.clear();
        float[] peaks = meters.measure();
        check(peaks[0] == 0 && peaks[2 * 4] > .001f, "Kill silences the selected group during held notes");
        RoutBankGroups.Ramp ramp = new RoutBankGroups.Ramp(rate);
        ramp.begin(RoutBankGroups.DIRECT.split().fade(true,100), 10);
        check(ramp.at(0,0) > .99f && ramp.at(0,9) < ramp.at(0,0) && ramp.at(-1,5) == 1f, "smooth fade, independent preview");
    }

    private static final RoutPercussionMix.Bus DRUM = RoutPercussionMix.Bus.DRUM, DUCK = RoutPercussionMix.Bus.DUCK;
    private static final RoutBankGroups GROUPS = RoutBankGroups.DIRECT.split().assign(2, 0).assign(3, 0);
    private static final int FRAMES = RoutPercussionMix.BLOCK;

    private static RoutPercussionMix.Settings scopes(int duck, int drum) {
        return RoutPercussionMix.Settings.DEFAULT.edit(DUCK, RoutPercussionMix.SCOPE, duck)
                .edit(DRUM, RoutPercussionMix.SCOPE, drum);
    }

    private static void scopeRecall() throws IOException {
        GestureEngine engine = new GestureEngine();
        GestureScenes.Scene bank = new GestureScenes.Scene(engine.snapshot(), 40,
                engine.snapshotGroupMotions(), engine.snapshotGroupBlends());
        for (int duck = 0; duck <= 1; duck++) for (int drum = 0; drum <= 1; drum++) {
            GestureScenes.Scene scene = GestureScenes.Scene.withBanks(new GestureScenes.Scene[]{bank}, 0,
                    97, 88, scopes(duck, drum).edit(RoutPercussionMix.Bus.DELAY, 2, 63)).withGroups(GROUPS);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            GestureScenes.write(new DataOutputStream(out), scene);
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(out.toByteArray()));
            in.readInt();
            check(in.readInt() == (duck + drum == 0 ? 42 : 45), "legacy size when both scopes are MIX");
            GestureScenes.Scene saved = recall(scene);
            check(saved.effects.grouped(DUCK) == (duck == 1) && saved.effects.grouped(DRUM) == (drum == 1)
                    && saved.effects.value(RoutPercussionMix.Bus.DELAY, 2) == 63 && saved.groups.same(GROUPS),
                    "independent scope recall and following scene fields");
        }
    }

    // Same waveform on two banks exposes nonlinear interaction at the drum processor.
    private static float[] drumOutput(int duck, int drum, int first, int second, RoutBankGroups groups) {
        RoutPercussionMix mixer = new RoutPercussionMix(48000);
        mixer.configure(scopes(duck, drum).edit(DRUM, 0, 100).edit(DRUM, 1, 90).edit(DRUM, 2, 85), 120);
        RoutBankGroups.Ramp ramp = new RoutBankGroups.Ramp(48000);
        float[] output = new float[2 * FRAMES], sends = {1, 0, 0, 0};
        for (int block = 0; block < 20; block++) {
            ramp.begin(groups, FRAMES);
            mixer.begin(FRAMES, ramp);
            for (int i = 0; i < FRAMES; i++) {
                float wave = .6f * (float)Math.sin(.023 * (block * FRAMES + i));
                if (first >= 0) mixer.add(first, i, wave, wave, sends);
                if (second >= 0) mixer.add(second, i, wave, wave, sends);
            }
            mixer.render(output, 0, FRAMES);
        }
        return output;
    }

    private static double sumDifference(float[] together, float[] first, float[] second) {
        double peak = 0;
        for (int i = 0; i < together.length; i++)
            peak = Math.max(peak, Math.abs(together[i] - first[i] - second[i]));
        return peak;
    }

    private static void drumScopes() {
        for (int duck = 0; duck <= 1; duck++) for (int drum = 0; drum <= 1; drum++) {
            float[] first = drumOutput(duck, drum, 0, -1, GROUPS);
            for (int bank : new int[]{1, 2, 4}) {
                float[] second = drumOutput(duck, drum, -1, bank, GROUPS);
                float[] both = drumOutput(duck, drum, 0, bank, GROUPS);
                double interaction = sumDifference(both, first, second);
                check(drum == 1 && bank != 1 ? interaction < 1e-5 : interaction > .01,
                        "drum interaction for scope=" + drum + " bank=" + bank);
            }
        }
        float[] full = drumOutput(0, 1, 0, -1, GROUPS);
        float[] half = drumOutput(0, 1, 0, -1, GROUPS.level(1, 50));
        float[] mute = drumOutput(0, 1, 0, 4, GROUPS.fade(true, 100));
        float[] solo = drumOutput(0, 1, 4, -1, GROUPS);
        float[] direct = drumOutput(0, 1, 2, -1, GROUPS.mute(1, true).mute(2, true));
        for (int i = 0; i < full.length; i++) {
            check(Math.abs(half[i] - .5f * full[i]) < 1e-5, "group fader follows the processed return");
            check(Math.abs(solo[i] - mute[i]) < 1e-5, "crossfader isolates dry and Drum Bus together");
            check(Math.abs(direct[i] - full[i]) < 1e-5, "Direct drum return bypasses both group mutes");
        }
    }

    private static void sharedTails() {
        RoutPercussionMix stable = new RoutPercussionMix(48000), switched = new RoutPercussionMix(48000);
        RoutBankGroups.Ramp ramp = new RoutBankGroups.Ramp(48000);
        float[] reference = new float[2 * FRAMES], actual = new float[2 * FRAMES], sends = {0, 0, 1, 1};
        double tailEnergy = 0;
        for (int block = 0; block < 180; block++) {
            ramp.begin(block < 2 ? GROUPS : GROUPS.mute(1, true), FRAMES);
            if (block == 2 || block == 15) switched.configure(scopes(block == 2 ? 1 : 0, 1), RoutPercussion.DEFAULT_BPM);
            stable.begin(FRAMES, ramp);
            switched.begin(FRAMES, ramp);
            if (block == 0) {
                stable.add(0, 0, .8f, -.6f, sends);
                switched.add(0, 0, .8f, -.6f, sends);
            }
            stable.render(reference, 0, FRAMES);
            switched.render(actual, 0, FRAMES);
            for (int i = 0; i < reference.length; i++) {
                check(Math.abs(reference[i] - actual[i]) < 1e-6, "scope switches preserve shared returns");
                if (block > 15) tailEnergy += actual[i] * actual[i];
            }
        }
        check(tailEnergy > .001, "shared wet returns continue after origin group mutes");
    }

    private static void movingKey() {
        RoutPercussionMix mixer = new RoutPercussionMix(48000);
        mixer.configure(scopes(1, 0).edit(DUCK, 0, 100).edit(DUCK, 1, -60)
                .edit(DUCK, 2, 1).edit(DUCK, 3, 0).edit(DUCK, 4, 10), 120);
        RoutBankGroups.Ramp ramp = new RoutBankGroups.Ramp(48000);
        float[] key = {0, 1, 0, 0}, dry = new float[4], output = new float[2 * FRAMES];
        for (int block = 0; block < 45; block++) {
            // Two Direct banks share a detector. Move the key into G1, then mute G1.
            RoutBankGroups membership = block < 8 ? GROUPS : GROUPS.assign(2, 1);
            ramp.begin(block < 25 ? membership : membership.mute(1, true), FRAMES);
            mixer.begin(FRAMES, ramp);
            for (int frame = 0; frame < FRAMES; frame++) {
                mixer.add(2, frame, .5f, 0, key);
                mixer.add(3, frame, 0, .1f, dry);
            }
            mixer.render(output, 0, FRAMES);
            if (block == 7) check(output[1] < .014f, "Direct banks duck one another");
            if (block == 44) check(output[0] == 0 && output[1] > .099f,
                    "live reassign releases old target and mute stops the reassigned bank");
        }
    }

    public static void main(String[] args) throws Exception {
        sceneAndMidi();
        scopeRecall();
        drumScopes();
        sharedTails();
        movingKey();
        render();
        System.out.println("Bank groups, MIDI targets, crossfades, Duck and Drum Bus scopes passed.");
    }
}
