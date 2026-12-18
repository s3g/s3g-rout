package com.s3g.midixy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;

final class RoutSamplerTest {
    public static void main(String[] args) throws IOException {
        File folder = Files.createTempDirectory("rout-slicer-test").toFile();
        try {
            test(folder);
        } finally {
            remove(folder);
        }
        System.out.println("Sample engines passed: Oneshot, slice grids, brushes, audio, clip routing and portable scene assets");
    }

    private static void testSoundDestinations(RoutSliceSample sample) {
        GestureEngine from = new GestureEngine(0);
        from.setPercussion(true, 0);
        RoutSampler sampler = from.percussion.sampler;
        sampler.enabled = true;
        sampler.load(RoutSampler.BANK_SOURCE, sample, "Break.wav");
        RoutSampler.Source marked = sampler.shared.withMarkers(RoutSampler.markersAt(new int[]{0, 1234, 5678}));
        sampler.setSource(RoutSampler.BANK_SOURCE, marked);
        sampler.setEngine(0, RoutSampler.Engine.SLICER);
        sampler.set(0, RoutSampler.Control.SLICE, 3);
        sampler.set(0, RoutSampler.Control.START, 235);
        sampler.set(0, RoutSampler.Control.HITS, 4);
        RoutClipboard.Sound sound = new RoutClipboard.Sound("A:N1", from, 0);
        require(!sound.changes(from, 0), "copy to the original node is a no-op");
        sound.paste(from, 2);
        require(!sampler.hasNodeSource(2) && sampler.source(2) == marked && !sound.changes(from, 2),
                "same-bank copy keeps following the bank WAV and edited markers");

        GestureEngine other = new GestureEngine(1);
        other.setPercussion(true, 0);
        require(!sound.canPaste(other), "sample sounds cannot replace percussion patches");
        RoutSampler dest = other.percussion.sampler;
        dest.enabled = true;
        dest.load(RoutSampler.BANK_SOURCE, sample, "Other.wav");
        RoutClipboard.Sound varied = sound.variation(new java.util.Random(9), 8);
        varied.paste(other, 5);
        require(dest.hasNodeSource(5) && dest.source(5) == marked && dest.source(4) == dest.shared
                && !varied.changes(other, 5), "cross-bank copy carries the exact source and marker map on one node");
        require(dest.engine(5) == RoutSampler.Engine.SLICER && dest.get(5, RoutSampler.Control.SLICE) == 3
                && dest.get(5, RoutSampler.Control.START) == 235 && dest.get(5, RoutSampler.Control.HITS) == 4,
                "sample variation retains the chosen slice, timing and brush");
        require(!java.util.Arrays.equals(varied.brush, sound.brush) && !sound.changes(from, 0),
                "sample variation starts from an immutable copy");
    }

    private static void test(File folder) throws IOException {
        RoutSliceSample.Store store = new RoutSliceSample.Store(new File(folder, "samples"));
        RoutSliceSample sample = store.load(new ByteArrayInputStream(wav()));
        testContours(store, sample);
        testSoundDestinations(sample);
        testWeightedBrush(store, sample);
        testSamplePlayback(store, sample);
        testTempoContinuity(sample);
        testRecordingTransport();
        require(sample.frames() == 9600 && sample.starts.length == 3 && sample.starts[1] == 3200,
                "markers after the audio scan in frame coordinates");
        require(sample.pcm[0] != sample.pcm[1], "stereo decode");

        RoutPercussion kit = new RoutPercussion();
        kit.enabled = kit.sampler.enabled = true;
        kit.sampler.load(RoutSampler.BANK_SOURCE, sample, "Break.wav");
        require(kit.sampler.engine(0) == RoutSampler.Engine.ONESHOT, "new sample nodes use Oneshot");
        kit.sampler.setEngine(0, RoutSampler.Engine.SLICER);
        kit.sampler.set(0, RoutSampler.Control.MODE, RoutSampler.Mode.REVERSE.ordinal());
        kit.sampler.set(0, RoutSampler.Control.HITS, 3);
        kit.sampler.set(0, RoutSampler.Control.SPACING, 25);
        kit.sampler.set(0, RoutSampler.Control.STUTTER, 30);
        RoutParameterClips clips = new RoutParameterClips();
        int slice = RoutParameterClips.brush(0, RoutSampler.Control.SLICE);
        int pan = RoutParameterClips.mix(false, 0, RoutParameterClips.PAN);
        clips.select(2, 1000);
        clips.setLength(1000, 1000);
        clips.startRecording(1000);
        clips.record(slice, 1100, 1, 2);
        clips.record(pan, 1000, 0, -100);
        clips.record(pan, 1500, -100, 100);
        clips.finishRecording(1500);
        require(clips.value(slice, 1700, 1) == 2 && clips.value(slice, 2500, 1) == 1, "step values and wrap");
        require(clips.value(pan, 1750, 0) == 0, "continuous value interpolation");

        RoutPercussion.Generation source = new RoutPercussion.Generation();
        ArrayList<RoutPercussion.Hit> hits = new ArrayList<>();
        kit.sampler.strike(kit.hit(0, 1700, 1700, 1, .5f, source), clips, 120, hits::add);
        require(hits.size() == 3 && hits.get(2).at == 1750, "ratchet spacing");
        RoutPercussion.Hit hit = hits.get(0);
        require(hit.slice.mode == RoutSampler.Mode.REVERSE && hit.slice.end == 6400
                && hit.slice.start == 4960, "reverse stutter reads from the selected slice end");
        RoutDrumSynth audio = new RoutDrumSynth(48_000);
        audio.strike(hit);
        float[] output = new float[5000], recording = output.clone();
        audio.render(output, 0, output.length / 2, recording);
        require(Math.abs(output[200]) > .01f && output[200] != output[201], "stereo audio reaches the main mix");
        require(output[200] == recording[200], "wave capture includes slices");
        require(output[output.length - 1] == 0, "one-shot ends after its window");
        source.cancel();
        require(!hits.get(1).valid(), "stale scheduled hits cancel with their path");

        kit.sampler.set(0, RoutSampler.Control.MODE, RoutSampler.Mode.LOOP.ordinal());
        kit.sampler.set(0, RoutSampler.Control.HITS, 1);
        kit.sampler.set(0, RoutSampler.Control.LOOP_TIME, 90);
        hits.clear();
        kit.sampler.strike(kit.hit(0, 1750, 1750, 1, .5f, source), clips, 120, hits::add);
        audio.strike(hits.get(0));
        audio.render(output, 0, output.length / 2, recording);
        require(Math.abs(output[4200]) > .01f, "loop wraps before its gate closes");
        kit.kitGeneration.cancel();
        audio.render(output, 0, output.length / 2);
        require(output[10] != 0 && output[output.length - 1] == 0, "cancel releases a loop smoothly");

        kit.sampler.set(0, RoutSampler.Control.MODE, RoutSampler.Mode.REVERSE.ordinal());
        kit.sampler.set(0, RoutSampler.Control.HITS, 8);
        kit.sampler.set(0, RoutSampler.Control.FX_CHANCE, 0);
        kit.sampler.set(0, RoutSampler.Control.RANDOM, 24);
        hits.clear();
        kit.sampler.strike(kit.hit(0, 1750, 1750, 1, .5f, source), clips, 120, hits::add);
        require(hits.size() == 1 && hits.get(0).slice.mode == RoutSampler.Mode.REVERSE
                && hits.get(0).slice.start == 3200 && hits.get(0).slice.speed == 1,
                "FX chance bypasses burst, stutter and jitter while always playing the base strike");
        require(RoutParameterClips.brush(5, RoutSampler.Control.LOOP_TIME) == 95
                && RoutParameterClips.brush(0, RoutSampler.Control.FX_CHANCE) == 96, "legacy automation IDs stay stable");
        java.util.List<RoutWavCues.Cue> edited = java.util.Arrays.asList(new RoutWavCues.Cue(0, "Kick"),
                new RoutWavCues.Cue(3333, "Snare"), new RoutWavCues.Cue(6970, "Hat"));
        kit.sampler.setSource(RoutSampler.BANK_SOURCE, kit.sampler.shared.withMarkers(edited));
        require(kit.sampler.shared.boundary(1) == 3333, "edited cue map sets playback boundaries");
        ByteArrayOutputStream marked = new ByteArrayOutputStream();
        store.writeMarkedWav(sample, marked, edited);
        RoutSliceSample wavCopy = store.load(new ByteArrayInputStream(marked.toByteArray()));
        require(wavCopy.markers.equals(edited) && java.util.Arrays.equals(wavCopy.pcm, sample.pcm),
                "WAV copy preserves names, offsets and original stereo audio");

        ByteArrayOutputStream presetBytes = new ByteArrayOutputStream();
        kit.sampler.preset(0).write(new DataOutputStream(presetBytes));
        RoutSampler.Preset restoredPreset = RoutSampler.Preset.read(
                new DataInputStream(new ByteArrayInputStream(presetBytes.toByteArray())), store);
        RoutSampler recalled = new RoutSampler();
        recalled.load(RoutSampler.BANK_SOURCE, wavCopy, "Other.wav");
        recalled.loadPreset(2, restoredPreset);
        require(recalled.engine(2) == RoutSampler.Engine.SLICER
                && recalled.get(2, RoutSampler.Control.HITS) == 8
                && recalled.source(2).markers().equals(edited)
                && recalled.source(2).sample.id.equals(sample.id)
                && recalled.source(0).sample == wavCopy, "sample preset recalls a node's engine, settings and edited WAV");

        kit.sampler.load(1, wavCopy, "Node sample.wav");
        require(kit.sampler.source(0).sample == sample && kit.sampler.source(1).sample == wavCopy,
                "nodes can inherit the shared WAV or point to an independent WAV");
        kit.sampler.set(1, RoutSampler.Control.START, 250);
        kit.sampler.set(1, RoutSampler.Control.LENGTH, 500);
        kit.sampler.set(1, RoutSampler.Control.LOOP_FROM, 250);
        kit.sampler.set(1, RoutSampler.Control.MODE, RoutSampler.Mode.LOOP.ordinal());
        hits.clear();
        kit.sampler.strike(kit.hit(1, 1760, 1760, 1, .5f, source), clips, 120, hits::add);
        RoutSampler.Trigger oneshot = hits.get(0).slice;
        require(hits.size() == 1 && oneshot.sample == wavCopy && oneshot.mode == RoutSampler.Mode.LOOP
                && oneshot.start == 2400 && oneshot.end == 7200 && oneshot.loop == 3600,
                "Oneshot computes its window and independent loop start in the node WAV");
        kit.sampler.set(1, RoutSampler.Control.AMP_ATTACK, 12);
        kit.sampler.set(1, RoutSampler.Control.AMP_CURVE, -50);
        kit.sampler.set(1, RoutSampler.Control.FILTER_CURVE, -25);
        kit.sampler.set(1, RoutSampler.Control.FILTER_AMOUNT, -60);
        kit.sampler.set(1, RoutSampler.Control.PEAK_CUTOFF, 550);
        kit.sampler.set(1, RoutSampler.Control.MODE, RoutSampler.Mode.REVERSE.ordinal());
        hits.clear();
        kit.sampler.strike(kit.hit(1, 1760, 1760, 1, .5f, source), clips, 120, hits::add);
        require(hits.get(0).slice.mode == RoutSampler.Mode.REVERSE && hits.get(0).slice.end == 7200,
                "Reverse uses the same Oneshot window");

        RoutPercussion.Hit nodeOne = hits.get(0);
        hits.clear();
        kit.sampler.strike(kit.hit(0, 1760, 1760, 1, .5f, source), clips, 120, hits::add);
        RoutPercussion.Hit nodeZero = hits.get(0);
        kit.sampler.setEngine(1, RoutSampler.Engine.SLICER);
        require(!nodeOne.valid() && nodeZero.valid(), "changing a node engine clears only that node's queued hits");
        kit.sampler.setEngine(1, RoutSampler.Engine.ONESHOT);

        RoutSliceSample crossing = store.load(new ByteArrayInputStream(crossingWav()));
        RoutSampler.Source gridSource = new RoutSampler.Source(crossing, "Grid.wav");
        for (int count : new int[] {4, 8, 16, 32, 64}) {
            java.util.List<RoutWavCues.Cue> grid = gridSource.grid(count);
            require(grid.size() == count && grid.get(count / 2).frame == 4861, "grid rounds to a nearby zero crossing");
            for (int i = 1; i < count; i++) require(grid.get(i - 1).frame < grid.get(i).frame, "grid stays ordered");
        }

        GestureEngine[] banks = new GestureEngine[GestureEngine.MIDI_BANKS];
        for (int i = 0; i < banks.length; i++) banks[i] = new GestureEngine();
        GestureEngine engine = banks[2];
        engine.percussion = kit;
        engine.clips = clips;
        RoutModulationMixer mixer = new RoutModulationMixer();
        mixer.update(banks, java.util.Collections.emptyList(), java.util.Collections.emptyMap(), 1000);
        require(kit.mix[0].currentRoute().right == 0 && kit.pans[0] == 0, "clip pan overlays saved mixer");
        clips.stop();
        mixer.update(banks, java.util.Collections.emptyList(), java.util.Collections.emptyMap(), 1500);
        require(kit.mix[0].currentRoute() == kit.mix[0].route, "stop clears mixer override");
        clips.play(1500);

        GestureScenes.Scene[] scenes = new GestureScenes.Scene[banks.length];
        for (int i = 0; i < banks.length; i++) {
            GestureEngine bank = banks[i];
            scenes[i] = new GestureScenes.Scene(bank.snapshot(), 40, bank.snapshotGroupMotions(),
                    bank.snapshotGroupBlends(), bank.percussion, bank.synth, bank.modulation, false, bank.clips);
        }
        GestureScenes.Scene scene = GestureScenes.Scene.withBanks(scenes, 2);
        byte[] local = encode(scene, null);
        byte[] portable = encode(scene, store);
        require(portable.length - local.length == wav().length + marked.size(),
                "portable archive embeds the shared and node WAVs");
        GestureScenes.Scene localRead = GestureScenes.read(input(local), store);
        RoutSliceSample.Store destination = new RoutSliceSample.Store(new File(folder, "other-device"));
        GestureScenes.Scene imported = GestureScenes.read(input(portable), destination);
        require(keepsSlicer(localRead, kit, clips) && keepsSlicer(imported, kit, clips),
                "scene-local mode, brushes and clips round trip");
        RoutSampler importedSampler = imported.bank(2).percussion.sampler;
        require(importedSampler.get(1, RoutSampler.Control.AMP_CURVE) == -50
                && importedSampler.get(1, RoutSampler.Control.FILTER_CURVE) == -25
                && importedSampler.get(1, RoutSampler.Control.FILTER_AMOUNT) == -60,
                "portable scenes preserve negative envelope settings");
        require(keepsSlicer(GestureScenes.read(input(local), destination), kit, clips),
                "restored WAV available for local scenes");
        byte[] corrupt = portable.clone();
        int offset = 0;
        while (offset + 12 < portable.length
                && !(portable[offset] == 'R' && portable[offset + 1] == 'I'
                && portable[offset + 2] == 'F' && portable[offset + 3] == 'F'
                && portable[offset + 8] == 'W' && portable[offset + 9] == 'A')) offset++;
        require(offset + 100 < portable.length, "embedded WAV located");
        corrupt[offset + 100] ^= 1;
        try {
            GestureScenes.read(input(corrupt), destination);
            throw new AssertionError("corrupt embedded audio loaded");
        } catch (IOException expected) {
            require(expected.getMessage().contains("checksum"), "invalid audio fails before recall");
        }
    }

    private static void testTempoContinuity(RoutSliceSample sample) {
        RoutPercussion.Clock clock = new RoutPercussion.Clock();
        GestureEngine bank = new GestureEngine(0, clock);
        RoutPercussion kit = new RoutPercussion();
        kit.enabled = kit.sampler.enabled = true;
        bank.percussion = kit;
        kit.sampler.load(RoutSampler.BANK_SOURCE, sample, "Break.wav");
        for (RoutSampler.Engine engine : RoutSampler.Engine.values()) {
            kit.sampler.setEngine(0, engine);
            ArrayList<RoutPercussion.Hit> hits = new ArrayList<>();
            RoutPercussion.Hit crossing = kit.hit(0, 1000, 1024, 1, .5f, new RoutPercussion.Generation());
            kit.sampler.strike(crossing, bank.clips, clock.bpm, hits::add);
            RoutSliceVoice voice = new RoutSliceVoice(48000, new RoutMixerEq.Table(48000));
            voice.start(hits.get(0));
            for (int i = 0; i < 128; i++) voice.tick();
            bank.prepareTempoChange(1100, hits::add);
            clock.setTempo(clock.bpm == 180 ? 105 : 180, 1100);
            bank.updateAfterTempoChange(1100);
            voice.prepare();
            require(voice.hit == hits.get(0) && voice.hit.valid(), engine + " keeps playing across tempo edits");
            bank.pause(1200);
            voice.prepare();
            require(voice.hit == null, engine + " still releases when the bank stops");
        }
    }

    private static void testWeightedBrush(RoutSliceSample.Store store, RoutSliceSample sample) throws IOException {
        GestureEngine engine = new GestureEngine();
        RoutPercussion kit = new RoutPercussion();
        kit.enabled = kit.sampler.enabled = true;
        RoutSampler sampler = kit.sampler;
        sampler.load(RoutSampler.BANK_SOURCE, sample, "Break.wav");
        sampler.setEngine(0, RoutSampler.Engine.SLICER);
        sampler.set(0, RoutSampler.Control.SLICE, 2);
        sampler.set(0, RoutSampler.Control.HITS, 4);
        sampler.set(0, RoutSampler.Control.SPACING_DIVISION, 3); // 1/32
        sampler.set(0, RoutSampler.Control.SLICE_WALK, 1); // NEXT
        sampler.set(0, RoutSampler.Control.ACCENT, -100);
        sampler.set(0, RoutSampler.Control.FLIP, 2); // LAST
        sampler.set(0, RoutSampler.Control.RANDOM, 12);
        sampler.set(0, RoutSampler.Control.JITTER_WEIGHT, 0);
        sampler.set(0, RoutSampler.Control.STUTTER, 10);
        sampler.set(0, RoutSampler.Control.STUTTER_WEIGHT, 0);
        RoutParameterClips clips = engine.clips;
        RoutPercussion.Hit crossing = kit.hit(0, 200, 200, .8f, .5f, new RoutPercussion.Generation());
        ArrayList<RoutPercussion.Hit> hits = new ArrayList<>();
        sampler.strike(crossing, clips, 120, hits::add);
        require(hits.size() == 4 && hits.get(0).at == 200 && hits.get(3).at == 387.5,
                "beat spacing retains fractional milliseconds and the original onset");
        for (int i = 0; i < hits.size(); i++) {
            RoutPercussion.Hit hit = hits.get(i);
            int start = (i + 1) % 3 * 3200;
            require(hit.slice.start == start && hit.slice.end == start + 3200 && hit.slice.speed == 1,
                    "NEXT wraps across slice markers while disabled stutter and jitter leave the full slice");
            require(hit.slice.mode == (i == 3 ? RoutSampler.Mode.REVERSE : RoutSampler.Mode.SHOT),
                    "LAST flips only the final repeat");
            require(close(hit.velocity, .8f * (1 - .85f * i / 3)), "FALL tapers each repeat");
        }
        sampler.set(0, RoutSampler.Control.WALK_WEIGHT, 0);
        sampler.set(0, RoutSampler.Control.FLIP_WEIGHT, 0);
        sampler.set(0, RoutSampler.Control.ACCENT, 100);
        hits.clear();
        sampler.strike(crossing, clips, 60, hits::add);
        require(hits.size() == 4 && hits.get(3).at == 575 && hits.get(3).slice.start == 3200
                && hits.get(3).slice.mode == RoutSampler.Mode.SHOT && close(hits.get(0).velocity, .12f)
                && close(hits.get(3).velocity, .8f), "BPM and RISE apply independently of walk and flip");

        sampler.set(0, RoutSampler.Control.WALK_WEIGHT, 100);
        sampler.set(0, RoutSampler.Control.FLIP_WEIGHT, 100);
        sampler.set(0, RoutSampler.Control.SLICE_WALK, 2); // PREV
        sampler.set(0, RoutSampler.Control.FLIP, 1); // ALT
        sampler.set(0, RoutSampler.Control.MODE, RoutSampler.Mode.REVERSE.ordinal());
        hits.clear();
        sampler.strike(crossing, clips, 120, hits::add);
        require(hits.get(1).slice.start == 0 && hits.get(2).slice.start == 6400
                && hits.get(0).slice.mode == RoutSampler.Mode.REVERSE && hits.get(1).slice.mode == RoutSampler.Mode.SHOT
                && hits.get(2).slice.mode == RoutSampler.Mode.REVERSE, "PREV wraps and ALT follows the base direction");
        sampler.set(0, RoutSampler.Control.SLICE_WALK, 3); // RAND
        hits.clear();
        sampler.strike(crossing, clips, 120, hits::add);
        for (int i = 1; i < hits.size(); i++) {
            require(hits.get(i).slice.start != hits.get(i - 1).slice.start, "RAND avoids an immediate slice repeat");
        }

        sampler.set(0, RoutSampler.Control.BURST_WEIGHT, 0);
        sampler.set(0, RoutSampler.Control.STUTTER_WEIGHT, 100);
        hits.clear();
        sampler.strike(crossing, clips, 120, hits::add);
        require(hits.size() == 1 && hits.get(0).slice.start == 5920 && hits.get(0).velocity == .8f,
                "STUTTER can affect the first hit independently of the disabled burst");
        sampler.set(0, RoutSampler.Control.FX_CHANCE, 0);
        hits.clear();
        sampler.strike(crossing, clips, 120, hits::add);
        require(hits.size() == 1 && hits.get(0).slice.start == 3200, "master chance bypasses all local weights");

        int walk = RoutParameterClips.brush(0, RoutSampler.Control.SLICE_WALK);
        int weight = RoutParameterClips.brush(5, RoutSampler.Control.STUTTER_WEIGHT);
        clips.setLength(1000, 0);
        clips.startRecording(0);
        clips.record(walk, 250, 2, 1);
        clips.record(weight, 0, 0, 20);
        clips.record(weight, 500, 20, 80);
        clips.finishRecording(1000);
        require(RoutParameterClips.targetChannel(weight) == 5 && RoutParameterClips.targetLabel(weight).equals("N6 STUTTER WEIGHT")
                        && RoutParameterClips.targetValue(walk, 1).equals("NEXT") && !clips.hasSound()
                        && clips.value(walk, 1100, 0) == 2 && clips.value(weight, 1250, 0) == 50,
                "Control Clips retain both stepped choices and continuous weights in the sampler ID range");
        GestureScenes.Scene scene = new GestureScenes.Scene(engine.snapshot(), 40, engine.snapshotGroupMotions(),
                engine.snapshotGroupBlends(), kit, engine.synth, engine.modulation, false, clips);
        byte[] saved = encode(scene.withPhrase(RoutSceneChain.Phrase.fixed(3)), store);
        GestureScenes.Scene restored = GestureScenes.read(input(saved), store);
        require(restored.percussion.sampler.same(sampler) && restored.clips.same(clips)
                        && restored.phrase.setting() != 0,
                "scene round trips weighted brushes, Control Clips and phrase settings together");

        ByteArrayOutputStream presetBytes = new ByteArrayOutputStream();
        sampler.preset(0).write(new DataOutputStream(presetBytes));
        RoutSampler recalled = new RoutSampler();
        byte[] modern = presetBytes.toByteArray();
        recalled.loadPreset(0, RoutSampler.Preset.read(input(modern), store));
        require(recalled.get(0, RoutSampler.Control.ACCENT) == 100
                        && recalled.get(0, RoutSampler.Control.BURST_WEIGHT) == 0,
                "sample preset restores brush additions");

        ByteArrayOutputStream legacy = new ByteArrayOutputStream();
        new DataOutputStream(legacy).writeInt(0x52535031);
        legacy.write(modern, 4, 1 + RoutSampler.FIRST_WEIGHTED_BRUSH * 2);
        int sourceOffset = 5 + RoutSampler.FIRST_PLAYBACK * 2
                + (RoutSampler.CONTROLS.length - RoutSampler.FIRST_PLAYBACK) * 4;
        legacy.write(modern, sourceOffset, modern.length - sourceOffset);
        recalled.loadPreset(0, RoutSampler.Preset.read(input(legacy.toByteArray()), store));
        require(recalled.get(0, RoutSampler.Control.HITS) == 4 && recalled.get(0, RoutSampler.Control.BURST_WEIGHT) == 100
                        && recalled.get(0, RoutSampler.Control.SPACING_DIVISION) == 0,
                "legacy preset loads with millisecond spacing and the original linked probability");
        ByteArrayOutputStream weighted = new ByteArrayOutputStream();
        new DataOutputStream(weighted).writeInt(0x52535032);
        weighted.write(modern, 4, 1 + RoutSampler.FIRST_PLAYBACK * 2);
        weighted.write(modern, sourceOffset, modern.length - sourceOffset);
        recalled.loadPreset(0, RoutSampler.Preset.read(input(weighted.toByteArray()), store));
        require(recalled.get(0, RoutSampler.Control.ACCENT) == 100 && recalled.get(0, RoutSampler.Control.CHOKE) == 0,
                "weighted brush presets retain their settings and default to restart without a choke group");
    }

    private static void testSamplePlayback(RoutSliceSample.Store store, RoutSliceSample sample) throws IOException {
        GestureEngine engine = new GestureEngine();
        RoutPercussion kit = new RoutPercussion();
        kit.enabled = kit.sampler.enabled = true;
        RoutSampler sampler = kit.sampler;
        RoutParameterClips clips = engine.clips;
        sampler.load(RoutSampler.BANK_SOURCE, sample, "Shared break");
        sampler.set(0, RoutSampler.Control.HITS, 2);
        require(sampler.assignSlices(sampler.shared, true, 0, 0, RoutPercussion.PADS) == 3
                && sampler.engine(2) == RoutSampler.Engine.SLICER && sampler.get(2, RoutSampler.Control.SLICE) == 3
                && sampler.engine(3) == RoutSampler.Engine.ONESHOT && sampler.get(0, RoutSampler.Control.HITS) == 2,
                "assigning a short map fills only available nodes and keeps their brush settings");
        RoutSampler.Source local = sampler.shared.withMarkers(sampler.shared.grid(4));
        sampler.assignSlices(local, false, 2, 4, 1);
        require(sampler.source(4) == local && sampler.source(0) == sampler.shared,
                "assigning a local map shares the in-memory WAV without replacing the bank source");

        sampler.set(0, RoutSampler.Control.SLICE_WALK, 1);
        sampler.set(0, RoutSampler.Control.ADVANCE, 1);
        sampler.set(0, RoutSampler.Control.ADVANCE_SPAN, 2);
        sampler.set(0, RoutSampler.Control.PRE_ROLL, 5);
        RoutPercussion.Generation contact = new RoutPercussion.Generation();
        RoutPercussion.Hit crossing = kit.hit(0, 0, 0, 1, .5f, contact);
        ArrayList<RoutPercussion.Hit> hits = new ArrayList<>();
        sampler.strike(crossing, clips, 120, hits::add);
        require(hits.get(0).slice.start == 0 && hits.get(1).slice.start == 2960,
                "pre-roll clamps to source start and applies to repeats");
        hits.clear();
        sampler.audition(crossing, clips, 120, hits::add);
        require(hits.get(0).slice.start == 0, "audition uses the selected slice without advancing");
        hits.clear();
        sampler.strike(crossing, clips, 120, hits::add);
        require(hits.get(0).slice.start == 2960 && hits.get(1).slice.start == 6160,
                "one crossing advances once; its burst can walk beyond the advance span");
        hits.clear();
        sampler.strike(crossing, clips, 120, hits::add);
        require(hits.get(0).slice.start == 0, "advance wraps inside the selected span");
        kit.kitGeneration.cancel();
        sampler.set(0, RoutSampler.Control.MODE, RoutSampler.Mode.REVERSE.ordinal());
        hits.clear();
        sampler.strike(kit.hit(0, 0, 0, 1, .5f, contact), clips, 120, hits::add);
        require(hits.get(0).slice.start == 0 && hits.get(0).slice.end == 3440,
                "transport cancellation resets advance and reverse pre-roll comes from after the cut");
        for (int sensitivity = 0; sensitivity < 3; sensitivity++) {
            int[] detected = sample.detected(sensitivity);
            require(detected[0] == 0 && detected.length <= RoutSliceSample.MAX_SLICES, "detected map starts at zero");
        }

        sampler.set(3, RoutSampler.Control.MODE, RoutSampler.Mode.LOOP.ordinal());
        sampler.set(3, RoutSampler.Control.TRIM_START, 111);
        sampler.set(3, RoutSampler.Control.TRIM_END, 9111);
        sampler.set(3, RoutSampler.Control.TRIM_LOOP, 321);
        sampler.set(3, RoutSampler.Control.JOIN, 5);
        sampler.set(3, RoutSampler.Control.RETRIGGER, 1);
        sampler.set(3, RoutSampler.Control.CHOKE, 2);
        hits.clear();
        sampler.strike(kit.hit(3, 0, 0, .25f, .5f, contact), clips, 120, hits::add);
        RoutSampler.Trigger take = hits.get(0).slice;
        require(take.start == 111 && take.end == 9111 && take.loop == 321 && take.join == 5
                && take.overlap && take.choke == 2, "exact frame handles and voice settings reach playback");
        RoutSliceVoice voice = new RoutSliceVoice(48000, new RoutMixerEq.Table(48000));
        voice.start(hits.get(0));
        for (int i = 0; i < 9000; i++) voice.tick();
        float tail = voice.left;
        voice.tick();
        require(tail > .01f && close(tail, voice.left), "joined constant stereo loop retains level at its seam");

        RoutDrumSynth mix = new RoutDrumSynth(48000);
        float[] out = new float[512];
        mix.strike(hits.get(0));
        mix.render(out, 0, 256);
        float single = out[400];
        mix.strike(hits.get(0));
        mix.render(out, 0, 256);
        require(out[400] > 1.8f * single, "overlap keeps the earlier voice playing");
        sampler.set(5, RoutSampler.Control.CHOKE, 2);
        hits.clear();
        sampler.strike(kit.hit(5, 0, 0, .25f, .5f, contact), clips, 120, hits::add);
        mix.strike(hits.get(0));
        mix.render(out, 0, 256);
        require(close(out[400], single), "a matching choke releases both earlier voices in the same bank");

        sampler.set(3, RoutSampler.Control.TRIM_END, 75001);
        int trim = RoutParameterClips.brush(3, RoutSampler.Control.TRIM_END);
        clips.startRecording(0);
        clips.record(trim, 0, -1, 75000);
        clips.finishRecording(1000);
        GestureScenes.Scene scene = new GestureScenes.Scene(engine.snapshot(), 40, engine.snapshotGroupMotions(),
                engine.snapshotGroupBlends(), kit, engine.synth, engine.modulation, false, clips);
        GestureScenes.Scene restored = GestureScenes.read(input(encode(scene, store)), store);
        require(restored.percussion.sampler.same(sampler) && restored.clips.same(clips),
                "scenes store playback options and full-width trim frames");
        ByteArrayOutputStream preset = new ByteArrayOutputStream();
        sampler.preset(3).write(new DataOutputStream(preset));
        RoutSampler recalled = new RoutSampler();
        recalled.loadPreset(3, RoutSampler.Preset.read(input(preset.toByteArray()), store));
        require(recalled.get(3, RoutSampler.Control.TRIM_END) == 75001
                && recalled.get(3, RoutSampler.Control.RETRIGGER) == 1, "presets keep exact trim and retrigger");
    }

    private static void testRecordingTransport() {
        RoutParameterClips clip = new RoutParameterClips();
        int level = RoutParameterClips.mix(true, 0, RoutParameterClips.LEVEL);
        int attack = RoutParameterClips.brush(0, RoutSampler.Control.AMP_ATTACK);
        clip.play(0);
        clip.startRecording(1500);
        require(clip.phase(1500) == 0 && clip.playing && clip.recording, "Record rewinds a playing clip");
        clip.record(level, 1700, 80, 30);
        clip.record(attack, 1800, 0, 50);
        require(clip.recording && clip.phase(1850) > 0, "recording can run while parameter views change");
        clip.finishRecording(1900);
        require(clip.playing && !clip.recording && clip.phase(1900) == 0, "Stop Rec returns to playback from zero");
        require(clip.value(level, 2100, 80) == 30 && clip.value(attack, 2200, 0) == 50, "recorded edits replay");
        require(clip.curveSnapshot().size() == 2 && RoutParameterClips.targetLabel(level).equals("P1 LEVEL")
                && RoutParameterClips.targetLabel(attack).equals("N1 AMP ATTACK"), "Control Clip labels its recorded lanes");
        clip.select(1, 2300);
        require(clip.curveSnapshot().isEmpty() && !clip.recording, "selecting another slot opens its own curves");
        clip.select(0, 2350);
        require(clip.curveSnapshot().size() == 2, "slot switch preserves the original recording");
    }

    private static void testContours(RoutSliceSample.Store store, RoutSliceSample sample) throws IOException {
        RoutPercussion kit = new RoutPercussion();
        RoutSampler sampler = kit.sampler;
        sampler.load(RoutSampler.BANK_SOURCE, sample, "Contour.wav");
        RoutPercussion.Generation contact = new RoutPercussion.Generation();
        RoutParameterClips clips = new RoutParameterClips();
        ArrayList<RoutPercussion.Hit> hits = new ArrayList<>();
        sampler.strike(kit.hit(0, 1000, 1000, 1, .5f, contact), clips, 120, hits::add);
        require(hits.get(0).slice.contour == null, "old and default node settings keep the unshaped render path");

        sampler.set(0, RoutSampler.Control.AMP_ATTACK, 30);
        sampler.set(0, RoutSampler.Control.AMP_DECAY, 10);
        sampler.set(0, RoutSampler.Control.AMP_SUSTAIN, 60);
        sampler.set(0, RoutSampler.Control.AMP_RELEASE, 20);
        sampler.set(0, RoutSampler.Control.GATE, 80);
        hits.clear();
        sampler.strike(kit.hit(0, 1000, 1000, 1, .5f, contact), clips, 120, hits::add);
        RoutSampler.Contour contour = hits.get(0).slice.contour;
        require(contour.amp.gate == 80 && close(contour.amp.level(50), .6f)
                && close(contour.amp.level(90), .3f), "amp attacks, decays to sustain and releases from the gate level");
        RoutDrumSynth audio = new RoutDrumSynth(48_000);
        audio.strike(hits.get(0));
        float[] wet = new float[2 * 6000];
        audio.render(wet, 0, wet.length / 2);
        require(Math.abs(wet[2 * 600]) < Math.abs(wet[2 * 2400])
                && Math.abs(wet[2 * 4320]) < Math.abs(wet[2 * 2400]) && wet[2 * 5000] == 0,
                "amplitude envelope shapes the rendered sample and ends the voice");

        int attack = RoutParameterClips.brush(0, RoutSampler.Control.AMP_ATTACK);
        clips.startRecording(1000);
        clips.record(attack, 1000, 30, 72);
        clips.finishRecording(1010);
        hits.clear();
        sampler.strike(kit.hit(0, 1030, 1030, 1, .5f, contact), clips, 120, hits::add);
        require(hits.get(0).slice.contour.amp.attack == 72, "clip envelope values reach sounding voices");
        clips.stop();

        byte[] alternating = wav();
        ByteBuffer high = ByteBuffer.wrap(alternating).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 9600; i++) {
            high.putShort(44 + 4 * i, (short) ((i & 1) == 0 ? 12000 : -12000));
            high.putShort(46 + 4 * i, (short) ((i & 1) == 0 ? 4000 : -4000));
        }
        sampler.load(1, store.load(new ByteArrayInputStream(alternating)), "Bright stereo.wav");
        sampler.set(1, RoutSampler.Control.CUTOFF, 280);
        sampler.set(1, RoutSampler.Control.PEAK_CUTOFF, 710);
        sampler.set(1, RoutSampler.Control.FILTER_ATTACK, 30);
        sampler.set(1, RoutSampler.Control.FILTER_SUSTAIN, 60);
        sampler.set(1, RoutSampler.Control.FILTER_RELEASE, 20);
        sampler.set(1, RoutSampler.Control.GATE, 80);
        hits.clear();
        sampler.strike(kit.hit(1, 1040, 1040, 1, .5f, contact), clips, 120, hits::add);
        contour = hits.get(0).slice.contour;
        require(contour.cutoffAt(30) > 4 * contour.cutoffAt(0)
                && contour.cutoffAt(90) < contour.cutoffAt(80), "filter cutoff follows its attack and release");
        audio = new RoutDrumSynth(48_000);
        audio.strike(hits.get(0));
        audio.render(wet, 0, wet.length / 2);
        require(Math.abs(wet[1200]) < .015f && Math.abs(wet[1200]) > Math.abs(wet[1201]),
                "resonant low-pass attenuates highs and preserves stereo separation");
    }

    private static boolean close(float a, float b) { return Math.abs(a - b) < .001f; }

    private static byte[] wav() {
        int frames = 9600, data = frames * 4;
        ByteBuffer out = ByteBuffer.allocate(44 + data + 60).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46464952).putInt(out.capacity() - 8).putInt(0x45564157);
        out.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 2);
        out.putInt(48_000).putInt(192_000).putShort((short) 4).putShort((short) 16);
        out.putInt(0x61746164).putInt(data);
        for (int i = 0; i < frames; i++) out.putShort((short) 12000).putShort((short) 6000);
        out.putInt(0x20657563).putInt(52).putInt(2);
        for (int i = 1; i <= 2; i++) {
            out.putInt(i).putInt(i * 3200).putInt(0x61746164).putInt(0).putInt(0).putInt(i * 3200);
        }
        return out.array();
    }

    private static byte[] crossingWav() {
        byte[] bytes = wav();
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 4861; i < 9600; i++) {
            buffer.putShort(44 + i * 4, (short) -12000);
            buffer.putShort(46 + i * 4, (short) -6000);
        }
        return bytes;
    }

    private static boolean keepsSlicer(GestureScenes.Scene scene, RoutPercussion kit, RoutParameterClips clips) {
        GestureScenes.Scene bank = scene.bank(2);
        return scene.activeBank == 2 && bank.percussion.enabled && bank.percussion.sampler.same(kit.sampler)
                && bank.clips.same(clips) && !scene.bank(0).clips.hasState();
    }

    private static DataInputStream input(byte[] scene) { return new DataInputStream(new ByteArrayInputStream(scene)); }

    private static byte[] encode(GestureScenes.Scene scene, RoutSliceSample.Store portable) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), scene, portable == null ? null : portable.portable());
        return bytes.toByteArray();
    }

    private static void remove(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) remove(child);
        file.delete();
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }
}
