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

    public static void main(String[] args) throws Exception {
        sceneAndMidi();
        render();
        System.out.println("Bank groups, MIDI targets and held-voice crossfade passed.");
    }
}
