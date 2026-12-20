package com.s3g.midixy;

public final class RoutDj44Test implements RoutDj44.Host {
    private final GestureEngine[] banks = new GestureEngine[8];
    private final int[][] leds = new int[2][128];
    private RoutBankGroups group = RoutBankGroups.DIRECT;
    private RoutDj44 dj;
    private long now = 500;
    private int main = 100;
    private int sent, sceneDelta, loads, focusUpdates;

    public static void main(String[] args) {
        new RoutDj44Test().exercise();
        System.out.println("DJ44 mapping, mixed banks, transport, pickup and feedback passed");
    }

    private void exercise() {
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
        loopSizeBounds();
        bankLoopTransport();
        bankLoopDrumCrossings();
        bankLoopSynthGates();
        regionAndMain();
        regionCrossings();
        transportDisplay();
        displayAndFocus();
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
        check(group.enabled && group.one == 31 && group.two == 51 && group.cross == 100, "group controls");
        globalChannelInput();
        check(group.group(2) == 1 && group.group(4) == 1 && group.group(7) == 0
                && group.gain(7) == 1, "arbitrary mixed membership and direct bank");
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
        press(0, 81); // B happens to be SYNTH and in Group 2
        press(0, 80);
        cc(0, 18, 64); cc(0, 18, 100);
        check(banks[1].synth.mix[1][RoutParameterClips.PAN] == 58, "left deck edits synth");
        // BASIC is deliberately represented by a null patch until its first edit.
        int cutoff = banks[1].synth.editPatch(2).cutoff;
        cc(0, 20, Math.round(127 * RoutModulation.cutoffPosition(cutoff)));
        cc(0, 20, cutoff > 1000 ? 12 : 112);
        check(banks[1].synth.patches[2] != null && banks[1].synth.patches[2].cutoff != cutoff,
                "filter edits the focused synth bank's default sound");
        press(0, 81); // C sample
        cc(0, 18, 64); cc(0, 18, 10);
        check(banks[2].percussion.pans[0] == -84, "left deck edits sample");
        cc(0, 20, 0); cc(0, 20, 100);
        check(banks[2].percussion.sends[1][RoutPercussionMix.Bus.REVERB.ordinal()] == 79, "sample sends");
        press(0, 79); press(0, 79);
        cc(0, 116, 127); dj.refresh();
        check(leds[0][27] == 1 && leds[0][26] == 6, "bank A and its remembered P6");
        cc(0, 116, 0); dj.refresh();
        check(leds[0][26] == 6, "shift release returns to P6");
        cc(1, 28, 1);
        check(banks[4].lanes[0].speed > 1, "relative clockwise speed");
        press(1, 48);
        check(banks[4].lanes[0].speed == 1, "default speed reset");
        GestureEngine.Lane savedLane = banks[0].lanes[5];
        banks[0].setTransport(savedLane, 1.5f, savedLane.direction, savedLane.retrigger, now);
        GestureScenes.Scene saved = new GestureScenes.Scene(banks[0].snapshot(), 40,
                banks[0].snapshotGroupMotions(), banks[0].snapshotGroupBlends());
        dj.sceneSpeeds(saved);
        cc(0, 28, 1);
        press(0, 48);
        check(banks[0].lanes[5].speed == saved.takes[5].speed, "scene speed reset");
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
        check(bank.bankLoop.marked() && !banks[4].bankLoop.marked(), "capture confined to focused bank");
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
        for (int i = 0; i < 4; i++) bank.toggle(bank.lanes[i], now);
        now += 123;
        for (int i = 0; i < 4; i++) bank.toggle(bank.lanes[i], now);
        bank.tick(now + 140);
        for (int i = 0; i < 4; i++) {
            check(Math.abs(bank.playhead(bank.lanes[i]) - expected[0][i]) < .0002, "pause/resume entire group");
        }
        now += 200;
        bank.tick(now);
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
            check(bank.bankLoop.active() && bank.bankLoop.size.length == 200, "Size retains current subdivision");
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
        bank.bankLoop.markIn(725);
        bank.bankLoop.markOut(1240); // Across the end of the gesture. The middle pad is outside.
        bank.bankLoop.restart(1500);
        int[] hits = new int[6];
        for (long t = 1500; t <= 3560; t += 10) bank.playPercussion(t, hit -> hits[hit.pad]++);
        check(hits[0] == 4 && hits[2] == 4 && hits[1] == 0, "four passes reproduce captured strikes across wrap");
        bank.clear(lane);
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
        bank.bankLoop.markIn(545); // 35 ms into the held note.
        bank.bankLoop.markOut(745);
        bank.bankLoop.restart(800);
        for (int i = 0; i < 3; i++) {
            bank.tick(800 + i * 200);
            check(bank.synthNote(lane) == note, "captured key returns at In");
            bank.tick(960 + i * 200);
            check(bank.synthNote(lane) == RoutSynth.REST, "captured key releases inside shared loop");
        }
    }

    private void regionAndMain() {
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

        for (int deck = 0; deck < 2; deck++) {
            GestureEngine bank = banks[deck * 4];
            GestureEngine.Lane lane = bank.lanes[0];
            GestureEngine.Take[] originals = bank.snapshot();
            for (GestureEngine.Lane other : bank.lanes) {
                if (other != lane && other.playing) bank.toggle(other, ++now);
            }
            if (lane.playing) press(deck, 56);
            bank.rewind(lane, ++now);
            bank.beginScrub(lane, 128 + deck, ++now);
            bank.scrubTo(lane, .25f, ++now, false);
            bank.endScrub(lane, ++now);
            press(deck, 44);
            int in = lane.pendingRegionIn;
            bank.beginScrub(lane, 128 + deck, ++now);
            bank.scrubTo(lane, .75f, ++now, false);
            bank.endScrub(lane, ++now);
            press(deck, 46);
            int out = lane.loopOut;
            check(Math.abs(in - lane.duration * .25f) <= 1 && Math.abs(out - lane.duration * .75f) <= 1
                    && lane.regionPlaying && lane.playing, "Out starts previously paused marked path");
            dj.refresh();
            check(leds[deck][84] == 127 && leds[deck][26] == 0, "solo loop reports full size");
            for (GestureEngine.Lane other : bank.lanes) if (other != lane)
                check(!other.playing, "other paused paths stay paused");
            cc(deck, 26, 127);
            check(lane.loopIn == in && Math.abs(lane.loopOut - in - (out - in) * .5f) <= 1, "halve region");
            dj.refresh();
            check(leds[deck][26] == 1, "solo half size on direct LCD scale");
            for (GestureEngine.Direction direction : GestureEngine.Direction.values()) {
                bank.setTransport(lane, 1, direction, true, ++now);
                bank.rewind(lane, ++now);
                for (int i = 0; i < 12; i++) {
                    now += Math.max(1, lane.duration / 9);
                    bank.updatePlayback(lane, now);
                    float ms = bank.playhead(lane) * lane.duration;
                    check(ms >= in - 1 && ms <= lane.loopOut + 1, "cursor stays inside " + direction);
                }
            }
            int cursor = bank.regionCursor(lane, now);
            press(deck, 46); dj.refresh();
            check(!lane.regionPlaying && leds[deck][84] == 0
                    && Math.abs(bank.regionCursor(lane, now) - cursor) <= 3, "release preserves position");
            press(deck, 84);
            press(deck, 80); dj.refresh();
            check(leds[deck][84] == 0 && lane.regionPlaying, "region follows its own path");
            press(deck, 78);
            bank.load(bank.snapshot(), ++now);
            check(!lane.regionPlaying && lane.loopOut == 0, "scene recall clears live regions");
            bank.load(originals, ++now);
        }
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
                            && dj.focusLabel(deck).endsWith(":P2"), "LCD and Thor stay on P2 after Play/Pause");
                }
                press(deck, 78);
            }
        }
    }

    private void displayAndFocus() {
        for (boolean percent : new boolean[]{true, false}) {
            dj.setDisplayScales(percent, percent);
            for (int deck = 0; deck < 2; deck++) {
                int startBank = deck * 4;
                for (int bankStep = 0; bankStep < 8; bankStep++) {
                    int bank = (startBank + bankStep) % 8;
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
                        check(dj.focusLabel(deck).equals(RoutPercussion.bankName(bank) + ":P" + (path + 1))
                                && mark.contains(deck == 0 ? "L" : "R"), "Thor deck target");
                        if (bank == (1 - deck) * 4 && path == 0) check(mark.equals("L/R"), "shared tile");
                    }
                    press(deck, 81);
                }
            }
        }
        int before = focusUpdates;
        cc(1, 80, 127); cc(1, 80, 127); cc(1, 81, 0); press(1, 78);
        check(focusUpdates == before + 2 && dj.focusLabel(1).equals("E:P1"), "release and reverse");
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
        check(group.enabled, "right Kill does not toggle the global crossfade");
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
        else if (t == RoutModulation.CROSS_ENABLE) group = group.fade(v > 0, group.cross);
        else if (t == RoutModulation.CROSSFADE) group = group.fade(group.enabled, v);
        else banks[t - RoutModulation.BANK_MUTE].setBankMuted(v > 0);
    }
    public void stripChanged(int b, int p, int c) {}
    public void pathsChanged() {}
    public void deckFocusChanged() { focusUpdates++; }
    public void scenes(int d) { if (d == 0) loads++; else sceneDelta += d; }
    public boolean feedback(int d, int cc, int v) { leds[d][cc] = v; sent++; return true; }
}
