package com.s3g.midixy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

final class GestureBankTest {
    public static void main(String[] args) throws Exception {
        bankNavigation();
        bankMuteRoundTrip();
        byte[] midi = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        GestureScenes.Scene[] banks = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        GestureEngine[] engines = new GestureEngine[banks.length];
        for (int bank = 0; bank < banks.length; bank++) {
            GestureEngine engine = new GestureEngine(bank);
            engines[bank] = engine;
            engine.setAnalysisEnabled(true);
            for (int lane = 0; lane < GestureEngine.LANES; lane++) {
                check(engine.begin(lane, true, 100, bank / 8f, lane / 6f, .5f) != null, "recordable lane");
            }
            int length = engine.encodeMidi(midi, 100);
            int laneStatus = 0xb0 + bank * 2, spatialStatus = laneStatus + 1;
            check(length == midi.length, "bank frame fits MIDI buffer");
            for (int i = 0; i < length; i += 3) {
                int status = midi[i] & 255;
                check(status == laneStatus || status == spatialStatus, "status uses bank's channel pair");
            }
            check(contains(midi, length, spatialStatus, 80, GestureEngine.LANES), "spatial uses even channel");
            for (int lane = 0; lane < GestureEngine.LANES; lane++) {
                check(contains(midi, length, laneStatus, 80 + lane, 127), "gate uses bank's odd channel");
            }
            length = engine.changeMidiMap(new GestureMidiMap(false, GestureMidiMap.defaults()), midi);
            check(contains(midi, length, laneStatus, 80, 0), "format change releases old bank gate");
            check(contains(midi, length, spatialStatus, 80, 0), "format change resets old spatial state");
            for (GestureEngine.Lane lane : engine.lanes) {
                engine.move(lane, 210, 1 - bank / 8f, .75f, .5f);
                engine.end(lane, 220 + bank, true);
            }
            banks[bank] = snapshot(engine);
        }
        GestureScenes.Scene combined = roundTrip(GestureScenes.Scene.withBanks(banks, 7), 12);
        check(combined.activeBank == 7, "active bank survives save and recall");
        for (int bank = 0; bank < banks.length; bank++) {
            GestureScenes.Scene restored = combined.bank(bank);
            for (GestureEngine.Take take : restored.takes) {
                check(take != null && take.duration == 120 + bank && take.playing, "all 48 takes round-trip");
            }
            boolean running = engines[bank].tick(320);
            check(running && engines[bank].lanes[0].phase == 30 - bank, "banks keep independent clocks");
        }

        GestureScenes.Scene[] firstBankOnly = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        firstBankOnly[0] = banks[0];
        for (int bank = 1; bank < firstBankOnly.length; bank++) firstBankOnly[bank] = snapshot(new GestureEngine(bank));
        GestureScenes.Scene legacy = roundTrip(GestureScenes.Scene.withBanks(firstBankOnly, 0), 11);
        check(legacy.activeBank == 0 && legacy.bank(1) == null, "single-bank format still opens in bank 1");
        check(legacy.bank(0).takes[5] != null && !legacy.bank(0).muted, "legacy lanes survived with mute off");
        System.out.println("Gesture banks passed: all 16 MIDI channels, 48 lanes, independent clocks, and scene compatibility");
    }

    private static void bankMuteRoundTrip() throws Exception {
        GestureScenes.Scene[] banks = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        for (int i = 0; i < banks.length; i++) banks[i] = snapshot(new GestureEngine(i));
        GestureEngine bank = new GestureEngine(7);
        bank.setSynth(true, 0);
        bank.synth.setBankLevel(43);
        bank.setBankMuted(true);
        banks[7] = new GestureScenes.Scene(bank.snapshot(), 40, bank.snapshotGroupMotions(),
                bank.snapshotGroupBlends(), bank.percussion, bank.synth, bank.modulation, bank.bankMuted);

        GestureScenes.Scene restored = roundTrip(GestureScenes.Scene.withBanks(banks, 0), 31);
        check(restored.bank(7).muted && !restored.bank(0).muted, "mute belongs to one bank");
        check(restored.bank(7).synth.bankLevel == 43, "mute saves the fader value separately");
        check(!GestureScenes.Scene.sameBankEdit(snapshot(bank), restored.bank(7)), "history detects a bank mute");
    }

    private static void bankNavigation() {
        GestureEngine[] banks = new GestureEngine[GestureEngine.MIDI_BANKS];
        for (int i = 0; i < banks.length; i++) banks[i] = new GestureEngine(i);
        banks[1].setSynth(true, 0);
        banks[4].setPercussion(true, 0);
        GestureEngine.Lane drawn = banks[7].begin(1, true, 100, .3f, .4f, .6f);
        banks[7].end(drawn, 300, true);
        check(GestureEngine.adjacentBank(banks, 1, 1, false) == 2, "a tap includes empty banks");
        check(GestureEngine.adjacentBank(banks, 1, 1, true) == 4, "a hold reaches a configured instrument");
        check(GestureEngine.adjacentBank(banks, 4, 1, true) == 7, "a hold reaches a recorded CC bank");
        check(GestureEngine.adjacentBank(banks, 7, 1, true) == 1, "forward skipping wraps from H");
        check(GestureEngine.adjacentBank(banks, 1, -1, true) == 7, "reverse skipping wraps to H");
        banks[7].clear(drawn, 1000);
        banks[4].setPercussion(false, 0);
        check(GestureEngine.adjacentBank(banks, 1, -1, true) == 1, "a hold stays put when no other bank qualifies");
    }

    private static GestureScenes.Scene snapshot(GestureEngine engine) {
        return new GestureScenes.Scene(engine.snapshot(), 40, engine.snapshotGroupMotions(), engine.snapshotGroupBlends());
    }

    private static GestureScenes.Scene roundTrip(GestureScenes.Scene scene, int expectedVersion) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), scene);
        byte[] encoded = bytes.toByteArray();
        check(encoded[7] == expectedVersion, "scene format version");
        return GestureScenes.read(new DataInputStream(new ByteArrayInputStream(encoded)));
    }

    private static boolean contains(byte[] midi, int length, int status, int cc, int value) {
        for (int i = 0; i < length; i += 3) {
            if ((midi[i] & 255) == status && midi[i + 1] == cc && midi[i + 2] == value) return true;
        }
        return false;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
