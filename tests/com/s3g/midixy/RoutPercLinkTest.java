package com.s3g.midixy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class RoutPercLinkTest {
    private final RoutPercussion.Clock clock = new RoutPercussion.Clock();
    private final GestureEngine drums = new GestureEngine(0, clock);
    private final GestureEngine synth = new GestureEngine(1, clock);
    private final List<RoutPercussion.Hit> audible = new ArrayList<>();

    RoutPercLinkTest() {
        clock.reset(0, 120);
        drums.setPercussion(true, 0);
        synth.setSynth(true, 0);
        synth.timingBanks = new GestureEngine[]{drums, synth};
        synth.synth.geometry.update(synth.synth);
        drum(0, 0, 625);
        drum(1, 1, 470);
    }

    private static GestureEngine.Sample point(int t, float x, float y) {
        return new GestureEngine.Sample(t, x, y, .55f, 0, 0);
    }

    private void drum(int path, int node, int length) {
        float x = drums.percussion.x[node], y = drums.percussion.y[node];
        drums.putGeneratedPath(drums.lanes[path], Arrays.asList(point(0,x,y),point(length,x,y)), length, 0, false);
    }

    private void run(long start, long end) {
        for (long t = start; t <= end; t++) {
            synth.tick(t);
            drums.tick(t);
            drums.playPercussion(t, audible::add);
        }
    }

    private static void check(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }

    static void sampleEngines(RoutSliceSample wav) {
        for (RoutSampler.Engine family : new RoutSampler.Engine[]{RoutSampler.Engine.GRAINS, RoutSampler.Engine.WAVESETS, RoutSampler.Engine.FORMANT}) {
            RoutPercLinkTest test = new RoutPercLinkTest();
            GestureEngine bank = test.synth;
            GestureEngine.Lane lane = bank.lanes[0];
            RoutSynth instrument = bank.synth;
            instrument.assignSample(0, family);
            instrument.sampleKit.sampler.setSource(0, new RoutSampler.Source(wav, "Perc link"));
            instrument.links[0] = new RoutPercLink(0, 1, -1, 100);
            bank.putGeneratedPath(lane, Arrays.asList(point(0,.25f,.3f), point(500,.25f,.3f)), 500, 0, false);
            lane.keys = Arrays.asList(new RoutSynth.Key(point(32,.2f,.2f), 112, 45, 95));
            test.run(0, 623);
            int attack = 625 + (int)Math.ceil(test.audible.get(0).at);
            test.run(624, attack - 1);
            List<RoutPercussion.Hit> hits = new ArrayList<>();
            instrument.playSample(1, lane, bank.synthNote(lane), bank.synthVelocity(lane), instrument.routes[0], attack - 1, bank.clips, hits::add);
            check(hits.isEmpty(), "sample waits for linked crossing");
            test.run(attack, attack + 1);
            instrument.playSample(1, lane, bank.synthNote(lane), bank.synthVelocity(lane), instrument.routes[0], attack + 1, bank.clips, hits::add);
            check(hits.size() == 1 && hits.get(0).slice.gate.note == 45 && hits.get(0).mix.synthPath, family + " follows displaced attack");
            test.run(attack + 2, attack + 110);
            instrument.playSample(1, lane, bank.synthNote(lane), 0, instrument.routes[0], attack + 110, bank.clips, hits::add);
            check(hits.get(0).slice.gate.released && hits.size() == 1, "sample follows displaced release");
            check(!instrument.playSample(1, bank.lanes[1], 60, 100, instrument.routes[1], attack + 110, bank.clips, hits::add), "other synth path stays independent");
        }
    }

    private void notes() throws Exception {
        GestureEngine.Lane lane = synth.lanes[0];
        synth.synth.links[0] = new RoutPercLink(0, 1, -1, 100);
        synth.putGeneratedPath(lane, Arrays.asList(point(0,.25f,.3f), point(500,.25f,.3f)), 500, 0, false);
        lane.keys = Arrays.asList(new RoutSynth.Key(point(32,.2f,.2f), 112, 45, 95),
                new RoutSynth.Key(point(216,.4f,.4f), 250, 52, 101));
        run(0, 41);
        check(synth.synthNote(lane) == 45, "initial traversal is phrase-aligned");
        run(42, 623);
        check(!audible.isEmpty() && audible.get(0).pad == 0, "real crossing reached PERC output");
        int next = (int) Math.ceil(audible.get(0).at) + 625;
        run(624, next - 1);
        check(!lane.gate, "synth waits for observed attack");
        run(next, next + 1);
        check(synth.synthNote(lane) == 45, "key follows previous source deadline");
        run(next + 2, next + 99);
        check(lane.gate, "held key survives other path's attacks");
        run(next + 100, next + 101);
        check(!lane.gate, "release follows the displaced attack");
        run(next + 102, 896);
        check(synth.synthNote(lane) == 52, "distant pickup remains at the recorded offset");
        synth.synth.links[0] = new RoutPercLink(0, 1, -1, 0);
        run(897, 1276);
        check(!lane.gate, "zero pull disables strike attraction");
        run(1277, 1291);
        check(synth.synthNote(lane) == 45, "zero pull fits the unchanged take to the source phrase");
        synth.synth.links[0] = new RoutPercLink(0, 2, -1, 0);
        run(1292, 1306);
        check(!lane.gate, "two source cycles span one take");
        run(1307, 1331);
        check(lane.gate, "two-cycle phrase begins on source phase");
        synth.synth.links[0] = new RoutPercLink(0, 4, -1, 0);
        run(1332, 1333);
        check(lane.pocket.period == 2500, "four-cycle phrase");
        drums.toggle(drums.lanes[0], 1333);
        run(1334, 1335);
        check(lane.pocket == null && lane.phase == 335, "paused source falls back to original transport");
        synth.synth.links[0] = RoutPercLink.OFF;
        check(lane.keys.get(0).strike.time == 32 && lane.keys.get(0).end == 112 && lane.duration == 500,
                "link leaves original take unchanged");
    }

    private void drawnCursor() {
        GestureEngine.Lane lane = synth.lanes[0];
        synth.synth.links[0] = new RoutPercLink(0, 1, -1, 100);
        float x = synth.synth.geometry.siteX[0], y = synth.synth.geometry.siteY[0];
        synth.putGeneratedPath(lane, Arrays.asList(point(0,x,y), point(500,x,y)), 500, 0, false);
        lane.drawStart = 32;
        lane.drawEnd = 200;
        run(0, 624);
        int attack = 625 + (int) Math.ceil(audible.get(0).at);
        run(625, attack - 1);
        check(!lane.gate && lane.phase < 32, "DRAW cursor approaches the heard attack");
        run(attack, attack + 2);
        check(lane.gate && lane.phase >= 32 && synth.synthNote(lane) == synth.synth.note(0),
                "DRAW cursor and sounded pitch cross together");
    }

    private void laneTimingChoices() {
        GestureEngine.Lane lane = synth.lanes[0];
        synth.putGeneratedPath(lane, Arrays.asList(point(0,.2f,.3f), point(500,.2f,.3f)), 500, 0, false);
        for (int grid = 0; grid < RoutPercussion.GRIDS.length; grid++) {
            synth.setLaneGrid(lane, grid, 0);
            synth.synth.links[0] = new RoutPercLink(0, 1, -1, 70);
            synth.tick(0);
            check(synth.laneUsesPercLink(lane) && lane.pocket != null, "link takes precedence over stored grid");
            synth.selectLaneGrid(lane, grid, 10);
            check(!synth.laneUsesPercLink(lane) && lane.pocket == null && synth.laneGrid(lane) == grid,
                    "choosing the stored grid also releases the link");
        }
        GestureEngine.Lane empty = synth.lanes[1];
        synth.synth.links[0] = synth.synth.links[1] = new RoutPercLink(0, 2, 2, 50);
        synth.selectLaneGrid(empty, 2, 20);
        check(synth.laneGrid(empty) == 2 && !synth.laneUsesPercLink(empty) && synth.laneUsesPercLink(lane),
                "an empty lane can choose a different grid without changing a neighbour");
        drums.selectLaneGrid(drums.lanes[0], 3, 20);
        check(!drums.laneUsesPercLink(drums.lanes[0]) && drums.laneGrid(drums.lanes[0]) == 3,
                "PERC retains ordinary path grid selection");
    }

    private void filters() {
        RoutPercLink.History hits = new RoutPercLink.History(0);
        RoutPercussion.Generation a = new RoutPercussion.Generation();
        hits.add(0, drums.percussion.hit(0, 70, 100, .9f, .5f, a));
        hits.add(1, drums.percussion.hit(2, 140, 160, .9f, .5f, a));
        RoutPercLink.Player player = new RoutPercLink.Player();
        player.advance(new RoutPercLink(0, 1, -1, 100), hits, 0, 500, 500, 120);
        check(Math.abs(player.attack(.23,0,1) - .2) < .00001, "use scheduled deadline and source path");
        player.advance(new RoutPercLink(0, 1, 2, 100), hits, 0, 500, 500, 120);
        check(Math.abs(player.attack(.3,0,1) - .32) < .00001, "node filter hears another path");
        player.advance(new RoutPercLink(0, 1, 2, 50), hits, 0, 500, 510, 120);
        check(Math.abs(player.attack(.3,0,1) - .31) < .00001, "partial pull");
        check(player.attack(.7,0,1) == .7, "distant note stays human");
    }

    private void capture(boolean keys) throws Exception {
        synth.synth.keyboard = keys;
        RoutPercLink config = new RoutPercLink(0, 1, -1, 0);
        synth.synth.links[0] = config;
        check(synth.armPercCapture(0, 100) && synth.waitingForPhrase(624)
                && !synth.waitingForPhrase(625), "capture starts at next wrap");
        float x = synth.synth.geometry.siteX[0], y = synth.synth.geometry.siteY[0];
        GestureEngine.Lane lane = keys ? synth.beginSynthKey(0, 1, true, 700, x, y, .8f)
                : synth.begin(synth.lanes[0], 1, true, 700, x, y, .8f);
        check(lane.gate, "input sounds immediately");
        synth.end(lane, 800, true);
        GestureEngine.Lane held = keys ? synth.beginSynthKey(1, 2, true, 900, x, y, .8f)
                : synth.begin(synth.lanes[1], 2, true, 900, x, y, .8f);
        check(!synth.linkedCaptureDone(1249) && synth.linkedCaptureDone(1250), "capture ends at wrap");
        check(synth.finishPercCapture(1251, true) == 3 && held.pointer == 2 && held.gate,
                "both voices committed and held finger is still live");
        synth.end(held, 1280, true);
        check(synth.synth.links[1].same(config) && lane.duration == 625 && held.duration == 625,
                "all newly recorded paths share the phrase");
        if (keys) check(lane.keys.get(0).strike.time == 75 && lane.keys.get(0).end == 175
                && held.keys.get(0).end == 625, "keys keep leading rest and exact releases");
        else check(lane.drawStart == 75 && lane.drawEnd == 175 && held.drawEnd == 625,
                "draw keeps both ends of the gate");
        synth.tick(1260);
        check(!lane.gate, "leading rest on playback");
        synth.tick(1340);
        check(lane.gate, "sound inside the phrase");
        synth.tick(1450);
        check(!lane.gate, "trailing rest");
        GestureScenes.Scene scene = new GestureScenes.Scene(synth.snapshot(), 40, synth.snapshotGroupMotions(),
                synth.snapshotGroupBlends(), null, synth.synth);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), scene);
        GestureScenes.Scene saved = GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        check(saved.synth.links[1].same(config) && saved.takes[0].duration == 625
                && saved.takes[0].drawStart == lane.drawStart && saved.takes[0].drawEnd == lane.drawEnd
                && (keys ? saved.takes[0].keys.get(0).strike.time == 75 && saved.takes[0].keys.get(0).end == 175
                        : saved.takes[0].keys == null),
                "scene round trip includes link, notes and drawn gates");
    }

    private byte[] saveSynth() throws Exception {
        GestureScenes.Scene scene = new GestureScenes.Scene(synth.snapshot(), 40, synth.snapshotGroupMotions(),
                synth.snapshotGroupBlends(), null, synth.synth);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GestureScenes.write(new DataOutputStream(bytes), scene);
        return bytes.toByteArray();
    }

    private static GestureScenes.Scene recall(byte[] bytes) throws Exception {
        return GestureScenes.read(new DataInputStream(new ByteArrayInputStream(bytes)));
    }

    private void cycleRange() throws Exception {
        GestureEngine.Lane lane = synth.lanes[0];
        synth.putGeneratedPath(lane, Arrays.asList(point(0,.3f,.4f), point(400,.3f,.4f)), 400, 0, false);
        lane.keys = Arrays.asList(new RoutSynth.Key(point(100,.3f,.4f), 180, 49, 95));
        for (int cycles = 1; cycles <= 32; cycles++) {
            RoutPercLink link = new RoutPercLink(0, cycles, -1, 0);
            synth.synth.links[0] = link;
            int phrase = cycles * 625;
            synth.tick(phrase + phrase / 3);
            check(lane.pocket.period == phrase && synth.synthNote(lane) == 49, "key in phrase ×" + cycles);
            synth.tick(2L * phrase);
            check(lane.phase == 0 && !lane.gate, "exact wrap ×" + cycles);
            byte[] bytes = saveSynth();
            check(recall(bytes).synth.links[0].same(link), "scene recalls ×" + cycles);
            int version = java.nio.ByteBuffer.wrap(bytes).getInt(4);
            check(version == (cycles == 1 || cycles == 2 || cycles == 4 ? 47 : 48),
                    "short takes keep compatible encoding when possible");
        }
        for (int bad : new int[]{0, 33}) {
            synth.synth.links[0] = new RoutPercLink(0, bad, -1, 50);
            byte[] bytes = saveSynth();
            try {
                recall(bytes);
                throw new AssertionError("accepted invalid cycle count " + bad);
            } catch (java.io.IOException expected) { }
        }
    }

    private void longCapture(boolean keys) throws Exception {
        // A 15-cycle progression with a five-second reference outlasts both the old
        // capture limit and the unsigned 16-bit note/gate timestamps.
        int span = 75_000;
        drum(2, 2, 5000);
        synth.synth.keyboard = keys;
        synth.synth.links[0] = new RoutPercLink(2, 15, -1, 0);
        check(synth.armPercCapture(0, 1) && synth.waitingForPhrase(span - 1), "arm one long phrase");
        float x = synth.synth.geometry.siteX[0], y = synth.synth.geometry.siteY[0];
        int offset = 68_123;
        GestureEngine.Lane lane = keys ? synth.beginSynthKey(0, 1, true, span + offset, x, y, .6f)
                : synth.begin(synth.lanes[0], 1, true, span + offset, x, y, .6f);
        check(!synth.keyCaptureLimitReached(2 * span - 1) && !synth.linkedCaptureDone(2 * span - 1),
                "twenty seconds does not stop a long take");
        check(synth.linkedCaptureDone(2 * span) && synth.finishPercCapture(2 * span + 1, true) == 1,
                "capture completes at the selected wrap");
        synth.end(lane, 2 * span + 2, false);
        GestureScenes.Scene restored = recall(saveSynth());
        GestureEngine.Take take = restored.takes[0];
        check(take.duration == span && restored.synth.links[0].cycles == 15, "long phrase length survives recall");
        if (keys) check(take.keys.get(0).strike.time == offset && take.keys.get(0).end == span,
                "late key and held release survive recall");
        else check(take.drawStart == offset && take.drawEnd == span, "late DRAW gate survives recall");
        synth.selectLaneGrid(lane, 0, 2 * span + 3);
        check(recall(saveSynth()).takes[0].duration == span, "unlinked long take still loads");
    }

    private void captureLimits() {
        drum(3, 3, 7500);
        drum(4, 4, 7501);
        synth.synth.links[0] = new RoutPercLink(4, 32, -1, 0);
        check(!synth.armPercCapture(0, 1), "above four minutes is playback only");
        synth.synth.links[0] = new RoutPercLink(3, 32, -1, 0);
        check(synth.armPercCapture(0, 1), "32 repeats at the four-minute limit can record");
    }

    public static void main(String[] args) throws Exception {
        new RoutPercLinkTest().cycleRange();
        new RoutPercLinkTest().longCapture(true);
        new RoutPercLinkTest().longCapture(false);
        new RoutPercLinkTest().captureLimits();
        new RoutPercLinkTest().notes();
        new RoutPercLinkTest().laneTimingChoices();
        new RoutPercLinkTest().filters();
        new RoutPercLinkTest().drawnCursor();
        new RoutPercLinkTest().capture(true);
        new RoutPercLinkTest().capture(false);
        System.out.println("PERC LINK timing, capture and scene checks passed.");
    }
}
