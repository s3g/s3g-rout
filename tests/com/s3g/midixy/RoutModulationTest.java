package com.s3g.midixy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.s3g.midixy.RoutModulation.Parameter.*;

public final class RoutModulationTest {
    public static void main(String[] args) throws Exception {
        ccMessages();
        crossBankRouting();
        roundTrip();
        System.out.println("Modulation passed: 35 path and spatial signals, CC input, fan-out, live mixer routes, and persisted mappings");
    }

    private static void ccMessages() {
        RoutModulation.CcDecoder parser = new RoutModulation.CcDecoder();
        List<Integer> events = new ArrayList<>();
        RoutModulation.CcSink sink = (source, value) -> events.add((source << 8) | value);
        byte[] a = {(byte) 0xb1, 36, (byte) 0xf8};
        byte[] b = {123, 37, 0, (byte) 0x92, 60, 99, (byte) 0xb7, 10, 100,
                (byte) 0xf2, 50, 120, 12, 77, (byte) 0xbf, 127, (byte) 0xff, 127};
        parser.read(a, 0, a.length, sink);
        parser.read(b, 0, b.length, sink);
        check(events.equals(Arrays.asList(164 << 8 | 123, 165 << 8, 906 << 8 | 100, 2047 << 8 | 127)),
                "CC messages survive fragmentation, running status and real-time bytes");
    }

    private static void crossBankRouting() {
        GestureEngine source = new GestureEngine();
        GestureEngine synth = new GestureEngine();
        GestureEngine drum = new GestureEngine();
        GestureEngine[] banks = {source, synth, drum};
        synth.setSynth(true, 0);
        drum.setPercussion(true, 0);

        GestureEngine.Lane path = source.begin(1, false, 0, .75f, .2f, .8f);
        source.lanes[1].gate = true;
        source.lanes[1].current = new GestureEngine.Sample(0, .25f, .8f, .5f, 200f, -300f);
        float[] signals = new float[RoutModulation.SOURCES];
        source.readModulation(signals, 0);
        check(signals.length == 35 && Float.isNaN(signals[10]), "35 signals and absent paths are marked");
        near(signals[0], .75f, "X position");
        near(signals[2], .8f, "Z contact size");
        check(signals[8] > .5f && signals[9] < .5f, "the two motion dimensions preserve direction");
        near(signals[30], .5f, "bank center X");
        check(signals[32] > .5f && signals[33] > 0, "spread and motion energy respond to both paths");
        near(signals[34], .8f, "bank peak Z");

        int cutoff = RoutModulation.target(1, true, 0, CUTOFF);
        int delay = RoutModulation.target(1, true, 0, DELAY);
        int pan = RoutModulation.target(2, false, 0, PAN);
        int reverb = RoutModulation.target(2, false, 0, REVERB);
        List<RoutModulation.Mapping> assignments = Arrays.asList(
                route(null, 0, cutoff, RoutModulation.Mode.RANGE, 20, 80, 0),
                route(null, 0, delay, RoutModulation.Mode.RANGE, 100, 0, 0),
                route(null, 2, pan, RoutModulation.Mode.OFFSET, 0, 100, 50),
                route(null, 34, reverb, RoutModulation.Mode.RANGE, 0, 100, 0));
        source.modulation = new RoutModulation.Config(RoutModulation.Output.BOTH, assignments);
        RoutModulationMixer mixer = new RoutModulationMixer();
        List<RoutModulation.Mapping> midi = Collections.singletonList(
                route("port", 64, delay, RoutModulation.Mode.OFFSET, 0, 100, 20));
        int[] values = new int[2048];
        Arrays.fill(values, -1);
        values[64] = 127;
        mixer.update(banks, midi, Collections.singletonMap("port", values), 16);
        near(mixer.source(0, 0), .75f, "wire activity follows the internal X source");
        near(mixer.source(0, 34), .8f, "wire activity supports spatial sources");
        check(Float.isNaN(mixer.source(1, 0)), "a different bank has no source activity");
        RoutPercussion.Route base = synth.synth.routes[0];
        RoutPercussion.Route live = mixer.synthRoute(1, 0, base);
        near(live.cutoff, .65f, "the cutoff target reaches the held synth route");
        check(mixer.cutoffStatus(1, 0) == RoutModulation.Status.LIVE, "the cutoff editor shows the active route");
        near(live.delay, .45f, "external offset adds to an internal reversed range");
        check(Float.isNaN(base.cutoff) && base.delay == 0f, "synth patch and mixer bases stay intact");
        check(drum.percussion.mix[0].currentRoute().right > drum.percussion.mix[0].currentRoute().left,
                "contact size can offset a percussion node pan");
        near(drum.percussion.mix[0].currentRoute().reverb, .8f, "spatial peak drives percussion reverb send");
        check(drum.percussion.sends[0][RoutPercussionMix.REVERB] == 0, "percussion base stays intact");

        source.end(path, 150, false);
        source.lanes[1].gate = false;
        mixer.update(banks, Collections.emptyList(), Collections.emptyMap(), 150);
        check(mixer.synthRoute(1, 0, base) == base, "ending a path returns the dry mixer to its base");
        check(mixer.cutoffStatus(1, 0) == RoutModulation.Status.WAITING,
                "the cutoff editor can distinguish a paused source from an unmapped control");
        check(drum.percussion.mix[0].modulation == null, "the final gate clears the spatial modulation");
        check(Float.isNaN(mixer.source(0, 0)), "a released gate clears the wire activity");
        source.modulation = new RoutModulation.Config(RoutModulation.Output.USB, assignments);
        source.begin(3, false, 200, .5f, .5f, .5f);
        mixer.update(banks, Collections.emptyList(), Collections.emptyMap(), 210);
        check(mixer.synthRoute(1, 0, base) == base, "USB-only bank sends no internal modulation");
        check(Float.isNaN(mixer.source(0, 0)), "USB-only paths show no internal activity");
        check(mixer.cutoffStatus(1, 0) == RoutModulation.Status.USB_ONLY
                && mixer.cutoffStatus(1, 1) == RoutModulation.Status.UNMAPPED,
                "the cutoff editor identifies a wire blocked by the USB-only bank");
    }

    private static void roundTrip() throws Exception {
        GestureEngine blank = new GestureEngine();
        GestureScenes.Scene[] banks = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        for (int i = 0; i < banks.length; i++) {
            banks[i] = new GestureScenes.Scene(blank.snapshot(), 40, blank.snapshotGroupMotions(),
                    blank.snapshotGroupBlends());
        }
        int target = RoutModulation.target(0, true, 5, CUTOFF);
        RoutModulation.Config config = new RoutModulation.Config(RoutModulation.Output.INTERNAL,
                Collections.singletonList(route(null, 34, target, RoutModulation.Mode.OFFSET, 15, 90, -70)));
        banks[7] = new GestureScenes.Scene(blank.snapshot(), 40, blank.snapshotGroupMotions(),
                blank.snapshotGroupBlends(), null, null, config);
        GestureScenes.Scene scene = GestureScenes.Scene.withBanks(banks, 0);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), scene);
        GestureScenes.Scene restored = GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        ByteArrayOutputStream encodedAgain = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(encodedAgain), restored);
        check(Arrays.equals(bytes.toByteArray(), encodedAgain.toByteArray()) && restored.bank(7).modulation.equals(config),
                "scene keeps a non-default routing bank even without a recorded path");

        List<RoutModulation.Mapping> midi = Collections.singletonList(
                route("controller-port", 2047, target, RoutModulation.Mode.RANGE, 90, 10, 0));
        ByteArrayOutputStream midiBytes = new ByteArrayOutputStream();
        RoutModulation.writeMappings(new DataOutputStream(midiBytes), midi, true);
        List<RoutModulation.Mapping> learned = RoutModulation.readMappings(
                new DataInputStream(new ByteArrayInputStream(midiBytes.toByteArray())), true);
        check(learned.equals(midi), "persisted MIDI Learn retains the input port, channel, CC and range");
    }

    private static RoutModulation.Mapping route(String port, int source, int target, RoutModulation.Mode mode,
                                                int low, int high, int depth) {
        return new RoutModulation.Mapping(port, source, target, mode, low, high, depth);
    }

    private static void near(float value, float expected, String message) {
        check(Math.abs(value - expected) < .0001f, message + " (got " + value + ")");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
