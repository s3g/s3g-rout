package com.s3g.midixy;

import java.util.ArrayList;

final class GestureEngineTest {
    public static void main(String[] args) throws Exception {
        sceneTransport();
        float[] x = {.625f, .75f};
        GestureEngine engine = new GestureEngine();
        byte[] bytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        GestureEngine.Lane first = engine.begin(41, true, 100, x[0], .3f, .5f);
        GestureEngine.Lane second = engine.begin(22, true, 140, x[1], .6f, .25f);
        check(first == engine.lanes[0] && second == engine.lanes[1], "independent lanes");
        check(engine.laneForPointer(22) == second, "stable pointer IDs");
        int length = engine.encodeMidi(bytes, 140);
        int x14 = GestureEngine.to14(x[0]);
        check(cc(bytes, 0, 0, x14 >> 7) && cc(bytes, 3, 32, x14 & 127),
                "Trill MSB/LSB byte order");
        check(value14(bytes, length, 12) == 8192, "live Z");
        check(value14(bytes, length, 13) == 4096, "second finger Z");
        check(hasCc(bytes, length, 80, 127) && hasCc(bytes, length, 81, 127), "touch gates");

        engine.move(first, 200, .25f, .9f, .75f);
        engine.move(second, 190, .1f, .2f, .4f);
        engine.end(first, 220, true);
        length = engine.encodeMidi(bytes, 220);
        check(hasCc(bytes, length, 80, 0) && !hasCc(bytes, length, 81, 0),
                "first release preserves the other finger");
        engine.end(second, 320, true);
        engine.encodeMidi(bytes, 320);
        engine.tick(340);
        length = engine.encodeMidi(bytes, 340);
        check(hasCc(bytes, length, 80, 127) && !hasCc(bytes, length, 81, 127),
                "first loop wraps separately");
        check(value14(bytes, length, 12) > 8192, "replayed Z interpolation");
        engine.tick(400);
        length = engine.encodeMidi(bytes, 400);
        check(hasCc(bytes, length, 81, 127), "second loop wraps on its own clock");
        engine.toggle(first, 400);
        check(!first.playing && !first.gate && second.gate, "independent pause");
        int holdPhase = first.phase;
        engine.tick(443);
        engine.toggle(first, 443);
        check(first.playing && first.phase == holdPhase, "pause preserves playhead");
        engine.clear(first, 443);
        check(engine.begin(31, false, 446, .2f, .3f, .4f) == first, "clear frees lane");
        engine.end(first, 450, true);
        check(first.duration == 0, "live-only gesture creates no loop");

        GestureEngine targeted = new GestureEngine();
        GestureEngine.Lane fifth = targeted.lanes[4];
        check(targeted.begin(fifth, 51, true, 0, .2f, .3f, .4f) == fifth,
                "capture can target a selected empty lane");
        check(targeted.lanes[0].pointer < 0 && targeted.lanes[0].duration == 0,
                "targeted capture leaves earlier empty lanes untouched");
        targeted.move(fifth, 100, .7f, .8f, .9f);
        targeted.end(fifth, 120, true);
        check(fifth.duration == 120 && targeted.begin(fifth, 52, true, 130, 0, 0, 0) == null,
                "occupied lane rejects a new targeted capture");

        GestureEngine full = new GestureEngine();
        for (int i = 0; i < GestureEngine.LANES; i++) {
            check(full.begin(i, false, 10, .5f, .5f, .5f) != null, "six live contacts");
        }
        check(full.begin(99, true, 10, 0, 0, 0) == null, "extra touch leaves lanes intact");
        full.setAnalysisEnabled(true);
        check(full.encodeMidi(bytes, 10) == bytes.length, "six-lane and spatial MIDI frame fits buffer");
        full.pause(20);
        length = full.encodeMidi(bytes, 20);
        for (int i = 0; i < GestureEngine.LANES; i++) {
            check(hasCc(bytes, length, 80 + i, 0), "backgrounding releases every gate");
        }
        testClearRecordedLoops();
        testTransportAndTakeover();
        testPressureNormalization();
        testLivePathBlendAndSpatialOutput();
        testControlLoops();
        testLaneOffsetSliders();
        testChainPause();
        testAutomationSpeeds();
        testAutomationDirections();
        testControlOverdubs();
        testRandomPathsAndCursor();
        testGeneratedGeometry();
        testSmoothedPathFollowing();
        testGroupTransforms();
        testGroupMotion();
        testGroupPlaybackTiming();
        testIndependentGroups();
        testRingScrub();
        testLiveStickOffset();
        testTranslationAndIndividualClear();
        testMidiMaps();
        System.out.println("Gesture engine passed: transport, scrubbing, scenes, automation, groups, and MIDI");
    }

    private static void testMidiMaps() {
        int[] standard = GestureMidiMap.defaults();
        check(GestureMidiMap.validate(standard) == null, "default standard CC map is collision-free");
        int x = GestureMidiMap.index(0, 0);
        int gate = GestureMidiMap.index(0, GestureMidiMap.GATE);
        standard[x] = standard[GestureMidiMap.index(1, 0)];
        String conflict = GestureMidiMap.validate(standard);
        check(conflict != null && conflict.contains("lane 1 X") && conflict.contains("lane 2 X"),
                "CC conflict identifies both assignments");
        standard[x] = 120;
        check(GestureMidiMap.validate(standard) != null, "Channel Mode CC is reserved");
        standard[x] = 31;
        standard[gate] = 86;
        standard[GestureMidiMap.index(0, GestureMidiMap.READY)] = GestureMidiMap.OFF;

        GestureMidiMap seven = new GestureMidiMap(false, standard);
        GestureMidiMap restored = GestureMidiMap.fromPreference(false, seven.preference());
        check(restored.sameOutput(seven) && restored.cc(0, GestureMidiMap.READY) == GestureMidiMap.OFF,
                "custom map and disabled control round-trip");
        check(GestureMidiMap.fromPreference(true, "bad").cc(5, 4) == 29,
                "invalid saved map falls back to automatic Trill pairs");

        GestureEngine engine = new GestureEngine();
        byte[] bytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        engine.setAnalysisEnabled(true);
        GestureEngine.Lane lane = engine.begin(10, true, 0, .5f, .25f, .75f);
        engine.end(lane, 100, true);
        engine.tick(200);
        int originalPhase = lane.phase;
        engine.encodeMidi(bytes, 200);
        int length = engine.changeMidiMap(seven, bytes);
        check(hasCc(bytes, length, 80, 0) && hasCc(bytes, length, 90, 0)
                && value14(bytes, length, 12) == 0, "old paired routing receives releases");
        length = engine.encodeMidi(bytes, 200);
        check(hasCc(bytes, length, 31, 64) && hasCc(bytes, length, 70, 95)
                && hasCc(bytes, length, 86, 127), "7-bit routing sends custom X, Z and gate");
        check(!hasController(bytes, length, 0xb0, 63) && !hasController(bytes, length, 0xb0, 114)
                && !hasController(bytes, length, 0xb1, 32), "no LSB or disabled Ready in 7-bit mode");
        check(lane.playing && lane.gate && lane.phase == originalPhase, "remapping preserves playback");

        standard[gate] = 87;
        length = engine.changeMidiMap(new GestureMidiMap(false, standard), bytes);
        check(hasCc(bytes, length, 86, 0), "active gate is released on the old CC");
        length = engine.encodeMidi(bytes, 200);
        check(hasCc(bytes, length, 87, 127), "active gate is asserted on the replacement CC");
        GestureMidiMap paired = new GestureMidiMap(true, standard);
        length = engine.changeMidiMap(paired, bytes);
        check(hasCc(bytes, length, 87, 0), "switching back retires custom routing");
        length = engine.encodeMidi(bytes, 200);
        check(value14(bytes, length, 0) == 8192 && hasCc(bytes, length, 80, 127)
                && hasController(bytes, length, 0xb1, 32), "restores paired lane and spatial MIDI");
        check(paired.standardCopy()[gate] == 87, "paired mode retains custom routing for later");
    }

    private static boolean hasController(byte[] bytes, int length, int status, int controller) {
        for (int i = 0; i < length; i += 3) {
            if ((bytes[i] & 255) == status && bytes[i + 1] == controller) return true;
        }
        return false;
    }

    private static void testTransportAndTakeover() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Lane lane = engine.begin(1, true, 100, .2f, .4f, .6f);
        engine.move(lane, 200, .8f, .4f, .6f);
        engine.end(lane, 200, true);
        engine.tick(295);
        near(lane.current.x, .35f, "forward playback position");
        engine.setTransport(lane, 2f, GestureEngine.Direction.REVERSE, true, 295);
        near(lane.current.x, .35f, "reverse preserves current position");
        engine.tick(305);
        near(lane.current.x, .23f, "double-speed reverse");
        check(lane.current.vx < 0, "reverse flips velocity");

        lane.placement = new GestureEngine.Placement(.1f, 0, 1, (float) Math.PI / 2, .5f);
        engine.updatePlayback(lane, 305);
        near(lane.current.x, .6f, "rotated and translated x");
        near(lane.current.y, .13f, "rotated y");
        near(lane.current.z, .3f, "scaled z");
        check(lane.current.vy < 0, "placement rotates velocity");
        near(lane.path.get(0).x, .2f, "placement preserves capture");

        check(engine.beginTakeover(lane, 8, 305, .7f, .8f, .9f) == lane, "takeover starts");
        engine.move(lane, 320, .6f, .7f, .8f);
        engine.tick(350);
        near(lane.current.x, .6f, "finger owns loop output");
        check(lane.path.size() == 2, "takeover leaves original points intact");
        engine.end(lane, 381, true);
        check(lane.playing && lane.gate && !lane.overriding, "loop resumes at running clock");
        near(engine.playhead(lane), .93f, "takeover clock keeps advancing");
        engine.setTransport(lane, 1f, GestureEngine.Direction.FORWARD, false, 381);
        engine.tick(423);
        check(lane.gate, "continuous seam retains gate");
        near(lane.current.y, .4f, "continuous seam interpolates path ends");

        engine.setTransport(lane, 1f, GestureEngine.Direction.PING_PONG, false, 423);
        engine.tick(498);
        check(lane.gate && lane.current.vy < 0, "ping-pong reverses at far end");
    }

    private static void testLivePathBlendAndSpatialOutput() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        takes[0] = take(100, .1f, .3f);
        takes[1] = take(200, .5f, .9f);
        takes[2] = take(400, .3f, .7f);
        engine.load(takes, 1000);
        GestureEngine.Lane from = engine.lanes[0], to = engine.lanes[1];
        engine.assignGroup(from, 0, 1000);
        engine.assignGroup(to, 0, 1000);
        engine.setPlacement(to, new GestureEngine.Placement(0, .2f, 1, 0, .5f), 1000);
        engine.tick(1050);
        near(from.current.x, .2f, "zero blend preserves the source");
        float targetX = to.current.x;
        engine.setGroupBlend(.5f, 1050);
        near(from.current.x, .45f, "half blend aligns the 100 ms and 200 ms paths by phase");
        near(from.current.y, .6f, "half blend interpolates Y after target placement");
        near(from.current.z, .375f, "half blend interpolates Z after target gain");
        near(to.current.x, targetX, "target output keeps its own clock");
        engine.setGroupBlend(1, 1050);
        near(from.current.x, .7f, "full blend follows the target shape on the source clock");

        engine.setAnalysisEnabled(true);
        byte[] bytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        int length = engine.encodeMidi(bytes, 1050);
        check(value14(bytes, length, 0) == GestureEngine.to14(.7f), "blended X reaches the source MIDI");
        boolean hasCount = false;
        for (int i = 0; i < length; i += 3) {
            hasCount |= (bytes[i] & 255) == 0xb1 && bytes[i+1] == 80 && bytes[i+2] == 3;
        }
        check(hasCount, "spatial MIDI still tracks the independent lanes on channel 2");

        engine.toggle(to, 1050);
        engine.setGroupBlend(.5f, 1050);
        near(from.current.x, .45f, "a paused target still supplies its path");
        engine.load(engine.snapshot(), engine.snapshotGroupMotions(), engine.snapshotGroupBlends(), 1100);
        engine.tick(1150);
        near(from.current.x, .45f, "scene recall restores the live pair and fader");
        near(from.path.get(0).x, .1f, "the source take is still editable on its original path");
        check(!to.playing, "scene recall preserves the target's independent transport");

        engine.setBlendLane(false, 2, 1150);
        check(engine.activeGroupBlend().to == 1 && engine.activeGroupBlend().amount == .5f,
                "blend picker rejects a lane outside this group");
        engine.assignGroup(engine.lanes[2], 0, 1150);
        engine.setBlendLane(false, 2, 1150);
        check(engine.activeGroupBlend().from == 0 && engine.activeGroupBlend().to == 2,
                "selects the third group member directly");
        engine.setGroupBlend(.25f, 1150);
        engine.setBlendLane(false, 2, 1150);
        check(engine.activeGroupBlend().amount == .25f, "selecting the current endpoint keeps the blend");
        engine.setBlendLane(false, 1, 1150);
        engine.assignGroup(engine.lanes[2], GestureEngine.NO_GROUP, 1150);
        engine.setBlendLane(true, 1, 1150);
        GestureEngine.GroupBlend swapped = engine.activeGroupBlend();
        check(swapped.from == 1 && swapped.to == 0 && swapped.amount == 0,
                "changing endpoints swaps the only pair and resets the fader");
        engine.setGroupBlend(.75f, 1150);
        engine.assignGroup(from, 1, 1150);
        check(engine.activeGroupBlend().to == GestureEngine.NO_LANE && engine.activeGroupBlend().amount == 0,
                "moving an endpoint to another group clears the pair");
        engine.assignGroup(engine.lanes[2], 0, 1150);
        check(engine.activeGroupBlend().to == 2 && engine.activeGroupBlend().amount == 0,
                "assigning a replacement offers a new pair at zero");
        engine.setGroupBlend(.6f, 1150);
        engine.clear(engine.lanes[2], 1150);
        check(engine.activeGroupBlend().to == GestureEngine.NO_LANE && engine.activeGroupBlend().amount == 0,
                "deleting the target clears the pair immediately");
    }

    private static void testPressureNormalization() {
        GestureEngine engine = new GestureEngine();
        ArrayList<GestureEngine.Sample> path = new ArrayList<>();
        path.add(new GestureEngine.Sample(0, .2f, .4f, .2f, 0, 0));
        path.add(new GestureEngine.Sample(40, .3f, .4f, .2f, 0, 0));
        path.add(new GestureEngine.Sample(80, .4f, .4f, .2f, 0, 0));
        path.add(new GestureEngine.Sample(120, .6f, .4f, .8f, 0, 0));
        path.add(new GestureEngine.Sample(160, .7f, .4f, .8f, 0, 0));
        path.add(new GestureEngine.Sample(200, .8f, .4f, .8f, 0, 0));
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        takes[0] = new GestureEngine.Take(path, 200, 1, GestureEngine.Direction.FORWARD,
                true, GestureEngine.Placement.IDENTITY, true);
        engine.load(takes, 0);
        GestureEngine.Lane lane = engine.lanes[0];
        check(engine.normalizeZ(lane, 0), "varying pressure can normalize");
        near(lane.placement.zLow, .2f, "normalization stores smoothed pressure low");
        near(lane.placement.zHigh, .8f, "normalization stores smoothed pressure high");
        near(engine.loopSample(lane, 0, 0).z, 0, "normalization maps smoothed low to zero");
        near(engine.loopSample(lane, 200, 0).z, 1, "normalization maps smoothed high to one");
        float beforeStep = engine.loopSample(lane, 80, 0).z;
        float afterStep = engine.loopSample(lane, 120, 0).z;
        check(beforeStep > 0 && beforeStep < .35f, "normalization smooths into a pressure step");
        check(afterStep > .65f && afterStep < 1, "normalization smooths out of a pressure step");
        near(engine.loopSample(lane, 80, 0).x, .4f, "pressure smoothing preserves X");
        engine.setControls(lane, 1.5f, .3f, 110);
        near(lane.placement.zLow, .2f, "rotation preserves pressure low");
        near(lane.placement.zHigh, .8f, "rotation preserves pressure high");
        GestureEngine.Take[] saved = engine.snapshot();
        engine.load(saved, 200);
        near(engine.lanes[0].placement.zLow, .2f, "snapshot preserves pressure low");
        near(engine.lanes[0].placement.zHigh, .8f, "snapshot preserves pressure high");

        GestureEngine.Lane flat = engine.begin(2, true, 300, .2f, .4f, .5f);
        engine.move(flat, 400, .8f, .6f, .5f);
        engine.end(flat, 400, true);
        check(!engine.normalizeZ(flat, 400), "flat pressure is not amplified");
    }

    private static void testChainPause() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] scene = new GestureEngine.Take[GestureEngine.LANES];
        scene[0] = take(1000, .3f, .7f);
        scene[1] = take(1000, .3f, .7f);
        engine.load(scene, 1000);
        GestureEngine.Lane lane = engine.lanes[0];
        engine.toggle(engine.lanes[1], 1000);
        lane.translation.begin(1000, 0, 0);
        engine.setLaneOffset(lane, .2f, GestureAutomation.FIRST, 1100);
        lane.translation.finish(1200, true);
        int mix = RoutParameterClips.mix(false, 0, RoutParameterClips.PAN);
        engine.clips.startRecording(1000);
        engine.clips.record(mix, 1000, 0, 10);
        engine.clips.record(mix, 1500, 10, 60);
        engine.clips.finishRecording(1500);
        engine.tick(1700);

        GestureEngine.PausedLoops paused = engine.pauseForChain(1700);
        int pathPhase = lane.phase;
        int xyPhase = lane.translation.phase;
        int clipPhase = engine.clips.phase(1700);
        engine.tick(2300);
        check(!lane.playing && !lane.translation.playing && !engine.clips.running()
                && engine.clips.phase(2300) == clipPhase, "chain pause freezes the path and automation clocks");
        engine.resumeForChain(paused, 2300);
        check(lane.playing && lane.translation.playing && engine.clips.running()
                && !engine.lanes[1].playing && lane.phase == pathPhase
                && lane.translation.phase == xyPhase && engine.clips.phase(2300) == clipPhase,
                "chain resume restores the previous phases and only the loops that were playing");
        engine.tick(2340);
        check(lane.phase != pathPhase && lane.translation.phase != xyPhase && engine.clips.phase(2340) != clipPhase,
                "path, transform and clip clocks continue after resuming");
        engine.setLaneOffset(lane, .44f, GestureAutomation.SECOND, 2340);
        GestureEngine.Placement placement = lane.placement;
        GestureAutomation.Take motion = lane.translation.take;
        engine.restartPhrase(2350);
        check(lane.phase == 0 && lane.translation.phase == 0 && engine.clips.phase(2350) == 0,
                "phrase rewind restarts running path, transform and clip playheads together");
        check(lane.placement == placement && lane.translation.take == motion && !engine.lanes[1].playing
                && engine.clips.has(mix), "phrase rewind preserves live placement, recorded automation, and paused paths");
    }

    private static void testLaneOffsetSliders() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] scene = new GestureEngine.Take[GestureEngine.LANES];
        scene[0] = take(1000, .3f, .7f);
        scene[1] = take(1000, .3f, .7f);
        engine.load(scene, 1000);
        GestureEngine.Lane lane = engine.lanes[0];
        engine.setLaneOffset(lane, -.12f, GestureAutomation.FIRST, 1010);
        engine.setLaneOffset(lane, .15f, GestureAutomation.SECOND, 1020);
        near(lane.placement.dx, -.12f, "X modifies the path placement");
        near(lane.current.y, .65f, "Y shifts the live path");
        near(engine.lanes[1].current.y, .5f, "X/Y leave the other path in place");

        lane.translation.begin(1100, 0, 0);
        engine.setLaneOffset(lane, .15f, GestureAutomation.FIRST, 1200);
        lane.translation.finish(1300, true);
        engine.tick(1400);
        near(lane.translation.first, .27f, "recorded X is relative to the base placement");
        near(lane.translation.second, 0, "recording X preserves Y");
        near(lane.placement.dx, -.12f, "recorded X leaves the base placement intact");

        lane.translation.toggle(1400);
        engine.setLaneOffset(lane, -.25f, GestureAutomation.FIRST, 1400);
        near(lane.placement.dx + lane.translation.first, -.25f, "paused automation stays included in the slider value");
        near(lane.placement.dy, .15f, "X edits preserve the saved Y placement");
    }

    private static void testControlLoops() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] scene = new GestureEngine.Take[GestureEngine.LANES];
        scene[0] = take(1000, .3f, .7f);
        scene[1] = take(1000, .3f, .7f);
        engine.load(scene, 1000);
        GestureEngine.Lane lane = engine.lanes[0];
        engine.beginControls(lane, 1100);
        engine.setControls(lane, 2, (float) Math.PI / 2, 1200);
        engine.finishControls(lane, 1300, true);
        check(lane.controls.playing && lane.controls.take.duration == 200, "scale and angle share a take");
        engine.tick(1400);
        near(lane.current.x, .5f, "controls rotate the played path");
        near(lane.current.y, .42f, "controls scale around the path center");
        near(engine.lanes[1].current.y, .5f, "controls affect only the selected lane");
        byte[] bytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        int length = engine.encodeMidi(bytes, 1400);
        check(value14(bytes, length, 6) == GestureEngine.to14(.42f), "transformed Y reaches MIDI");
        engine.tick(1420);
        check(lane.current.vy > 0, "velocity follows the automated output");
        engine.toggle(lane, 1420);
        int stoppedPath = lane.phase;
        engine.tick(1460);
        check(lane.phase == stoppedPath && lane.controls.phase == 160, "path pause leaves controls running");
        engine.editControls(lane, 1460, false);
        engine.toggle(lane, 1460);
        engine.tick(1480);
        check(lane.phase > stoppedPath && lane.controls.phase == 160, "control pause leaves path running");
        GestureAutomation.Take original = lane.controls.take;
        engine.beginControls(lane, 1480);
        engine.setControls(lane, 3, 0, 1495);
        engine.finishControls(lane, 1500, true);
        check(lane.controls.take == original, "short capture preserves previous take");
        engine.beginControls(lane, 1500);
        engine.setControls(lane, 3, 1, 1600);
        engine.finishControls(lane, 1700, false);
        check(lane.controls.take == original, "touch cancellation preserves previous take");
        GestureEngine.Take[] saved = engine.snapshot();
        engine.editControls(lane, 1720, true);
        check(lane.controls.take == null && lane.duration == 1000, "clear controls preserves path");
        near(lane.current.y, .5f, "clear controls restores base placement");
        engine.load(saved, 1800);
        check(lane.controls.take != null && !lane.controls.playing, "scene restores paused controls");
        engine.clearRecordedLoops(1800);
        check(lane.controls.take == null, "clear all removes lane control loops");

        GestureAutomation track = new GestureAutomation(true);
        float start = (float) Math.toRadians(170);
        track.begin(2000, 0, start);
        track.record(2200, 0, -start, GestureAutomation.SECOND);
        track.finish(2200, true);
        track.tick(2300);
        near(track.second, (float) Math.PI, "angle crosses the slider wrap continuously");
        track.tick(2432);
        check(Math.abs(GestureEngine.angleDelta(track.second)) > 3f, "rotation seam stays continuous");
    }

    private static void testControlOverdubs() {
        GestureAutomation track = new GestureAutomation(true);
        track.begin(600, 0, .2f);
        track.record(680, .1f, .6f, GestureAutomation.BOTH);
        track.record(770, -.3f, 1.1f, GestureAutomation.BOTH);
        track.record(900, .2f, 1.9f, GestureAutomation.BOTH);
        track.finish(1000, true);
        GestureAutomation.Take original = track.take;

        track.begin(1120, track.first, track.second);
        track.record(1120, .4f, 0, GestureAutomation.FIRST);
        track.tick(1180);
        near(track.first, .4f, "held slider drives its curve during overdub");
        near(track.second, original.at(180, true).second, "angle keeps playing while scale records");
        track.record(1190, .8f, 0, GestureAutomation.FIRST);
        track.release(1200, GestureAutomation.FIRST);
        track.record(1210, 0, 1.4f, GestureAutomation.SECOND);
        track.release(1260, GestureAutomation.SECOND);
        track.finish(1260, true);
        GestureAutomation.Take overdubbed = track.take;
        check(overdubbed.duration == original.duration && track.phase == 260 && track.playing,
                "overdub preserves the loop length and playback position");
        near(overdubbed.at(119, true).first, original.at(119, true).first, "scale before punch-in");
        near(overdubbed.at(155, true).first, .6f, "scale interpolates between overdub samples");
        near(overdubbed.at(199, true).first, .8f, "scale holds through lift");
        near(overdubbed.at(201, true).first, original.at(201, true).first, "scale frees when its finger lifts");
        near(overdubbed.at(160, true).second, original.at(160, true).second, "previous angle still stored");
        near(overdubbed.at(230, true).second, 1.4f, "later angle gesture overdubbed");
        near(overdubbed.at(270, true).second, original.at(270, true).second, "angle after punch-out");

        track.begin(1420, track.first, track.second);
        track.record(1420, .6f, 0, GestureAutomation.FIRST);
        track.record(1490, .8f, 0, GestureAutomation.FIRST);
        track.finish(1540, true);
        check(track.phase == 76 && track.take.period() == original.period(), "playhead wraps through seam");
        near(track.take.at(419, true).first, overdubbed.at(419, true).first, "previous seam retained");
        near(track.take.at(463, true).first, .6f + .2f * 43 / 70, "overdub stored in the seam");
        near(track.take.at(26, true).first, .8f, "overdub continues after loop wraps");
        near(track.take.at(77, true).first, overdubbed.at(77, true).first, "following region retained");
        near(track.take.at(455, true).second, original.at(455, true).second, "seam keeps untouched angle");

        track.toggle(1550);
        int pausedPhase = track.phase;
        GestureAutomation.Take beforeCancel = track.take;
        track.begin(1600, track.first, track.second);
        track.record(1600, 1, 0, GestureAutomation.FIRST);
        track.tick(1700);
        track.finish(1700, false);
        check(track.take == beforeCancel && track.phase == pausedPhase && !track.playing,
                "cancel restores the paused playhead and previous take");
        track.begin(1800, track.first, track.second);
        track.record(1800, 1, 0, GestureAutomation.FIRST);
        track.finish(1900, true);
        check(!track.playing && track.phase == pausedPhase + 100, "paused overdub ends paused at new phase");
        near(track.take.at(pausedPhase, true).first, 1, "overdub starts at the previous paused phase");
    }

    private static void testAutomationSpeeds() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] scene = new GestureEngine.Take[GestureEngine.LANES];
        scene[0] = take(1000, .2f, .8f);
        engine.load(scene, 0);
        GestureEngine.Lane lane = engine.lanes[0];
        ArrayList<GestureAutomation.Point> points = new ArrayList<>();
        points.add(new GestureAutomation.Point(0, 0, 0));
        points.add(new GestureAutomation.Point(1000, 1, 1));
        GestureAutomation.Take automation = new GestureAutomation.Take(points, 1000, true);
        lane.controls.load(automation, 0);
        lane.translation.load(automation, 0);
        lane.controls.setSpeed(.5f, 0);
        lane.translation.setSpeed(2, 0);
        engine.tick(100);
        check(lane.controls.phase == 50, "scale and rotation can run at half speed");
        check(lane.translation.phase == 200, "XY can run at double speed independently");
        lane.controls.setSpeed(4, 100);
        engine.tick(125);
        check(lane.controls.phase == 150, "rate change preserves the automation playhead");
        check(lane.translation.phase == 250, "other automation clock is unaffected");

        lane.controls.begin(125, lane.controls.first, lane.controls.second);
        lane.controls.record(150, .7f, 0, GestureAutomation.FIRST);
        lane.controls.finish(175, true);
        check(lane.controls.phase == 350 && lane.controls.speed == 4,
                "overdub follows and preserves the adjusted clock");
        GestureEngine.Take[] saved = engine.snapshot();
        engine.load(saved, 500);
        near(engine.lanes[0].controls.speed, 4, "scene snapshot preserves scale/rotate speed");
        near(engine.lanes[0].translation.speed, 2, "scene snapshot preserves XY speed");
    }

    private static void testAutomationDirections() {
        ArrayList<GestureAutomation.Point> points = new ArrayList<>();
        points.add(new GestureAutomation.Point(0, 0, 0));
        points.add(new GestureAutomation.Point(1000, 1, 1));

        GestureAutomation track = new GestureAutomation(false);
        track.load(new GestureAutomation.Take(points, 1000, true), 0);
        track.tick(200);
        track.setDirection(GestureEngine.Direction.REVERSE, 200);
        check(track.phase == 200, "reverse change preserves the automation playhead");
        track.tick(250);
        check(track.phase == 150, "reverse automation runs backward");
        track.setDirection(GestureEngine.Direction.PING_PONG, 250);
        check(track.phase == 150, "ping-pong change preserves the automation playhead");
        track.tick(400);
        check(track.phase == 300, "ping-pong automation advances toward the far endpoint");
        track.tick(1200);
        check(track.phase == 900, "ping-pong automation returns after the far endpoint");
        track.setSpeed(2, 1200);
        track.tick(1250);
        check(track.phase == 800, "ping-pong direction combines with independent speed");

        GestureAutomation reverse = new GestureAutomation(false);
        reverse.load(new GestureAutomation.Take(points, 1000, true, 1,
                GestureEngine.Direction.REVERSE), 0);
        check(reverse.phase == 1000, "saved reverse automation starts at its far endpoint");
        reverse.tick(100);
        check(reverse.phase == 900, "saved reverse automation follows its direction");
        reverse.begin(100, reverse.first, reverse.second);
        reverse.record(120, .75f, reverse.second, GestureAutomation.FIRST);
        reverse.finish(200, true);
        check(reverse.phase == 800 && reverse.direction == GestureEngine.Direction.REVERSE,
                "reverse overdub follows and preserves the directed clock");

        GestureAutomation pingPong = new GestureAutomation(false);
        pingPong.load(new GestureAutomation.Take(points, 1000, true, 1,
                GestureEngine.Direction.PING_PONG), 0);
        pingPong.tick(1000);
        check(pingPong.phase == 1000, "ping-pong reaches the recorded endpoint");
        pingPong.tick(1100);
        check(pingPong.phase == 900, "ping-pong reverses without traversing the seam");

        GestureAutomation.Take saved = reverse.snapshot();
        check(saved.direction == GestureEngine.Direction.REVERSE,
                "automation snapshot preserves direction");
        GestureAutomation restored = new GestureAutomation(false);
        restored.load(saved, 2000);
        check(restored.direction == GestureEngine.Direction.REVERSE,
                "automation load restores direction");
    }

    private static void testRandomPathsAndCursor() {
        GestureEngine engine = new GestureEngine();
        ArrayList<GestureEngine.Sample> anchors = new ArrayList<>();
        anchors.add(new GestureEngine.Sample(0, .3f, .4f, .6f, 0, 0));
        anchors.add(new GestureEngine.Sample(0, .7f, .6f, .6f, 0, 0));
        GestureEngine.Lane lane = engine.generatePath(anchors, .8f, 92, 800, 1000);
        check(lane == engine.lanes[0] && lane.playing && lane.gate, "random path fills the next free lane");
        ArrayList<GestureEngine.Sample> same = GestureGenerator.path(anchors, .8f, 92, 800);
        near(same.get(8).x, lane.path.get(8).x, "random path repeats its seed");
        near(lane.path.get(25).x, .7f, "random path visits the second anchor");
        near(lane.path.get(lane.path.size() - 1).y, .4f, "random path closes at the first anchor");
        check(Math.abs(GestureGenerator.path(anchors, .8f, 93, 800).get(8).x - same.get(8).x) > .001f,
                "different path seeds change the shape between anchors");

        engine.tick(1200);
        engine.setTransport(lane, 1, GestureEngine.Direction.FORWARD, true, 1200);
        engine.tick(1820);
        check(!lane.gate && engine.visibleCursor(lane) != null, "retrigger seam keeps the playhead visible");
        engine.toggle(lane, 1820);
        GestureEngine.Sample pausedCursor = engine.visibleCursor(lane);
        check(pausedCursor != null && !lane.gate, "paused path keeps a hollow playhead visible");
        near(pausedCursor.x, engine.loopSample(lane, engine.playhead(lane) * lane.duration, 0).x,
                "paused playhead stays at its held position");
        GestureEngine.Sample first = lane.path.get(0);
        check(engine.fillRandomPaths(731, .4f, 1900) == 5, "fill uses only free lanes");
        check(lane.path.get(0) == first && !lane.playing, "fill keeps the existing path and transport");
        check(engine.fillRandomPaths(731, .4f, 1900) == 0, "full lanes are preserved");
        GestureEngine fresh = new GestureEngine();
        check(fresh.fillRandomPaths(731, .4f, 1900) == 6, "one action fills six empty lanes");
        for (int i = 1; i < GestureEngine.LANES; i++) {
            GestureEngine.Lane generated = engine.lanes[i];
            check(generated.playing && generated.controls.take == null, "generated paths are ordinary takes");
            near(generated.path.get(0).x, fresh.lanes[i].path.get(0).x, "fill is reproducible for each lane");
        }
    }

    private static void testGeneratedGeometry() {
        GestureEngine.Sample a = new GestureEngine.Sample(0, .25f, .25f, .2f, 0, 0);
        GestureEngine.Sample b = new GestureEngine.Sample(0, .75f, .25f, .8f, 0, 0);
        GestureEngine.Sample c = new GestureEngine.Sample(0, .75f, .75f, .4f, 0, 0);
        java.util.List<GestureEngine.Sample> line = GestureGenerator.polygon(java.util.Arrays.asList(a, b), 2000, 2);
        GestureEngine engine = new GestureEngine();
        GestureEngine.Lane selected = engine.lanes[4];
        check(engine.putGeneratedPath(selected, line, 2000, 100, false) == selected && selected.playing,
                "geometry starts in the selected lane");
        check(engine.lanes[0].duration == 0, "generation leaves other empty lanes untouched");
        for (GestureEngine.Sample point : line) near(point.y, a.y, "the line does not bow");
        near(engine.loopSample(selected, 500, 1).x, .5f, "line travels to the second endpoint");
        near(engine.loopSample(selected, 500, 1).z, .5f, "line interpolates Z between endpoints");
        near(engine.loopSample(selected, 1000, 1).x, b.x, "line reaches the second endpoint");
        near(engine.loopSample(selected, 1500, 1).x, .5f, "line travels back on itself");

        java.util.List<GestureEngine.Sample> triangle = GestureGenerator.polygon(
                java.util.Arrays.asList(a, b, c), 4200, 2);
        check(engine.putGeneratedPath(selected, triangle, 4200, 200, false) == null && selected.duration == 2000,
                "generation needs explicit permission to replace a recorded lane");
        check(engine.putGeneratedPath(selected, triangle, 4200, 200, true) == selected,
                "explicit replacement installs a new shape in the same lane");
        int corners = 0, previous = -1;
        for (GestureEngine.Sample point : triangle) {
            check(point.time > previous, "shape sample times increase strictly");
            previous = point.time;
            if (point.x == b.x && point.y == b.y) {
                near(point.z, b.z, "first corner keeps its Z");
                corners |= 1;
            }
            if (point.x == c.x && point.y == c.y) {
                near(point.z, c.z, "second corner keeps its Z");
                corners |= 2;
            }
        }
        GestureEngine.Sample last = triangle.get(triangle.size() - 1);
        check(corners == 3 && last.time == 4200, "polygon hits its exact corners and ends on time");
        near(last.x, a.x, "polygon closes at the start");
        near(last.z, a.z, "polygon closes at the first vertex's Z");

        engine.begin(engine.lanes[2], 22, true, 500, .3f, .4f, .5f);
        check(engine.putGeneratedPath(engine.lanes[2], line, 2000, 600, true) == null,
                "generation leaves a live capture alone");
    }

    private static void testSmoothedPathFollowing() {
        GestureEngine engine = new GestureEngine();
        ArrayList<GestureEngine.Sample> path = new ArrayList<>();
        path.add(new GestureEngine.Sample(0, 0, .1f, .1f, 0, 0));
        path.add(new GestureEngine.Sample(100, .2f, .7f, .2f, 0, 0));
        path.add(new GestureEngine.Sample(200, .8f, .3f, .8f, 0, 0));
        path.add(new GestureEngine.Sample(300, .9f, .9f, .9f, 0, 0));
        GestureEngine.Take[] scene = new GestureEngine.Take[GestureEngine.LANES];
        scene[0] = new GestureEngine.Take(path, 300, 1, GestureEngine.Direction.FORWARD,
                true, GestureEngine.Placement.IDENTITY, true);
        engine.load(scene, 0);
        GestureEngine.Lane lane = engine.lanes[0];
        GestureEngine.Sample curved = engine.loopSample(lane, 125, 1);
        check(Math.abs(curved.x - .35f) > .005f,
                "Catmull path following softens the linear segment");
        check(curved.x >= .2f && curved.x <= .8f && curved.y >= .3f && curved.y <= .7f,
                "Catmull smoothing stays inside the recorded segment bounds");
        check(Math.abs(curved.z - .35f) > .005f && curved.z >= .2f && curved.z <= .8f,
                "bounded Catmull smoothing also follows recorded pressure");
        near(engine.loopSample(lane, 100, 1).x, .2f,
                "smoothed path still passes through each recorded point");
        near(engine.loopSample(lane, 100, 1).z, .2f,
                "smoothed pressure still passes through each recorded point");
    }

    private static void testGroupTransforms() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        takes[0] = take(1000, .2f, .4f);
        takes[1] = take(1000, .6f, .8f);
        takes[2] = take(1000, .3f, .7f);
        engine.load(takes, 100);
        GestureEngine.Lane a = engine.lanes[0], b = engine.lanes[1], c = engine.lanes[2];
        a.group = b.group = 0;
        check(engine.groupSize() == 2, "individual lanes can form a group");
        float[] center = engine.groupCenter();
        near(center[0], .5f, "shared pivot uses the group bounds");
        near(center[1], .5f, "shared pivot Y");
        engine.transformGroup(center[0], center[1], .1f, -.1f, .5f, (float) Math.PI / 2, 100);
        near(a.current.x, .6f, "group shifts and rotates the first path");
        near(a.current.y, .25f, "group scales first path around the common pivot");
        near(b.current.x, .6f, "group shifts the second path by the same transform");
        near(b.current.y, .45f, "spacing scales between selected paths");
        near(c.current.x, .3f, "group preserves unselected path");
        near(a.groupPose.localX(a.current.x, a.current.y), .2f,
                "screen coordinates map back to the local path after grouping");
        byte[] midi = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        int length = engine.encodeMidi(midi, 100);
        check(value14(midi, length, 6) == GestureEngine.to14(.25f), "group Y reaches paired MIDI");

        a.translation.begin(200, 0, 0);
        a.translation.record(300, .2f, 0, GestureAutomation.BOTH);
        a.translation.finish(400, true);
        engine.tick(500);
        near(a.current.x, .6f, "the group rotates an existing XY motion");
        near(a.current.y, .39f, "group scale multiplies local XY automation");
        GestureEngine.Take[] saved = engine.snapshot();
        engine.load(saved, 600);
        check(engine.groupSize() == 2 && a.translation.take != null, "scene retains group and local tracks");
        near(a.current.y, .25f, "scene restores the group pose");
        engine.clear(b, 1100);
        check(engine.groupSize() == 1 && a.playing, "clearing one path removes only that group member");

        engine.load(takes, 900);
        engine.setPlacement(a, new GestureEngine.Placement(.9f, 0, 1, 0, 1), 900);
        near(a.current.x, 1f, "ungrouped MIDI clips at the edge");
        a.group = 0;
        engine.transformGroup(.5f, .5f, -.3f, 0, 1, 0, 900);
        near(a.current.x, .8f, "pulling a group back through the edge restores its coordinates");
    }

    private static void testGroupMotion() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        takes[0] = take(1000, .2f, .4f);
        takes[1] = take(1000, .6f, .8f);
        takes[2] = take(1000, .3f, .7f);
        engine.load(takes, 100);
        GestureEngine.Lane a = engine.lanes[0], b = engine.lanes[1], c = engine.lanes[2];
        a.group = b.group = 0;
        GestureGroupMotion motion = engine.activeGroupMotion();
        motion.begin(.5f, .5f, 200);
        motion.move(.1f, -.1f, .5f, (float) Math.PI / 2, 300);
        motion.finish(500, true);
        check(motion.playing() && motion.duration() == 300, "group records all four controls as one loop");
        engine.tick(600);
        near(a.current.x, .6f, "group motion shifts the lanes in MIDI X");
        near(a.current.y, .3f, "group motion rotates and scales the first lane");
        near(b.current.y, .5f, "group motion keeps the scaled spacing between lanes");
        near(c.current.x, .5f, "group motion leaves other path output alone");
        check(a.groupPose == GestureEngine.Placement.IDENTITY, "capture leaves base group placement intact");

        GestureGroupMotion.State original = motion.snapshot();
        motion.begin(.6f, .6f, 630);
        motion.move(.05f, 0, 1, 0, 650);
        motion.finish(740, true);
        GestureGroupMotion.State overdub = motion.snapshot();
        check(overdub.translation.duration == original.translation.duration
                && overdub.shape.duration == original.shape.duration,
                "group overdub keeps both parts on the original transport");
        near(overdub.translation.at(150, false).first, .15f, "group overdub adds just the touched X");
        near(overdub.translation.at(150, false).second, -.1f, "group overdub preserves the untouched Y");
        near(overdub.shape.at(150, true).second, original.shape.at(150, true).second,
                "drag overdub leaves rotation intact");
        near(overdub.pivotX, .5f, "overdub uses the existing pivot");

        motion.toggle(750);
        check(!motion.playing(), "group motion pauses independently");
        motion.begin(.5f, .5f, 800);
        motion.move(.02f, 0, 1, 0, 840);
        motion.finish(970, true);
        check(!motion.playing() && motion.duration() == 300, "paused overdub stays paused");
        near(motion.pose.angle, overdub.shape.at(56, true).second,
                "paused overdub keeps the untouched shape at the same phase");
        float x = engine.loopSample(a, 0, 1).x, y = engine.loopSample(a, 0, 1).y;
        engine.transformGroup(.5f, .5f, .05f, -.04f, 1, 0, 970);
        near(engine.loopSample(a, 0, 1).x, x + .05f, "manual drag follows screen X above held motion");
        near(engine.loopSample(a, 0, 1).y, y - .04f, "manual drag follows screen Y above held motion");

        GestureEngine.Take[] saved = engine.snapshot();
        GestureGroupMotion.State[] savedMotions = engine.snapshotGroupMotions();
        engine.load(saved, savedMotions, null, 1000);
        check(motion.hasTake() && !motion.playing() && engine.groupSize() == 2,
                "scene restores the group take and its transport state");
        motion.begin(.5f, .5f, 1100);
        motion.finish(1300, true);
        near(motion.snapshot().translation.at(150, false).first,
                savedMotions[0].translation.at(150, false).first, "still touch preserves previous group take");
        engine.clearRecordedLoops(1800);
        check(!motion.hasTake(), "clear all removes group motion");

        motion.begin(.5f, .5f, 2000);
        motion.move(.1f, .2f, 1, 0, 2100);
        motion.finish(2200, true);
        check(motion.snapshot().shape.duration == 200, "drag-only recording creates a synchronized shape track");
    }

    private static void testGroupPlaybackTiming() {
        GestureGroupMotion motion = new GestureGroupMotion();
        motion.begin(.5f, .5f, 0);
        motion.move(.2f, 0, 1, .4f, 250);
        motion.finish(1000, true);

        motion.setSpeed(2, 1100);
        check(motion.translation().phase == 100 && motion.shape().phase == 100,
                "changing group rate keeps both playheads at the current position");
        motion.tick(1150);
        check(motion.translation().phase == 200 && motion.shape().phase == 200,
                "both group tracks play at the new rate");
        motion.setDirection(GestureEngine.Direction.REVERSE, 1150);
        check(motion.translation().phase == 200 && motion.shape().phase == 200,
                "changing group direction preserves the current position");
        motion.tick(1200);
        check(motion.translation().phase == 100 && motion.shape().phase == 100,
                "both group tracks run in reverse");
        motion.setDirection(GestureEngine.Direction.PING_PONG, 1200);
        motion.tick(1700);
        check(motion.translation().phase == 900 && motion.shape().phase == 900,
                "both group tracks bounce together");
        motion.toggle(1700);
        motion.setSpeed(.5f, 1800);
        motion.setDirection(GestureEngine.Direction.REVERSE, 1800);
        motion.tick(1950);
        check(motion.translation().phase == 900 && motion.shape().phase == 900 && !motion.playing(),
                "adjusting group playback settings while paused keeps the playheads still");
        motion.toggle(2000);
        motion.tick(2100);
        check(motion.translation().phase == 850 && motion.shape().phase == 850,
                "resuming uses the new rate and direction");

        motion.begin(.5f, .5f, 2100);
        motion.move(0, 0, 1.1f, -.1f, 2200);
        motion.finish(2360, true);
        check(motion.translation().phase == 720 && motion.shape().phase == 720,
                "overdubbing only one group track preserves the shared clock at a non-default rate");
        GestureGroupMotion.State saved = motion.snapshot();
        motion.load(saved, 2500);
        motion.tick(2700);
        check(motion.translation().phase == 900 && motion.shape().phase == 900,
                "scene recall restores the group's rate and direction on both tracks");
    }

    private static void testIndependentGroups() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        takes[0] = take(1000, .2f, .2f);
        takes[1] = take(1000, .4f, .4f);
        takes[2] = take(1000, .6f, .6f);
        engine.load(takes, 0);
        GestureEngine.Lane a = engine.lanes[0], b = engine.lanes[1], c = engine.lanes[2];
        a.group = 0;
        b.group = 1;
        GestureGroupMotion first = engine.activeGroupMotion();
        first.begin(.2f, .5f, 100);
        first.move(.15f, 0, 1, 0, 200);
        first.finish(400, true);
        engine.activeGroup = 1;
        GestureGroupMotion second = engine.activeGroupMotion();
        second.begin(.4f, .5f, 410);
        second.move(-.1f, 0, 1, 0, 510);
        second.finish(810, true);

        engine.tick(950);
        near(a.current.x, .35f, "inactive editor group still transforms its own lane");
        near(b.current.x, .3f, "second group applies only its motion");
        near(c.current.x, .6f, "unassigned lane is unchanged");
        check(first.translation().phase != second.translation().phase, "each group has its own clock");
        check(second.translation().phase == second.shape().phase, "both tracks share their group clock");
        first.toggle(950);
        engine.tick(980);
        check(!first.playing() && second.playing(), "pausing one group leaves the other running");
        first.setSpeed(2, 980);
        first.setDirection(GestureEngine.Direction.REVERSE, 980);
        check(second.translation().speed == 1 && second.translation().direction == GestureEngine.Direction.FORWARD,
                "changing one group's timing leaves the other group's settings alone");

        engine.load(engine.snapshot(), engine.snapshotGroupMotions(), null, 1000);
        check(a.group == 0 && b.group == 1 && c.group == GestureEngine.NO_GROUP,
                "loading a scene restores one group assignment per lane");
        check(first.duration() == 300 && !first.playing() && second.duration() == 400 && second.playing(),
                "loading a scene restores each group's take and play state");

        b.group = 0;
        engine.tick(1150);
        near(engine.loopSample(b, 0, 1).x, .4f + first.pose.dx,
                "reassignment replaces the previous group's transform");
        engine.pause(1200);
        check(!second.playing(), "pausing engine pauses every group");
        engine.clearRecordedLoops(1200);
        check(!first.hasTake() && !second.hasTake() && b.group == GestureEngine.NO_GROUP,
                "clearing all removes every group take and assignment");
    }

    private static void testRingScrub() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        takes[0] = take(1000, .25f, .75f);
        takes[1] = take(1600, .6f, .8f);
        takes[2] = take(1000, .3f, .7f);
        engine.load(takes, 100);
        GestureEngine.Lane a = engine.lanes[0], b = engine.lanes[1], c = engine.lanes[2];
        check(engine.beginScrub(a, 10, 250), "playing ring can be held");
        check(!engine.beginScrub(a, 12, 260), "a second finger cannot steal a held ring");
        engine.tick(350);
        near(engine.playhead(a), .15f, "holding a ring freezes its current playhead");
        near(engine.playhead(b), .15625f, "other rings continue on their own clocks");
        check(engine.beginScrub(b, 11, 350), "two rings can be held together");
        engine.scrubTo(a, .8f, 400, true);
        near(a.current.x, .65f, "scrub plays the same path coordinates");
        near(engine.playhead(b), .15625f, "scrubbing one ring leaves the other touch alone");
        engine.scrubTo(b, .55f, 410, true);
        engine.endScrub(a, 420);
        engine.tick(470);
        near(engine.playhead(a), .85f, "released ring resumes from the scrubbed position");
        near(engine.playhead(b), .55f, "other held ring stays stopped");
        engine.endScrub(b, 470);

        engine.toggle(c, 480);
        check(engine.beginScrub(c, 14, 490) && !c.gate, "pressing a paused ring is silent");
        engine.scrubTo(c, .65f, 500, false);
        engine.endScrub(c, 500);
        near(engine.playhead(c), .65f, "needle drop cues a paused ring");
        check(!c.playing && !c.gate, "cueing leaves the transport paused");
        check(engine.beginScrub(c, 15, 550), "paused ring can be auditioned");
        engine.scrubTo(c, -.05f, 565, true);
        near(engine.playhead(c), .95f, "scrub crosses the start line");
        engine.scrubTo(c, .45f, 580, true);
        byte[] midi = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        int length = engine.encodeMidi(midi, 580);
        check(hasCc(midi, length, 82, 127) && value14(midi, length, 2) == GestureEngine.to14(.48f),
                "paused scratch emits paired position data and a gate while held");
        engine.endScrub(c, 580);
        length = engine.encodeMidi(midi, 580);
        check(!c.playing && hasCc(midi, length, 82, 0), "release of paused scratch lowers the gate");

        engine.setTransport(a, 1, GestureEngine.Direction.REVERSE, true, 600);
        check(engine.beginScrub(a, 16, 605), "reverse lane can be scratched");
        engine.scrubTo(a, .7f, 610, true);
        engine.endScrub(a, 615);
        engine.tick(665);
        near(engine.playhead(a), .65f, "release preserves the original reverse direction");
        check(engine.beginScrub(b, 17, 670), "scratch can be interrupted by backgrounding");
        engine.pause(690);
        check(b.scrubPointer < 0 && !b.gate && b.duration == 1600, "backgrounding releases ring and keeps take");
    }

    private static void testLiveStickOffset() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Lane lane = engine.begin(1, true, 100, .5f, .5f, .6f);
        GestureEngine.Lane other = engine.begin(2, true, 100, .2f, .3f, .4f);
        engine.move(lane, 400, .5f, .5f, .6f);
        engine.move(other, 400, .2f, .3f, .4f);
        engine.end(lane, 500, true);
        engine.end(other, 500, true);
        engine.tick(580);
        engine.setLiveOffset(lane, 1, -1, 580);
        engine.tick(596);
        check(lane.current.x > .5f && lane.current.x < .75f && lane.current.y < .5f,
                "stick moves the selected output in both axes with smoothing");
        check(lane.current.vx > 0 && lane.current.vy < 0, "stick motion contributes to output velocity");
        near(other.current.x, .2f, "live offset leaves the other lane alone");
        near(engine.loopSample(lane, 100, 0).x, .5f, "source path retains its original position");
        near(engine.snapshot()[0].path.get(0).y, .5f, "live offset stays out of the scene");

        byte[] midi = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        int length = engine.encodeMidi(midi, 596);
        check(value14(midi, length, 0) == GestureEngine.to14(lane.current.x)
                        && value14(midi, length, 6) == GestureEngine.to14(lane.current.y),
                "live offset reaches the existing X and Y CC assignments");

        float heldX = lane.current.x;
        engine.setLiveOffset(lane, 0, 0, 596);
        engine.tick(612);
        check(lane.current.x > .5f && lane.current.x < heldX, "letting go moves the path smoothly toward center");
        for (int now = 628; now <= 932; now += 16) engine.tick(now);
        near(lane.current.x, .5f, "released stick returns exactly to the original path");
        near(lane.current.y, .5f, "released stick recenters both axes");
        near(lane.current.vx, 0, "settled offset emits no residual velocity");

        engine.toggle(lane, 932);
        engine.setLiveOffset(lane, -1, 0, 932);
        engine.tick(948);
        check(!lane.gate && engine.visibleCursor(lane).x < .5f,
                "a paused lane previews the offset without opening its gate");
        check(engine.beginScrub(lane, 8, 948), "scrub can start with the offset engaged");
        engine.scrubTo(lane, .4f, 964, true);
        check(lane.gate && lane.current.x < .5f, "scrubbing shares the live path output");
        engine.endScrub(lane, 980);
        check(!lane.gate && !lane.playing, "ending scrub leaves the lane paused");
    }

    private static void testTranslationAndIndividualClear() {
        GestureEngine engine = new GestureEngine();
        GestureEngine.Take[] scene = new GestureEngine.Take[GestureEngine.LANES];
        scene[0] = take(1000, .3f, .7f);
        scene[1] = take(1000, .3f, .7f);
        engine.load(scene, 100);
        GestureEngine.Lane first = engine.lanes[0], second = engine.lanes[1];
        first.translation.begin(200, 0, 0);
        first.translation.record(300, .15f, -.1f, GestureAutomation.BOTH);
        first.translation.finish(400, true);
        engine.tick(500);
        near(first.current.x - second.current.x, .15f, "translation moves the played X");
        near(first.current.y - second.current.y, -.1f, "translation moves the played Y");
        near(GestureEngine.controlScale(first), 1f, "translation preserves scale");
        near(GestureEngine.controlAngle(first), 0, "translation preserves angle");
        byte[] midi = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        int length = engine.encodeMidi(midi, 500);
        check(value14(midi, length, 6) == GestureEngine.to14(.4f), "translated Y reaches paired MIDI");
        engine.load(engine.snapshot(), 800);
        check(first.translation.take != null, "translation survives scene recall");
        engine.clear(first, 800);
        check(first.duration == 0 && first.translation.take == null && !first.gate,
                "clear path removes that lane and releases the gate");
        check(second.duration == 1000 && second.gate, "clear path leaves the other lane intact");
    }

    private static GestureEngine.Take take(int length, float start, float end) {
        ArrayList<GestureEngine.Sample> path = new ArrayList<>();
        path.add(new GestureEngine.Sample(0, start, .5f, .5f, 0, 0));
        path.add(new GestureEngine.Sample(length, end, .5f, .5f, 0, 0));
        return new GestureEngine.Take(path, length, 1f, GestureEngine.Direction.FORWARD,
                true, GestureEngine.Placement.IDENTITY, true);
    }

    private static void near(float actual, float want, String what) {
        check(Math.abs(actual - want) < .001f, what + ": " + actual + " != " + want);
    }

    private static void testClearRecordedLoops() {
        GestureEngine engine = new GestureEngine();
        byte[] bytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
        GestureEngine.Lane playing = engine.begin(1, true, 10, .4f, .5f, .6f);
        GestureEngine.Lane paused = engine.begin(2, true, 15, .5f, .6f, .7f);
        engine.end(playing, 110, true);
        engine.end(paused, 125, true);
        engine.toggle(paused, 200);
        GestureEngine.Lane recording = engine.begin(3, true, 201, .6f, .7f, .8f);
        engine.tick(205);
        int length = engine.encodeMidi(bytes, 205);
        check(hasCc(bytes, length, 80, 127) && hasCc(bytes, length, 82, 127),
                "playing and recording lanes are sounding");

        engine.clearRecordedLoops(205);
        length = engine.encodeMidi(bytes, 205);
        check(playing.duration == 0 && playing.path.isEmpty() && !playing.playing,
                "clear all erases playing loop");
        check(paused.duration == 0 && paused.path.isEmpty(), "clear all erases paused loop");
        check(hasCc(bytes, length, 80, 0) && value14(bytes, length, 12) == 0,
                "clear all releases playback gate and Z");
        check(recording.pointer == 3 && recording.capturing && recording.gate
                && !hasCc(bytes, length, 82, 0), "clear all preserves current recording");
        engine.end(recording, 310, true);
        check(recording.playing && recording.duration == 109, "recording can finish");
    }

    private static boolean cc(byte[] bytes, int offset, int controller, int value) {
        return (bytes[offset] & 255) == 0xb0
                && bytes[offset + 1] == controller && bytes[offset + 2] == value;
    }

    private static boolean hasCc(byte[] bytes, int length, int controller, int value) {
        for (int offset = 0; offset < length; offset += 3) {
            if (cc(bytes, offset, controller, value)) return true;
        }
        return false;
    }

    private static int value14(byte[] bytes, int length, int controller) {
        for (int offset = 0; offset + 6 <= length; offset += 3) {
            if (bytes[offset + 1] == controller && bytes[offset + 4] == controller + 32) {
                return (bytes[offset + 2] << 7) | bytes[offset + 5];
            }
        }
        throw new AssertionError("No 14-bit CC " + controller);
    }

    private static void sceneTransport() throws java.io.IOException {
        GestureEngine[] banks = new GestureEngine[GestureEngine.MIDI_BANKS];
        for (int i=0; i<banks.length; i++) banks[i] = new GestureEngine(i);
        GestureEngine a = banks[0], b = banks[1];
        a.putGeneratedPath(a.lanes[0], GestureGenerator.path(GestureGenerator.anchors(11, 0), .1f, 11, 500), 500, 100, false);
        a.putGeneratedPath(a.lanes[1], GestureGenerator.path(GestureGenerator.anchors(22, 1), .1f, 22, 900), 900, 100, false);
        b.putGeneratedPath(b.lanes[2], GestureGenerator.path(GestureGenerator.anchors(33, 2), .1f, 33, 700), 700, 100, false);
        a.setTransport(a.lanes[1], .5f, GestureEngine.Direction.REVERSE, false, 110);
        a.toggle(a.lanes[1], 120);
        check(GestureEngine.togglePathTransport(banks, false, 150), "global pause");
        check(!GestureEngine.anyPathPlaying(banks) && !a.lanes[0].gate, "global pause silences output");
        GestureScenes.Scene[] bankScenes = new GestureScenes.Scene[GestureEngine.MIDI_BANKS];
        for (int i = 0; i < banks.length; i++) {
            GestureEngine bank = banks[i];
            bankScenes[i] = new GestureScenes.Scene(bank.snapshot(), 40, bank.snapshotGroupMotions(), bank.snapshotGroupBlends());
        }
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        GestureScenes.write(new java.io.DataOutputStream(bytes), GestureScenes.Scene.withBanks(bankScenes, 0));
        GestureScenes.Scene scene = GestureScenes.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
        check(scene.bank(0).takes[0].playing && !scene.bank(0).takes[1].playing && scene.bank(1).takes[2].playing,
                "scene file preserves two enabled paths across banks and the individually stopped path");
        check(scene.bank(0).takes[1].speed == .5f && scene.bank(0).takes[1].direction == GestureEngine.Direction.REVERSE,
                "stopped path retains rate and direction");
        RoutSceneChain.Step step = new RoutSceneChain.Step("scene", "Scene", 1).withRepeats(2);
        RoutSceneChain chain = new RoutSceneChain(java.util.Collections.singletonList(step), false);
        double[] phrases = RoutSceneChain.resolvePhrases(chain, java.util.Collections.singletonList(scene), 120);
        check(phrases[0] > 0, "Auto phrase resolves a globally paused save");
        for (int i = 0; i < banks.length; i++) {
            GestureScenes.Scene saved = scene.bank(i);
            banks[i].load(saved.takes, saved.groupMotions, saved.groupBlends, 300);
            banks[i].tick(330);
        }
        check(a.lanes[0].playing && a.lanes[0].gate && !a.lanes[1].playing && !a.lanes[1].gate
                && b.lanes[2].playing && b.lanes[2].gate, "chain recall gates only the enabled paths");
        GestureEngine.PausedLoops held = a.pauseForChain(350);
        check(!a.lanes[0].gate && a.snapshot()[0].playing, "saving during chain pause keeps enabled state");
        a.resumeForChain(held, 370);
        a.pause(390);
        a.pause(400);
        b.pause(400);
        check(!GestureEngine.togglePathTransport(banks, true, 410) && a.lanes[0].playing && !a.lanes[1].playing
                && b.lanes[2].playing, "chain stop or a repeated lifecycle pause preserves the resume set");
        a.toggle(a.lanes[0], 420);
        check(!a.snapshot()[0].playing && !a.snapshot()[1].playing, "individually stopped scene stays silent");
        a.load(scene.bank(0).takes, 500);
        a.pause(510);
        a.clear(a.lanes[0], 510);
        check(a.snapshot()[0] == null && !a.lanes[0].transportHeld, "deleted path cannot be reactivated");
        System.out.println("PASS: scene transport, paused save/recall, chain gating, Auto phrase and silent paths");
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }
}
