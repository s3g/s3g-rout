package com.s3g.midixy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

final class GestureBankTest {
    private static void customMidiChannels() throws Exception {
        RoutBankChannels channels = RoutBankChannels.DEFAULT.with(5, RoutBankChannels.Role.NOTES, 3);
        check(channels.get(5, RoutBankChannels.Role.PATH) == 11 && channels.get(5, RoutBankChannels.Role.SPATIAL) == 12,
                "Bank F note routing is independent of controller channels");
        channels = channels.with(5, RoutBankChannels.Role.PATH, 1).with(5, RoutBankChannels.Role.SPATIAL, 16);
        check(RoutBankChannels.fromPreference(channels.preference()).get(5, RoutBankChannels.Role.NOTES) == 3,
                "custom note channel survives restart");
        check(RoutBankChannels.fromPreference(null).isDefault() && RoutBankChannels.fromPreference("invalid").isDefault(),
                "legacy and incomplete settings keep original assignments");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        channels.write(new DataOutputStream(bytes));
        byte[] packed = bytes.toByteArray();
        check(RoutBankChannels.read(new DataInputStream(new ByteArrayInputStream(packed))).preference()
                .equals(channels.preference()), "all bank channels survive project round trip");
        packed[5] = 17;
        try {
            RoutBankChannels.read(new DataInputStream(new ByteArrayInputStream(packed)));
            throw new AssertionError("invalid project routing accepted");
        } catch (java.io.IOException expected) { }

        byte[] midi = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        GestureEngine bank = new GestureEngine(5);
        bank.setAnalysisEnabled(true);
        bank.begin(0, false, 100, .21f, .44f, .75f);
        int size = bank.encodeMidi(midi, 100);
        check(contains(midi, size, 0xba, 80, 127) && contains(midi, size, 0xbb, 80, 1), "original F CC gates");
        size = bank.changeMidiChannels(1, 16, midi);
        check(contains(midi, size, 0xba, 80, 0) && contains(midi, size, 0xbb, 80, 0), "release old CC destinations");
        size = bank.encodeMidi(midi, 101);
        check(contains(midi, size, 0xb0, 80, 127) && contains(midi, size, 0xbf, 80, 1), "new CC destinations");
        check(bank.changeMidiChannels(1, 16, midi) == 0, "unchanged channels keep state");

        RoutMidiNotes.Gates gates = new RoutMidiNotes.Gates();
        RoutMidiNotes a = new RoutMidiNotes(3, gates), f = new RoutMidiNotes(11, gates);
        java.util.List<Integer> events = new java.util.ArrayList<>();
        RoutMidiNotes.Wire wire = (status, note, velocity) -> events.add(status);
        a.pitch(0, 60, 100, wire);
        f.pitch(2, 60, 90, wire);
        f.setChannel(3, wire);
        f.pitch(2, 60, 90, wire);
        a.clear(wire);
        check(events.equals(java.util.Arrays.asList(0x92, 0x9a, 0x8a)), "rerouting preserves other bank's held pitch");
        int id = a.hit(60, 110, wire);
        f.clear(wire);
        a.releaseHit(60, id, wire);
        check(events.size() == 4 && events.get(3) == 0x82, "last owner releases shared pitch");
        int old = f.hit(40, 95, wire);
        f.setChannel(16, wire);
        int fresh = f.hit(40, 100, wire);
        int count = events.size();
        f.releaseHit(40, old, wire);
        check(events.size() == count, "old delayed release ignored");
        f.releaseHit(40, fresh, wire);
        check(events.get(count - 1) == 0x9f && events.get(count) == 0x8f, "new drum hit on channel 16");
    }

    private static void midiTransportStop() {
        RoutMidiNotes.Gates gates = new RoutMidiNotes.Gates();
        RoutMidiNotes a = new RoutMidiNotes(3, gates), b = new RoutMidiNotes(3, gates);
        RoutMidiNotes[] banks = {a, b};
        java.util.List<Integer> messages = new java.util.ArrayList<>();
        RoutMidiNotes.Wire wire = (status, number, value) -> messages.add(status << 16 | number << 8 | value);
        a.pitch(0, 60, 100, wire);
        b.pitch(1, 60, 100, wire);
        a.pitch(0, RoutSynth.REST, 0, wire);
        check(messages.size() == 1, "pausing one path leaves the other owner playing");
        // An old release on channel 16 may have been lost before the output was reassigned.
        a.setChannel(16, wire);
        a.pitch(2, 70, 90, wire);
        a.setChannel(3, wire);
        int strike = a.hit(42, 99, wire);
        messages.clear();
        gates.allNotesOff(banks, false, wire);
        check(messages.equals(java.util.Arrays.asList(0x822a00, 0x823c00,
                0xb24000, 0xb27b00, 0xbf4000, 0xbf7b00)), "explicit releases then pedal and channel stops");
        a.releaseHit(42, strike, wire);
        b.pitch(1, 60, 100, wire);
        check(messages.size() == 6, "stale drum timer and still-held pitch stay silent");

        messages.clear();
        gates.allNotesOff(banks, true, wire);
        check(messages.size() == 32, "manual recovery sends two controls on each of 16 channels");
        for (int ch = 0; ch < 16; ch++) {
            int status = (0xb0 | ch) << 16;
            check(messages.get(2 * ch) == (status | 0x4000)
                    && messages.get(2 * ch + 1) == (status | 0x7b00), "recovery covers each channel");
        }
        messages.clear();
        b.pitch(1, 60, 100, wire);
        gates.allNotesOff(banks, false, wire);
        check(messages.isEmpty(), "repeated recovery does not wake a held note or send on unused channels");
        b.pitch(1, RoutSynth.REST, 0, wire);
        b.pitch(1, 60, 100, wire);
        b.pitch(1, 62, 110, wire);
        check(messages.equals(java.util.Arrays.asList(0x923c64, 0x823c00, 0x923e6e)),
                "the same key can be replayed, and the next pitch can play");
    }

    private static void pauseSynthContacts() {
        GestureEngine bank = new GestureEngine(5);
        GestureEngine keys = new GestureEngine(2);
        GestureEngine[] banks = {bank, keys};
        bank.setSynth(true, 0);
        keys.setSynth(true, 0);
        keys.synth.keyboard = true;
        RoutSynthGeometry field = bank.synth.geometry;
        field.update(bank.synth);
        float x = field.siteX[0], y = field.siteY[0];
        GestureEngine.Lane loop = bank.begin(0, true, 100, x, y, .5f);
        bank.end(loop, 400, true);
        GestureEngine.Lane draw = bank.begin(1, false, 410, x, y, .5f);
        GestureEngine.Lane key = keys.beginSynthKey(-1, 2, false, 420, x, y, .6f);
        check(bank.beginTakeover(loop, 3, 430, x, y, .5f) == loop, "live takeover of a running path");
        bank.toggle(loop, 440);
        check(!loop.gate && loop.pointer < 0 && draw.gate && key.gate, "individual pause releases only its path");
        bank.toggle(loop, 450);
        check(bank.beginScrub(loop, 8, 460), "playing path can scrub");
        check(GestureEngine.togglePathTransport(banks, false, 470), "stop during scrub, DRAW and KEYS");
        keys.tick(500);
        check(key.pointer < 0 && keys.synthNote(key) == RoutSynth.REST, "live key in the other bank also releases");
        bank.tick(500);
        for (GestureEngine.Lane lane : bank.lanes) {
            check(lane.pointer < 0 && lane.scrubPointer < 0 && bank.synthNote(lane) == RoutSynth.REST,
                    "no live input reopens a gate on the next frame");
        }
        check(!GestureEngine.togglePathTransport(banks, true, 520) && loop.playing && !key.playing && !draw.playing,
                "resume restores only the recorded path");
        bank.toggle(loop, 540);
        GestureEngine.Lane solo = keys.beginSynthKey(-1, 5, false, 550, x, y, .5f);
        check(solo.gate && GestureEngine.togglePathTransport(banks, false, 560) && !solo.gate,
                "transport can stop a live key when no recorded path is running");
    }

    public static void main(String[] args) throws Exception {
        customMidiChannels();
        midiTransportStop();
        pauseSynthContacts();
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
