package com.s3g.midixy;

public final class RoutDj44Test implements RoutDj44.Host {
    private final GestureEngine[] banks = new GestureEngine[8];
    private final int[][] leds = new int[2][128];
    private RoutBankGroups group = RoutBankGroups.DIRECT;
    private RoutDj44 dj;
    private long now = 500;
    private int main = 100;
    private boolean feedbackAvailable = true;
    private int sent, sceneDelta, loads, focusUpdates;

    private int reveals, shownBank, shownStrip, pickup;
    private RoutDj44.FollowPage page, openPage;
    private String control;

    public static void main(String[] args) {
        clearLastPlayingPath(false);
        clearLastPlayingPath(true);
        new RoutDj44Test().ringsAndMidi();
        new RoutDj44Test().groupRewind();
        new RoutDj44Test().groupLoopControls();
        new RoutDj44Test().shiftBankDisplay();
        new RoutDj44Test().feedbackRecovery();
        new RoutDj44Test().groupFaderBars();
        new RoutDj44Test().bankGroupsAndPanels();
        new RoutDj44Test().followControls();
        new RoutDj44Test().exercise();
        System.out.println("DJ44 mapping, mixed banks, transport, pickup and feedback passed");
    }

    private static void clearLastPlayingPath(boolean separateBanks) {
        GestureEngine first = new GestureEngine(0);
        GestureEngine second = separateBanks ? new GestureEngine(1) : first;
        GestureEngine[] banks = separateBanks ? new GestureEngine[]{first, second} : new GestureEngine[]{first};
        GestureEngine.GroupLoop loop = new GestureEngine.GroupLoop(banks, 1);
        RoutBankGroups groups = RoutBankGroups.DIRECT;
        check(loop.availability(groups) == GestureEngine.GroupLoop.Availability.UNASSIGNED, "empty group");
        groups = groups.assign(0, 1);
        if (separateBanks) groups = groups.assign(1, 1);
        check(loop.availability(groups) == GestureEngine.GroupLoop.Availability.IDLE, "assigned group is idle");
        java.util.List<GestureEngine.Sample> path = java.util.Arrays.asList(
                new GestureEngine.Sample(0, 0, .25f, .5f, 1, 0),
                new GestureEngine.Sample(1000, 1, .75f, .5f, 1, 0));
        GestureEngine.Lane playing = first.lanes[0], paused = second.lanes[1];
        first.putGeneratedPath(playing, path, 1000, 0, true);
        second.putGeneratedPath(paused, path, 1000, 0, true);
        check(loop.availability(groups) == GestureEngine.GroupLoop.Availability.READY, "capture available");
        loop.markIn(groups, 100);
        loop.markOut(500);
        second.toggle(paused, 550);
        first.clear(playing, 600);
        check(loop.active() && loop.availability(groups) == GestureEngine.GroupLoop.Availability.IDLE,
                "clearing the last playing path retains paused members");
        loop.markIn(groups, 800);
        second.toggle(paused, 835);
        second.tick(835);
        check(loop.active() && Math.abs(second.playhead(paused) - .2f) < .001f, "idle time does not advance the loop");
    }

    private void ringsAndMidi() {
        setup();
        group = group.split();
        GestureEngine.GroupLoop[] loops = {new GestureEngine.GroupLoop(banks,1), new GestureEngine.GroupLoop(banks,2)};
        dj = new RoutDj44(banks,this,loops);
        for (int b : new int[]{0,1,4}) {
            GestureEngine bank = banks[b];
            GestureEngine.Lane lane = bank.lanes[0];
            if (!lane.playing) bank.toggle(lane,now);
        }
        loops[0].markIn(group,now);
        now += 240;
        press(0,46);
        check(loops[0].active() && banks[1].bankLoop.active() && !banks[4].bankLoop.active(),"Rings In and DJ Out share G1");
        loops[0].resize(-1,++now);
        check(loops[0].size.divisions==1,"Rings resize");
        dj.refresh();
        check(leds[0][84]==127,"active loop LED");
        press(0,46);
        check(!loops[0].active(), "Out exits");
        press(0,84);
        check(loops[0].active(),"size press recalls touch loop");
        for (int i = 0; i < banks.length; i++) {
            if (group.group(i) != 1) continue;
            for (GestureEngine.Lane lane : banks[i].lanes) if (lane.playing) banks[i].toggle(lane, ++now);
        }
        press(0, 44); // An idle MIDI In cannot take ownership of a touch loop.
        dj.disconnect(++now);
        check(loops[0].active(),"touch loop survives controller disconnect");
        group = group.assign(1,0);
        dj.groupAssignmentsChanged(group,++now);
        check(!banks[1].bankLoop.marked() && banks[0].bankLoop.active(),"reassignment releases only the departing bank");
    }

    private void setup() {
        for (int i = 0; i < banks.length; ++i) {
            GestureEngine bank = banks[i] = new GestureEngine(i);
            if (i % 3 == 1) {
                bank.synth = new RoutSynth();
                bank.synth.enabled = true;
            } else {
                bank.percussion = new RoutPercussion();
                bank.percussion.enabled = true;
                bank.percussion.sampler.enabled = i % 3 == 2;
            }
            group = group.assign(i, i == 7 ? 0 : (i % 2 + 1));
            bank.fillRandomPaths(42, .5f, 10);
        }
        dj = new RoutDj44(banks, this);
    }

    private void exercise() {
        setup();
        group = group.split();
        loopSizeBounds();
        bankLoopTransport();
        bankLoopDrumCrossings();
        bankLoopSynthGates();
        mainOutput();
        regionCrossings();
        transportDisplay();
        displayAndFocus();
        sharedStripFocus();
        directStripKeys();
        dj.refresh();
        check(leds[0][26] == 1 && leds[1][26] == 1 && leds[1][27] == 5, "P1 on both decks, right bank E");
        int count = sent;
        dj.refresh();
        check(sent == count, "idle feedback is silent");
        cc(0, 22, 15);
        check(group.one == 100, "pickup protects group");
        cc(0, 22, 127); cc(0, 22, 40);
        cc(1, 22, 127); cc(1, 22, 65);
        cc(0, 92, 64); cc(0, 92, 127);
        press(0, 52);
        check(!group.enabled && group.muted(1) && group.one == 31 && group.two == 51 && group.cross == 100, "group controls");
        dj.refresh();
        check(leds[0][52] == 127 && leds[1][52] == 0, "independent Kill feedback");
        press(0, 52);
        group = group.fade(true, group.cross);
        globalChannelInput();
        check(group.group(2) == 1 && group.group(4) == 2 && group.group(7) == 2,
                "standard split keeps its group assignments");
        for (int bank = 0; bank < 8; ++bank) {
            int deck = bank / 4, column = bank % 4;
            cc(deck, 2 + 2 * column, 127); cc(deck, 2 + 2 * column, 68);
            press(deck, 30 + 2 * column);
            GestureEngine b = banks[bank];
            check(b.bankMuted && (b.synthMode() ? b.synth.bankLevel : b.percussion.bankLevel) == 54,
                    "fixed bank controls " + bank);
        }

        press(0, 78); // wrap P1 to P6
        dj.refresh();
        check(leds[0][26] == 6 && leds[1][26] == 1, "independent path displays");
        boolean other = banks[0].lanes[0].playing, initial = banks[0].lanes[5].playing;
        cc(0, 56, 127); cc(0, 56, 127); cc(0, 56, 0);
        check(banks[0].lanes[5].playing != initial && banks[0].lanes[0].playing == other, "one toggle per press");
        check(banks[4].lanes[5].playing == initial, "other bank's transport unaffected");
        press(0, 81); // B is the next SYNTH bank in Group 1
        press(0, 80);
        cc(0, 18, 64); cc(0, 18, 100);
        check(banks[1].synth.mix[0][RoutParameterClips.PAN] == 58
                && banks[1].synth.mix[1][RoutParameterClips.PAN] == 0, "left deck edits synth");
        cc(0, 25, 1);
        check(dj.focusLabel(0).equals("B:P2 MIX · P2"), "strip can also select the playing path");
        cc(0, 25, 1);
        cc(0, 12, 64); cc(0, 12, 127);
        check(banks[1].synth.equalizers[2].gain(RoutMixerEq.Band.HIGH) == 12, "High EQ on synth strip 3");
        cc(0, 20, 60); cc(0, 20, 127);
        check(banks[1].synth.equalizers[2].midStep == RoutMixerEq.MAX_MID_STEP, "Filter sweeps mid frequency");
        press(0, 83);
        cc(0, 16, 0); cc(0, 16, 127);
        check(banks[1].synth.ensembleSends[2] == 100, "low knob is synth ensemble send");
        cc(0, 20, 0); cc(0, 20, 127);
        check(banks[1].synth.duckKeys[2] == 100 && banks[1].synth.routes[2].key == 1f
                && banks[1].synth.equalizers[2].midStep == RoutMixerEq.MAX_MID_STEP, "synth Filter keys the selected path");
        press(0, 81); // C sample; the same deck stays on SENDS, C has its own strip.
        cc(0, 18, 64); cc(0, 18, 10);
        check(banks[2].percussion.pans[0] == -84, "left deck edits sample");
        cc(0, 116, 127); cc(0, 24, 2); // Encoders emitting the base CC alongside Shift.
        check(banks[2].lanes[0].scrubPointer < 0, "strip selection does not scrub");
        dj.refresh();
        check(leds[0][26] == 3 && leds[0][27] == 3, "selected strip takes both LCD layers temporarily");
        cc(0, 116, 0);
        cc(0, 12, 0); cc(0, 12, 100);
        cc(0, 14, 0); cc(0, 14, 127);
        cc(0, 16, 0); cc(0, 16, 127); cc(0, 16, 110);
        cc(0, 20, 0); cc(0, 20, 100);
        int[] sends = banks[2].percussion.sends[2];
        check(sends[RoutPercussionMix.Bus.DELAY.ordinal()] == 79
                && sends[RoutPercussionMix.Bus.REVERB.ordinal()] == 100
                && sends[RoutPercussionMix.Bus.DRUM.ordinal()] == 87
                && sends[RoutPercussionMix.Bus.DUCK.ordinal()] == 79, "four sample sends on a single node");
        press(0, 79);
        check(dj.focusLabel(0).equals("B:P3 SENDS · P2") && dj.stripMark(1, 2).equals("L"),
                "return to remembered sound, independent of playhead");
        press(0, 81);
        press(0, 79); press(0, 79);
        cc(0, 116, 127); dj.refresh();
        check(leds[0][27] == 1 && leds[0][26] == 6, "bank A and its remembered P6");
        cc(0, 116, 0); dj.refresh();
        check(leds[0][26] == 6, "shift release returns to P6");
        cc(1, 28, 1);
        check(banks[4].lanes[0].speed > 1, "relative clockwise speed");
        cc(1, 24, 1);
        check(banks[4].lanes[0].scrubPointer >= 0, "audition scrub");
        dj.tick(now + 200);
        check(banks[4].lanes[0].scrubPointer == -1, "release scrub");
        press(1, 82);
        check(banks[4].playhead(banks[4].lanes[0]) == 0, "seek press rewinds");
        RoutParameterClips clips = banks[4].clips;
        clips.select(2, now); clips.startRecording(now);
        clips.record(0, now + 2, 10, 80);
        press(1, 58);
        check(clips.recording && clips.selected == 2, "clip recording protected");
        clips.stop(); clips.select(0, now);
        press(1, 62); dj.refresh();
        check(clips.running() && clips.selected == 2 && leds[1][62] == 127, "launch clip and report actual slot");
        cc(0, 102, 127); press(0, 110);
        check(sceneDelta == -1 && loads == 1, "browse then load");
        dj.disconnect(now);
        sent = 0;
        dj.refresh();
        check(sent > 20 && leds[0][30] == 127, "reconnect resends scene state");
        cc(0, 22, 110);
        check(group.one == 31, "reconnect rearms pickup");
    }

    public int mainLevel() { return main; }
    public void setMainLevel(int percent) { main = percent; }

    private static void loopSizeBounds() {
        GestureEngine.LoopSize size = new GestureEngine.LoopSize();
        size.capture(401);
        check(size.turn(-2) && size.length == 100 && size.divisions == 2, "quarter of original capture");
        check(size.turn(1) && size.length == 201, "restore rounded half from original");
        check(size.turn(1) && size.length == 401 && !size.turn(1), "full size is exact and is the upper stop");
        check(size.turn(-63) && size.length == 20 && !size.turn(-1), "20 ms lower stop");
        check(size.turn(1) && size.length == 25, "one clockwise click away from lower stop");
        check(size.turn(63) && size.length == 401 && size.divisions == 0, "restore full after lower stop");
    }

    private void groupRewind() {
        setup();
        for (GestureEngine bank : banks) {
            for (GestureEngine.Lane lane : bank.lanes) {
                check(lane.duration > 0, "playable fixture");
                bank.setTransport(lane, 1.5f, GestureEngine.Direction.REVERSE, true, now);
            }
            bank.toggle(bank.lanes[5], now);
        }
        banks[0].clips.startRecording(now);
        press(0, 61); // Direct hotcue selects B, a member of the other group.
        group = group.mute(1, true);
        now += 357;
        long first = now + 1;
        cc(0, 48, 127); cc(0, 48, 127); cc(0, 49, 0);
        for (int b = 0; b < banks.length; b++) {
            for (GestureEngine.Lane lane : banks[b].lanes) {
                boolean member = group.group(b) == 1;
                check((lane.playStart == first) == member, "only Group 1 rewinds, once per press");
                if (member) check(lane.startPhase == 0, "rewind cues the start");
                check(lane.speed == 1.5f && lane.direction == GestureEngine.Direction.REVERSE
                        && lane.playing == (lane.index != 5), "transport settings and paused paths preserved");
            }
        }
        check(banks[0].clips.recording, "Sync leaves the recording clip running");
        group = group.assign(0, 2);
        long second = now + 1;
        press(1, 48);
        for (int b = 0; b < banks.length; b++) {
            check((banks[b].lanes[0].playStart == second) == (group.group(b) == 2),
                    "right Sync follows current membership and leaves Direct alone");
        }
    }

    private void groupLoopControls() {
        setup(); // Group 1 = A/C/E/G, Group 2 = B/D/F, H = Direct.
        press(0, 61); // Left edits B, which belongs to the right group.
        press(1, 59); // Right edits E, which belongs to the left group.
        banks[0].toggle(banks[0].lanes[2], now);
        press(0, 44);
        for (int b = 0; b < banks.length; b++) {
            check(banks[b].bankLoop.marked() == (group.group(b) == 1), "In captures assigned banks only");
        }
        check(!banks[0].bankLoop.includes(banks[0].lanes[2]), "paused path stays outside capture");
        now += 80;
        press(1, 44);
        now += 120;
        long boundary = now + 1;
        press(0, 46);
        long length = banks[0].bankLoop.length();
        check(length > 0 && !banks[1].bankLoop.active(), "right group still awaits its own Out");
        for (int b : new int[]{0, 2, 4, 6}) {
            check(banks[b].bankLoop.length() == length && banks[b].lanes[0].playStart == boundary,
                    "one length and one boundary across active banks");
        }
        now += 48;
        press(1, 46);
        long rightLength = banks[1].bankLoop.length();
        check(rightLength > 0 && rightLength != length, "independent right capture");
        press(0, 81); // Change edit focus during the loop.
        cc(0, 26, 127);
        long half = banks[0].bankLoop.length();
        for (int b : new int[]{0, 2, 4, 6}) check(banks[b].bankLoop.length() == half
                && banks[b].lanes[0].playStart == now, "Size halves and restarts all captured banks together");
        check(half == Math.round(length * .5) && banks[1].bankLoop.length() == rightLength, "independent sizes");
        dj.refresh();
        check(leds[0][84] == 127 && leds[1][84] == 127 && displayDigit(leds[0][26], true) == 1,
                "feedback follows deck groups");
        // Pausing an entire bank cannot shift its phase relative to the other banks.
        for (GestureEngine.Lane lane : banks[2].lanes) banks[2].toggle(lane, now);
        now += 35;
        banks[2].toggle(banks[2].lanes[0], now);
        banks[2].tick(now);
        float joined = banks[2].playhead(banks[2].lanes[0]);
        banks[2].tick(now + half);
        check(Math.abs(banks[2].playhead(banks[2].lanes[0]) - joined) < .0002, "resumed bank repeats in phase");
        long wrap = banks[0].lanes[0].playStart + half;
        banks[2].tick(wrap);
        check(Math.abs(banks[2].playhead(banks[2].lanes[0])
                - banks[2].bankLoop.marker(banks[2].lanes[0], false)) < .002, "resumed bank meets group boundary");
        now = wrap + 15;
        banks[0].toggle(banks[0].lanes[2], now);
        check(!banks[0].bankLoop.includes(banks[0].lanes[2]), "newly started path waits for a new In");
        group = group.assign(2, 2);
        dj.groupAssignmentsChanged(group, now);
        check(!banks[2].bankLoop.marked() && banks[2].lanes[0].playing, "reassigned bank leaves loop in place");
        press(0, 46);
        dj.refresh();
        check(!banks[4].bankLoop.active() && leds[0][84] == 0 && leds[1][84] == 127,
                "second Out exits the left group across focus changes");
        press(0, 84);
        check(banks[4].bankLoop.active() && !banks[2].bankLoop.active(), "Size recalls the surviving membership");
        group = RoutBankGroups.DIRECT;
        dj.groupAssignmentsChanged(group, now);
        press(0, 44); now += 80; press(0, 46); press(0, 84);
        for (GestureEngine bank : banks) check(!bank.bankLoop.marked(), "Direct banks never inherit a deck loop");

        // An empty group cannot start a stopped path.
        group = group.assign(0, 1);
        for (GestureEngine.Lane lane : banks[0].lanes) if (lane.playing) banks[0].toggle(lane, now);
        press(0, 44); now += 80; press(0, 46); press(0, 84);
        check(!banks[0].bankLoop.marked() && !banks[0].lanes[0].playing, "all-paused group remains paused");
    }

    private void bankLoopTransport() {
        GestureEngine bank = banks[0];
        GestureEngine.Take[] originals = bank.snapshot();
        int[] lengths = {1000, 700, 550, 320, 800, 900};
        float[] speeds = {1, .5f, 2, 1.5f, 1, 1};
        for (int i = 0; i < lengths.length; i++) {
            GestureEngine.Lane lane = bank.lanes[i];
            bank.percussion.grids[i] = 0;
            bank.putGeneratedPath(lane, java.util.Arrays.asList(
                    new GestureEngine.Sample(0, 0, .74f, .6f, 1, 0),
                    new GestureEngine.Sample(lengths[i], 1, .74f, .6f, 1, 0)), lengths[i], now, true);
            bank.setTransport(lane, speeds[i], i == 1 ? GestureEngine.Direction.REVERSE
                    : i == 2 ? GestureEngine.Direction.PING_PONG : GestureEngine.Direction.FORWARD, true, now);
            if (i >= 4) bank.toggle(lane, now);
        }
        // Select paused P5. The physical deck must still capture P1–P4.
        for (int i = 0; i < 4; i++) press(0, 80);
        now += 845;
        long mark = now + 1;
        press(0, 44);
        check(bank.bankLoop.marked() && banks[3].bankLoop.marked() && !banks[4].bankLoop.marked(), "capture confined to Group 1");
        float[][] expected = new float[3][4];
        int[] offsets = {0, 143, 385};
        for (int j = 0; j < offsets.length; j++) {
            bank.tick(mark + offsets[j]);
            for (int i = 0; i < 4; i++) expected[j][i] = bank.playhead(bank.lanes[i]);
        }
        now = mark + 399;
        long start = now + 1;
        press(0, 46); // Exactly 400 ms. Out starts the first pass.
        check(bank.bankLoop.active(), "Out immediately starts group playback");
        dj.refresh();
        check(leds[0][84] == 127 && leds[1][84] == 0, "bank loop light independent of selected path");
        check(displayDigit(leds[0][26], true) == 0 && displayDigit(leds[1][26], true) == 1
                && displayDigit(leds[0][27], true) == 1, "full size on initiating deck only, Shift still shows bank");
        for (int cycle = 0; cycle < 8; cycle++) {
            for (int j = 0; j < offsets.length; j++) {
                now = start + 400L * cycle + offsets[j];
                bank.tick(now);
                for (int i = 0; i < 4; i++) {
                    check(Math.abs(bank.playhead(bank.lanes[i]) - expected[j][i]) < .0002,
                            "locked phase for P" + (i + 1) + " on pass " + cycle);
                }
            }
        }
        check(!bank.lanes[4].playing && !bank.lanes[5].playing
                && !bank.bankLoop.includes(bank.lanes[4]), "paused P5 and P6 excluded");
        bank.toggle(bank.lanes[4], ++now);
        check(!bank.bankLoop.includes(bank.lanes[4]), "later start independent");
        cc(0, 26, 127);
        start = now;
        dj.refresh();
        check(displayDigit(leds[0][26], true) == 1, "half size on normal LCD");
        for (int i = 0; i < 4; i++) {
            bank.tick(start + 200);
            check(Math.abs(bank.playhead(bank.lanes[i]) - expected[0][i]) < .0002, "resize shares one boundary");
        }
        now = start + 260;
        check(GestureEngine.togglePathTransport(banks, false, now), "pause group via global transport");
        now += 123;
        check(!GestureEngine.togglePathTransport(banks, true, now), "resume previously playing paths");
        bank.tick(now + 140);
        for (int i = 0; i < 4; i++) {
            check(Math.abs(bank.playhead(bank.lanes[i]) - expected[0][i]) < .0002, "pause/resume entire group");
        }
        now += 200;
        bank.tick(now);
        long syncTime = now + 1;
        press(0, 48);
        bank.tick(syncTime);
        check(bank.bankLoop.active() && bank.bankLoop.length() == 200, "Sync preserves the loop subdivision");
        for (int i = 0; i < 4; i++) check(Math.abs(bank.playhead(bank.lanes[i]) - expected[0][i]) < .0002,
                "Sync returns each member to its own In position");
        int before = bank.regionCursor(bank.lanes[2], now);
        press(0, 46);
        dj.refresh();
        check(!bank.bankLoop.active() && leds[0][84] == 0 && displayDigit(leds[0][26], true) == 5
                && Math.abs(bank.regionCursor(bank.lanes[2], now) - before) <= 5, "second Out exits in place");
        press(0, 46);
        check(!bank.bankLoop.active(), "Out after exit waits for a new In");
        for (int retrigger = 0; retrigger < 2; retrigger++) {
            now += 85;
            long restart = now + 1;
            press(0, 84);
            bank.tick(restart);
            for (int i = 0; i < 4; i++) check(Math.abs(bank.playhead(bank.lanes[i]) - expected[0][i]) < .0002,
                    "Size restarts each path at its captured phase");
            check(bank.bankLoop.active() && bank.bankLoop.length() == 200, "Size retains current subdivision");
        }
        cc(0, 26, 1);
        dj.refresh();
        check(displayDigit(leds[0][26], true) == 0, "clockwise restores full-size LCD");
        now += 1501;
        dj.tick(now); dj.refresh();
        check(displayDigit(leds[0][26], true) == 5 && leds[0][84] == 127, "LCD returns to P5 while loop continues");
        for (int i = 0; i < 4; i++) press(0, 78);
        bank.load(originals, ++now);
        check(!bank.bankLoop.marked(), "recall drops membership");
    }

    private static void bankLoopDrumCrossings() {
        GestureEngine bank = new GestureEngine(0);
        bank.setPercussion(true, 0);
        bank.percussion.grids[0] = 0;
        GestureEngine.Lane lane = bank.lanes[0];
        bank.putGeneratedPath(lane, java.util.Arrays.asList(new GestureEngine.Sample(0, 0, .74f, .6f, 1, 0),
                new GestureEngine.Sample(1000, 1, .74f, .6f, 1, 0)), 1000, 0, false);
        GestureEngine.GroupLoop loop = new GestureEngine.GroupLoop(new GestureEngine[]{bank}, 1);
        loop.markIn(RoutBankGroups.DIRECT.assign(0, 1), 725);
        loop.markOut(1240); // Across the end of the gesture. The middle pad is outside.
        loop.restart(1500);
        int[] hits = new int[6];
        for (long t = 1500; t <= 3560; t += 10) bank.playPercussion(t, hit -> hits[hit.pad]++);
        check(hits[0] == 4 && hits[2] == 4 && hits[1] == 0, "four passes reproduce captured strikes across wrap");
        bank.clear(lane, 3560);
        check(!bank.bankLoop.marked(), "new material cannot inherit the last captured member");
    }

    private static void bankLoopSynthGates() {
        GestureEngine bank = new GestureEngine(0);
        bank.setSynth(true, 0);
        bank.synth.keyboard = true;
        bank.synth.grids[0] = 0;
        bank.synth.geometry.update(bank.synth);
        GestureEngine.Lane lane = bank.beginSynthKey(0, 1, true, 10,
                bank.synth.geometry.siteX[0], bank.synth.geometry.siteY[0], .6f);
        int note = bank.synthNote(lane);
        bank.end(lane, 160, true);
        bank.finishSynthKeys(510, true);
        GestureEngine.GroupLoop loop = new GestureEngine.GroupLoop(new GestureEngine[]{bank}, 1);
        loop.markIn(RoutBankGroups.DIRECT.assign(0, 1), 545); // 35 ms into the held note.
        loop.markOut(745);
        loop.restart(800);
        for (int i = 0; i < 3; i++) {
            bank.tick(800 + i * 200);
            check(bank.synthNote(lane) == note, "captured key returns at In");
            bank.tick(960 + i * 200);
            check(bank.synthNote(lane) == RoutSynth.REST, "captured key releases inside shared loop");
        }
    }

    private void mainOutput() {
        cc(1, 94, 20);
        check(main == 100 && dj.inputReadout().contains("Pick up"), "Main protects current output");
        cc(1, 94, 127); cc(1, 94, 64);
        cc(0, 96, 0); cc(1, 98, 127);
        check(main == 50, "Main on channel 2, Mix and Monitor unassigned");
        cc(0, 94, 64); cc(0, 94, 0);
        check(main == 0, "global channel 1 Main");

        dj.setDisplayScales(false, true);
        dj.refresh();
        check(leds[0][26] == 1 && leds[1][27] == 7, "independent bank scale");

        dj.disconnect(now);
    }

    private static void regionCrossings() {
        GestureEngine bank = new GestureEngine(0);
        bank.setPercussion(true, 0);
        bank.percussion.grids[0] = 0;
        GestureEngine.Lane lane = bank.lanes[0];
        bank.putGeneratedPath(lane, java.util.Arrays.asList(
                new GestureEngine.Sample(0, 0, .74f, .6f, 1, 0),
                new GestureEngine.Sample(1000, 1, .74f, .6f, 1, 0)), 1000, 0, false);
        // The full path crosses three pads. The middle region contains only pad 1.
        bank.setRegion(lane, 310, 660, true, 0);
        int[] hits = new int[6];
        for (long t = 0; t <= 1500; t += 13) bank.playPercussion(t, h -> hits[h.pad]++);
        check(hits[1] >= 3 && hits[0] == 0 && hits[2] == 0, "audible crossings use the same region as the cursor");
        bank.setRegion(lane, 310, 660, false, 1500);
        for (long t = 1500; t <= 3000; t += 13) bank.playPercussion(t, h -> hits[h.pad]++);
        check(hits[0] > 0 && hits[2] > 0, "release restores crossings on the full path");
    }

    private void transportDisplay() {
        for (boolean percent : new boolean[]{true, false}) {
            dj.setDisplayScales(percent, percent);
            for (int deck = 0; deck < 2; deck++) {
                int bank = deck * 4;
                press(deck, 80); // P2 in bank A or E, distinct from either bank number.
                GestureEngine.Lane path = banks[bank].lanes[1];
                boolean startedPlaying = path.playing;
                boolean neighborPlaying = banks[bank].lanes[0].playing;
                boolean otherDeckPlaying = banks[4 - bank].lanes[1].playing;
                dj.refresh();
                int selectedDigit = displayDigit(leds[deck][26], percent);
                check(selectedDigit == 2, "P2 selected on LCD");
                for (int toggle = 0; toggle < 2; toggle++) {
                    now += 2000;
                    dj.tick(now);
                    press(deck, 56);
                    dj.refresh();
                    check(path.playing == (toggle == 0 ? !startedPlaying : startedPlaying)
                            && leds[deck][56] == (path.playing ? 127 : 0), "selected path transport and LED");
                    check(banks[bank].lanes[0].playing == neighborPlaying
                            && banks[4 - bank].lanes[1].playing == otherDeckPlaying, "isolated transport");
                    check(displayDigit(leds[deck][26], percent) == selectedDigit
                            && dj.focusLabel(deck).endsWith("· P2"), "LCD and Thor stay on P2 after Play/Pause");
                }
                press(deck, 78);
            }
        }
    }

    private void sharedStripFocus() {
        RoutBankGroups original = group;
        group = group.assign(0, 2);
        press(1, 79); // E backs up to A in Group 2. Both decks now edit A.
        check(dj.stripMark(0, 0).equals("L/R"), "both decks marked on upper mixer");
        cc(1, 25, 127);
        check(dj.stripMark(0, 5).equals("R") && dj.stripMark(0, 0).equals("L")
                && dj.deckMark(0, 0).equals("L/R"), "independent mixer and transport marks");
        cc(0, 116, 127);
        cc(1, 82, 127); cc(1, 82, 127); cc(1, 83, 0);
        cc(0, 116, 0);
        check(dj.focusLabel(1).equals("A:N6 SENDS · P1") && dj.focusLabel(0).equals("A:N1 MIX · P1"),
                "each deck latches its own page once per press");
        cc(1, 14, 0); cc(1, 14, 127);
        check(banks[0].percussion.sends[5][RoutPercussionMix.Bus.REVERB.ordinal()] == 100,
                "right deck addresses the selected send");
        press(1, 83);
        cc(1, 14, 125); cc(1, 14, 115);
        check(banks[0].percussion.equalizers[5].gain(RoutMixerEq.Band.MID) == 0, "page pickup protects EQ");
        cc(1, 14, 64); cc(1, 14, 0);
        check(banks[0].percussion.equalizers[5].gain(RoutMixerEq.Band.MID) == -12, "pickup then full EQ cut");
        cc(1, 25, 1);
        now += 1501;
        dj.tick(now); dj.refresh();
        check(leds[1][26] == 1 && leds[1][27] == 1, "strip overlay expires on both layers");
        press(1, 81);
        group = original;
    }

    private void directStripKeys() {
        boolean playing = banks[0].lanes[0].playing;
        cc(0, 40, 127); cc(0, 40, 127); cc(0, 41, 0);
        dj.refresh();
        check(dj.focusLabel(0).equals("A:N6 MIX · P1") && leds[0][26] == 6 && leds[0][27] == 6,
                "first FX Assign wraps to strip six and leaves the path on one");
        cc(0, 50, 127); cc(0, 50, 127); cc(0, 51, 0);
        dj.refresh();
        check(leds[0][50] == 127 && leds[1][50] == 0, "Filter LED follows each deck's page");
        cc(0, 76, 127); cc(0, 76, 127); cc(0, 77, 0);
        check(banks[0].percussion.muteMask == 32 && dj.focusLabel(0).equals("A:N6 SENDS MUTE · P1")
                && banks[0].lanes[0].playing == playing && !banks[0].bankMuted && !group.muted(1),
                "CUP targets a single node independently of the bank, group and transport");
        press(0, 42);
        check(dj.focusLabel(0).equals("A:N1 SENDS · P1"), "unmuted strip has a clean readout");
        cc(0, 25, 127);
        check(dj.focusLabel(0).contains("N6 SENDS MUTE"), "Shift Seek shares the direct keys' strip");
        press(0, 76);
        press(0, 83);
        dj.refresh();
        check(leds[0][50] == 0, "Shift Seek press updates the same Filter lamp");
        press(0, 42);

        press(1, 42); press(1, 76);
        check(banks[4].synth.muteMask == 2 && dj.focusLabel(1).equals("E:P2 MIX MUTE · P1"),
                "right deck can mute its selected synth sound while playing another path");
        press(1, 76); press(1, 40);
        press(0, 81); press(0, 81);
        press(0, 76);
        check(banks[2].percussion.sampler.enabled && banks[2].stripMuted(0), "CUP on a sample node");
        press(0, 76);
        banks[2].percussion.enabled = false;
        press(0, 42); press(0, 50); press(0, 76);
        dj.refresh();
        check(leds[0][50] == 0 && dj.focusLabel(0).equals("C:CC · P1"), "strip keys on MIDI CC bank");
        banks[2].percussion.enabled = true;
        check(dj.focusLabel(0).equals("C:N1 MIX · P1"), "inactive strip controls preserved mixer state");
        press(0, 79); press(0, 79);
        now += 1501;
        dj.tick(now);
    }

    private void shiftBankDisplay() {
        setup();
        group = group.split();
        dj.setDisplayScales(true, false);
        dj.followOnThor = true;
        dj.refresh();
        RoutModulation.CcDecoder input = new RoutModulation.CcDecoder();
        RoutModulation.CcSink sink = (source, value) -> dj.cc(source, value, ++now);
        // Setup 4 hardware capture: global Shift on CH 1 and shifted -/+ on each deck channel.
        byte[] keys = {(byte) 0xb0, 116, 127, 79, 127, 79, 0, 81, 127, 81, 0,
                (byte) 0xb1, 79, 127, 79, 0, 81, 127, 81, 0};
        input.read(keys, 0, 5, sink);
        dj.refresh();
        check(dj.focusLabel(0).startsWith("D:") && leds[0][27] == 4, "left Shift-minus wraps A to D");
        expect(RoutDj44.FollowPage.MIX, 3, 0, "LEVEL");
        input.read(keys, 5, 6, sink);
        check(dj.focusLabel(0).startsWith("A:"), "left Shift-plus returns to A");
        input.read(keys, 11, 3, sink);
        check(dj.focusLabel(1).startsWith("H:"), "right Shift-minus wraps E to H");
        input.read(keys, 14, keys.length - 14, sink);
        expect(RoutDj44.FollowPage.MIX, 4, 0, "LEVEL");
        now += 3500; dj.tick(now);
        cc(0, 116, 0); dj.refresh();
        check(displayDigit(leds[1][26], true) == 5 && leds[1][27] == 5,
                "after a long Shift hold the normal LCD confirms bank E using the playhead scale");
        now += 1501; dj.tick(now); dj.refresh();
        check(displayDigit(leds[1][26], true) == 1, "normal LCD returns to the remembered P1");
        press(0, 81); dj.refresh(); // Shifted address alone, without the global modifier.
        check(displayDigit(leds[0][26], true) == 2 && displayDigit(leds[1][26], true) == 1,
                "bank confirmation is local to the changed deck");
        press(0, 56); dj.refresh();
        check(displayDigit(leds[0][26], true) == 1, "Play immediately restores the path indication");
        cc(1, 116, 127); press(0, 80); cc(1, 116, 0); dj.refresh();
        check(dj.focusLabel(0).startsWith("C:") && displayDigit(leds[0][26], true) == 3,
                "base plus with global Shift on CH 2 also confirms the bank");
        press(0, 80); dj.refresh();
        check(dj.focusLabel(0).endsWith("P2") && displayDigit(leds[0][26], true) == 2,
                "unshifted plus takes over the LCD immediately");
        int packets = sent;
        dj.refresh();
        check(sent == packets, "idle feedback stays quiet");
    }

    private void checkBars(int left, int right, String action) {
        check(leds[0][22] == left && leds[0][88] == left
                && leds[1][22] == right && leds[1][88] == right, action);
    }

    private void groupFaderBars() {
        setup();
        group = group.level(1, 50).level(2, 0);
        dj.tick(now); dj.refresh();
        checkBars(64, 0, "each deck receives its own saved group level on both bar registers");
        cc(0, 22, 1); dj.refresh();
        checkBars(64, 0, "before pickup the left bar shows the stored level");
        cc(0, 22, 64); cc(0, 22, 127);
        cc(1, 22, 0); cc(1, 22, 64); dj.refresh();
        checkBars(127, 64, "hardware faders update both feedback addresses independently");
        group = group.level(1, 25).level(2, 100).mute(1, true).fade(true, 100);
        dj.refresh();
        checkBars(32, 127, "Thor mixer edits report the group fader positions even when muted or faded");
        leds[0][88] = leds[1][22] = 0;
        cc(2, 92, 127); dj.refresh();
        checkBars(32, 127, "a new hardware bar mode restores the current values");
        check(group.cross == 100, "bar mode notification leaves crossfade unchanged");

        dj.testDisplays(now);
        checkBars(32, 95, "display test sets different heights");
        cc(0, 116, 127);
        checkBars(95, 32, "Shift swaps both bars during the display test");
        cc(0, 116, 0);
        check(group.one == 25 && group.two == 100, "display test leaves audio levels untouched");
        group = group.level(2, 50);
        now += 10001; dj.tick(now); dj.refresh();
        checkBars(32, 64, "test ends at the current mixer values including edits during the test");
        feedbackAvailable = false;
        group = group.level(1, 0);
        dj.refresh();
        feedbackAvailable = true;
        dj.refresh();
        checkBars(0, 64, "failed group bar sends are retried");
    }

    private void feedbackRecovery() {
        setup();
        group = group.split();
        dj.setDisplayScales(true, false);
        dj.tick(now);
        dj.refresh();
        cc(0, 116, 127);
        press(0, 81);
        check(leds[0][27] == 2, "bank change reaches shifted register before feedback tick");
        cc(0, 116, 0);
        check(displayDigit(leds[0][26], true) == 2, "quick Shift release immediately confirms bank");
        now += 2200;
        dj.tick(now);
        dj.refresh();
        leds[0][26] = 49; // The controller lost indicator values after the last successful send.
        leds[0][22] = 0;
        leds[1][88] = 0;
        int before = sent;
        now += 80;
        dj.tick(now);
        dj.refresh();
        check(sent == before, "no flood between display refreshes");
        now += 2100;
        dj.tick(now);
        dj.refresh();
        check(displayDigit(leds[0][26], true) == 1 && leds[0][22] == 127 && leds[1][88] == 127
                && sent == before + 8, "refresh restores LCDs and bars without resending key lamps");
        dj.testDisplays(now);
        check(displayDigit(leds[0][26], true) == 2 && displayDigit(leds[1][26], true) == 6
                && leds[0][27] == 3 && leds[1][27] == 8, "hardware test uses the two configured scales");
        cc(1, 116, 127);
        cc(1, 116, 0);
        now += 10001;
        dj.tick(now);
        dj.refresh();
        check(leds[0][27] == 2 && leds[1][27] == 5 && displayDigit(leds[0][26], true) == 1,
                "display test restores live path and bank without changing focus");

        GestureEngine bank = banks[1];
        GestureEngine.Lane lane = bank.lanes[0];
        if (!lane.playing) bank.toggle(lane, ++now);
        press(0, 44);
        now += 250;
        cc(0, 46, 127);
        cc(0, 46, 127);
        check(bank.bankLoop.active(), "duplicate Out down does not immediately exit loop");
        feedbackAvailable = false;
        dj.invalidateFeedback();
        dj.refresh();
        now += 240; // No release came through for the first Out.
        cc(0, 47, 127);
        cc(0, 46, 0);
        check(lane.playing && !bank.bankLoop.active(), "next Out exits with a lost release and no return port");
        press(0, 84);
        check(bank.bankLoop.active(), "Size can still restart the captured interval without feedback");
        feedbackAvailable = true;
        dj.invalidateFeedback(); // A newly opened Android return port needs a full first frame.
        dj.refresh();
        check(leds[0][84] == 127 && leds[0][27] == 2, "reopened port gets current loop light and bank");
    }

    private void bankGroupsAndPanels() {
        setup(); // Group 1 = A C E G. Group 2 = B D F. H is Direct.
        openPage = RoutDj44.FollowPage.EQ;
        press(0, 81);
        expect(RoutDj44.FollowPage.EQ, 2, 0, "HIGH");
        cc(0, 12, 64); cc(0, 12, 127);
        check(banks[2].percussion.equalizers[0].gain(RoutMixerEq.Band.HIGH) == 12
                && banks[0].percussion.equalizers[0].gain(RoutMixerEq.Band.HIGH) == 0,
                "EQ retargets the selected bank with Follow off");
        press(1, 81); // Right deck was on E, outside Group 2.
        expect(RoutDj44.FollowPage.EQ, 5, 0, "HIGH");
        press(1, 81);
        expect(RoutDj44.FollowPage.EQ, 1, 0, "HIGH");
        press(1, 79);
        expect(RoutDj44.FollowPage.EQ, 5, 0, "HIGH");
        cc(1, 42, 127); cc(1, 42, 0); // F remembers its second strip.
        openPage = RoutDj44.FollowPage.SENDS;
        press(1, 79); press(1, 81);
        expect(RoutDj44.FollowPage.SENDS, 5, 1, "DELAY");
        // Shift+hotcue remains a direct shortcut, even when H is not grouped.
        press(1, 65);
        expect(RoutDj44.FollowPage.SENDS, 7, 0, "DELAY");

        group = RoutBankGroups.DIRECT.assign(4, 1);
        int previous = reveals;
        press(1, 81);
        check(reveals == previous && dj.focusLabel(1).startsWith("H:"), "empty group does not jump into another group");
        openPage = RoutDj44.FollowPage.MIX;
        press(0, 79); press(0, 81);
        expect(RoutDj44.FollowPage.MIX, 4, 0, "LEVEL");
        group = group.assign(4, 0); // All Direct: fixed browsing halves, no routing changes.
        openPage = null;
        previous = reveals;
        press(0, 79); press(1, 81);
        check(dj.focusLabel(0).startsWith("D:") && dj.focusLabel(1).startsWith("E:")
                && group.tags == 0 && previous == reveals, "all-Direct fallback and Follow off");
        dj.followOnThor = true;
        openPage = RoutDj44.FollowPage.EQ;
        press(0, 81);
        expect(RoutDj44.FollowPage.EQ, 0, 0, "HIGH");
        banks[1].synth.enabled = false;
        press(0, 81);
        expect(RoutDj44.FollowPage.EQ, 1, 0, "HIGH"); // Upper panel shows the MIDI-only bank.
        press(0, 81);
        expect(RoutDj44.FollowPage.EQ, 2, 0, "HIGH");
    }

    private void displayAndFocus() {
        for (boolean percent : new boolean[]{true, false}) {
            dj.setDisplayScales(percent, percent);
            for (int deck = 0; deck < 2; deck++) {
                int startBank = deck * 4;
                for (int bankStep = 0; bankStep < 4; bankStep++) {
                    int bank = startBank + bankStep;
                    dj.refresh();
                    check(displayDigit(leds[deck][27], percent) == bank + 1, "LCD bank " + bank);
                    for (int step = 1; step <= 6; step++) {
                        int path = step % 6;
                        int before = focusUpdates;
                        press(deck, 80);
                        dj.refresh();
                        check(focusUpdates == before + 1, "single screen update per press");
                        check(displayDigit(leds[deck][26], percent) == path + 1
                                && displayDigit(leds[deck][27], percent) == bank + 1, "LCD path " + path);
                        String mark = dj.deckMark(bank, path);
                        check(dj.focusLabel(deck).endsWith("· P" + (path + 1))
                                && dj.focusLabel(deck).startsWith(RoutPercussion.bankName(bank) + ":")
                                && mark.contains(deck == 0 ? "L" : "R"), "Thor deck target");
                        check(!mark.equals("L/R"), "split decks select separate banks");
                    }
                    press(deck, 81);
                }
            }
        }
        int before = focusUpdates;
        cc(1, 80, 127); cc(1, 80, 127); cc(1, 81, 0); press(1, 78);
        check(focusUpdates == before + 2 && dj.focusLabel(1).equals("E:P1 MIX · P1"), "release and reverse");
    }

    private static int displayDigit(int value, boolean percent) {
        return percent ? value * 100 / 128 : value;
    }

    private void globalChannelInput() {
        RoutModulation.CcDecoder input = new RoutModulation.CcDecoder();
        RoutModulation.CcSink sink = (source, value) -> dj.cc(source, value, ++now);
        // Captured crossfader address on a DJ44 with global channel 2.
        byte[] pickup = {(byte) 0xb1, 92, 0};
        input.read(pickup, 0, pickup.length, sink);
        check(group.cross == 100 && dj.inputReadout().contains("Pick up at 100%"), "CH 2 protects saved fade");
        byte[] sweep = {92, 127, 92, 64, 92, 0};
        input.read(sweep, 0, sweep.length, sink);
        check(group.cross == 0 && dj.inputReadout().contains("CH 2  CC 92  0")
                && dj.inputReadout().contains("Crossfade 0%"), "CH 2 sweep reaches ROUT");
        // CH 3 CC 92 is a hardware LED bar mode message. It must never move the crossfader.
        byte[] bar = {(byte) 0xb2, 92, 0, 92, 127};
        input.read(bar, 0, bar.length, sink);
        check(group.cross == 0, "bar mode is isolated");
        press(1, 52);
        dj.refresh();
        check(group.enabled && group.muted(2) && !group.muted(1) && leds[1][52] == 127
                && leds[0][52] == 0, "right Kill independently mutes Group 2");
        press(1, 52);
        cc(1, 116, 127); dj.refresh();
        check(leds[1][27] == 5 && leds[1][26] == 1, "right shifted bank and normal path");
        cc(1, 116, 0);
        cc(1, 102, 1); press(1, 108);
        check(sceneDelta == 1 && loads == 1, "global browse and load on channel 2");
        sceneDelta = loads = 0;
        cc(1, 92, 127);
        check(group.cross == 100, "channel 2 remains caught");
    }

    private void cc(int deck, int cc, int value) { dj.cc(deck * 128 + cc, value, ++now); }
    private void press(int deck, int control) { cc(deck, control, 127); cc(deck, control, 0); }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }

    public RoutBankGroups groups() { return group; }
    public void mix(int t, int v) {
        if (t < RoutModulation.GROUP_1) {
            GestureEngine bank = banks[t - RoutModulation.MIX_BASE];
            if (bank.synthMode()) bank.synth.setBankLevel(v); else bank.percussion.bankLevel = v;
        } else if (t <= RoutModulation.GROUP_2) group = group.level(t - RoutModulation.GROUP_1 + 1, v);
        else if (t >= RoutModulation.GROUP_MUTE_1) group = group.mute(t - RoutModulation.GROUP_MUTE_1 + 1, v >= 50);
        else if (t == RoutModulation.CROSS_ENABLE) group = group.fade(v > 0, group.cross);
        else if (t == RoutModulation.CROSSFADE) group = group.fade(group.enabled, v);
        else banks[t - RoutModulation.BANK_MUTE].setBankMuted(v > 0);
    }
    public void toggleStripMute(int b, int p) { banks[b].toggleStripMute(p); }
    public RoutDj44.FollowPage openStripPage() { return openPage; }

    public void follow(RoutDj44.FollowPage page, int bank, int strip, String control, int pickup) {
        reveals++;
        this.page = page;
        shownBank = bank;
        shownStrip = strip;
        this.control = control;
        this.pickup = pickup;
    }

    private void expect(RoutDj44.FollowPage wanted, int bank, int strip, String parameter) {
        check(page == wanted && shownBank == bank && shownStrip == strip && control.equals(parameter),
                "follow expected " + wanted + " " + bank + "/" + strip + " " + parameter);
    }

    private void followControls() {
        setup();
        cc(0, 10, 0);
        check(reveals == 0, "follow is opt-in");
        dj.followOnThor = true;
        press(1, 42);
        expect(RoutDj44.FollowPage.MIX, 4, 1, "LEVEL");
        cc(1, 12, 0);
        expect(RoutDj44.FollowPage.EQ, 4, 1, "HIGH");
        check(pickup == 50 && banks[4].synth.equalizers[1].gain(RoutMixerEq.Band.HIGH) == 0, "uncaught EQ");
        press(1, 50);
        expect(RoutDj44.FollowPage.SENDS, 4, 1, "DELAY");
        banks[4].synth.setMix(1, RoutSynth.Mix.DELAY, 60);
        cc(1, 12, 25);
        expect(RoutDj44.FollowPage.SENDS, 4, 1, "DELAY");
        check(pickup == 60 && banks[4].synth.mix[1][RoutParameterClips.DELAY] == 60, "pre-pickup hint");
        cc(1, 12, 80);
        check(pickup == -1 && banks[4].synth.mix[1][RoutParameterClips.DELAY] == 63, "pickup on crossing");
        cc(1, 14, 0); cc(1, 14, 127);
        expect(RoutDj44.FollowPage.SENDS, 4, 1, "REVERB");
        check(banks[4].synth.mix[1][RoutParameterClips.REVERB] == 100, "Mid sets Reverb");
        cc(1, 20, 0); cc(1, 20, 90);
        expect(RoutDj44.FollowPage.SENDS, 4, 1, "DUCK");
        check(banks[4].synth.duckKeys[1] == 71, "synth Duck Key follows Filter");
        cc(1, 18, 64);
        expect(RoutDj44.FollowPage.MIX, 4, 1, "PAN");
        press(1, 76);
        expect(RoutDj44.FollowPage.MIX, 4, 1, "MUTE");
        press(0, 30);
        expect(RoutDj44.FollowPage.BANKS, -1, 0, "MUTE");
        cc(1, 4, 30);
        expect(RoutDj44.FollowPage.BANKS, -1, 5, "LEVEL");
        cc(1, 22, 70);
        expect(RoutDj44.FollowPage.GROUPS, -1, 4, "LEVEL");
        press(0, 52);
        expect(RoutDj44.FollowPage.GROUPS, -1, 0, "MUTE");
        cc(1, 92, 12);
        expect(RoutDj44.FollowPage.GROUPS, -1, 0, "CROSSFADE");
        int before = reveals;
        press(1, 56); press(1, 74); press(1, 80); press(1, 78);
        press(1, 48);
        dj.resetSceneControls();
        dj.tick(++now); dj.refresh();
        check(before == reveals, "transport and outgoing feedback leave the screen alone");
        dj.followOnThor = false;
        cc(0, 92, 65);
        check(before == reveals && group.cross == 51, "disabling follow preserves normal mixer control");
    }

    public void stripChanged(int b, int p, String c, int value) {}
    public void pathsChanged() {}
    public void deckFocusChanged() { focusUpdates++; }
    public void scenes(int d) { if (d == 0) loads++; else sceneDelta += d; }
    public boolean feedback(int d, int cc, int v) {
        if (!feedbackAvailable) return false;
        leds[d][cc] = v;
        sent++;
        return true;
    }
}
