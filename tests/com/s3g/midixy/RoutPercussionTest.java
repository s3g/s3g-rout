package com.s3g.midixy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.List;

final class RoutPercussionTest {
    public static void main(String[] args) throws Exception {
        crossings();
        transport();
        scene();
        noteBanks();
        synthField();
        interruptedSynthDraw();
        synthKeys();
        timedSynthKeys();
        mixedSynthCapture();
        clipboardAndHistory();
        soundDestinations();
        bankSoundDestinations();
        synthCells();
        synthTiming();
        sustainedAudio();
        synthFactory();
        clubSynthVoices();
        physicalSynthesis();
        liveCutoff();
        liveEnvelopeEdits();
        monoNoteOverlap();
        synthBankEffects();
        bankMixer();
        ensembleDelayWrap();
        outputTrim();
        highPass();
        outputBuffer();
        randomizePage();
        synthMixer();
        mixerEq();
        synthesis();
        spaceOrientation();
        fullEngines();
        membraneKick();
        medium();
        mediumExcitation();
        mediumTempo();
        linkedMediumNodes();
        engineClips();
        previewVoice();
        adsr();
        attackCurves();
        presets();
        effects();
        legacyPercussion();
        percussionBeforeSends();
        legacyEffectSettingsAndNodeMotion();
        expandedEffects();
        waveRecording();
        chains();
        chainPhrases();
        System.out.println("Percussion passed: strike zones, velocity, loop timing, note banks, sustained synth, scenes, drums, expanded effects, and WAV");
    }

    private static void crossings() {
        RoutPercussion kit = new RoutPercussion();
        RoutPercussion.Contact touch = new RoutPercussion.Contact();
        List<RoutPercussion.Hit> hits = new ArrayList<>();
        touch.follow(kit, 100, .01f, kit.y[0], .5f, -1, null, 0, true, hits::add);
        touch.follow(kit, 130, .32f, kit.y[0], .5f, -1, null, 0, true, hits::add);
        check(hits.size() == 1 && hits.get(0).patch.sound == kit.patches[0].sound,
                "a swept segment strikes even when both endpoints miss");
        check(hits.get(0).at > 100 && hits.get(0).at < 130, "strike is dated inside the segment");
        near(hits.get(0).strikeX, -1, .002, "crossing finds the entry edge of the aspect-corrected circle");
        near(hits.get(0).strikeY, 0, .001, "horizontal crossing has zero vertical offset");
        float fast = hits.get(0).velocity;

        touch.follow(kit, 640, kit.x[0], kit.y[0], .5f, -1, null, 0, true, hits::add);
        touch.follow(kit, 680, kit.x[0] + .01f, kit.y[0], .5f, -1, null, 0, true, hits::add);
        check(hits.size() == 2 && hits.get(1).velocity < fast, "held contact triggers once and speed sets velocity");
        touch.lift();
        touch.follow(kit, 700, kit.x[0], kit.y[0], 1, -1, null, 0, true, hits::add);
        check(hits.size() == 3 && hits.get(2).size == 1, "tap inside is a new strike with contact size");

        kit.x[0] = .35f;
        touch.lift();
        touch.follow(kit, 900, .18f, kit.y[0], 1, -1, null, 0, true, hits::add);
        check(hits.size() == 3, "moving a drum zone moves its hit test");
        check(hits.get(2).valid(), "released finger leaves an already scheduled strike intact");
        kit.kitGeneration.cancel();
        check(!hits.get(2).valid(), "mode or kit change cancels scheduled strikes");
    }

    private static void transport() {
        RoutPercussion.Clock clock = new RoutPercussion.Clock();
        clock.reset(1250, 120);
        GestureEngine bank = new GestureEngine(3, clock);
        GestureEngine other = new GestureEngine(4, clock);
        byte[] midi = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        float row = new RoutPercussion().y[0];
        GestureEngine.Lane lane = bank.begin(0, true, 1000, .01f, row, .5f);
        check(bank.encodeMidi(midi, 1000) > 0, "MIDI CC remains the default bank");
        check(bank.silenceMidi(midi) > 0, "switching instrument clears live CC state");
        bank.move(lane, 1100, .32f, row, .5f);
        bank.end(lane, 1250, true);
        bank.setPercussion(true, 1250);
        other.begin(0, false, 1250, .4f, .4f, .5f);
        check(other.encodeMidi(midi, 1250) > 0 && (midi[0] & 255) == 0xb8,
                "other banks still produce CCs on their original channel");
        check(bank.encodeMidi(midi, 1250) == 0, "PERC sends no CC traffic");

        List<RoutPercussion.Hit> hits = new ArrayList<>();
        for (long time = 1250; time <= 1770; time += 10) {
            bank.tick(time);
            bank.playPercussion(time, hits::add);
        }
        check(hits.size() == 2, "stroke is replayed once each cycle, with no phantom strike across the seam");
        near(hits.get(1).at - hits.get(0).at, 250, .01, "as-drawn timing");
        bank.toggle(lane, 1770);
        check(!hits.get(1).valid(), "pause cancels scheduled playback strikes");
        bank.rewind(lane, 1770);
        bank.setLaneGrid(lane, 3, 1770);
        bank.toggle(lane, 1770);
        bank.playPercussion(1770, hits::add);
        for (long time = 1780; time <= 1980; time += 10) {
            bank.tick(time);
            bank.playPercussion(time, hits::add);
        }
        check(hits.size() == 3, "quantized replay produces its strike");
        RoutPercussion kit = bank.percussion;
        near(clock.beat(hits.get(2).at - 24) * 4, 5, .001, "hit lands on next sixteenth");
        int before = lane.phase;
        bank.prepareTempoChange(1980, hits::add);
        clock.setTempo(180, 1980);
        bank.updateAfterTempoChange(1980);
        check(lane.phase == before, "BPM changes preserve the playhead");
        bank.tick(2000);
        check(lane.phase == before + 30, "higher BPM speeds up the gesture");
        bank.setTransport(lane, .5f, GestureEngine.Direction.REVERSE, true, 2000);
        bank.tick(2020);
        near(bank.playhead(lane), .90, .005, "fractional reverse rate uses the beat clock");

        near(RoutPercussion.loopSpeed(1, 120, 290, 3, clock.bpm), 290d / 250 * 1.5, .001, "quantized path loop fits whole subdivisions");
        check(kit.grids[0] == 3 && kit.grids[1] == 0, "each path has its own grid");
        check(bank.percussionClock == other.percussionClock, "banks share global tempo");
        near(clock.time(clock.beat(1980)), 1980, .001, "beat clock is continuous across tempo changes");

        double beforeChange = clock.beat(2050);
        clock.setTempo(132.5f, 2050);
        near(clock.beat(2050), beforeChange, 1e-8, "DAW tempo switch preserves phase");
        near(clock.beat(62050), beforeChange + 132.5, 1e-8, "fractional BPM holds over one minute");
        near(clock.time(beforeChange + 132.5), 62050, .001, "inverse beat clock preserves host tempo");
        near(RoutPercussion.loopSpeed(1, 120, 500, 3, clock.tempo), 132.5 / 120, .00001,
                "path speed follows fractional BPM");
        check(clock.bpm == 133, "recorded takes use the nearest portable tempo");
    }

    private static void scene() throws Exception {
        GestureEngine midi = new GestureEngine();
        GestureEngine perc = new GestureEngine(5);
        perc.percussionClock.reset(0, 156);
        perc.setPercussion(true, 0);
        perc.setLaneGrid(perc.lanes[0], 4, 0);
        RoutPercussion kit = perc.percussion;
        kit.x[5] = .73f;
        kit.patches[5] = RoutDrumPatch.preset(RoutPercussion.Sound.METAL.ordinal(), RoutDrumPatch.Engine.WT)
                .editTone(2, -31).editShape(2, 42).editShape(RoutDrumPatch.GATE, 247)
                .editShape(RoutDrumPatch.PEAK, 7120).editShape(RoutDrumPatch.RESONANCE, 36);
        kit.patches[0] = RoutDrumPatch.preset(0, RoutDrumPatch.Engine.FM_FULL)
                .editTone(FullFmPatch.RATIO1 - FullFmPatch.FIRST, 152500);
        kit.pans[2] = -60;
        kit.sends[2][RoutPercussionMix.DELAY] = 72;
        kit.sends[4][RoutPercussionMix.DUCK] = 100;
        kit.bankLevel = 86;
        kit.muteMask = 2;
        kit.updateMix();
        GestureEngine.Lane lane = perc.begin(0, true, 100, .2f, .3f, .6f);
        perc.move(lane, 194, .8f, .8f, .4f);
        perc.end(lane, 250, true);
        perc.capturePlaybackPhases(250);
        perc.percussionClock.setTempo(104, 250);
        perc.rebaseNoteClock(250);
        GestureScenes.Scene[] banks = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        for (int i = 0; i < banks.length; i++) banks[i] = snapshot(i == 5 ? perc : midi);
        RoutPercussionMix.Settings effects = RoutPercussionMix.Settings.DEFAULT.edit(RoutPercussionMix.Bus.DELAY, 2, 59)
                .edit(RoutPercussionMix.Bus.DRUM, 4, 2).edit(RoutPercussionMix.Bus.REVERB, 5, 66);
        GestureScenes.Scene saved = roundTrip(GestureScenes.Scene.withBanks(banks, 5, 104, 70, effects));
        check(saved.activeBank == 5 && saved.bank(0).percussion == null, "mixed bank instruments round-trip");
        GestureScenes.Scene restored = saved.bank(5);
        check(restored.percussion.enabled && saved.bpm == 104 && saved.master == 70
                && restored.percussion.grids[0] == 4 && restored.percussion.grids[1] == 0,
                "global tempo, mixer and lane timing round-trip");
        check(restored.percussion.x[5] == .73f && restored.percussion.patches[5].tone(2) == -31
                && restored.percussion.patches[5].engine == RoutDrumPatch.Engine.WT
                && restored.percussion.patches[5].ampAdsr && restored.percussion.patches[5].gate == 247
                && restored.percussion.patches[5].shape(RoutDrumPatch.PEAK) == 7120
                && restored.percussion.patches[5].resonance == 36,
                "node position and patch round-trip");
        check(restored.percussion.patches[0].engine == RoutDrumPatch.Engine.FM_FULL
                && restored.percussion.patches[0].tone(FullFmPatch.RATIO1 - FullFmPatch.FIRST) == 152500,
                "scene retains FULL engine and wide fixed-point parameters");
        check(restored.percussion.bankLevel == 86 && restored.percussion.pans[2] == -60
                && restored.percussion.muteMask == 2, "node mix round-trips");
        check(saved.effects.value(RoutPercussionMix.Bus.DELAY, 2) == 59
                && saved.effects.value(RoutPercussionMix.Bus.DRUM, 4) == 2
                && saved.effects.value(RoutPercussionMix.Bus.REVERB, 5) == 66
                && restored.percussion.sends[2][RoutPercussionMix.DELAY] == 72
                && restored.percussion.sends[4][RoutPercussionMix.DUCK] == 100, "sends and project-wide effects round-trip");
        check(restored.takes[0].recordedBpm == 156, "capture tempo survives a tempo change and save");
        check(roundTrip(snapshot(perc)).bank(1) == null, "single-bank percussion scene loads");

        perc.clearRecordedLoops(300);
        perc.setPercussion(false, 300);
        banks[5] = snapshot(perc);
        saved = roundTrip(GestureScenes.Scene.withBanks(banks, 0));
        check(saved.bank(5).percussion != null && !saved.bank(5).percussion.enabled,
                "inactive kit remains saved even without paths");
    }

    private static void noteBanks() throws Exception {
        GestureEngine drums = new GestureEngine(1);
        drums.setPercussion(true, 0);
        RoutPercussion kit = drums.percussion;
        check(kit.note(0) == 36 && kit.note(1) == 38, "PERC defaults use GM notes");
        kit.patches[0] = RoutDrumPatch.preset(RoutPercussion.Sound.CLOSED_HAT.ordinal());
        check(kit.note(0) == 42, "auto GM follows the loaded drum");
        kit.output = RoutMidiNotes.Output.BOTH;
        kit.midiNotes[0] = 127;
        kit.midiNotes[1] = 0;

        GestureEngine melodic = new GestureEngine(0);
        melodic.setSynth(true, 0);
        melodic.synth.root = 11;
        melodic.synth.scale = 13;
        melodic.synth.octave = 4;
        melodic.synth.resizeCell(0, 65);
        melodic.synth.geometry.move(melodic.synth, 0, .19f, .13f);
        melodic.synth.setMix(2, RoutSynth.Mix.PAN, -67);
        melodic.synth.setMix(2, RoutSynth.Mix.DELAY, 45);
        melodic.synth.output = RoutMidiNotes.Output.MIDI;
        melodic.setLaneGrid(melodic.lanes[0], 3, 0);
        melodic.setLaneGrid(melodic.lanes[5], 4, 0);
        GestureScenes.Scene[] banks = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        for (int i = 0; i < banks.length; i++) banks[i] = snapshot(new GestureEngine(i));
        banks[0] = snapshot(melodic);
        banks[1] = snapshot(drums);
        GestureScenes.Scene restored = roundTrip(GestureScenes.Scene.withBanks(banks, 1));
        RoutPercussion readKit = restored.bank(1).percussion;
        check(readKit.output == RoutMidiNotes.Output.BOTH && readKit.note(0) == 127 && readKit.note(1) == 0
                && readKit.midiNotes[2] == RoutPercussion.AUTO_GM, "PERC note configuration round-trips");
        RoutSynth readSynth = restored.bank(0).synth;
        check(readSynth.enabled && readSynth.root == 11 && readSynth.scale == 13 && readSynth.octave == 4 && readSynth.octaves == 4
                && readSynth.output == RoutMidiNotes.Output.MIDI
                && readSynth.grids[0] == 3 && readSynth.grids[1] == 0 && readSynth.grids[5] == 4,
                "SYNTH configuration and per-path grids round-trip");
        check(readSynth.cellSize[0] == 65 && readSynth.cellX[0] > 0
                && readSynth.mix[2][RoutSynth.Mix.PAN.ordinal()] == -67
                && readSynth.routes[2].delay == melodic.synth.routes[2].delay,
                "editable cells and path mixer settings round-trip");
        ByteArrayOutputStream old = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(old), snapshot(melodic));
        byte[] oldBytes = old.toByteArray();
        ByteBuffer.wrap(oldBytes).putInt(4, 20);
        int extension = 1 + 9 * RoutSynth.FIELD_CELLS + GestureEngine.LANES * RoutSynth.MIX.length
                + 2 + GestureEngine.LANES + 2;
        GestureScenes.Scene legacy = GestureScenes.read(new DataInputStream(
                new ByteArrayInputStream(oldBytes, 0, oldBytes.length - extension)));
        check(legacy.synth.octaves == 2 && legacy.synth.grids[0] == 3
                && legacy.synth.mix[2][RoutSynth.Mix.LEVEL.ordinal()] == 100,
                "older SYNTH scenes retain their two-octave field and default to a unity mixer");

        List<Integer> messages = new ArrayList<>();
        RoutMidiNotes.Wire wire = (status, note, velocity) -> messages.add(status << 16 | note << 8 | velocity);
        RoutMidiNotes output = new RoutMidiNotes(1);
        int first = output.hit(42, 68, wire);
        int next = output.hit(42, 105, wire);
        output.releaseHit(42, first, wire);
        check(messages.equals(java.util.Arrays.asList(0x922a44, 0x822a00, 0x922a69)),
                "drums retrigger on the bank's odd channel, using strike velocity");
        output.releaseHit(42, next, wire);
        check(messages.get(3) == 0x822a00, "only the latest strike can release the drum");
        messages.clear();
        output.pitch(0, 60, 102, wire);
        output.pitch(1, 60, 100, wire);
        output.pitch(0, RoutSynth.REST, 0, wire);
        check(messages.equals(java.util.Collections.singletonList(0x923c66)), "a second path shares a held note");
        output.clear(wire);
        check(messages.equals(java.util.Arrays.asList(0x923c66, 0x823c00)), "releasing a bank ends the final hold");
    }

    private static void synthField() {
        GestureEngine engine = new GestureEngine();
        engine.setSynth(true, 0);
        RoutSynth synth = engine.synth;
        synth.octaves = 2;
        RoutSynthGeometry field = synth.geometry;
        field.update(synth);
        float lowX = field.siteX[0], lowY = field.siteY[0];
        float highX = field.siteX[12], highY = field.siteY[12];
        float restX = field.siteX[RoutSynth.CELLS + 4], restY = field.siteY[RoutSynth.CELLS + 4];
        check(synth.noteAt(lowX, lowY) == 48 && synth.noteAt(highX, highY) == 60, "columns are octaves");
        check(synth.noteAt(restX, restY) == RoutSynth.REST, "interior rest cell is silent");
        check(RoutSynth.SCALES.length == 14 && synth.rows() == 5, "TRKR scale set with pentatonic default");
        GestureEngine.Sample soft = new GestureEngine.Sample(0, lowX, lowY, .3f, .04f, 0);
        GestureEngine.Sample hard = new GestureEngine.Sample(0, lowX, lowY, .3f, 1.8f, 0);
        check(synth.velocity(hard) > synth.velocity(soft) + 40, "entry speed sets note velocity");
        synth.scale = 3;
        check(synth.rows() == 12 && synth.note(11) == 59, "chromatic has twelve playable pitch cells per octave");
        synth.scale = 2;

        GestureEngine.Lane lane = engine.begin(0, true, 1000, lowX, lowY, .5f);
        check(engine.synthNote(lane) == 48, "live draw sounds a held note");
        engine.move(lane, 1200, restX, restY, .5f);
        check(engine.synthNote(lane) == RoutSynth.REST, "live draw closes the gate inside the center rest");
        engine.move(lane, 1500, highX, highY, .5f);
        engine.end(lane, 1800, true);
        engine.tick(1900);
        check(engine.synthNote(lane) == 48, "a stationary note retains its duration");
        engine.tick(2260);
        check(engine.synthNote(lane) == RoutSynth.REST, "a stationary rest retains its duration");
        engine.tick(2500);
        check(engine.synthNote(lane) == 60, "the next pitch is sustained through the end of the loop");
        engine.tick(2610);
        check(engine.synthNote(lane) == 48, "loop returns to the first note without interpolating the seam");
        check(engine.encodeMidi(new byte[GestureEngine.MIDI_BUFFER_BYTES], 2610) == 0, "SYNTH sends no CCs");
        engine.toggle(lane, 2630);
        check(engine.synthNote(lane) == RoutSynth.REST, "transport pause releases the note");
    }

    private static void interruptedSynthDraw() {
        GestureEngine bank = new GestureEngine(5);
        bank.setSynth(true, 0);
        RoutSynthGeometry field = bank.synth.geometry;
        field.update(bank.synth);
        RoutMidiNotes notes = new RoutMidiNotes(3, new RoutMidiNotes.Gates());
        List<Integer> messages = new ArrayList<>();
        RoutMidiNotes.Wire wire = (status, note, velocity) -> messages.add((status << 8) | note);
        Runnable publish = () -> {
            for (GestureEngine.Lane lane : bank.lanes) {
                notes.pitch(lane.index, bank.synthNote(lane), bank.synthVelocity(lane), wire);
            }
        };
        float x = field.siteX[0], y = field.siteY[0];
        int pitch = bank.synth.noteAt(x, y);
        int on = 0x9200 | pitch, off = 0x8200 | pitch;
        GestureEngine.Lane first = bank.begin(0, true, 100, x, y, .6f);
        publish.run();
        check(bank.begin(0, false, 110, x, y, .5f) == null, "one finger cannot own two DRAW paths");
        GestureEngine.Lane other = bank.begin(31, false, 120, x, y, .5f);
        publish.run();
        check(bank.releaseMissingSynthTouches(1 << 31, 400), "missing finger released on next event");
        publish.run();
        check(first.pointer < 0 && first.duration == 0 && !first.playing && other.gate
                && messages.equals(java.util.Arrays.asList(on)), "interrupted DRAW discarded; same pitch still held");
        check(!bank.releaseMissingSynthTouches(1 << 31, 5000), "stationary finger can sustain indefinitely");
        bank.releaseMissingSynthTouches(0, 5020);
        publish.run();
        check(messages.equals(java.util.Arrays.asList(on, off)), "last owner sends Note Off on bank F's channel 3");

        GestureEngine.Lane loop = bank.begin(0, true, 5100, x, y, .6f);
        bank.end(loop, 5400, true);
        bank.tick(5410);
        publish.run();
        float x2 = field.siteX[12], y2 = field.siteY[12];
        int secondPitch = bank.synth.noteAt(x2, y2);
        GestureEngine.Lane live = bank.begin(0, false, 5430, x2, y2, .6f);
        check(bank.beginTakeover(loop, 0, 5440, x2, y2, .6f) == null, "takeover respects existing owner");
        publish.run();
        bank.releaseMissingSynthTouches(0, 5450);
        publish.run();
        check(loop.playing && loop.gate && !live.gate, "losing a live touch preserves recorded path");
        bank.toggle(loop, 5480);
        publish.run();
        check(messages.equals(java.util.Arrays.asList(on, off, on, 0x9200 | secondPitch,
                0x8200 | secondPitch, off)), "every attack has a matching release after transport pause");
    }

    private static void synthKeys() throws Exception {
        GestureEngine engine = new GestureEngine();
        engine.setSynth(true, 0);
        RoutSynth synth = engine.synth;
        synth.keyboard = true;
        synth.scale = 3;
        synth.geometry.update(synth);
        GestureEngine.Lane[] keys = new GestureEngine.Lane[GestureEngine.LANES];
        int rest = RoutSynth.CELLS + 4;
        check(engine.beginSynthKey(2, 80, false, 90, synth.geometry.siteX[rest],
                synth.geometry.siteY[rest], .7f) == null,
                "a rest band neither triggers nor consumes a key voice");
        for (int i = 0; i < keys.length; i++) {
            int cell = synth.geometry.cells[i];
            keys[i] = engine.beginSynthKey(2, 90 + i, false, 100,
                    synth.geometry.siteX[cell], synth.geometry.siteY[cell], .3f);
            check(keys[i] == engine.lanes[(2 + i) % keys.length], "polyphony uses a separate path per finger");
            check(engine.synthNote(keys[i]) == synth.note(cell), "each finger keeps its own pitch");
        }
        check(engine.beginSynthKey(2, 99, false, 120, .2f, .1f, .6f) == null,
                "a seventh key does not steal a held finger");
        int note = engine.synthNote(keys[1]);
        int velocity = engine.synthVelocity(keys[1]);
        int strike = keys[1].articulation();
        engine.move(keys[1], 155, .7f, .95f, .85f);
        check(engine.synthNote(keys[1]) == note && engine.synthVelocity(keys[1]) == velocity
                && keys[1].current.z == .85f, "a held key latches pitch and onset velocity while contact changes");
        engine.end(keys[1], 165, true);
        check(engine.synthNote(keys[1]) == RoutSynth.REST
                && engine.synthNote(keys[0]) != RoutSynth.REST, "lifting a finger only releases that finger");
        int cell = synth.geometry.cells[1];
        GestureEngine.Lane again = engine.beginSynthKey(2, 99, false, 170,
                synth.geometry.siteX[cell], synth.geometry.siteY[cell], .36f);
        check(again == keys[1] && again.articulation() != strike, "the same pitch retriggers on the freed path");
        int oldTarget = RoutSynthVoices.target(0, note, 40, .2f, strike);
        int nextTarget = RoutSynthVoices.target(oldTarget, note, 87, .3f, again.articulation());
        check(((nextTarget >>> 7) & 127) == 87 && nextTarget != oldTarget,
                "same-pitch key strikes carry their own velocity to the audio engine");
        engine.pause(190);
        for (GestureEngine.Lane lane : keys) {
            check(lane.pointer == -1 && engine.synthNote(lane) == RoutSynth.REST, "pause releases every key");
        }

        float lowX = synth.geometry.siteX[0], lowY = synth.geometry.siteY[0];
        float highX = synth.geometry.siteX[12], highY = synth.geometry.siteY[12];
        synth.nextKeyPath = -1;
        GestureEngine.Lane single = engine.beginSynthKey(1, 98, false, 192, lowX, lowY, .4f);
        check(single.index == 1, "a new keyboard run starts on the selected path");
        engine.end(single, 194, true);
        single = engine.beginSynthKey(1, 98, false, 196, lowX, lowY, .4f);
        check(single.index == 2, "successive keys can use different engines even when played one at a time");
        engine.end(single, 198, true);
        synth.nextKeyPath = -1;
        GestureEngine.Lane captured = engine.beginSynthKey(4, 100, true, 200, lowX, lowY, .4f);
        check(captured != null && captured.index == 4, "capture starts on the selected empty path");
        GestureEngine.Sample first = captured.current;
        engine.move(captured, 234, .7f, .8f, .64f);
        engine.end(captured, 248, true);
        check(engine.capturingSynthKeys() && captured.duration == 0 && !captured.playing,
                "key up is a gate release and does not end the take");
        check(engine.synthNote(captured) == RoutSynth.REST, "capture doesn't keep a released key sounding");
        check(engine.finishSynthKeys(280, false) == 1 << 4 && captured.duration == 80
                && captured.keys.get(0).end == 48 && captured.path.size() == 1
                && captured.path.get(0).x == first.x && captured.path.get(0).y == first.y
                && captured.path.get(0).z == first.z, "a short key keeps its release time and onset contact");

        engine.clear(captured, 500);
        for (int i = 0; i < keys.length; i++) {
            GestureEngine.Lane lane = engine.begin(engine.lanes[i], i, true, 500, lowX, lowY, .5f);
            engine.end(lane, 900, true);
        }
        engine.tick(960);
        int loopNote = engine.synthNote(engine.lanes[3]);
        synth.nextKeyPath = -1;
        GestureEngine.Lane borrowed = engine.beginSynthKey(3, 40, false, 980, highX, highY, .55f);
        check(borrowed == engine.lanes[3] && engine.synthNote(borrowed) != loopNote
                && borrowed.path.size() == 1 && borrowed.current.x == highX, "a live key can borrow a running path sound");
        engine.end(borrowed, 1048, true);
        check(borrowed.playing && borrowed.duration == 400 && borrowed.phase == 148
                && engine.synthNote(borrowed) == loopNote, "lifting a borrowed key resumes the original loop on time");
        check(engine.beginSynthKey(3, 41, true, 1050, highX, highY, .45f) == null,
                "key capture cannot overwrite an existing path");

        synth.setBankLevel(43);
        synth.setMix(3, RoutSynth.Mix.PAN, -100);
        RoutSynth restored = roundTrip(snapshot(engine)).synth;
        check(restored.keyboard && restored.bankLevel == 43, "key mode and bank gain survive scene recall");
        near(restored.routes[3].left, .43, .001, "bank gain scales the path mix");
        ByteArrayOutputStream prior = new ByteArrayOutputStream();
        GestureEngine legacyBank = new GestureEngine();
        legacyBank.setSynth(true, 0);
        legacyBank.synth.keyboard = true;
        legacyBank.synth.setBankLevel(43);
        // Write fixture coordinates in the inset rectangles used by version 22.
        legacyBank.synth.cellX[0] = .4f;
        legacyBank.synth.cellY[0] = .6f;
        GestureScenes.write(new DataOutputStream(prior), snapshot(legacyBank));
        byte[] version22 = prior.toByteArray();
        ByteBuffer.wrap(version22).putInt(4, 22);
        GestureScenes.Scene older = GestureScenes.read(new DataInputStream(
                new ByteArrayInputStream(version22, 0, version22.length - 2 - 9 * (RoutSynth.FIELD_CELLS - RoutSynth.CELLS))));
        check(!older.synth.keyboard && older.synth.bankLevel == 100, "existing scenes open in Draw with unity bank volume");
        near(older.synth.cellX[0], .228, .0001, "legacy inset site migrates to the same field position");
        near(older.synth.cellY[0], .583, .0001, "legacy inset site retains its vertical position");
    }

    private static void timedSynthKeys() throws Exception {
        GestureEngine engine = new GestureEngine();
        engine.percussionClock.reset(0, 120);
        engine.setSynth(true, 0);
        engine.synth.keyboard = true;
        engine.synth.geometry.update(engine.synth);
        float lowX = engine.synth.geometry.siteX[0], lowY = engine.synth.geometry.siteY[0];
        float highX = engine.synth.geometry.siteX[12], highY = engine.synth.geometry.siteY[12];

        GestureEngine.Lane first = engine.beginSynthKey(0, 1, true, 1000, lowX, lowY, .4f);
        int low = engine.synthNote(first), velocity = engine.synthVelocity(first);
        GestureEngine.Lane second = engine.beginSynthKey(0, 2, true, 1060, highX, highY, .8f);
        int high = engine.synthNote(second);
        engine.end(first, 1110, true);
        engine.end(second, 1170, true);
        check(engine.capturingSynthKeys(), "silence between notes keeps the transport recording");

        engine.synth.nextKeyPath = 0;
        check(engine.beginSynthKey(0, 3, true, 1230, lowX, lowY, .25f) == first,
                "a released path can capture more notes in the take");
        engine.end(first, 1330, true);
        engine.synth.nextKeyPath = 0;
        engine.beginSynthKey(0, 4, true, 1330, lowX, lowY, .75f);
        engine.end(first, 1410, true);
        check(engine.finishSynthKeys(1500, true) == 3
                && first.duration == 500 && second.duration == 500, "finishing capture commits both paths");
        check(first.playing && second.playing && first.playStart == 1500 && second.playStart == 1500
                && first.phase == 0 && second.phase == 0, "both paths autoplay from a shared start");
        check(engine.synthNote(first) == low && engine.synthNote(second) == RoutSynth.REST
                && engine.synthVelocity(first) == velocity, "first strike starts with recorded pitch and velocity");
        engine.tick(1560);
        check(engine.synthNote(first) == low && engine.synthNote(second) == high,
                "staggered presses overlap at their recorded offsets");
        engine.tick(1610);
        check(engine.synthNote(first) == RoutSynth.REST && engine.synthNote(second) == high,
                "each path releases independently at its recorded time");
        engine.tick(1670);
        check(engine.synthNote(first) == RoutSynth.REST && engine.synthNote(second) == RoutSynth.REST,
                "both paths retain the rest between notes");
        engine.tick(1730);
        check(engine.synthNote(first) == low, "same path can play more than one strike per loop");
        int articulation = first.articulation();
        engine.tick(1830);
        check(engine.synthNote(first) == low && first.articulation() != articulation,
                "adjacent strikes of the same note retrigger without an artificial gap");
        engine.tick(1910);
        check(engine.synthNote(first) == RoutSynth.REST, "tail is silent before the loop restarts");
        engine.tick(2000);
        check(engine.synthNote(first) == low && engine.synthNote(second) == RoutSynth.REST,
                "both paths wrap to the same origin");

        GestureScenes.Scene saved = roundTrip(snapshot(engine));
        check(saved.takes[0].keys.size() == 3 && saved.takes[1].keys.get(0).strike.time == 60,
                "scenes store timing and polyphony");
        GestureEngine restored = new GestureEngine();
        restored.percussionClock.reset(0, 120);
        restored.synth = saved.synth.copy();
        restored.load(saved.takes, 3000);
        restored.tick(3060);
        check(restored.synthNote(restored.lanes[0]) == low && restored.synthNote(restored.lanes[1]) == high,
                "the saved take replays on recall");

        GestureEngine.Lane lane = restored.lanes[0];
        restored.setLaneGrid(lane, 3, 3060); // Sixteenths at 120 BPM are 125 ms.
        double step = restored.synthKeyStep(lane);
        check(GestureEngine.keyEnd(lane.keys.get(0), step, lane.duration) == 125
                && GestureEngine.keyStart(lane.keys.get(1), step, lane.duration) == 250,
                "SPACE uses the quantized note length and leaves the rest between bars");
        restored.rewind(lane, 3100);
        restored.tick(3224);
        check(restored.synthNote(lane) == low, "the grid snaps the first release to the sixteenth");
        restored.tick(3225);
        check(restored.synthNote(lane) == RoutSynth.REST, "the grid still preserves a rest");
        restored.tick(3350);
        check(restored.synthNote(lane) == low, "the next strike snaps to its subdivision");
        restored.setLaneGrid(lane, 0, 3350);
        restored.setTransport(lane, 1, GestureEngine.Direction.REVERSE, true, 3350);
        restored.rewind(lane, 3500);
        check(restored.synthNote(lane) == RoutSynth.REST, "reverse starts with the recorded tail");
        restored.tick(3590);
        check(restored.synthNote(lane) == low, "reverse reaches the last recorded strike");
        restored.toggle(lane, 3600);
        check(restored.synthNote(lane) == RoutSynth.REST, "pausing the transport releases recorded keys");
    }

    private static void mixedSynthCapture() throws Exception {
        GestureEngine engine = new GestureEngine();
        engine.setSynth(true, 0);
        RoutSynth synth = engine.synth;
        synth.geometry.update(synth);
        float lowX = synth.geometry.siteX[0], lowY = synth.geometry.siteY[0];
        float highX = synth.geometry.siteX[12], highY = synth.geometry.siteY[12];
        int low = synth.note(0), high = synth.note(12);
        GestureEngine.Lane draw = engine.begin(engine.lanes[0], 1, true, 100, lowX, lowY, .5f);
        engine.move(draw, 300, highX, highY, .5f);
        engine.end(draw, 500, true);
        check(draw.playing && draw.keys == null, "draw capture starts P1 as a gesture loop");

        synth.keyboard = true;
        GestureEngine.Lane first = engine.beginSynthKey(0, 2, true, 620, lowX, lowY, .5f);
        GestureEngine.Lane second = engine.beginSynthKey(0, 3, true, 670, highX, highY, .5f);
        check(first == engine.lanes[1] && second == engine.lanes[2],
                "key capture skips the occupied draw path");
        engine.end(first, 720, true);
        engine.end(second, 810, true);
        check(engine.finishSynthKeys(820, true) == 0b110 && draw.playStart == 500 && draw.duration == 400,
                "key autoplay leaves the draw loop on its own clock");
        synth.keyboard = false;
        engine.tick(880);
        check(engine.synthNote(draw) == high && engine.synthNote(first) == low && engine.synthNote(second) == high,
                "draw and timed keys play together regardless of the current input mode");

        GestureScenes.Scene saved = roundTrip(snapshot(engine));
        GestureEngine recalled = new GestureEngine();
        recalled.synth = saved.synth.copy();
        recalled.load(saved.takes, 1000);
        recalled.tick(1060);
        check(recalled.lanes[0].keys == null && recalled.synthNote(recalled.lanes[0]) == low
                && recalled.synthNote(recalled.lanes[1]) == low && recalled.synthNote(recalled.lanes[2]) == high,
                "mixed capture survives scene recall");
    }

    private static void clipboardAndHistory() {
        RoutHistory<Integer> history = new RoutHistory<>();
        for (int i = 0; i < 35; i++) history.record(i);
        int value = 35;
        int count = 0;
        while (history.available(false)) {
            value = history.move(false, value, Integer::equals);
            count++;
        }
        check(count == 32 && value == 3, "undo retains the newest 32 edits");
        check(history.move(true, 3, Integer::equals) == 4
                && history.move(true, 4, Integer::equals) == 5, "redo restores the intermediate edits");
        history.record(5);
        check(!history.available(true) && history.move(false, 5, Integer::equals) == 4,
                "a new edit clears redo and unchanged snapshots are skipped");

        GestureEngine from = new GestureEngine(0);
        from.setSynth(true, 0);
        RoutSynth synth = from.synth;
        synth.geometry.update(synth);
        float x = synth.geometry.siteX[0], y = synth.geometry.siteY[0];
        GestureEngine.Lane drawn = from.begin(from.lanes[0], 1, true, 100, x, y, .25f);
        from.move(drawn, 260, x + .05f, y + .25f, .8f);
        from.end(drawn, 500, true);
        from.setLaneGrid(drawn, 3, 500);
        RoutClipboard.Path path = new RoutClipboard.Path("A:P1", from, drawn);

        GestureEngine to = new GestureEngine(1);
        to.setSynth(true, 0);
        to.synth.setMix(3, RoutSynth.Mix.LEVEL, 55);
        GestureEngine.Lane original = to.begin(to.lanes[0], 2, true, 210, x, y, .3f);
        to.end(original, 410, true);
        GestureScenes.Scene before = snapshot(to);
        check(path.canPaste(to, to.lanes[3]), "a gesture can paste into a different bank");
        path.paste(to, to.lanes[3], 710);
        check(to.lanes[3].duration == 400 && to.laneGrid(to.lanes[3]) == 3
                && to.synth.mix[3][RoutSynth.Mix.LEVEL.ordinal()] == 55,
                "path paste transfers timing and grid while using the destination mix");
        check(to.lanes[3].path.get(0).z == .25f && original.playStart == 410,
                "path paste preserves Z and leaves the other lane on its clock");
        GestureScenes.Scene pasted = snapshot(to);
        to.applyEdits(before.takes, before.groupMotions, before.groupBlends, 800);
        check(to.lanes[3].duration == 0 && original.playStart == 410 && original.playing,
                "undo removes the paste without rewinding the unrelated path");
        to.applyEdits(pasted.takes, pasted.groupMotions, pasted.groupBlends, 900);
        check(to.lanes[3].playing && to.lanes[3].duration == 400 && original.playStart == 410,
                "redo restores the pasted material without rewinding the unrelated path");

        GestureEngine percussion = new GestureEngine(2);
        percussion.setPercussion(true, 0);
        RoutClipboard.Sound sound = new RoutClipboard.Sound("A:P1", from, 0);
        check(!sound.canPaste(percussion) && sound.canPaste(to), "sound paste checks the destination instrument");
        to.synth.patches[3] = RoutSynthPresets.DEFAULT;
        sound.paste(to, 3);
        check(to.synth.patches[3] == null && to.lanes[3].duration == 400,
                "copying the basic sound changes only the patch");
        synth.keyboard = true;
        GestureEngine.Lane key = from.beginSynthKey(1, 3, true, 1000, x, y, .7f);
        from.end(key, 1100, true);
        from.finishSynthKeys(1200, true);
        RoutClipboard.Path keys = new RoutClipboard.Path("A:P2", from, key);
        check(keys.canPaste(to, to.lanes[4]) && !keys.canPaste(percussion, percussion.lanes[4]),
                "timed keys require a SYNTH destination");

        RoutClipboard.Bank bank = new RoutClipboard.Bank("A", snapshot(from));
        from.clear(drawn, 1000);
        from.synth.setBankLevel(27);
        check(bank.state.takes[0] != null && bank.state.takes[1].keys != null
                && bank.state.synth.bankLevel == 100,
                "a bank copy retains its saved paths and mixer after source edits");
        to.load(bank.state.takes, bank.state.groupMotions, bank.state.groupBlends, 1700);
        to.synth.applySettings(bank.state.synth);
        check(to.lanes[1].keys != null && to.noteMode() && to.synth.keyboard,
                "a bank copy restores the instrument settings and mixed take types");
    }

    private static void bankSoundDestinations() {
        GestureEngine a = new GestureEngine(0), e = new GestureEngine(4), f = new GestureEngine(5);
        a.setSynth(true, 0);
        e.setSynth(true, 0);
        f.setPercussion(true, 0);
        int mix = RoutClipboard.MIX, sends = RoutClipboard.SENDS, sound = RoutClipboard.SOUND;
        int delay = RoutSynth.Mix.DELAY.ordinal(), level = RoutSynth.Mix.LEVEL.ordinal();
        a.synth.setMix(0, RoutSynth.Mix.LEVEL, 27);
        a.synth.setMix(0, RoutSynth.Mix.PAN, -37);
        a.synth.setMix(0, RoutSynth.Mix.DELAY, 63);
        a.synth.setMix(0, RoutSynth.Mix.REVERB, 24);
        a.synth.setDuckKey(0, 75);
        a.synth.setEnsembleSend(0, 48);
        RoutMixerEq.Settings eq = RoutMixerEq.Settings.of(-2, 3, 1, 4);
        a.synth.setEq(0, eq);
        RoutClipboard.Sound source = new RoutClipboard.Sound("A:P1", a, 0);
        a.synth.setMix(0, RoutSynth.Mix.LEVEL, 99);
        a.synth.setMix(0, RoutSynth.Mix.DELAY, 0);
        e.synth.soloMask = 4;
        e.synth.muteMask = 8;
        e.synth.bankLevel = 82;
        RoutSynth before = e.synth.copy();
        check(source.changes(e, 0, mix) && !source.canPaste(e, 0), "independent clipboard scopes");
        source.paste(e, 0, mix);
        check(e.synth.mix[0][level] == 27 && e.synth.equalizers[0] == eq
                && e.synth.mix[0][RoutSynth.Mix.PAN.ordinal()] == -37
                && e.synth.mix[0][delay] == before.mix[0][delay] && e.synth.mix[1][level] == before.mix[1][level],
                "A strip copied to E without sends or adjacent strips");
        e.synth.setEq(0, RoutMixerEq.Settings.of(-2, 3, 1, 4));
        check(!source.changes(e, 0, mix), "equal EQ values do not consume undo");
        source.paste(e, 0, sends);
        check(e.synth.mix[0][delay] == 63 && e.synth.mix[0][RoutSynth.Mix.REVERB.ordinal()] == 24
                && e.synth.duckKeys[0] == 75 && e.synth.ensembleSends[0] == 48
                && Math.abs(e.synth.routes[0].delay - .63f) < .0001f, "cached output includes all pasted sends");
        check(e.synth.soloMask == 4 && e.synth.muteMask == 8 && e.synth.bankLevel == 82,
                "paste preserves bank and transport mix settings");
        e.synth.applySettings(before);
        check(e.synth.mix[0][level] == before.mix[0][level] && e.synth.ensembleSends[0] == before.ensembleSends[0],
                "destination bank snapshot restores the mix and sends");
        check(!source.canPaste(f, sound | sends) && source.canPaste(f, sends), "strip compatibility across bank types");
        int drum = RoutPercussionMix.Bus.DRUM.ordinal();
        f.percussion.sends[0][drum] = 17;
        RoutDrumPatch keep = f.percussion.patches[0];
        source.paste(f, 0, mix | sends);
        check(f.percussion.levels[0] == 27 && f.percussion.sends[0][RoutPercussionMix.Bus.DUCK.ordinal()] == 75
                && f.percussion.sends[0][drum] == 17 && f.percussion.patches[0] == keep,
                "common sends cross strips without mapping Ensemble to Drum Bus");
        RoutClipboard.Sound node = new RoutClipboard.Sound("F:N1", f, 0);
        node.paste(f, 1, sends);
        check(f.percussion.sends[1][drum] == 17 && !node.changes(f, 1, sends), "node to node includes Drum Bus");
        e.synth.setEnsembleSend(1, 8);
        node.paste(e, 1, sends);
        check(e.synth.ensembleSends[1] == 8 && e.synth.duckKeys[1] == 75, "node to path preserves Ensemble");
        check(!node.canPaste(new GestureEngine(7), mix), "MIDI banks have no strip destination");
        GestureEngine otherNodes = new GestureEngine(6);
        otherNodes.setPercussion(true, 0);
        otherNodes.percussion.patches[0] = f.percussion.patches[1];
        node.paste(otherNodes, 0, sound | mix | sends);
        check(otherNodes.percussion.patches[0] == keep && otherNodes.percussion.levels[0] == 27
                && otherNodes.percussion.sends[0][drum] == 17 && !node.changes(otherNodes, 0, sound | mix | sends),
                "combined paste updates a node on another bank and a repeated paste is a no-op");
        RoutClipboard.Sound varied = node.varied(new java.util.Random(4), 16);
        varied.paste(otherNodes, 2, sound | mix | sends);
        check(!node.changes(otherNodes, 2, mix | sends), "variation carries the original strip exactly");
        RoutDrumPresets.Preset preset = RoutSynthPresets.FACTORY.get(0);
        RoutClipboard.Sound browser = new RoutClipboard.Sound(preset.name, true, preset.patch, preset.name);
        check(browser.canPaste(e, sound) && !browser.canPaste(e, sound | mix) && !browser.canPaste(e, sends),
                "an unassigned preset has no channel strip");
    }

    private static void soundDestinations() {
        GestureEngine bank = new GestureEngine(0);
        bank.setSynth(true, 0);
        RoutDrumPresets.Preset preset = RoutSynthPresets.FACTORY.get(0);
        RoutClipboard.Sound sound = new RoutClipboard.Sound(preset.name, true, preset.patch, preset.name);
        check(bank.synth.patches[0] == null, "browsing a preset leaves the source path alone");
        java.util.Random random = new java.util.Random(71);
        for (int slot = 1; slot < GestureEngine.LANES; slot++) {
            RoutClipboard.Sound result = slot == 1 ? sound : sound.variation(random, 8);
            check(result.changes(bank, slot), "empty destination accepts a sound");
            result.paste(bank, slot);
            check(!result.changes(bank, slot) && preset.name.equals(bank.synth.soundNames[slot]),
                    "repeating an exact paste needs no undo entry");
            check(slot == 1 ? result.patch == preset.patch : !result.patch.sameSound(preset.patch),
                    "exact and varied destinations use the highlighted preset");
        }
        check(bank.synth.patches[0] == null && bank.synth.patches[1] == preset.patch,
                "variations leave the source and earlier destinations alone");
        for (boolean melodic : new boolean[]{false, true}) {
            for (RoutDrumPresets.Preset entry : melodic ? RoutSynthPresets.FACTORY : RoutDrumPresets.FACTORY) {
                RoutDrumPatch before = entry.patch, after = before.variation(random, 8, melodic);
                check(before.engine == after.engine && before.sound == after.sound && before.ampAdsr == after.ampAdsr,
                        "variation keeps the selected model and articulation");
                for (int i = 0; i < before.engine.parameters.length; i++) {
                    RoutDrumPatch.Parameter p = before.engine.parameters[i];
                    if (p.choices != null || p.label.equals("SEED"))
                        check(before.tone(i) == after.tone(i), "variation preserves menu and seed settings");
                    else {
                        double pos = p.sliderPosition(before.tone(i));
                        int lo = p.sliderValue(Math.max(0, pos - .08)), hi = p.sliderValue(Math.min(1, pos + .08));
                        check(after.tone(i) >= Math.min(lo, before.tone(i)) && after.tone(i) <= Math.max(hi, before.tone(i)),
                                "variation respects slider range: " + entry.name + " " + p.label);
                    }
                }
            }
        }
    }

    private static void synthCells() throws Exception {
        RoutSynth synth = new RoutSynth();
        RoutSynthGeometry geometry = synth.geometry;
        synth.scale = 3;
        geometry.update(synth);
        for (int octaves = RoutSynth.MIN_OCTAVES; octaves <= RoutSynth.MAX_OCTAVES; octaves++) {
            synth.octaves = octaves;
            for (int scale = 0; scale < RoutSynth.SCALES.length; scale++) {
                synth.scale = scale;
                geometry.update(synth);
                check(geometry.size == octaves * synth.rows() + 4 + 2 * (octaves - 1),
                        "each configuration distributes rests among its octaves");
                double area = 0;
                for (int i = 0; i < geometry.size; i++) {
                    int cell = geometry.cells[i];
                    float sx = geometry.siteX[cell], sy = geometry.siteY[cell];
                    check(geometry.cellAt(sx, sy) == cell
                            && geometry.count[cell] >= 3, "each site has a reachable polygon");
                    check((synth.noteAt(sx, sy) == RoutSynth.REST) == (cell >= RoutSynth.CELLS),
                            "only rest cells silence the synth");
                    area += cellArea(geometry, cell);
                }
                near(area, 1, .0001, "pitch and rest polygons cover the entire screen");
            }
        }
        synth.scale = 3;
        geometry.update(synth);
        int cell = 12;
        float x = geometry.siteX[cell], y = geometry.siteY[cell];
        double original = cellArea(geometry, cell);
        synth.resizeCell(cell, 100);
        geometry.update(synth);
        check(cellArea(geometry, cell) > original, "raising size expands the pitch's cell");
        synth.resizeCell(cell, -100);
        geometry.update(synth);
        check(cellArea(geometry, cell) < original && geometry.count[cell] >= 3,
                "reducing size shrinks the pitch without removing it");
        geometry.move(synth, cell, x + .03f, y + .01f);
        geometry.update(synth);
        near(geometry.siteX[cell], x + .03f, .0001, "moving a site shifts its pitch");
        near(geometry.siteY[cell], y + .01f, .0001, "moving a site shifts its position vertically");
        synth.resetCell(cell);
        geometry.update(synth);
        near(geometry.siteX[cell], x, .0001, "reset returns the pitch to its default");
        near(cellArea(geometry, cell), original, .0001, "reset restores default size");
        int rest = RoutSynth.CELLS + 4;
        double restArea = cellArea(geometry, rest);
        synth.resizeCell(rest, 72);
        geometry.update(synth);
        check(cellArea(geometry, rest) > restArea, "rest size is editable");
        float moved = geometry.siteX[rest] + .02f;
        geometry.move(synth, rest, moved, geometry.siteY[rest]);
        geometry.update(synth);
        near(geometry.siteX[rest], moved, .0001, "a rest site can move");
        GestureEngine engine = new GestureEngine();
        engine.synth = synth;
        RoutSynth restored = roundTrip(snapshot(engine)).synth;
        near(restored.cellX[rest], moved, .0001, "edited rest position survives scene recall");
        check(restored.cellSize[rest] == 72, "edited rest size survives scene recall");
    }

    private static double cellArea(RoutSynthGeometry geometry, int cell) {
        double area = 0;
        int vertices = geometry.count[cell];
        for (int i = 0; i < vertices; i++) {
            int j = (i + 1) % vertices;
            area += geometry.x[cell][i] * geometry.y[cell][j] - geometry.x[cell][j] * geometry.y[cell][i];
        }
        return Math.abs(area) * .5;
    }

    private static void synthTiming() {
        RoutPercussion.Clock clock = new RoutPercussion.Clock();
        clock.reset(0, 120);
        GestureEngine engine = new GestureEngine(0, clock);
        engine.setSynth(true, 0);
        engine.setLaneGrid(engine.lanes[0], 3, 0);
        engine.synth.octaves = 2;
        RoutSynthGeometry field = engine.synth.geometry;
        field.update(engine.synth);
        int rest = RoutSynth.CELLS + 4;
        GestureEngine.Lane lane = engine.begin(0, true, 1000, field.siteX[0], field.siteY[0], .4f);
        engine.move(lane, 1200, field.siteX[rest], field.siteY[rest], .5f);
        engine.move(lane, 1500, field.siteX[12], field.siteY[12], 1f);
        check(engine.synthNote(lane) == 60, "quantization leaves live playing responsive");
        engine.end(lane, 1800, true);

        engine.tick(1840);
        check(engine.synthNote(lane) == RoutSynth.REST, "quantized playback starts on the next grid line");
        engine.tick(1880);
        check(engine.synthNote(lane) == 48, "first grid line starts the low note");
        engine.tick(1990);
        GestureEngine.SynthCycle trace = engine.new SynthCycle(lane, 1990);
        GestureEngine.Sample cursor = trace.point(lane.phase);
        check(trace.note() == 48 && engine.synth.noteAt(cursor.x, cursor.y) == RoutSynth.REST,
                "SPACE holds the sounding pitch even when the path has reached a rest cell");
        double edge = trace.nextBoundary(lane.phase, 1);
        check(edge > lane.phase, "the next quantization boundary advances the trace");
        trace.point(edge);
        check(trace.note() == RoutSynth.REST, "SPACE breaks the trail at the quantized rest boundary");
        check(engine.synth.noteAt(lane.current.x, lane.current.y) == RoutSynth.REST
                && engine.synthNote(lane) == 48, "the cursor can reach a rest before the gate snaps");
        engine.tick(2003);
        check(engine.synthNote(lane) == RoutSynth.REST, "the rest starts on the sixteenth");
        engine.tick(2270);
        check(engine.synthNote(lane) == RoutSynth.REST && engine.synth.noteAt(lane.current.x, lane.current.y) == 60,
                "the cursor reaches the right-hand pitch between grid boundaries");
        int entryVelocity = engine.synth.velocity(lane.current);
        engine.tick(2380);
        trace.point(lane.phase);
        check(trace.note() == 60, "SPACE starts the next pitch at its quantized onset");
        check(engine.synthNote(lane) == 60 && engine.synthVelocity(lane) == entryVelocity,
                "quantization delays the note but keeps the strike velocity at entry");

        int phase = lane.phase;
        engine.prepareTempoChange(2380, hit -> { throw new AssertionError("SYNTH posted a percussion hit"); });
        clock.setTempo(180, 2380);
        engine.updateAfterTempoChange(2380);
        check(lane.phase == phase && engine.synthNote(lane) == 60, "tempo changes preserve phase and the held note");
        engine.setTransport(lane, .5f, GestureEngine.Direction.FORWARD, true, 2380);
        engine.tick(2420);
        near(lane.phase - phase, 32, 1, "fractional rate scales playback against the shared BPM");
        engine.toggle(lane, 2420);
        check(engine.synthNote(lane) == RoutSynth.REST, "pause leaves no grid note sounding");

        engine.setTransport(lane, 1, GestureEngine.Direction.PING_PONG, true, 2600);
        engine.rewind(lane, 2600);
        engine.toggle(lane, 2600);
        for (int time : new int[] {2717, 2817, 3117, 3217, 3417, 3717}) {
            engine.tick(time);
            trace = engine.new SynthCycle(lane, time);
            trace.point(lane.phase + .8);
            check(trace.note() == engine.synthNote(lane), "SPACE follows the grid through ping-pong and wrap");
        }
        engine.setLaneGrid(lane, 0, 3800);
        engine.setTransport(lane, 1, GestureEngine.Direction.REVERSE, false, 3800);
        engine.rewind(lane, 3800);
        trace = engine.new SynthCycle(lane, 3800);
        trace.point(0);
        check(trace.note() == 60, "the as-drawn reverse trace starts at the end of the path");
    }

    private static void sustainedAudio() {
        java.util.concurrent.atomic.AtomicIntegerArray targets =
                new java.util.concurrent.atomic.AtomicIntegerArray(RoutSynthVoices.COUNT);
        RoutSynthVoices voices = new RoutSynthVoices(48000, targets,
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.COUNT));
        float[] block = new float[192 * 2];
        int pressed = RoutSynthVoices.target(0, 60, 100, .2f);
        targets.set(0, pressed);
        mixDry(voices, block);
        check(block[0] == 0 && Math.abs(block[10]) > 0, "onboard SYNTH attacks without a step");
        for (int i = 0; i < 6; i++) {
            java.util.Arrays.fill(block, 0f);
            mixDry(voices, block);
        }
        check(Math.abs(block[12]) > .0001, "onboard SYNTH stays audible while held");
        targets.set(0, 0);
        for (int i = 0; i < 7; i++) {
            java.util.Arrays.fill(block, 0f);
            mixDry(voices, block);
        }
        check(block[0] == 0 && block[12] == 0, "the released voice fades to silence");

        int small = RoutSynthVoices.target(0, 69, 100, 0f);
        targets.set(0, small);
        double softOvertone = overtone(voices, block);
        int larger = RoutSynthVoices.target(small, 69, 40, 1f);
        check((small >>> 7) == (larger >>> 7), "moving contact alone preserves the strike velocity");
        targets.set(0, larger);
        check(overtone(voices, block) > 4 * softOvertone, "more fingertip contact opens the overtone");
    }

    private static void synthFactory() throws Exception {
        List<RoutDrumPresets.Preset> factory = RoutSynthPresets.FACTORY;
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        RoutDrumPresets.write(new DataOutputStream(encoded), factory);
        List<RoutDrumPresets.Preset> decoded = RoutDrumPresets.read(
                new DataInputStream(new ByteArrayInputStream(encoded.toByteArray())), true);
        check(decoded.size() == factory.size(), "all melodic presets export");
        for (RoutDrumPatch.Engine engine : RoutSynthPresets.ENGINES) {
            for (int category = 0; category < RoutSynthPresets.CATEGORIES.length; category++) {
                RoutDrumPatch defaults = RoutSynthPresets.defaults(engine, category);
                check(defaults.engine == engine && defaults.sound == category, "each synth engine has a patch in every category");
            }
        }
        java.util.concurrent.atomic.AtomicIntegerArray targets =
                new java.util.concurrent.atomic.AtomicIntegerArray(RoutSynthVoices.SLOTS);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutDrumPatch> patches =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
        try (RoutNativeDrums pool = new RoutNativeDrums(48000, RoutDrumSynth.VOICES + RoutSynthVoices.NATIVE_SLOTS)) {
            RoutSynthVoices voices = new RoutSynthVoices(48000, targets, routes, patches, pool);
            float[] block = new float[RoutPercussionMix.BLOCK * 2];
            for (RoutDrumPresets.Preset preset : decoded) {
                patches.set(0, preset.patch);
                targets.set(0, RoutSynthVoices.target(0, preset.patch.sound == 0 ? 43 : 60, 105, .55f));
                float peak = 0;
                for (int cycle = 0; cycle < 520; cycle++) {
                    java.util.Arrays.fill(block, 0f);
                    mixDry(voices, block);
                    if (cycle >= 500) peak = Math.max(peak, peak(block));
                }
                check(peak > .0001f && peak < .95f, preset.name + " sustains after two seconds");
                targets.set(0, 0);
                for (int cycle = 0; cycle < 215; cycle++) {
                    java.util.Arrays.fill(block, 0f);
                    mixDry(voices, block);
                    if (cycle == 18) check(peak(block) > .000005f, preset.name + " has a release tail");
                }
                check(peak(block) < .000001f, preset.name + " releases to silence");
            }
        }

        GestureEngine bank = new GestureEngine();
        bank.setSynth(true, 0);
        bank.synth.patches[2] = RoutSynthPresets.defaults(RoutDrumPatch.Engine.LOWFORM, 0);
        bank.synth.soundNames[2] = "My Acid";
        RoutDrumPatch scanned = RoutSynthPresets.defaults(RoutDrumPatch.Engine.SCANNED, 1);
        bank.synth.patches[3] = scanned.editTone(ScannedPatch.FREEZE, 1);
        check(scanned.canRetarget(bank.synth.patches[3]), "freezing a held note preserves the moving string");
        bank.synth.muteMask = 1;
        bank.synth.soloMask = 4;
        bank.synth.updateMix();
        RoutSynth restored = roundTrip(snapshot(bank)).synth;
        check(restored.patches[2].engine == RoutDrumPatch.Engine.LOWFORM
                && restored.soundName(2).equals("My Acid") && restored.patches[0] == null
                && restored.patches[3].sameVoiceSource(bank.synth.patches[3])
                && restored.muteMask == 1 && restored.soloMask == 4 && !restored.audible(0)
                && restored.routes[0].left == 0 && restored.routes[2].left > 0,
                "path patches and independent mixer switches survive scene recall");
    }

    private static void clubSynthVoices() throws Exception {
        RoutDrumPatch.Engine[] engines = {RoutDrumPatch.Engine.LADDER_BASS,
                RoutDrumPatch.Engine.CIRCUIT_BASS, RoutDrumPatch.Engine.CLUB_STACK};
        int[] fields = {6, 8, 3};  // Ladder cutoff, Circuit response, Club reed interval.
        int[] values = {2600, 3, 2};
        GestureEngine bank = new GestureEngine();
        bank.setSynth(true, 0);
        bank.clips.startRecording(1000);
        for (int path = 0; path < engines.length; path++) {
            RoutDrumPatch original = RoutSynthPresets.defaults(engines[path], RoutSynthPresets.LEAD);
            RoutDrumPatch edited = original.editTone(fields[path], values[path]);
            bank.synth.patches[path] = original;
            original.recordChanges(bank.clips, true, path, edited, 1000, -1);
            check(original.canRetarget(edited), "club controls can change during a held gate");
            for (int rate : new int[]{44100, 48000, 96000}) {
                try (RoutNativeDrums pool = new RoutNativeDrums(rate, 2)) {
                    for (float hz : new float[]{55, 880}) {
                        float[] baseline = new float[384], changed = new float[384];
                        for (int slot = 0; slot < 2; slot++) pool.strike(slot, original, 42, hz);
                        for (int block = 0; block < 8; block++) {
                            pool.render(0, baseline, 192);
                            pool.render(1, changed, 192);
                        }
                        check(java.util.Arrays.equals(baseline, changed), "matched voices before the edit");
                        edited.retarget(pool, 1, hz);
                        // Compare across several bass cycles. Two pulse trains at different
                        // pitches can share the same level throughout a single audio block.
                        double referenceEnergy = 0, differenceEnergy = 0;
                        int blocks = rate / (8 * 192);
                        for (int block = 0; block < blocks; block++) {
                            pool.render(0, baseline, 192);
                            pool.render(1, changed, 192);
                            for (int frame = 0; frame < changed.length; frame += 2) {
                                float output = changed[frame];
                                check(Float.isFinite(output) && Math.abs(output) < 2, "bounded live synth output");
                                double delta = baseline[frame] - output;
                                referenceEnergy += baseline[frame] * baseline[frame];
                                differenceEnergy += delta * delta;
                            }
                        }
                        check(referenceEnergy > .001 && differenceEnergy > .001 * referenceEnergy,
                                engines[path] + " tone edit is audible at " + hz + " Hz / " + rate);
                    }
                }
            }
        }
        bank.clips.finishRecording(1300);
        GestureScenes.Scene scene = new GestureScenes.Scene(bank.snapshot(), 40, bank.snapshotGroupMotions(),
                bank.snapshotGroupBlends(), bank.percussion, bank.synth, bank.modulation, false, bank.clips);
        GestureScenes.Scene restored = roundTrip(scene);
        restored.clips.restart(0);
        for (int path = 0; path < engines.length; path++) {
            RoutDrumPatch stored = restored.synth.patches[path];
            check(stored.sameVoiceSource(bank.synth.patches[path]) && stored.sound == RoutSynthPresets.LEAD,
                    "scene keeps the engine, category and source controls");
            check(restored.clips.soundPatch(true, path, stored, 0).tone(fields[path]) == values[path],
                    "scene recalls Control Clip onto the same engine and path");
        }
        RoutDrumPresets.Preset fmLead = RoutSynthPresets.FACTORY.stream()
                .filter(item -> item.patch.engine == RoutDrumPatch.Engine.FM_FULL
                        && item.patch.sound == RoutSynthPresets.LEAD).findFirst().get();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        RoutDrumPresets.write(new DataOutputStream(bytes), java.util.Collections.singletonList(fmLead), true);
        check(RoutDrumPresets.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), true)
                .get(0).patch.sameVoiceSource(fmLead.patch), "Lead library with only a legacy engine imports");
    }

    private static void physicalSynthesis() throws Exception {
        RoutDrumPatch.Engine engine = RoutDrumPatch.Engine.SCANNED;
        RoutDrumPatch scan = RoutSynthPresets.defaults(engine, 0);
        RoutDrumPatch string = scan.editTone(ScannedPatch.MODEL, 1)
                .editTone(ScannedPatch.HIT, 68).editTone(ScannedPatch.DRIVE, 0).editTone(ScannedPatch.TOUCH, 0);
        check(!scan.canRetarget(string), "changing the string model crossfades to a new voice");
        check(string.canRetarget(string.editTone(ScannedPatch.DECAY, 8000)), "string decay edits retain the loop");

        TonePages.Selection pages = new TonePages.Selection();
        int[] body = pages.update(ScannedPatch.PAGES, string::tone).fields(1);
        check(java.util.Arrays.equals(body, new int[]{ScannedPatch.DAMP, ScannedPatch.DECAY, ScannedPatch.DISPERSION}),
                "STRING exposes only damping, decay, and dispersion on BODY");
        RoutDrumPatch frozen = scan.editTone(ScannedPatch.FREEZE, 1);
        check(pages.update(ScannedPatch.PAGES, frozen::tone).count() == 1, "SCAN hides motion controls while frozen");

        try (RoutNativeDrums pool = new RoutNativeDrums(48000, 1)) {
            float[] reference = stringOutput(pool, string, 0);
            float[] separate = stringOutput(pool, scan, 0);
            check(relativeDifference(reference, separate) > .40, "STRING and SCAN produce distinct audio");
            int[][] variations = {
                {ScannedPatch.EXCITE, 1}, {ScannedPatch.PICK, 75}, {ScannedPatch.HIT, 30},
                {ScannedPatch.DAMP, 100}, {ScannedPatch.BRIGHT, 0}, {ScannedPatch.DECAY, 240},
                {ScannedPatch.DISPERSION, 95}, {ScannedPatch.DRIVE, 100}
            };
            for (int[] edit : variations) {
                float[] changed = stringOutput(pool, string.editTone(edit[0], edit[1]), 0);
                check(relativeDifference(reference, changed) > .07,
                        "STRING changes audio with " + ScannedPatch.PAGES.parameter(edit[0]).label);
            }
            RoutDrumPatch touch = string.editTone(ScannedPatch.TOUCH, 100);
            check(relativeDifference(reference, stringOutput(pool, touch, 1)) > .10,
                    "contact drives STRING while held");
        }

        for (boolean melodic : new boolean[]{false, true}) {
            RoutDrumPatch patch = melodic ? scan : RoutDrumPatch.preset(
                    RoutPercussion.Sound.TOM.ordinal(), RoutDrumPatch.Engine.MEDIUM);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(0x52445033);
            out.writeInt(1);
            out.writeUTF("0.49-test.19");
            patch.write(out, false, false, false);
            RoutDrumPatch restored = RoutDrumPresets.read(
                    new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), melodic).get(0).patch;
            check(restored.sameVoiceSource(patch), "legacy physical patches restore their values and new defaults");
        }
    }

    private static float[] stringOutput(RoutNativeDrums pool, RoutDrumPatch patch, float contact) {
        final int blockFrames = 192;
        float[] block = new float[2 * blockFrames];
        float[] samples = new float[144 * blockFrames];
        pool.strike(0, patch, 0x521239ab, 220);
        pool.contact(0, contact);
        for (int offset = 0; offset < samples.length; offset += blockFrames) {
            pool.render(0, block, blockFrames);
            for (int i = 0; i < blockFrames; i++) {
                float value = block[2 * i];
                check(Float.isFinite(value) && Math.abs(value) < 2, "physical voice output remains bounded");
                samples[offset + i] = value;
            }
        }
        return samples;
    }

    private static double relativeDifference(float[] a, float[] b) {
        double difference = 0, baseline = 0;
        for (int i = 0; i < a.length; i++) {
            double delta = a[i] - b[i];
            difference += delta * delta;
            baseline += a[i] * a[i];
        }
        return Math.sqrt(difference / Math.max(1e-12, baseline));
    }

    private static void liveCutoff() throws Exception {
        int count = RoutSynthVoices.SLOTS, rate = 48_000;
        java.util.concurrent.atomic.AtomicIntegerArray targets =
                new java.util.concurrent.atomic.AtomicIntegerArray(count);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(count);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutDrumPatch> patches =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(count);
        RoutDrumPatch patch = RoutSynthPresets.DEFAULT.editShape(RoutDrumPatch.CUTOFF, 12_000)
                .editShape(0, 500);
        patches.set(0, patch);
        routes.set(0, RoutPercussion.Route.PREVIEW);
        targets.set(0, RoutSynthVoices.target(0, 69, 105, .55f));
        try (RoutNativeDrums referencePool = new RoutNativeDrums(rate, RoutDrumSynth.VOICES + RoutSynthVoices.NATIVE_SLOTS);
             RoutNativeDrums editedPool = new RoutNativeDrums(rate, RoutDrumSynth.VOICES + RoutSynthVoices.NATIVE_SLOTS)) {
            RoutSynthVoices reference = new RoutSynthVoices(rate, targets, routes, patches, referencePool);
            java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> liveRoutes =
                    new java.util.concurrent.atomic.AtomicReferenceArray<>(count);
            liveRoutes.set(0, RoutPercussion.Route.PREVIEW);
            RoutSynthVoices edited = new RoutSynthVoices(rate, targets, liveRoutes, patches, editedPool);
            float[] baseline = new float[RoutPercussionMix.BLOCK * 2], live = new float[baseline.length];
            for (int i = 0; i < 300; i++) {
                java.util.Arrays.fill(baseline, 0);
                java.util.Arrays.fill(live, 0);
                mixDry(reference, baseline);
                mixDry(edited, live);
            }
            liveRoutes.set(0, new RoutPercussion.Route(.70710677f, .70710677f, 0, 0, 0, 0,
                    RoutMixerEq.Settings.FLAT, RoutModulation.cutoffPosition(patch.cutoff)));
            for (int i = 0; i < 3; i++) {
                java.util.Arrays.fill(baseline, 0);
                java.util.Arrays.fill(live, 0);
                mixDry(reference, baseline);
                mixDry(edited, live);
                for (int sample = 0; sample < live.length; sample++) {
                    near(live[sample], baseline[sample], .00001, "cutoff target update preserves the held voice");
                }
            }
            liveRoutes.set(0, new RoutPercussion.Route(.70710677f, .70710677f, 0, 0, 0, 0,
                    RoutMixerEq.Settings.FLAT, 0f));
            float open = 0, closed = 0;
            for (int i = 0; i < 110; i++) {
                java.util.Arrays.fill(baseline, 0);
                java.util.Arrays.fill(live, 0);
                mixDry(reference, baseline);
                mixDry(edited, live);
                if (i >= 95) {
                    open = Math.max(open, peak(baseline));
                    closed = Math.max(closed, peak(live));
                }
            }
            check(open > .001f && closed < open * .5f, "the filter closes during a held note");
        }
    }

    private static void liveEnvelopeEdits() {
        try (SynthTestVoice reference = new SynthTestVoice(); SynthTestVoice live = new SynthTestVoice()) {
            RoutDrumPatch original = RoutSynthPresets.DEFAULT.editShape(0, 1).editShape(1, 0).editShape(2, 100)
                    .editShape(RoutDrumPatch.CUTOFF, 12_000).editShape(RoutDrumPatch.PEAK, 0)
                    .editShape(RoutDrumPatch.AMOUNT, 0).editShape(RoutDrumPatch.RESONANCE, 0);
            reference.patch(original);
            live.patch(original);
            reference.note(61, 1);
            live.note(61, 1);
            for (int block = 0; block < 160; block++) {
                reference.render();
                live.render();
            }
            live.patch(original.editShape(0, 450));
            reference.render();
            live.render();
            check(java.util.Arrays.equals(reference.samples, live.samples),
                    "held envelope time edits preserve oscillator phase and note age");
            live.patch(original.editShape(2, 20));
            reference.render();
            live.render();
            near(live.samples[0], reference.samples[0], .000001, "a sustain edit starts at the current amplitude");
            for (int block = 0; block < 36; block++) {
                reference.render();
                live.render();
            }
            for (int i = 0; i < live.samples.length; i++) {
                near(live.samples[i], reference.samples[i] * .2, .00001,
                        "sustain moves to the edited level without a retrigger");
            }
            live.patch(original.editShape(2, 20).editShape(RoutDrumPatch.CUTOFF, 70));
            reference.render();
            live.render();
            near(live.samples[0], reference.samples[0] * .2, .001,
                    "editing cutoff keeps the held waveform at the start of the transition");
            for (int block = 0; block < 36; block++) {
                reference.render();
                live.render();
            }
            check(peak(live.samples) < .12f * peak(reference.samples), "cutoff can close across a held note");
        }
        try (SynthTestVoice reference = new SynthTestVoice(); SynthTestVoice live = new SynthTestVoice()) {
            RoutDrumPatch patch = RoutSynthPresets.DEFAULT.editShape(0, 1).editShape(1, 0)
                    .editShape(2, 100).editShape(3, 800);
            reference.patch(patch);
            live.patch(patch);
            reference.note(65, 1);
            live.note(65, 1);
            for (int block = 0; block < 64; block++) {
                reference.render();
                live.render();
            }
            reference.note(RoutSynth.REST, 1);
            live.note(RoutSynth.REST, 1);
            for (int block = 0; block < 28; block++) {
                reference.render();
                live.render();
            }
            live.patch(patch.editShape(3, 50));
            reference.render();
            live.render();
            near(live.samples[0], reference.samples[0], .000001, "changing release preserves its current phase");
            for (int block = 0; block < 15; block++) live.render();
            near(peak(live.samples), 0, .000001, "the edited release completes");
        }
    }

    private static void monoNoteOverlap() {
        try (SynthTestVoice reference = new SynthTestVoice(); SynthTestVoice live = new SynthTestVoice()) {
            RoutDrumPatch patch = RoutSynthPresets.DEFAULT.editShape(0, 1).editShape(1, 0).editShape(2, 100);
            reference.patch(patch);
            live.patch(patch);
            reference.note(55, 1);
            live.note(55, 1);
            for (int block = 0; block < 60; block++) {
                reference.render();
                live.render();
            }
            live.note(72, 2);
            reference.render();
            live.render();
            near(live.samples[0], reference.samples[0], .000001,
                    "overlap starts with the exact outgoing waveform");
            boolean incomingAudible = false;
            for (int frame = 24; frame < 130; frame++) {
                float outgoing = reference.samples[2 * frame] * (1 - frame / 287f);
                incomingAudible |= Math.abs(live.samples[2 * frame] - outgoing) > .0001;
            }
            check(incomingAudible, "the incoming oscillator contributes before the outgoing fade ends");
            for (int block = 0; block < 80; block++) {
                live.note(60 + block % 12, block + 3);
                live.render();
                check(Float.isFinite(peak(live.samples)) && peak(live.samples) < 1f,
                        "rapid successive notes remain bounded during slot reuse");
            }
        }
    }

    private static final class SynthTestVoice implements AutoCloseable {
        final float[] samples = new float[RoutPercussionMix.BLOCK * 2];
        final java.util.concurrent.atomic.AtomicIntegerArray notes =
                new java.util.concurrent.atomic.AtomicIntegerArray(RoutSynthVoices.SLOTS);
        final java.util.concurrent.atomic.AtomicReferenceArray<RoutDrumPatch> patches =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
        final RoutNativeDrums pool = new RoutNativeDrums(48000, RoutDrumSynth.VOICES + RoutSynthVoices.NATIVE_SLOTS);
        final RoutSynthVoices voices = new RoutSynthVoices(48000, notes,
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.SLOTS), patches, pool);

        void note(int note, int articulation) {
            notes.set(0, RoutSynthVoices.target(notes.get(0), note, 105, .55f, articulation));
        }

        void patch(RoutDrumPatch patch) { patches.set(0, patch); }

        void render() {
            java.util.Arrays.fill(samples, 0f);
            mixDry(voices, samples);
        }

        @Override public void close() { pool.close(); }
    }

    private static void synthBankEffects() throws Exception {
        int rate = 48_000, frames = RoutPercussionMix.BLOCK;
        float[] stereo = new float[2 * frames];
        RoutSynthBankFx ensemble = new RoutSynthBankFx(rate, frames);
        RoutSynthBankFx.Settings state = RoutSynthBankFx.Settings.DEFAULT
                .edit(RoutSynthBankFx.Control.DRIVE_BLEND, 100)
                .edit(RoutSynthBankFx.Control.DRIVE_GAIN, 12);
        ensemble.begin(state, frames);
        check(ensemble.driving(), "the drive insert is active when blend is raised");
        for (int block = 0; block < 35; block++) {
            java.util.Arrays.fill(stereo, 0);
            ensemble.begin(state, frames);
            for (int frame = 0; frame < frames; frame++) ensemble.feedDrive(2 * frame, .4f, -.4f, .5f, .3f, 0f);
            ensemble.mixDrive(stereo, 0, frames, null, null, 0);
        }
        double amplified = .4 * Math.pow(10, 12d / 20);
        near(stereo[2 * frames - 2], amplified / (1 + amplified), .0001, "soft clip applies to the bank sum");
        check(stereo[2 * frames - 1] < 0, "drive preserves channel polarity");

        state = state.edit(RoutSynthBankFx.Control.DRIVE_CURVE, 1);
        for (int block = 0; block < 35; block++) {
            java.util.Arrays.fill(stereo, 0);
            ensemble.begin(state, frames);
            for (int frame = 0; frame < frames; frame++) ensemble.feedDrive(2 * frame, .4f, 0f, 0f, 0f, 0f);
            ensemble.mixDrive(stereo, 0, frames, null, null, 0);
        }
        near(stereo[2 * frames - 2], 2 - amplified, .0001, "the fold circuit changes the transfer curve");

        RoutSynthBankFx chorus = new RoutSynthBankFx(rate, frames);
        boolean wet = false, wide = false;
        for (int block = 0; block < 20; block++) {
            java.util.Arrays.fill(stereo, 0);
            chorus.begin(RoutSynthBankFx.Settings.DEFAULT, frames);
            if (block == 0) chorus.feedEnsemble(0, 1f, .3f, .5f);
            chorus.mixEnsemble(stereo, 0, frames, null, 0);
            if (block == 0) near(peak(stereo), 0, .000001, "ensemble is a wet return with no dry leakage");
            wet |= peak(stereo) > .001f;
            for (int sample = 0; sample < stereo.length; sample += 2) {
                wide |= Math.abs(stereo[sample] - stereo[sample + 1]) > .001f;
            }
        }
        check(wet && wide, "ensemble produces a delayed stereo return");

        GestureEngine bank = new GestureEngine();
        bank.setSynth(true, 0);
        bank.synth.effects = state;
        bank.synth.setEnsembleSend(3, 72);
        RoutSynth restored = roundTrip(snapshot(bank)).synth;
        check(restored.effects.equals(state) && restored.ensembleSends[3] == 72
                && restored.ensembleSends[2] == 0, "scene persistence keeps both bank effects and per-path sends");

        check(java.util.Arrays.equals(restored.duckKeys, new int[GestureEngine.LANES]), "older scenes have silent keys");
        bank.synth.setDuckKey(3, 72);
        RoutSynth keyed = roundTrip(snapshot(bank)).synth;
        check(keyed.duckKeys[2] == 0 && keyed.duckKeys[3] == 72 && keyed.ensembleSends[3] == 72
                && keyed.copy().sameSettings(keyed), "scene and bank copy preserve independent key weights");
        near(keyed.routes[3].key, .72, .00001, "restored key reaches the audio route");
        for (boolean drive : new boolean[] {false, true}) {
            double[] dry = synthDuckEnergy(drive, 0);
            double[] ducked = synthDuckEnergy(drive, 100);
            check(dry[0] > .001 && dry[1] > .001, "both synth paths sound before ducking");
            near(ducked[0] / dry[0], 1, .001, "keyed synth path stays at full level");
            check(ducked[1] < dry[1] * .4, "second path in the same synth bank is ducked, drive=" + drive);
            for (int targetBank : new int[] {1, 4, 7}) {
                boolean sameGroup = targetBank == 1;
                double[] together = synthDuckEnergy(drive, 100, targetBank, false);
                double[] grouped = synthDuckEnergy(drive, 100, targetBank, true);
                double[] unkeyed = synthDuckEnergy(drive, 0, targetBank, true);
                near(together[0] / unkeyed[0], 1, .001, "key stays audible across banks");
                check(together[1] < unkeyed[1] * .4, "MIX keys all banks");
                near(grouped[1] / (sameGroup ? together[1] : unkeyed[1]), 1, .001,
                        "GROUP isolates synth path with drive=" + drive + " bank=" + targetBank);
            }
        }

        java.util.concurrent.atomic.AtomicIntegerArray notes =
                new java.util.concurrent.atomic.AtomicIntegerArray(RoutSynthVoices.SLOTS);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutSynthBankFx.Settings> control =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(GestureEngine.MIDI_BANKS);
        notes.set(3, RoutSynthVoices.target(0, 70, 105, .5f));
        routes.set(3, restored.routes[3]);
        control.set(0, state);
        RoutSynthVoices voices = new RoutSynthVoices(rate, notes, routes, null, null, control);
        for (int i = 0; i < 12; i++) {
            java.util.Arrays.fill(stereo, 0f);
            voices.prepare();
            voices.mix(stereo, 0, frames, null);
            voices.mixEnsemble(stereo, 0, frames);
        }
        check(peak(stereo) > .001f && peak(stereo) < 1f, "the synth render integrates drive and ensemble");
    }

    private static double[] synthDuckEnergy(boolean drive, int key) {
        return synthDuckEnergy(drive, key, 0, false);
    }

    private static double[] synthDuckEnergy(boolean drive, int key, int targetBank, boolean grouped) {
        int rate = 48_000, frames = RoutPercussionMix.BLOCK;
        RoutSynth synth = new RoutSynth();
        java.util.concurrent.atomic.AtomicIntegerArray notes =
                new java.util.concurrent.atomic.AtomicIntegerArray(RoutSynthVoices.SLOTS);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutSynthBankFx.Settings> fx =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(GestureEngine.MIDI_BANKS);
        fx.set(0, RoutSynthBankFx.Settings.DEFAULT.edit(RoutSynthBankFx.Control.DRIVE_BLEND, drive ? 100 : 0));
        fx.set(targetBank, fx.get(0));
        // Hard pan the two paths to measure the protected key and duckable target independently.
        for (int path = 0; path < 2; path++) {
            synth.setMix(path, RoutSynth.Mix.PAN, path == 0 ? -100 : 100);
            synth.setDuckKey(path, path == 0 ? key : 0);
            int slot = (path == 0 ? 0 : targetBank * GestureEngine.LANES) + path;
            routes.set(slot, synth.routes[path]);
            notes.set(slot, RoutSynthVoices.target(0, 64 + path, 110, .7f));
        }
        RoutSynthVoices voices = new RoutSynthVoices(rate, notes, routes, null, null, fx);
        RoutBankGroups groups = RoutBankGroups.DIRECT.split().assign(7, 0);
        voices.groupRamp = new RoutBankGroups.Ramp(rate);
        RoutPercussionMix mix = new RoutPercussionMix(rate);
        RoutPercussionMix.Bus duck = RoutPercussionMix.Bus.DUCK;
        mix.configure(RoutPercussionMix.Settings.DEFAULT.edit(duck, 0, 100).edit(duck, 1, -60)
                .edit(duck, RoutPercussionMix.SCOPE, grouped ? 1 : 0), 120);
        double[] energy = new double[2];
        float[] audio = new float[frames * 2];
        for (int block = 0; block < 100; block++) {
            java.util.Arrays.fill(audio, 0f);
            voices.groupRamp.begin(groups, frames);
            boolean wet = voices.prepare();
            if (key > 0) check(wet, "a synth key alone activates the shared effects mixer");
            if (wet) mix.begin(frames, voices.groupRamp);
            voices.mix(audio, 0, frames, wet ? mix : null);
            if (wet) mix.render(audio, 0, frames);
            if (block >= 70) for (int i = 0; i < audio.length; i++) energy[i % 2] += audio[i] * audio[i];
        }
        return energy;
    }

    private static void bankMixer() {
        int rate = 48_000, frames = RoutPercussionMix.BLOCK;
        RoutSynth synth = new RoutSynth();
        synth.setBankLevel(80);
        synth.setMix(0, RoutSynth.Mix.PAN, 100);
        RoutPercussion kit = new RoutPercussion();
        kit.pans[0] = -100;
        kit.updateMix(0);
        kit.mix[0].bank = 6;

        java.util.concurrent.atomic.AtomicIntegerArray notes =
                new java.util.concurrent.atomic.AtomicIntegerArray(RoutSynthVoices.SLOTS);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
        int path = GestureEngine.LANES;
        notes.set(path, RoutSynthVoices.target(0, 70, 105, .5f));
        routes.set(path, synth.routes[0]);
        RoutSynthVoices voices = new RoutSynthVoices(rate, notes, routes, null, null);
        RoutDrumSynth drums = new RoutDrumSynth(rate, null, voices);
        RoutDrumSynth.BankPeaks meters = new RoutDrumSynth.BankPeaks(rate);
        drums.meter(meters);
        float[] stereo = new float[2 * frames];
        drums.strike(new RoutPercussion.Hit(0, kit.patches[0], .9f, .6f, kit.mix[0], 0,
                kit.kitGeneration, new RoutPercussion.Generation()));
        float[] peaks = null;
        for (int i = 0; i < 16; i++) {
            meters.begin();
            drums.render(stereo, 0, frames / 2);
            drums.render(stereo, frames / 2, frames);
            peaks = meters.measure();
        }
        near(peaks[2], 0, .000001, "bank B is panned right");
        check(peaks[3] > .005f, "bank B reports the synth level");
        check(peaks[12] > .005f, "bank G reports the percussion level");
        near(peaks[13], 0, .000001, "bank G is panned left");
        near(peaks[0], 0, .000001, "bank A stays silent");

        synth.setBankMuted(true);
        kit.setBankMuted(true);
        routes.set(path, synth.routes[0]);
        check(synth.audible(0) && kit.audible(0), "bank audio mute leaves MIDI note eligibility intact");
        check(synth.bankLevel == 80 && kit.bankLevel == 100, "bank mute keeps the faders set");
        for (int i = 0; i < 100; i++) {
            meters.begin();
            drums.render(stereo, 0, frames);
            peaks = meters.measure();
        }
        near(peak(stereo), 0, .0001, "muting both banks fades out the internal signal");
        check(peaks[3] < .05f && peaks[12] < .05f, "peak hold decays after the banks are muted");
        synth.setBankMuted(false);
        routes.set(path, synth.routes[0]);
        drums.meter(null);
        for (int i = 0; i < 16; i++) drums.render(stereo, 0, frames);
        check(peak(stereo) > .005f, "unmute restores the held synth without retriggering it");
    }

    private static void ensembleDelayWrap() {
        float[] ring = new float[2001];
        ring[0] = .75f;
        ring[ring.length - 1] = -.25f;
        int head = 256;
        float delay = Math.nextUp((float) head);
        check(head - delay < 0f && ring.length + (head - delay) == ring.length,
                "the old fractional address rounds to the invalid ring boundary");
        near(RoutSynthBankFx.readDelay(ring, head, delay), .75f - (delay - head), .000001,
                "ensemble interpolates across the end of the ring");
        near(RoutSynthBankFx.readDelay(ring, head, head), .75f, .000001, "exact first sample");
        near(RoutSynthBankFx.readDelay(ring, head, head + .5f), .25f, .000001,
                "halfway between the first and last samples");
        near(RoutSynthBankFx.readDelay(ring, head, head + 1f), -.25f, .000001, "exact last sample");
    }

    private static void outputBuffer() {
        RoutOutputBuffer standard = RoutOutputBuffer.STANDARD;
        RoutOutputBuffer stability = RoutOutputBuffer.STABILITY;
        check(RoutOutputBuffer.fromPreference(null) == standard
                && RoutOutputBuffer.fromPreference("invalid") == standard,
                "existing installations and unknown preferences start with the standard buffer");
        check(RoutOutputBuffer.fromPreference(stability.name()) == stability,
                "the saved stability setting is restored");
        check(standard.startingFrames(192, 192, 1440, false, 2886) == 960,
                "standard keeps the Thor headphone queue");
        check(stability.startingFrames(192, 192, 1440, false, 2886) == 1152,
                "stability adds one burst to the Thor headphone queue");
        check(standard.startingFrames(192, 192, 192, true, 1152) == 384
                && stability.startingFrames(192, 192, 192, true, 1344) == 576,
                "the fast path also keeps its standard queue and can add a burst");
        check(stability.startingFrames(192, 192, 1440, false, 1024) == 1024,
                "the profile respects the capacity supplied by Android");
        check(standard.requestedCapacity(192) == 1152 && stability.requestedCapacity(192) == 1344,
                "stability keeps an extra burst of requested capacity for underrun recovery");
    }

    private static void outputTrim() {
        RoutOutputTrim trim = new RoutOutputTrim();
        trim.select(RoutOutputTrim.Preset.LINE_OUT);
        near(trim.playback().gain, 1, .000001, "speaker and USB routes keep unity gain");
        trim.setRoute(RoutOutputTrim.Route.JACK, 12);
        check(trim.selectable() && trim.effectiveDb() == 0, "the wired jack starts in the headphone preset");
        trim.select(RoutOutputTrim.Preset.LINE_OUT);
        float lineGain = trim.playback().gain;
        near(lineGain, Math.pow(10, 12d / 20), .000001, "Line Out defaults to a digital +12 dB boost");

        int voices = RoutSynthVoices.SLOTS;
        java.util.concurrent.atomic.AtomicIntegerArray notes = new java.util.concurrent.atomic.AtomicIntegerArray(voices);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(voices);
        notes.set(0, RoutSynthVoices.target(0, 57, 110, .45f));
        RoutDrumSynth baseline = new RoutDrumSynth(48_000, null, new RoutSynthVoices(48_000, notes, routes));
        RoutDrumSynth boosted = new RoutDrumSynth(48_000, null, new RoutSynthVoices(48_000, notes, routes));
        boosted.setOutputTrim(lineGain, false);
        int frames = RoutPercussionMix.BLOCK;
        float[] flat = new float[2 * frames], playback = new float[flat.length], recording = new float[flat.length];
        for (int block = 0; block < 30; block++) {
            baseline.render(flat, 0, frames);
            boosted.render(playback, 0, frames, recording);
            check(java.util.Arrays.equals(flat, recording), "output trim leaves the WAV signal unchanged");
        }
        check(peak(playback) > peak(flat) * 2.5f && peak(playback) < 1f, "positive trim feeds the limiter");

        trim.setDb(RoutOutputTrim.Preset.LINE_OUT, 8);
        int revision = trim.playback().revision;
        trim.setRoute(RoutOutputTrim.Route.OTHER, 3);
        check(revision != trim.playback().revision && trim.effectiveDb() == 0, "unplugging resets the playback trim");
        boosted.setOutputTrim(trim.playback().gain, true);
        baseline.render(flat, 0, frames);
        boosted.render(playback, 0, frames);
        check(java.util.Arrays.equals(flat, playback), "the previous boost cannot carry over at a route change");

        trim.setRoute(RoutOutputTrim.Route.JACK, 15);
        check(trim.effectiveDb() == 0, "a newly connected headphone cable starts at the headphone setting");
        trim.select(RoutOutputTrim.Preset.LINE_OUT);
        check(trim.effectiveDb() == 8, "Line Out remembers its own adjustment");
        trim.setRoute(RoutOutputTrim.Route.LINE, 19);
        check(trim.preset() == RoutOutputTrim.Preset.LINE_OUT && !trim.selectable(), "a dedicated line route uses Line Out");
    }

    private static void highPass() {
        int rate = 48_000;
        RoutOutputTrim output = new RoutOutputTrim();
        output.setHighPass(RoutOutputTrim.Profile.DEVICE, 50);
        output.setHighPass(RoutOutputTrim.Profile.HEADPHONES, 60);
        output.setHighPass(RoutOutputTrim.Profile.LINE_OUT, 110);
        output.setHighPass(RoutOutputTrim.Profile.USB_AUDIO, 250);
        check(output.playback().highPass == 50, "speaker high pass");
        output.setRoute(RoutOutputTrim.Route.JACK, 5);
        check(output.playback().highPass == 60, "headphone high pass");
        output.select(RoutOutputTrim.Preset.LINE_OUT);
        check(output.playback().highPass == 110, "line-out high pass is independent of headphone setting");
        output.setRoute(RoutOutputTrim.Route.USB, 9);
        check(output.playback().highPass == 250 && output.playback().gain == 1 && !output.available(),
                "USB high pass leaves digital output at unity gain");
        output.setRoute(RoutOutputTrim.Route.OTHER, 2);
        check(output.playback().highPass == 50, "disconnect restores speaker high pass");
        check(RoutHighPass.sliderValue(0) == 0 && RoutHighPass.sliderValue(1) == RoutHighPass.STEPS,
                "cutoff slider has a separate off setting and reaches 250 Hz");
        for (int i = 1; i <= RoutHighPass.STEPS; i++) {
            double position = Math.round(2048 * RoutHighPass.sliderPosition(i)) / 2048d;
            check(RoutHighPass.sliderValue(position) == i, "cutoff slider keeps one-hertz precision");
        }

        float[] tone = new float[2 * rate];
        for (int i = 0; i < rate; i++) {
            tone[2 * i] = (float) Math.sin(2 * Math.PI * 30 * i / rate);
            tone[2 * i + 1] = (float) Math.sin(2 * Math.PI * 1000 * i / rate);
        }
        RoutHighPass filter = new RoutHighPass(rate);
        float[] processed = tone.clone();
        filter.process(processed, 0, rate);
        check(java.util.Arrays.equals(processed, tone), "high pass off is bit-exact");
        filter.setCutoff(120);
        filter.process(processed, 0, rate);
        double low = energy(processed, rate / 2, rate, 0) / energy(tone, rate / 2, rate, 0);
        double high = energy(processed, rate / 2, rate, 1) / energy(tone, rate / 2, rate, 1);
        near(low, 1d / (1 + Math.pow(4, 4)), .0001, "two-pole roll-off attenuates bass");
        near(high, 1, .0005, "high-frequency channel passes without bleed");
        filter.setCutoff(0);
        processed = tone.clone();
        filter.process(processed, 0, rate);
        check(processed[2 * rate - 2] == tone[2 * rate - 2], "bypass settles to the untouched signal");

        float[] reference = new float[2 * rate], filtered = new float[reference.length], take = new float[reference.length];
        RoutPercussion kit = new RoutPercussion();
        RoutDrumSynth flat = new RoutDrumSynth(rate), highPassed = new RoutDrumSynth(rate);
        highPassed.setHighPass(250);
        flat.strike(kit.patches[0], 1, .6f, kit.mix[0]);
        highPassed.strike(kit.patches[0], 1, .6f, kit.mix[0]);
        flat.render(reference, 0, rate);
        highPassed.render(filtered, 0, rate, take);
        check(java.util.Arrays.equals(filtered, take), "WAV recording gets the same high-pass effect as playback at unity trim");
        check(energy(filtered, rate / 20, rate / 3, 0) < .35 * energy(reference, rate / 20, rate / 3, 0),
                "filter attenuates the final drum mix");
    }

    private static void randomizePage() {
        RoutDrumPatch patch = RoutSynthPresets.DEFAULT;
        java.util.Random random = new java.util.Random(7);
        RoutDrumPatch filter = patch.randomizePage(false,
                new int[] {RoutDrumPatch.CUTOFF, RoutDrumPatch.RESONANCE}, random);
        check(filter.cutoff != patch.cutoff && filter.resonance != patch.resonance, "visible filter values randomize");
        for (int i = 0; i < RoutDrumPatch.SHAPE.length; i++) {
            if (i != RoutDrumPatch.CUTOFF && i != RoutDrumPatch.RESONANCE) {
                check(filter.shape(i) == patch.shape(i), "randomizing the filter leaves other shape values intact");
            }
        }
        for (int i = 0; i < patch.engine.parameters.length; i++) {
            check(filter.tone(i) == patch.tone(i), "randomizing the filter preserves the engine values");
        }
        int page = FullTablePatch.ART - FullTablePatch.FIRST;
        RoutDrumPatch tone = patch.randomizePage(true, new int[] {page}, random);
        for (int i = 0; i < patch.engine.parameters.length; i++) {
            if (i != page) check(tone.tone(i) == patch.tone(i), "randomizing a tone page leaves hidden tone fields intact");
        }
    }

    private static float peak(float[] signal) {
        float max = 0;
        for (float sample : signal) max = Math.max(max, Math.abs(sample));
        return max;
    }

    private static void mixDry(RoutSynthVoices voices, float[] block) {
        voices.prepare();
        voices.mix(block, 0, block.length / 2, null);
    }

    private static void synthMixer() {
        java.util.concurrent.atomic.AtomicIntegerArray targets =
                new java.util.concurrent.atomic.AtomicIntegerArray(RoutSynthVoices.COUNT);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(RoutSynthVoices.COUNT);
        RoutSynth synth = new RoutSynth();
        synth.setMix(0, RoutSynth.Mix.PAN, -100);
        synth.setMix(0, RoutSynth.Mix.LEVEL, 60);
        synth.setMix(1, RoutSynth.Mix.PAN, 100);
        synth.setMix(1, RoutSynth.Mix.LEVEL, 90);
        near(synth.routes[0].left, .60, .001, "path 1 fader and pan are independent");
        near(synth.routes[1].right, .90, .001, "path 2 can be set independently");
        synth.setBankLevel(50);
        near(synth.routes[0].left, .30, .001, "bank fader scales path 1");
        near(synth.routes[1].right, .45, .001, "bank fader scales path 2 with pan preserved");
        check(synth.mix[0][RoutSynth.Mix.LEVEL.ordinal()] == 60, "bank gain leaves the path faders in place");
        synth.setBankLevel(100);
        routes.set(0, synth.routes[0]);
        targets.set(0, RoutSynthVoices.target(0, 60, 100, .3f));
        RoutSynthVoices voices = new RoutSynthVoices(48000, targets, routes);
        RoutDrumSynth mix = new RoutDrumSynth(48000, null, voices);
        float[] block = new float[RoutPercussionMix.BLOCK * 2];
        for (int i = 0; i < 8; i++) mix.render(block, 0, RoutPercussionMix.BLOCK);
        check(Math.abs(block[50]) > .001 && block[51] == 0, "left panned path is dry on the left only");
        synth.setMix(0, RoutSynth.Mix.DELAY, 80);
        synth.setMix(0, RoutSynth.Mix.REVERB, 40);
        routes.set(0, synth.routes[0]);
        for (int i = 0; i < 8; i++) mix.render(block, 0, RoutPercussionMix.BLOCK);
        targets.set(0, 0);
        float tail = 0;
        for (int i = 0; i < 150; i++) {
            mix.render(block, 0, RoutPercussionMix.BLOCK);
            if (i > 70) for (float sample : block) tail = Math.max(Math.abs(sample), tail);
        }
        check(tail > .001, "synth echo and reverb continue after the note releases");
    }

    private static void mixerEq() throws Exception {
        RoutMixerEq.Settings flat = RoutMixerEq.Settings.FLAT;
        RoutMixerEq.Settings boost = flat.edit(RoutMixerEq.Band.LOW, 12);
        RoutMixerEq.Settings cut = flat.edit(RoutMixerEq.Band.LOW, -12);
        RoutMixerEq.Settings bell = flat.edit(RoutMixerEq.Band.MID, 12);
        RoutMixerEq.Settings lowerBell = bell.withMidStep(-12), upperBell = bell.withMidStep(12);
        check(RoutMixerEq.midFrequency(RoutMixerEq.MIN_MID_STEP) == 160
                && RoutMixerEq.midFrequency(RoutMixerEq.MAX_MID_STEP) == 8000, "mid frequency reaches both ends");
        for (int rate : new int[] {44_100, 48_000}) {
            RoutMixerEq.Table table = new RoutMixerEq.Table(rate);
            near(eqGain(table, rate, boost, 60), 3.92, .08, "low shelf boost");
            near(eqGain(table, rate, cut, 60), .256, .015, "low shelf cut");
            near(eqGain(table, rate, bell, 1000), 3.98, .015, "mid bell defaults to 1 kHz");
            near(eqGain(table, rate, lowerBell, 500), 3.98, .015, "the same boost can be centered at 500 Hz");
            near(eqGain(table, rate, upperBell, 2000), 3.98, .015, "the same boost can be centered at 2 kHz");
            check(eqGain(table, rate, upperBell, 500) < 1.5, "sweeping the bell leaves the former frequency");
            near(eqGain(table, rate, flat.withMidStep(12), 2000), 1, 0, "frequency alone leaves a flat strip flat");
            near(eqGain(table, rate, flat.edit(RoutMixerEq.Band.HIGH, -12), 14_000), .253, .015, "high shelf");

            RoutMixerEq.Filter filter = new RoutMixerEq.Filter(table);
            float previous = 0;
            for (int i = 0; i < rate / 4; i++) {
                float input = .1f * (float) Math.sin(2 * Math.PI * i * 60 / rate);
                if (i % 1000 == 0) filter.prepare((i / 1000 % 2 == 0) ? boost : cut);
                filter.stereo(input, 0);
                check(Float.isFinite(filter.left) && filter.right == 0, "EQ preserves stereo isolation");
                check(Math.abs(filter.left - previous) < .02f, "EQ edits ramp without an abrupt sample change");
                previous = filter.left;
            }
            filter.prepare(flat);
            for (int i = 0; i < table.transition; i++) filter.mono(.1f);
            check(!filter.active() && filter.mono(.17f) == .17f, "flat EQ fully bypasses");

            filter.reset(lowerBell);
            previous = 0;
            for (int i = 0; i < rate / 10; i++) {
                if (i % 500 == 0) filter.prepare(i / 500 % 2 == 0 ? lowerBell : upperBell);
                float input = .1f * (float) Math.sin(2 * Math.PI * i * 500 / rate);
                float output = filter.mono(input);
                check(Float.isFinite(output) && Math.abs(output - previous) < .055f,
                        "moving the mid frequency ramps the coefficients");
                previous = output;
            }
        }

        GestureEngine drums = new GestureEngine();
        drums.setPercussion(true, 0);
        RoutPercussion kit = drums.percussion;
        float[] dry = new float[8192], shaped = new float[dry.length];
        RoutDrumSynth drum = new RoutDrumSynth(48000);
        drum.strike(kit.patches[0], .62f, .55f, kit.mix[0]);
        drum.render(dry, 0, dry.length / 2);
        kit.setEq(0, boost);
        drum = new RoutDrumSynth(48000);
        drum.strike(kit.patches[0], .62f, .55f, kit.mix[0]);
        drum.render(shaped, 0, shaped.length / 2);
        check(energy(shaped, 400, 4096, 0) > 2 * energy(dry, 400, 4096, 0),
                "PERC EQ shapes audio on the edited node");
        check(kit.mix[1].route.eq == flat, "PERC EQ is local to its node");

        GestureEngine keys = new GestureEngine(1);
        keys.setSynth(true, 0);
        java.util.concurrent.atomic.AtomicIntegerArray targets = new java.util.concurrent.atomic.AtomicIntegerArray(1);
        java.util.concurrent.atomic.AtomicReferenceArray<RoutPercussion.Route> routes =
                new java.util.concurrent.atomic.AtomicReferenceArray<>(1);
        RoutSynthVoices voices = new RoutSynthVoices(48000, targets, routes);
        RoutDrumSynth mix = new RoutDrumSynth(48000, null, voices);
        routes.set(0, keys.synth.routes[0]);
        targets.set(0, RoutSynthVoices.target(0, 36, 96, .4f));
        mix.render(dry, 0, dry.length / 2);
        keys.synth.setEq(0, cut);
        routes.set(0, keys.synth.routes[0]);
        mix.render(shaped, 0, shaped.length / 2);
        check(energy(shaped, 2048, 4096, 0) < .3 * energy(dry, 2048, 4096, 0),
                "SYNTH EQ updates an already held note");
        check(keys.synth.routes[1].eq == flat, "SYNTH EQ is local to its path");

        GestureScenes.Scene[] banks = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        banks[0] = snapshot(drums);
        banks[1] = snapshot(keys);
        for (int bank = 2; bank < banks.length; bank++) banks[bank] = snapshot(new GestureEngine(bank));
        GestureScenes.Scene saved = roundTrip(GestureScenes.Scene.withBanks(banks, 1));
        check(saved.bank(0).percussion.mix[0].route.eq.gain(RoutMixerEq.Band.LOW) == 12
                && saved.bank(1).synth.routes[0].eq.gain(RoutMixerEq.Band.LOW) == -12,
                "scene recall restores EQ on both instruments");
        check(saved.bank(0).percussion.equalizers[0].midStep == 0
                && saved.bank(1).synth.equalizers[0].midStep == 0, "0.29 EQ settings retain their fixed 1 kHz center");
        check(saved.bank(0).percussion.mix[1].route.eq == flat && saved.bank(1).synth.routes[1].eq == flat,
                "untouched strips recall flat");
        check(roundTrip(snapshot(drums)).percussion.mix[0].route.eq.gain(RoutMixerEq.Band.LOW) == 12,
                "a PERC-only project saves EQ without requiring a SYNTH bank");

        kit.setEq(0, boost.withMidStep(12));
        keys.synth.setEq(1, flat.withMidStep(-12));
        banks[0] = snapshot(drums);
        banks[1] = snapshot(keys);
        GestureScenes.Scene swept = roundTrip(GestureScenes.Scene.withBanks(banks, 1));
        RoutMixerEq.Settings readPerc = swept.bank(0).percussion.mix[0].route.eq;
        RoutMixerEq.Settings readSynth = swept.bank(1).synth.routes[1].eq;
        check(readPerc.midStep == 12 && readPerc.gain(RoutMixerEq.Band.LOW) == 12
                && readSynth.midStep == -12 && !readSynth.hasGain(),
                "independent mid frequencies survive recall even with the bell at zero gain");
    }

    private static double eqGain(RoutMixerEq.Table table, int rate, RoutMixerEq.Settings settings, int hz) {
        RoutMixerEq.Filter eq = new RoutMixerEq.Filter(table);
        eq.reset(settings);
        double inputEnergy = 0, outputEnergy = 0;
        for (int i = 0; i < rate / 2; i++) {
            float input = .1f * (float) Math.sin(2 * Math.PI * hz * i / rate);
            float output = eq.mono(input);
            if (i >= rate / 4) {
                inputEnergy += input * input;
                outputEnergy += output * output;
            }
        }
        return Math.sqrt(outputEnergy / inputEnergy);
    }

    private static double overtone(RoutSynthVoices voices, float[] block) {
        double real = 0, imaginary = 0;
        for (int pass = 0; pass < 85; pass++) {
            java.util.Arrays.fill(block, 0f);
            mixDry(voices, block);
            if (pass < 60) continue;
            for (int i = 0; i < block.length / 2; i++) {
                double phase = (pass * block.length / 2 + i) * 2 * Math.PI * 880 / 48000;
                real += block[2 * i] * Math.cos(phase);
                imaginary += block[2 * i] * Math.sin(phase);
            }
        }
        return Math.hypot(real, imaginary);
    }

    private static GestureScenes.Scene snapshot(GestureEngine engine) {
        return new GestureScenes.Scene(engine.snapshot(), 40, engine.snapshotGroupMotions(),
                engine.snapshotGroupBlends(), engine.percussion, engine.synth);
    }

    private static GestureScenes.Scene roundTrip(GestureScenes.Scene original) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), original);
        return GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    private static void synthesis() {
        float[] buffer = new float[48000 * 2 * 2];
        RoutPercussion kit = new RoutPercussion();
        for (RoutDrumPatch.Engine engine : RoutDrumPatch.ENGINES) {
            if (engine.pages != null) continue;
            for (int sound = 0; sound < RoutPercussion.SOUNDS.length; sound++) {
                RoutDrumSynth synth = new RoutDrumSynth(48000);
                synth.strike(RoutDrumPatch.preset(sound, engine), .8f, .65f, kit.mix[0]);
                synth.render(buffer, 0, buffer.length / 2);
                check(buffer[0] == 0 && buffer[1] == 0, "strike onset fades up");
                float peak = 0;
                for (float sample : buffer) {
                    check(Float.isFinite(sample) && Math.abs(sample) <= 1, "bounded drum output");
                    peak = Math.max(peak, Math.abs(sample));
                }
                check(peak > .002f && buffer[buffer.length - 1] == 0,
                        "audible drum with finite decay for " + engine + " " + RoutPercussion.SOUNDS[sound].label);
            }
        }
        RoutDrumSynth synth = new RoutDrumSynth(48000);
        for (int i = 0; i < 64; i++) synth.strike(kit.patches[i % RoutPercussion.PADS], 1, 1, kit.mix[0]);
        synth.render(buffer, 0, 512);
        for (int i = 0; i < 1024; i++) check(Math.abs(buffer[i]) <= 1, "polyphonic output stays bounded");
        kit.muteMask = 1;
        kit.updateMix();
        synth.render(buffer, 512, 4096);
        for (int i = 8100; i < 8192; i++) {
            check(Math.abs(buffer[i]) < .000001, "muting the pad fades a sounding voice");
        }
    }

    private static void spaceOrientation() {
        RoutSpaceProjection camera = new RoutSpaceProjection();
        camera.orbit((float) Math.PI, -.92f);
        camera.prepare();
        RoutPercussion kit = new RoutPercussion();
        float[] first = new float[3], center = new float[3], right = new float[3], bottom = new float[3];
        camera.project(kit.x[0], kit.y[0], 0, first);
        camera.project(kit.x[1], kit.y[1], 0, center);
        camera.project(kit.x[2], kit.y[2], 0, right);
        camera.project(kit.x[3], kit.y[3], 0, bottom);
        check(first[0] < center[0] && center[0] < right[0] && first[1] < bottom[1],
                "overhead uses FIELD order after orbiting");
        camera.orbit(1.9f, 0);
        camera.prepare();
        camera.project(.2f, .8f, .4f, first);
        camera.project(.8f, .2f, .4f, bottom);
        check(first[0] < bottom[0] && first[1] < bottom[1], "overhead MIDI trajectories retain X-right and Y-up");
    }

    private static void fullEngines() {
        int rate = 48000;
        RoutPercussion kit = new RoutPercussion();
        float[] output = new float[rate * 4];
        try (RoutNativeDrums full = new RoutNativeDrums(rate, RoutDrumSynth.VOICES)) {
            RoutDrumSynth synth = new RoutDrumSynth(rate, full);
            for (RoutDrumPatch.Engine engine : RoutDrumPatch.ENGINES) {
                if (engine.pages == null || engine == RoutDrumPatch.Engine.MEMBRANE_KICK
                        || engine == RoutDrumPatch.Engine.MEDIUM) continue;
                for (int sound = 0; sound < RoutPercussion.SOUNDS.length; sound++) {
                    RoutDrumPatch patch = RoutDrumPatch.preset(sound, engine);
                    synth.strike(patch, .9f, .65f, kit.mix[0]);
                    synth.render(output, 0, 2 * rate);
                    check(energy(output, 0, rate, 0) > .001,
                            engine.label + " " + RoutPercussion.SOUNDS[sound].label + " renders");
                    check(output[output.length - 2] == 0, engine.label + " hit clears after its envelope");
                }
            }
            RoutDrumPatch ring = RoutDrumPatch.fullPreset(6, RoutDrumPatch.Engine.RESON_FULL,
                    FullResonPatch.MODE, 1, FullResonPatch.MODEL, 4, FullResonPatch.HIT, 70,
                    FullResonPatch.DENSITY, 100).editShape(2, 70);
            synth.strike(ring, 1, .65f, kit.mix[0]);
            synth.strike(ring, 1, .65f, kit.mix[0]);
            synth.strike(ring, .7f, .45f, kit.mix[1]);
            synth.render(output, 0, 2 * rate);
            check(energy(output, 0, rate, 0) > .001, "RESON density allows output across independent nodes");
        }
        TonePages table = FullTablePatch.DEFINITION;
        TonePages.Selection pages = new TonePages.Selection();
        RoutDrumPatch drum = RoutDrumPatch.preset(0, RoutDrumPatch.Engine.WT_FULL);
        pages.update(table, field -> drum.tone(field - table.first));
        check(pages.count() == 4 && pages.page(2) != 2, "WT Drum hides its Spline controls");
        RoutDrumPatch spline = drum.editTone(FullTablePatch.TYPE - table.first, 1);
        pages.update(table, field -> spline.tone(field - table.first));
        check(pages.count() == 2 && pages.name(2).equals("SPLINE"), "WT Spline reveals its own controls");
    }

    private static void membraneKick() throws Exception {
        int rate = 48000;
        RoutDrumPatch.Engine engine = RoutDrumPatch.Engine.MEMBRANE_KICK;
        RoutPercussion kit = new RoutPercussion();
        int window = rate / 3;
        float[] output = new float[2 * rate];
        int count = 0;
        try (RoutNativeDrums full = new RoutNativeDrums(rate, RoutDrumSynth.VOICES)) {
            RoutDrumSynth synth = new RoutDrumSynth(rate, full);
            for (RoutDrumPresets.Preset preset : RoutDrumPresets.FACTORY) {
                if (preset.patch.engine != engine) continue;
                count++;
                check(preset.patch.sound == RoutPercussion.Sound.KICK.ordinal(), "membrane preset is a kick");
                synth.preview(preset.patch);
                synth.render(output, 0, window);
                check(energy(output, 0, window, 0) > .01 && energy(output, 0, window, 1) > .01,
                        "stereo membrane preset is audible: " + preset.name);
            }
            check(count == 15, "all Membrane Kick factory presets are present");

            RoutDrumPatch tracking = RoutDrumPatch.preset(0, engine).editTone(MembraneKickPatch.STRIKE_MODE, 3);
            float[] crossing = new float[384], fixed = new float[384];
            full.strike(0, tracking, 1, 43, 1, -.85f, .25f);
            full.render(0, crossing, 192);
            full.strike(0, tracking.editTone(MembraneKickPatch.STRIKE_MODE, 0)
                    .editTone(MembraneKickPatch.X, -85).editTone(MembraneKickPatch.Y, 25), 1, 43, 1);
            full.render(0, fixed, 192);
            for (int i = 0; i < fixed.length; i++) near(crossing[i], fixed[i], 1e-6, "crossing maps to native XY");
            full.strike(0, tracking, 1, 43, 1, .85f, .25f);
            full.render(0, fixed, 192);
            double difference = 0;
            for (int i = 0; i < fixed.length; i++) difference += Math.abs(crossing[i] - fixed[i]);
            check(difference > .05, "opposite crossings excite different stereo pickups");

            RoutDrumPatch patch = RoutDrumPatch.preset(0, engine)
                    .editTone(MembraneKickPatch.X, 70).editTone(MembraneKickPatch.CLICK, 0);
            full.strike(0, patch, 1, 43, 1);
            full.render(0, output, 192);
            double side = 0;
            for (int i = 0; i < 384; i += 2) side += Math.abs(output[i] - output[i + 1]);
            check(side > .03, "off-center membrane excites different stereo pickups");
            full.strike(0, patch.editTone(MembraneKickPatch.WIDTH, 0), 1, 43, 1);
            full.render(0, output, 192);
            for (int i = 0; i < 384; i += 2) near(output[i], output[i + 1], 1e-6, "zero width is centered");

            float[] soft = new float[384];
            full.strike(0, patch, 1, 43, .28f);
            full.render(0, soft, 192);
            full.strike(0, patch, 1, 43, 1);
            full.render(0, output, 192);
            check(energy(output, 0, 192, 0) > 2 * energy(soft, 0, 192, 0),
                    "velocity excites the membrane modes");
            patch = patch.editTone(MembraneKickPatch.VELOCITY, 0);
            full.strike(0, patch, 1, 43, .28f);
            full.render(0, soft, 192);
            for (int i = 0; i < soft.length; i++) near(soft[i], output[i], 1e-6, "fixed force ignores velocity");

            synth = new RoutDrumSynth(rate, full);
            synth.strike(patch, .9f, .65f, kit.mix[0]);
            synth.render(output, 0, rate);
            check(energy(output, window, rate, 0) > .01, "body decay rings beyond the old kick envelope");
            double unfiltered = energy(output, 0, window, 0);
            synth = new RoutDrumSynth(rate, full);
            synth.strike(patch.editTone(MembraneKickPatch.HIGH_PASS, 100), .9f, .65f, kit.mix[0]);
            synth.render(output, 0, rate);
            double filtered = energy(output, 0, window, 0);
            check(filtered > 0.0001 && filtered < 0.5 * unfiltered, "kick high-pass reduces lows before mixing");
            synth = new RoutDrumSynth(rate, full);
            synth.strike(patch.editShape(1, 50), .9f, .65f, kit.mix[0]);
            synth.render(output, 0, rate);
            check(energy(output, window, rate, 0) == 0, "amp ADSR can shorten the natural decay");
        }

        GestureEngine bank = new GestureEngine(0);
        bank.percussion = new RoutPercussion();
        bank.percussion.enabled = true;
        RoutDrumPatch stored = RoutDrumPatch.preset(0, engine)
                .editTone(MembraneKickPatch.TUNE, 36).editTone(MembraneKickPatch.STRIKE_MODE, 3);
        bank.percussion.patches[0] = stored;
        RoutDrumPatch recalled = roundTrip(snapshot(bank)).percussion.patches[0];
        check(recalled.sameVoiceSource(stored), "scene recalls the membrane patch");
    }

    private static void medium() throws Exception {
        int rate = 48_000;
        RoutDrumPatch patch = RoutDrumPatch.preset(RoutPercussion.Sound.TOM.ordinal(), RoutDrumPatch.Engine.MEDIUM);
        RoutPercussion kit = new RoutPercussion();
        java.util.Arrays.fill(kit.patches, patch);
        for (RoutPercussion.Channel channel : kit.mix) channel.bank = 0;
        RoutPercussion.Generation source = new RoutPercussion.Generation();
        RoutPercussion.Hit hit = kit.hit(0, 0, 0, .85f, .65f, source);
        RoutPercussion.Hit second = kit.hit(1, 0, 0, .85f, .65f, source);
        RoutMixerEq.Table eq = new RoutMixerEq.Table(rate);
        RoutMedium single = new RoutMedium(rate, eq), shared = new RoutMedium(rate, eq);
        single.strike(0, patch, hit.velocity, hit.size, hit.mix, hit, 1);
        shared.strike(0, patch, hit.velocity, hit.size, hit.mix, hit, 1);
        single.prepare();
        shared.prepare();
        for (int i = 0; i < 725; i++) {
            single.tick();
            shared.tick();
            near(single.left[0], shared.left[0], 1e-6, "matching Medium junctions are deterministic");
        }
        RoutPercussion.Channel silent = new RoutPercussion.Channel();
        shared.strike(1, patch, second.velocity, second.size, silent, second, 2);
        shared.prepare();
        double bias = 0, interaction = 0;
        for (int i = 0; i < rate / 10; i++) {
            single.tick();
            shared.tick();
            bias += Math.abs(single.left[0] - single.right[0]);
            interaction += Math.abs(single.left[0] - shared.left[0]);
            check(shared.left[1] == 0 && shared.right[1] == 0, "each Medium pickup uses its node mixer");
        }
        check(bias > 1 && interaction > 1, "a second strike reaches other pickups through the same stereo body");

        float[] wave = mediumOutput(rate, eq, hit, patch.editTone(MediumPatch.MODAL, 0));
        float[] modal = mediumOutput(rate, eq, hit, patch.editTone(MediumPatch.MODAL, 100));
        float[] radiated = mediumOutput(rate, eq, hit,
                patch.editTone(MediumPatch.MODAL, 0).editTone(MediumPatch.RADIATION, 100));
        check(peak(wave) > .004f && peak(modal) > .004f && relativeDifference(wave, modal) > .4,
                "both Medium body paths ring and have distinct timbres");
        check(relativeDifference(wave, radiated) > .2, "radiation changes the Medium pickup tone");
        check(MediumMaterial.VALUES.length == 16, "Medium includes all public Modal materials");
        float[] previous = null;
        for (MediumMaterial material : MediumMaterial.VALUES) {
            float[] output = mediumOutput(rate, eq, hit,
                    patch.editTone(MediumPatch.MODAL, 100).editTone(MediumPatch.MATERIAL, material.ordinal()));
            check(peak(output) > .002f && peak(output) < 1, material.label + " rings at a bounded level");
            if (previous != null) {
                check(relativeDifference(previous, output) > .07, material.label + " has its own response");
            }
            previous = output;
        }

        RoutDrumSynth voices = new RoutDrumSynth(rate);
        RoutDrumSynth.BankPeaks meters = new RoutDrumSynth.BankPeaks(rate);
        voices.meter(meters);
        voices.strike(hit);
        float[] audio = new float[2 * RoutPercussionMix.BLOCK];
        for (int block = 0; block < 10; block++) {
            meters.begin();
            voices.render(audio, 0, RoutPercussionMix.BLOCK);
            meters.measure();
        }
        float[] peaks = meters.measure();
        check(peaks[0] > .005 && peaks[1] > .005 && peaks[2] == 0, "Medium renders on its owning bank");
        kit.kitGeneration.cancel();
        for (int block = 0; block < 4; block++) voices.render(audio, 0, RoutPercussionMix.BLOCK);
        check(peak(audio) == 0, "changing kits retires the previous Medium body");

        GestureEngine bank = new GestureEngine(0);
        bank.percussion = kit;
        kit.enabled = true;
        kit.patches[1] = patch.editTone(MediumPatch.RADIATION, 91)
                .editTone(MediumPatch.MATERIAL, MediumMaterial.SPRUCE.ordinal());
        bank.clips.startRecording(1000);
        patch.recordChanges(bank.clips, false, 1, patch.editTone(MediumPatch.MODAL, 79), 1000, -1);
        bank.clips.finishRecording(1500);
        GestureScenes.Scene scene = new GestureScenes.Scene(bank.snapshot(), 40, bank.snapshotGroupMotions(),
                bank.snapshotGroupBlends(), kit, bank.synth, bank.modulation, false, bank.clips);
        GestureScenes.Scene recalled = roundTrip(scene);
        recalled.clips.restart(1500);
        check(recalled.percussion.patches[1].tone(MediumPatch.RADIATION) == 91
                && recalled.percussion.patches[1].tone(MediumPatch.MATERIAL) == MediumMaterial.SPRUCE.ordinal()
                && recalled.clips.soundPatch(false, 1, patch, 1500).tone(MediumPatch.MODAL) == 79,
                "Medium patch and clip settings round trip with their node identity");
    }

    private static void mediumExcitation() {
        int rate = 48_000;
        RoutMixerEq.Table eq = new RoutMixerEq.Table(rate);
        RoutDrumPatch bronze = RoutDrumPatch.preset(RoutPercussion.Sound.TOM.ordinal(), RoutDrumPatch.Engine.MEDIUM)
                .editTone(MediumPatch.MATERIAL, MediumMaterial.DEEP_BRONZE.ordinal())
                .editTone(MediumPatch.TUNE, 59).editTone(MediumPatch.DECAY, 3200).editTone(MediumPatch.DAMP, 1)
                .editTone(MediumPatch.COUPLE, 95).editTone(MediumPatch.FORCE, 100).editTone(MediumPatch.HARD, 15);
        for (int blend : new int[]{0, 100}) {
            boolean modal = blend == 100;
            RoutDrumPatch patch = bronze.editTone(MediumPatch.MODAL, blend);
            RoutPercussion kit = new RoutPercussion();
            java.util.Arrays.fill(kit.patches, patch);
            RoutPercussion.Generation source = new RoutPercussion.Generation();
            RoutPercussion.Hit[] hits = new RoutPercussion.Hit[RoutPercussion.PADS];
            for (int node = 0; node < hits.length; node++) hits[node] = kit.hit(node, 0, 0, 1, 1, source);

            float[] isolated = mediumOutput(rate, eq, hits[0], patch);
            float[] softer = mediumOutput(rate, eq, hits[0], patch.editTone(MediumPatch.FORCE, 50));
            check(peak(isolated) > .02f, "an isolated Medium hit rings");
            for (int i = 0; i < isolated.length; i++) {
                near(isolated[i], 2 * softer[i], 1e-6, "an isolated Medium hit keeps its full dynamics");
            }

            RoutMedium body = new RoutMedium(rate, eq);
            int interval = rate / (modal ? 40 : 1000);
            int rounds = modal ? 64 : 400;
            int contacts = modal ? hits.length : 1;
            float peak = 0;
            for (int frame = 0; frame < interval * rounds; frame++) {
                if (frame % interval == 0) {
                    for (int contact = 0; contact < contacts; contact++) {
                        int node = (frame / interval + contact) % hits.length;
                        RoutPercussion.Hit hit = hits[node];
                        body.strike(node, patch, hit.velocity, hit.size, hit.mix, hit, node + 1);
                    }
                    body.prepare();
                }
                body.tick();
                float sum = 0;
                for (float pickup : body.left) sum += pickup;
                peak = Math.max(peak, Math.abs(sum));
            }
            check(peak > .1f && peak < (modal ? 1.6f : 1.1f),
                    "Medium keeps dense " + (modal ? "modal" : "waveguide") + " rolls in range: " + peak);

            while (body.active()) body.tick();
            RoutPercussion.Hit hit = hits[0];
            body.strike(0, patch, hit.velocity, hit.size, hit.mix, hit, 1);
            body.prepare();
            for (float sample : isolated) {
                body.tick();
                near(body.left[0], sample, 1e-6, "Medium fully recovers after the body stops ringing");
            }
        }
    }

    private static void mediumTempo() {
        int rate = 48_000;
        RoutPercussion.Clock clock = new RoutPercussion.Clock();
        clock.reset(1400, 120);
        GestureEngine bank = new GestureEngine(0, clock);
        bank.setPercussion(true, 1000);
        RoutPercussion kit = bank.percussion;
        kit.mix[0].bank = 0;
        kit.patches[0] = RoutDrumPatch.preset(RoutPercussion.Sound.TOM.ordinal(), RoutDrumPatch.Engine.MEDIUM)
                .editTone(MediumPatch.DECAY, 2200);
        float row = kit.y[0];
        GestureEngine.Lane lane = bank.begin(0, true, 1000, .03f, row, .65f);
        bank.move(lane, 1100, kit.x[0], row, .65f);
        bank.move(lane, 1200, kit.x[0], row, .65f);
        bank.move(lane, 1390, .33f, row, .65f);
        bank.end(lane, 1400, true);
        bank.setLaneGrid(lane, 1, 1400);
        List<RoutPercussion.Hit> hits = new ArrayList<>();
        for (long time = 1400; time <= 1520; time += 10) {
            bank.tick(time);
            bank.playPercussion(time, hits::add);
        }
        check(hits.size() == 1, "one path crossing was scheduled before changing tempo");
        RoutPercussion.Hit queued = hits.get(0);
        check(queued.at > 1540 && queued.valid(), "the quarter-note grid queued a future strike");

        RoutDrumSynth actual = new RoutDrumSynth(rate), reference = new RoutDrumSynth(rate);
        RoutPercussion.Hit ringing = kit.hit(0, 1460, 1460, .85f, .65f, new RoutPercussion.Generation());
        float[] audio = new float[2 * RoutPercussionMix.BLOCK], unchanged = new float[audio.length];
        actual.strike(ringing);
        reference.strike(ringing);
        for (int block = 0; block < 12; block++) {
            actual.render(audio, 0, RoutPercussionMix.BLOCK);
            reference.render(unchanged, 0, RoutPercussionMix.BLOCK);
        }
        long time = 1530;
        double phaseBeforeSlide = Double.NaN;
        double advance = 0;
        for (int bpm : new int[]{180, 96, 148, 162}) {
            bank.prepareTempoChange(time, hits::add);
            int phase = lane.phase;
            if (Double.isNaN(phaseBeforeSlide)) phaseBeforeSlide = lane.startPhase;
            near(lane.startPhase, phaseBeforeSlide + advance, .00001, "repeated tempo edits preserve fractional phase");
            advance += 3 * (double) RoutPercussion.loopSpeed(lane.speed, lane.recordedBpm,
                    lane.duration, bank.laneGrid(lane), bpm);
            clock.setTempo(bpm, time);
            bank.updateAfterTempoChange(time);
            actual.configureEffects(RoutPercussionMix.Settings.DEFAULT, bpm);
            bank.playPercussion(time + 1, hits::add);
            check(queued.valid() && ringing.kitValid(), "tempo edits keep queued strikes and the ringing kit");
            check(lane.phase == phase && hits.size() == 1, "tempo edits preserve phase and contact inside the node");
            for (int block = 0; block < 5; block++) {
                actual.render(audio, 0, RoutPercussionMix.BLOCK);
                reference.render(unchanged, 0, RoutPercussionMix.BLOCK);
                check(java.util.Arrays.equals(audio, unchanged), "a tempo edit preserves the exact Medium decay");
            }
            time += 3;
        }

        for (long later = time; later < 2010; later += 10) {
            bank.tick(later);
            bank.playPercussion(later, hits::add);
        }
        check(hits.size() > 1, "later crossings continue on the new tempo");
        double beat = clock.beat(hits.get(1).at - 24);
        near(beat, Math.rint(beat), .001, "future hits quantize to the new quarter-note grid");
        bank.pause(2010);
        check(!ringing.kitValid() && !queued.valid(), "transport pause still cancels pending hits and the kit body");
    }

    private static void linkedMediumNodes() throws Exception {
        GestureEngine bank = new GestureEngine(0);
        bank.setPercussion(true, 1000);
        RoutPercussion kit = bank.percussion;
        RoutDrumPatch medium = RoutDrumPatch.preset(4, RoutDrumPatch.Engine.MEDIUM);
        kit.patches[0] = medium;
        kit.patches[1] = medium.editTone(MediumPatch.TUNE, 87);
        kit.patches[2] = medium.editTone(MediumPatch.HARD, 94);
        RoutDrumPatch otherEngine = kit.patches[3];
        kit.levels[1] = 52;
        kit.pans[2] = 41;
        kit.updateMix();
        RoutPercussion oldKit = kit.copy();
        check(!roundTrip(snapshot(bank)).percussion.mediumLinked, "existing Medium scenes load with the link off");

        kit.mediumLinked = true;
        check(!kit.sameSettings(oldKit), "link state participates in undo comparisons");
        RoutPercussion.Hit queued = kit.hit(0, 1000, 1100, 1, .6f, new RoutPercussion.Generation());
        bank.clips.startRecording(1000);
        int decay = RoutParameterClips.sound(false, 0, medium.engine, true, MediumPatch.DECAY);
        kit.editNodeSound(0, medium.editTone(MediumPatch.DECAY, 1980), bank.clips, 1000, decay);
        bank.clips.finishRecording(1200);
        check(kit.patches[0].tone(MediumPatch.DECAY) == 1980 && kit.patches[1].tone(MediumPatch.DECAY) == 1980
                && kit.patches[2].tone(MediumPatch.DECAY) == 1980, "one edit changes all Medium nodes");
        check(kit.patches[1].tone(MediumPatch.TUNE) == 87 && kit.patches[2].tone(MediumPatch.HARD) == 94
                && kit.patches[3] == otherEngine && kit.levels[1] == 52 && kit.pans[2] == 41,
                "linked editing preserves untouched controls, other engines, and the mixer");
        check(queued.mediumPatch(1, medium).tone(MediumPatch.DECAY) == medium.tone(MediumPatch.DECAY),
                "queued hits keep the bank settings captured at their crossing");

        int tune = RoutParameterClips.sound(false, 0, medium.engine, true, MediumPatch.TUNE);
        int root = medium.tone(MediumPatch.TUNE);
        check(kit.linkedMediumValueDiffers(0, MediumPatch.TUNE, root), "reset can align a differently tuned peer");
        kit.editNodeSound(0, kit.patches[0].editTone(MediumPatch.TUNE, root), bank.clips, 1200, tune);
        check(kit.patches[1].tone(MediumPatch.TUNE) == root, "reset propagates even if the selected node already matched");
        GestureScenes.Scene scene = new GestureScenes.Scene(bank.snapshot(), 40, bank.snapshotGroupMotions(),
                bank.snapshotGroupBlends(), kit, bank.synth, bank.modulation, false, bank.clips);
        GestureScenes.Scene restored = roundTrip(scene);
        restored.clips.restart(1400);
        check(restored.percussion.mediumLinked && restored.percussion.levels[1] == 52
                && restored.clips.soundPatch(false, 1, medium, 1400).tone(MediumPatch.DECAY) == 1980
                && restored.clips.soundPatch(false, 2, medium, 1400).tone(MediumPatch.DECAY) == 1980,
                "linked edits and automation survive recall");
        kit.mediumLinked = false;
        kit.editNodeSound(0, kit.patches[0].editTone(MediumPatch.DECAY, 600), bank.clips, 1400, decay);
        check(kit.patches[0].tone(MediumPatch.DECAY) == 600 && kit.patches[1].tone(MediumPatch.DECAY) == 1980,
                "unlinking restores independent editing");
    }

    private static float[] mediumOutput(int rate, RoutMixerEq.Table eq, RoutPercussion.Hit hit, RoutDrumPatch patch) {
        RoutMedium body = new RoutMedium(rate, eq);
        body.strike(hit.pad, patch, hit.velocity, hit.size, hit.mix, hit, 1);
        body.prepare();
        float[] samples = new float[rate / 3];
        for (int i = 0; i < samples.length; i++) {
            body.tick();
            samples[i] = body.left[hit.pad];
        }
        return samples;
    }

    private static void engineClips() throws Exception {
        GestureEngine bank = new GestureEngine(0);
        bank.percussion = new RoutPercussion();
        bank.percussion.enabled = true;
        RoutDrumPatch.Engine membrane = RoutDrumPatch.Engine.MEMBRANE_KICK;
        RoutDrumPatch kick = RoutDrumPatch.preset(0, membrane).editTone(MembraneKickPatch.HIGH_PASS, 75);
        bank.percussion.patches[0] = kick;

        RoutDrumPatch.Engine fm = RoutDrumPatch.Engine.FM_FULL;
        int ratio = FullFmPatch.RATIO1 - FullFmPatch.FIRST;
        int algorithm = FullFmPatch.ALGORITHM - FullFmPatch.FIRST;
        RoutDrumPatch voice = RoutDrumPatch.preset(0, fm).editTone(ratio, 80000).editTone(algorithm, 0);
        RoutParameterClips clips = bank.clips;
        clips.setLength(1000, 1000);
        clips.startRecording(1000);
        voice.recordChanges(clips, true, 0, voice.editTone(ratio, 125000).editTone(algorithm, 1), 1000, -1);
        voice.recordChanges(clips, true, 0, voice.editTone(ratio, 275000).editTone(algorithm, 3), 1500, -1);
        kick.recordChanges(clips, false, 0, kick.editTone(MembraneKickPatch.HIGH_PASS, 50), 1000, -1);
        clips.finishRecording(1500);

        RoutDrumPatch modulated = clips.soundPatch(true, 0, voice, 1750);
        check(modulated.tone(ratio) == 200000 && modulated.tone(algorithm) == 1,
                "synth clip interpolates continuous controls and steps enumerated controls");
        check(clips.soundPatch(true, 1, voice, 1750) == voice
                && clips.soundPatch(false, 0, voice, 1750) == voice, "sound clips stay scoped by engine and node type");
        check(clips.soundPatch(false, 0, kick, 1750).tone(MembraneKickPatch.HIGH_PASS) == 50,
                "percussion clip overrides the kick patch at strike time");

        GestureScenes.Scene scene = new GestureScenes.Scene(bank.snapshot(), 40, bank.snapshotGroupMotions(),
                bank.snapshotGroupBlends(), bank.percussion, bank.synth, bank.modulation, false, clips);
        GestureScenes.Scene recalled = roundTrip(scene);
        recalled.clips.restart(1500);
        check(recalled.percussion.patches[0].tone(MembraneKickPatch.HIGH_PASS) == 75
                && recalled.clips.soundPatch(true, 0, voice, 2000).tone(ratio) == 275000,
                "scene round-trip retains the kick filter and the full range of recorded engine values");
    }

    private static void previewVoice() {
        RoutDrumSynth playing = new RoutDrumSynth(48_000);
        RoutDrumSynth reference = new RoutDrumSynth(48_000);
        RoutPercussion kit = new RoutPercussion();
        float[] output = new float[4096], expected = new float[4096];
        for (int i = 0; i < 32; i++) {
            RoutDrumPatch patch = kit.patches[i % kit.patches.length];
            playing.strike(patch, .8f, .55f, kit.mix[0]);
            reference.strike(patch, .8f, .55f, kit.mix[0]);
        }
        playing.preview(kit.patches[1]);
        playing.render(output, 0, 512);
        reference.render(expected, 0, 512);
        boolean audible = false;
        for (int i = 0; i < 1024; i++) audible |= Math.abs(output[i] - expected[i]) > .001f;
        check(audible, "the separate preview voice is audible during playback");

        playing.preview(null);
        playing.strike(kit.patches[0], .8f, .55f, kit.mix[0]);
        reference.strike(kit.patches[0], .8f, .55f, kit.mix[0]);
        playing.render(output, 512, 2048);
        reference.render(expected, 512, 2048);
        for (int i = 2 * (512 + 192); i < output.length; i++) {
            check(output[i] == expected[i], "preview fades out without changing sequence voices");
        }
    }

    private static void adsr() {
        RoutDrumPatch patch = RoutDrumPatch.preset(0, RoutDrumPatch.Engine.WT)
                .editShape(0, 20).editShape(1, 40).editShape(2, 65).editShape(3, 100)
                .editShape(RoutDrumPatch.GATE, 210).editShape(RoutDrumPatch.CUTOFF, 300)
                .editShape(RoutDrumPatch.FILTER, 35).editShape(RoutDrumPatch.FILTER + 1, 45)
                .editShape(RoutDrumPatch.FILTER + 2, 38).editShape(RoutDrumPatch.FILTER + 3, 80)
                .editShape(RoutDrumPatch.PEAK, 7200).editShape(RoutDrumPatch.RESONANCE, 100);
        near(patch.amp.level(10), .5, .001, "amplitude attack");
        near(patch.amp.level(130), .65, .001, "amplitude sustains before the gate ends");
        near(patch.amp.level(260), .325, .001, "release falls from the level at gate end");
        near(patch.sweptCutoff(35), 7200, .01, "filter reaches the requested peak");
        near(patch.sweptCutoff(300), 300, .01, "filter returns to base cutoff");
        RoutDrumPatch negative = patch.editShape(RoutDrumPatch.PEAK, 0).editShape(RoutDrumPatch.AMOUNT, -30);
        check(negative.sweptCutoff(35) < 300, "negative envelope amount closes the filter");

        int rate = 48_000;
        RoutPercussion kit = new RoutPercussion();
        RoutDrumSynth synth = new RoutDrumSynth(rate);
        float[] output = new float[rate * 2];
        synth.strike(patch, .9f, .55f, kit.mix[0]);
        synth.render(output, 0, rate);
        check(energy(output, 4800, 9000, 0) > .001, "sustain is rendered");
        check(energy(output, 11_000, 13_000, 0) > .001, "release is rendered after gate end");
        check(energy(output, 15_000, rate, 0) == 0, "voice retires at release end");

        RoutDrumPatch early = patch.editShape(RoutDrumPatch.GATE, 10);
        near(early.amp.level(10), .5, .001, "gate during attack starts release at the current level");
        near(early.amp.level(60), .25, .001, "short gate avoids an amplitude jump");
    }

    private static RoutDrumPatch withLegacyDecay(int sound, int decay) {
        RoutDrumPatch patch = RoutDrumPatch.preset(sound);
        int[] tone = new int[patch.engine.parameters.length];
        for (int i = 0; i < tone.length; i++) tone[i] = patch.tone(i);
        return new RoutDrumPatch(sound, patch.engine, patch.tune, patch.attack, decay, patch.cutoff, tone);
    }

    private static void attackCurves() throws Exception {
        RoutDrumPatch base = RoutDrumPatch.preset(0).editShape(0, 100)
                .editShape(RoutDrumPatch.GATE, 600).editShape(RoutDrumPatch.FILTER, 100)
                .editShape(RoutDrumPatch.CUTOFF, 200).editShape(RoutDrumPatch.PEAK, 3200);
        RoutDrumPatch shaped = base.editShape(RoutDrumPatch.AMP_ATTACK_CURVE, -100)
                .editShape(RoutDrumPatch.FILTER_ATTACK_CURVE, 100);
        near(base.amp.held(50), .5, .000001, "zero curve keeps the old linear envelope");
        near(shaped.amp.held(50), .25, .000001, "slow attack starts gently");
        near(shaped.filter.held(50), .75, .000001, "fast attack gets to peak sooner");
        near(shaped.amp.held(0), 0, .000001, "curved amp attack starts at zero");
        near(shaped.amp.held(100), 1, .000001, "curved attack keeps the selected attack time");
        near(shaped.sweptCutoff(50), 1600, .003, "filter cutoff uses the curved envelope");
        check(!base.amp.sameHeldShape(shaped.amp) && !base.filter.sameHeldShape(shaped.filter),
                "changing the curve retargets a held note");

        GestureEngine percussion = new GestureEngine();
        percussion.setPercussion(true, 0);
        percussion.percussion.patches[1] = shaped;
        RoutDrumPatch drum = roundTrip(snapshot(percussion)).percussion.patches[1];
        check(drum.shape(RoutDrumPatch.AMP_ATTACK_CURVE) == -100
                && drum.shape(RoutDrumPatch.FILTER_ATTACK_CURVE) == 100, "PERC scenes save both curves");

        GestureEngine synth = new GestureEngine();
        synth.setSynth(true, 0);
        RoutDrumPatch pad = RoutSynthPresets.DEFAULT.editShape(RoutDrumPatch.AMP_ATTACK_CURVE, 27)
                .editShape(RoutDrumPatch.FILTER_ATTACK_CURVE, -65);
        synth.synth.patches[3] = pad;
        RoutDrumPatch saved = roundTrip(snapshot(synth)).synth.patches[3];
        check(saved.shape(RoutDrumPatch.AMP_ATTACK_CURVE) == 27
                && saved.shape(RoutDrumPatch.FILTER_ATTACK_CURVE) == -65, "SYNTH scenes save both curves");

        List<RoutDrumPresets.Preset> presets = java.util.Arrays.asList(
                new RoutDrumPresets.Preset("Linear", base), new RoutDrumPresets.Preset("Curved", shaped));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        RoutDrumPresets.write(new DataOutputStream(bytes), presets);
        List<RoutDrumPresets.Preset> restored = RoutDrumPresets.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray())));
        check(!restored.get(0).patch.hasAttackCurves()
                && restored.get(1).patch.shape(RoutDrumPatch.AMP_ATTACK_CURVE) == -100
                && restored.get(1).patch.shape(RoutDrumPatch.FILTER_ATTACK_CURVE) == 100,
                "a preset library saves the curves independently for each sound");

        bytes.reset();
        RoutDrumPresets.write(new DataOutputStream(bytes), java.util.Collections.singletonList(presets.get(0)));
        DataInputStream legacy = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        check(legacy.readInt() == 0x52445033, "linear presets keep the existing file format");
        RoutDrumPatch old = RoutDrumPresets.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))).get(0).patch;
        near(old.amp.held(50), .5, .000001, "pre-curve presets open with linear attack");
    }

    private static void writeLegacyPatch(DataOutputStream out, RoutDrumPatch patch) throws Exception {
        out.writeByte(patch.sound);
        out.writeByte(patch.engine.ordinal());
        out.writeShort(patch.tune);
        out.writeShort(patch.attack);
        out.writeShort(patch.decay);
        out.writeShort(patch.cutoff);
        for (int i = 0; i < patch.engine.parameters.length; i++) out.writeShort(patch.tone(i));
    }

    private static void presets() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        RoutDrumPresets.write(new DataOutputStream(bytes), RoutDrumPresets.FACTORY);
        List<RoutDrumPresets.Preset> restored = RoutDrumPresets.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray())));
        check(restored.size() > RoutDrumPatch.ENGINES.length * RoutPercussion.SOUNDS.length,
                "catalog includes variations on the engine defaults");
        for (int i = 0; i < restored.size(); i++) {
            RoutDrumPresets.Preset before = RoutDrumPresets.FACTORY.get(i), after = restored.get(i);
            check(before.name.equals(after.name) && before.patch.engine == after.patch.engine
                    && before.patch.sound == after.patch.sound, "preset identity survives saving");
            for (int field = 0; field < before.patch.engine.parameters.length; field++) {
                check(before.patch.tone(field) == after.patch.tone(field),
                        "preset tone survives saving " + before.name + " " + before.patch.engine.label);
            }
            for (int field = 0; field < RoutDrumPatch.SHAPE.length; field++) {
                check(before.patch.shape(field) == after.patch.shape(field), "preset envelope survives saving");
            }
        }

        RoutDrumPatch patch = withLegacyDecay(2, 87).editTone(3, 125);
        bytes.reset();
        DataOutputStream legacy = new DataOutputStream(bytes);
        legacy.writeInt(0x52445031);
        legacy.writeInt(1);
        legacy.writeUTF("Old hat");
        writeLegacyPatch(legacy, patch);
        RoutDrumPatch old = RoutDrumPresets.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))).get(0).patch;
        check(!old.ampAdsr && old.filterDepth == 0 && old.decay == 87 && old.tone(3) == 125,
                "original presets preserve their amplitude, cutoff and tone");

        bytes.reset();
        RoutDrumPatch edited = patch.editShape(3, 122).editShape(RoutDrumPatch.AMOUNT, -35);
        RoutDrumPresets.write(new DataOutputStream(bytes), java.util.Collections.singletonList(
                new RoutDrumPresets.Preset("Edited", edited)));
        RoutDrumPatch saved = RoutDrumPresets.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))).get(0).patch;
        check(saved.ampAdsr && saved.amp.release == 122 && saved.shape(RoutDrumPatch.AMOUNT) == -35,
                "custom envelopes round-trip in user presets");
    }

    private static void effects() {
        RoutPercussion kit = new RoutPercussion();
        int rate = 48_000;
        float[] dry = new float[rate * 2], wet = new float[dry.length];
        RoutDrumPatch patch = withLegacyDecay(0, 35);
        RoutDrumSynth drySynth = new RoutDrumSynth(rate);
        drySynth.strike(patch, .9f, .6f, kit.mix[0]);
        drySynth.render(dry, 0, rate);
        RoutDrumSynth wetSynth = new RoutDrumSynth(rate);
        wetSynth.configureEffects(RoutPercussionMix.Settings.DEFAULT.edit(RoutPercussionMix.Bus.DRUM, 1, 100), 97);
        wetSynth.strike(patch, .9f, .6f, kit.mix[0]);
        wetSynth.render(wet, 0, rate);
        check(java.util.Arrays.equals(dry, wet), "effect settings are transparent with zero sends");

        for (RoutPercussionMix.Bus bus : new RoutPercussionMix.Bus[] {
                RoutPercussionMix.Bus.DRUM, RoutPercussionMix.Bus.DELAY, RoutPercussionMix.Bus.REVERB}) {
            int index = bus.ordinal();
            kit.sends[0][index] = 100;
            kit.updateMix();
            wetSynth = new RoutDrumSynth(rate);
            wetSynth.strike(patch, .9f, .6f, kit.mix[0]);
            wetSynth.render(wet, 0, rate);
            check(!java.util.Arrays.equals(dry, wet), "send adds a " + bus.label + " return");
            if (bus != RoutPercussionMix.Bus.DRUM) {
                check(energy(wet, 16_000, 24_000, 0) > 1e-6, bus.label + " continues after voice decay");
            }
            kit.sends[0][index] = 0;
        }

        // Left is the target and right is the key so the linked detector is distinguishable in the mix.
        kit.pans[0] = -100;
        kit.pans[1] = 100;
        kit.updateMix();
        RoutDrumPatch key = withLegacyDecay(1, 110);
        RoutDrumPatch heldTarget = withLegacyDecay(0, 1800);
        drySynth = new RoutDrumSynth(rate);
        drySynth.strike(heldTarget, 1, .6f, kit.mix[0]);
        drySynth.strike(key, 1, .55f, kit.mix[1]);
        drySynth.render(dry, 0, rate);
        kit.sends[1][RoutPercussionMix.DUCK] = 100;
        kit.updateMix();
        wetSynth = new RoutDrumSynth(rate);
        wetSynth.configureEffects(RoutPercussionMix.Settings.DEFAULT
                .edit(RoutPercussionMix.Bus.DUCK, 0, 90).edit(RoutPercussionMix.Bus.DUCK, 1, -42), 120);
        wetSynth.strike(heldTarget, 1, .6f, kit.mix[0]);
        wetSynth.strike(key, 1, .55f, kit.mix[1]);
        wetSynth.render(wet, 0, rate);
        check(energy(wet, 480, 1440, 0) < .7 * energy(dry, 480, 1440, 0), "key ducks the target dry level");
        near(energy(wet, 0, 8000, 1), energy(dry, 0, 8000, 1), 1e-6, "key stays in the foreground");
        check(energy(wet, 42_000, 48_000, 0) > .98 * energy(dry, 42_000, 48_000, 0), "target recovers");
    }

    private static double energy(float[] stereo, int start, int end, int side) {
        double sum = 0;
        for (int i = start; i < end; i++) {
            float sample = stereo[2 * i + side];
            check(Float.isFinite(sample) && Math.abs(sample) <= 1, "effect output is finite and bounded");
            sum += sample * sample;
        }
        return sum;
    }

    private static void percussionBeforeSends() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x524f5554);
        out.writeInt(14);
        out.writeByte(1);
        out.writeByte(0);
        out.writeShort(134);
        out.writeByte(76);
        out.writeInt(40);
        for (int i = 0; i < GestureEngine.LANES; i++) out.writeBoolean(false);
        for (int i = 0; i < GestureEngine.GROUPS; i++) out.writeBoolean(false);
        for (int i = 0; i < GestureEngine.GROUPS; i++) {
            out.writeByte(-1);
            out.writeByte(-1);
            out.writeFloat(0);
        }
        out.writeBoolean(true);
        out.writeBoolean(true);
        out.writeByte(84);
        out.writeByte(0);
        out.writeByte(0);
        for (int i = 0; i < RoutPercussion.PADS; i++) out.writeByte(i % RoutPercussion.GRIDS.length);
        for (int i = 0; i < RoutPercussion.PADS; i++) {
            out.writeFloat(.15f * i);
            out.writeFloat(.5f);
            out.writeByte(73);
            out.writeByte(-29);
            RoutDrumPatch oldPatch = RoutDrumPatch.preset(i, RoutDrumPatch.Engine.WT).editTone(2, -40);
            writeLegacyPatch(out, oldPatch);
            out.writeBoolean(false);
        }
        GestureScenes.Scene saved = GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(saved.bpm == 134 && saved.master == 76 && saved.percussion.bankLevel == 84
                && saved.percussion.patches[3].tone(2) == -40 && saved.percussion.grids[3] == 3
                && saved.percussion.pans[3] == -29 && saved.percussion.levels[3] == 73,
                "v14 retains timing, patch and mix data");
        check(saved.effects == RoutPercussionMix.Settings.DEFAULT && !saved.percussion.mix[3].route.hasSends(),
                "v14 scenes load without activating sends");
    }

    private static void legacyPercussion() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x524f5554);
        out.writeInt(13);
        out.writeByte(1);
        out.writeByte(0);
        out.writeInt(40);
        for (int i = 0; i < GestureEngine.LANES; i++) out.writeBoolean(false);
        for (int i = 0; i < GestureEngine.GROUPS; i++) out.writeBoolean(false);
        for (int i = 0; i < GestureEngine.GROUPS; i++) {
            out.writeByte(-1); out.writeByte(-1); out.writeFloat(0);
        }
        out.writeBoolean(true);
        out.writeBoolean(true);
        out.writeShort(147);
        out.writeByte(2);
        for (int i = 0; i < RoutPercussion.PADS; i++) {
            out.writeFloat(.15f * i); out.writeFloat(.5f); out.writeByte(i);
        }
        GestureScenes.Scene migrated = GestureScenes.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray())));
        check(migrated.bpm == 147 && migrated.percussion.grids[0] == 2
                && migrated.percussion.grids[5] == 2 && migrated.percussion.patches[5].sound == 5,
                "v13 PERC scene migrates BPM and spreads the old grid to each path");
    }

    private static void legacyEffectSettingsAndNodeMotion() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x524f5554);
        out.writeInt(15);
        out.writeByte(1);
        out.writeByte(0);
        out.writeShort(134);
        out.writeByte(76);
        int[] oldEffects = {65, 83, 25, 50, 55, -30, 4, 25, 150, 40, 4, 42, 58, 70, 45, 1350, 55, 80};
        for (int value : oldEffects) out.writeShort(value);
        out.writeInt(40);
        for (int i = 0; i < GestureEngine.LANES; i++) out.writeBoolean(false);
        for (int i = 0; i < GestureEngine.GROUPS; i++) out.writeBoolean(false);
        for (int i = 0; i < GestureEngine.GROUPS; i++) {
            out.writeByte(-1); out.writeByte(-1); out.writeFloat(0);
        }
        out.writeBoolean(true);
        out.writeBoolean(true);
        out.writeByte(84);
        out.writeByte(0);
        out.writeByte(0);
        for (int i = 0; i < RoutPercussion.PADS; i++) out.writeByte(0);
        for (int i = 0; i < RoutPercussion.PADS; i++) {
            out.writeFloat(.15f * i); out.writeFloat(.5f);
            out.writeByte(73); out.writeByte(-29);
            writeLegacyPatch(out, RoutDrumPatch.preset(i));
            out.writeByte(91); out.writeByte(0); out.writeByte(0); out.writeByte(0);
            out.writeBoolean(i == 0);
            if (i == 0) {
                out.writeBoolean(true); out.writeFloat(1); out.writeByte(0);
                out.writeInt(200); out.writeInt(2);
                out.writeInt(0); out.writeFloat(.1f); out.writeFloat(.2f);
                out.writeInt(200); out.writeFloat(.2f); out.writeFloat(.3f);
            }
        }
        GestureScenes.Scene old = GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(old.percussion.x[0] == 0 && old.percussion.y[0] == .5f
                && old.percussion.patches[5].sound == 5 && old.percussion.sends[0][0] == 91,
                "legacy node motion is consumed without moving the stored nodes or misaligning following patches");
        check(old.effects.value(RoutPercussionMix.Bus.DRUM, 1) == 83
                && old.effects.value(RoutPercussionMix.Bus.DELAY, 1) == 4
                && old.effects.value(RoutPercussionMix.Bus.DRUM, 4) == 0,
                "v15 effects retain existing fields and gain defaults for the new controls");
    }

    private static void expandedEffects() {
        float[][] signals = new float[3][2400];
        for (int circuit = 0; circuit < signals.length; circuit++) {
            RoutDrumBus bus = new RoutDrumBus(48_000);
            bus.configure(circuit, 100, 30, -22, 40, 60, 75);
            for (int frame = 0; frame < 4800; frame++) {
                float input = .21f * (float) Math.sin(frame * .071);
                bus.process(input, -.38f * input);
                if (frame >= 2400) signals[circuit][frame - 2400] = bus.left;
            }
        }
        for (int circuit = 1; circuit < signals.length; circuit++) {
            double difference = 0;
            for (int i = 0; i < signals[circuit].length; i++) {
                difference += Math.abs(signals[circuit][i] - signals[circuit - 1][i]);
            }
            check(difference > 5, "soft, clip and fold produce distinct signals");
        }
        RoutReverb room = new RoutReverb(48_000);
        RoutReverb plate = new RoutReverb(48_000);
        room.configure(1, 900, 80, 65, 95);
        plate.configure(0, 900, 80, 65, 95);
        double roomEnergy = 0, plateEnergy = 0, difference = 0;
        for (int frame = 0; frame < 16_000; frame++) {
            float impulse = frame == 0 ? .6f : 0;
            room.process(impulse, 0);
            plate.process(impulse, 0);
            if (frame < 3840) check(room.left == 0 && plate.left == 0, "reverb respects pre-delay");
            roomEnergy += room.left * room.left;
            plateEnergy += plate.left * plate.left;
            difference += Math.abs(room.left - plate.left);
        }
        check(roomEnergy > 0 && plateEnergy > 0 && difference > .01, "both reverb networks are audible and distinct");
    }

    private static void waveRecording() throws Exception {
        File folder = Files.createTempDirectory("rout-wav-test").toFile();
        File target = new File(folder, "take.wav");
        File[] result = new File[1];
        Exception[] error = new Exception[1];
        CountDownLatch done = new CountDownLatch(1);
        try {
            RoutWaveCapture take = new RoutWaveCapture(target, 4, (file, failure) -> {
                result[0] = file;
                error[0] = failure;
                done.countDown();
            });
            take.offer(new short[] {1234, -4321, 32767, -32768}, 4, 48000);
            take.offer(new short[] {76, -81, 0, 0}, 2, 48000);
            take.stop();
            check(done.await(3, TimeUnit.SECONDS) && error[0] == null && target.equals(result[0]),
                    "WAV capture drains the queue and commits the file");
            byte[] data = Files.readAllBytes(target.toPath());
            ByteBuffer pcm = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            check(data.length == 56 && pcm.getInt(4) == 48 && pcm.getShort(22) == 2
                    && pcm.getInt(24) == 48000 && pcm.getShort(34) == 16 && pcm.getInt(40) == 12,
                    "WAV size, channels, native sample rate, and format are correct");
            check(pcm.getShort(44) == 1234 && pcm.getShort(46) == -4321
                    && pcm.getShort(52) == 76 && pcm.getShort(54) == -81, "WAV preserves interleaved PCM order");
        } finally {
            Files.deleteIfExists(target.toPath());
            Files.deleteIfExists(folder.toPath());
        }
    }

    private static void chains() throws Exception {
        List<RoutSceneChain.Step> steps = new ArrayList<>();
        steps.add(new RoutSceneChain.Step("intro", "Intro", 4));
        steps.add(new RoutSceneChain.Step("fill", "Fill", 2));
        RoutSceneChain chain = new RoutSceneChain(steps, true);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        chain.write(new DataOutputStream(bytes));
        RoutSceneChain restored = RoutSceneChain.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(restored.steps.get(1).beats() == 2 && restored.loop, "stored chain retains its beat lengths and loop flag");
        RoutSceneChain.Cursor cursor = new RoutSceneChain.Cursor(restored, 2);
        check(cursor.advance(2) && cursor.step == 0 && !cursor.advance(5.99), "chain holds its first step for four beats");
        check(cursor.advance(6) && cursor.step == 1 && cursor.stepBeat == 6, "chain switches at the beat boundary");
        check(cursor.advance(8) && cursor.step == 0 && cursor.stepBeat == 8, "chain loops on tempo");
        RoutSceneChain.Cursor once = new RoutSceneChain.Cursor(new RoutSceneChain(steps, false), 0);
        check(!once.advance(6) && once.finished, "one-shot chain stops at the end");
        check(restored.remap(java.util.Collections.singletonMap("intro", "imported-intro")).steps.get(0)
                .scene.equals("imported-intro"), "project import reconnects chain references");

        steps.add(1, RoutSceneChain.Step.rest());
        chain = new RoutSceneChain(steps, true);
        bytes.reset();
        chain.write(new DataOutputStream(bytes));
        RoutSceneChain withRest = RoutSceneChain.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(withRest.steps.get(1).isRest() && withRest.steps.get(1).beats() == 1
                && withRest.remap(java.util.Collections.emptyMap()).steps.get(1).isRest(),
                "rests round-trip and survive project scene remapping");
        cursor = new RoutSceneChain.Cursor(withRest, 0);
        check(cursor.advance(0), "start the first scene");
        cursor.pause(3.5);
        check(!cursor.advance(17) && cursor.step == 0 && cursor.quartersIntoStep(17) == 14,
                "pausing holds the scene and beat position");
        cursor.resume(17);
        check(!cursor.advance(17) && !cursor.advance(17.49), "resume continues the same scene without recalling it");
        check(cursor.advance(17.5) && withRest.steps.get(cursor.step).isRest(), "rest begins at the shifted boundary");
        check(cursor.advance(18.5) && cursor.step == 2, "next scene begins after one full rest beat");
        check(cursor.advance(20.5) && cursor.step == 0, "loop returns to the first scene");
        cursor.setLoop(false, 21);
        check(!cursor.advance(21) && !cursor.finished, "disabling loop lets the current pass continue");
        check(!cursor.advance(27.5) && cursor.finished, "disabling loop stops at the current pass end");

        steps.set(0, new RoutSceneChain.Step("intro", "Intro", .75));
        steps.set(1, RoutSceneChain.Step.rest().withQuarters(2));
        steps.set(2, new RoutSceneChain.Step("fill", "Fill", .25));
        chain = new RoutSceneChain(steps, true);
        bytes.reset();
        chain.write(new DataOutputStream(bytes));
        RoutSceneChain fractional = RoutSceneChain.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(fractional.steps.get(0).quarters == 3 && fractional.steps.get(1).quarters == 2
                && fractional.steps.get(2).quarters == 1, "fractional scene and rest lengths survive serialization");
        cursor = new RoutSceneChain.Cursor(fractional, 4);
        check(cursor.advance(4) && cursor.step == 0 && !cursor.advance(4.74), "three-quarter-beat scene");
        check(cursor.advance(4.75) && cursor.step == 1 && !cursor.advance(5.24), "half-beat rest");
        check(cursor.advance(5.25) && cursor.step == 2, "quarter-beat fill enters at its boundary");
        check(cursor.advance(5.5) && cursor.step == 0, "fractional chain loops on the exact boundary");
        check(cursor.advance(6.25) && cursor.step == 1, "enter the second pass rest");
        cursor.rewind(6.4);
        check(cursor.advance(6.4) && cursor.step == 0 && cursor.stepBeat == 6.4 && cursor.looping(),
                "rewind returns immediately to the first step while preserving Loop");
        check(RoutSceneChain.parseQuarters(".25") == 1 && RoutSceneChain.parseQuarters("127.75") == 511
                && RoutSceneChain.parseQuarters("0.49") == 0 && RoutSceneChain.parseQuarters("") == 0,
                "beat entry accepts exact quarter beats only");
    }

    private static void chainPhrases() throws Exception {
        RoutPercussion.Clock clock = new RoutPercussion.Clock();
        clock.reset(0, 120);
        GestureEngine bank = new GestureEngine(0, clock);
        bank.setPercussion(true, 0);
        GestureEngine.Lane three = bank.begin(1, true, 1000, .2f, .3f, .5f);
        bank.move(three, 1500, .7f, .6f, .5f);
        bank.end(three, 2500, true);
        GestureEngine.Lane four = bank.begin(2, true, 2600, .25f, .35f, .5f);
        bank.move(four, 3200, .4f, .7f, .5f);
        bank.end(four, 4600, true);
        GestureScenes.Scene scene = snapshot(bank);
        near(scene.phrase.resolve(scene, 120), 4, .0001, "Auto picks the longest playing path");
        RoutSceneChain.Phrase reference = RoutSceneChain.Phrase.reference(0, 0);
        near(reference.resolve(scene, 150), 3, .0001, "reference path follows musical tempo");
        bank.setTransport(three, 2, GestureEngine.Direction.PING_PONG, true, 4600);
        near(reference.resolve(snapshot(bank), 120), 3, .0001, "phrase accounts for rate and both ping-pong legs");

        GestureScenes.Scene remembered = roundTrip(scene.withPhrase(RoutSceneChain.Phrase.fixed(48)));
        near(remembered.phrase.resolve(remembered, 120), 12, 1e-6, "scene phrase persists");
        GestureScenes.Scene referenced = roundTrip(scene.withPhrase(reference));
        near(referenced.phrase.resolve(referenced, 120), 3, .0001, "scene reference persists");
        RoutSceneChain.Step phrase = new RoutSceneChain.Step("opening", "Opening", 8).withRepeats(2);
        RoutSceneChain source = new RoutSceneChain(java.util.Arrays.asList(phrase, RoutSceneChain.Step.rest()), false);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        source.write(new DataOutputStream(bytes));
        RoutSceneChain chain = RoutSceneChain.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(chain.steps.get(0).repeats == 2 && chain.steps.get(0).beats() == 8 && chain.steps.get(1).isRest(),
                "chain keeps repeat counts and its alternate beat duration");
        RoutSceneChain remapped = chain.remap(java.util.Collections.singletonMap("opening", "copied"));
        check(remapped.steps.get(0).repeats == 2 && remapped.steps.get(0).scene.equals("copied"),
                "chain project restore preserves phrase steps");
        double[] lengths = RoutSceneChain.resolvePhrases(chain, java.util.Arrays.asList(remembered, null), 120);
        RoutSceneChain.Cursor cursor = new RoutSceneChain.Cursor(chain, 10, lengths);
        check(cursor.advance(10) && cursor.stepChanged && cursor.repeat == 0, "first phrase loads the scene");
        check(!cursor.advance(21.99), "hold the scene until the full phrase");
        check(cursor.advance(22) && !cursor.stepChanged && cursor.repeat == 1 && cursor.phraseBeat == 22,
                "second phrase rewinds without loading another scene");
        check(cursor.advance(34) && cursor.stepChanged && cursor.step == 1, "advance after both phrases");
        check(!cursor.advance(35) && cursor.finished, "rest keeps its beat timing");
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        check(Math.abs(actual - expected) <= tolerance, message + " (got " + actual + ", expected " + expected + ")");
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
