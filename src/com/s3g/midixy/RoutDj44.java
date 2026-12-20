package com.s3g.midixy;

import java.util.Arrays;

/** Faderfox DJ44, decks A/B, FX 1/2 and momentary CC keys. UI-thread owned. */
final class RoutDj44 {
    interface Host {
        RoutBankGroups groups();
        void mix(int target, int percent);
        int mainLevel();
        void setMainLevel(int percent);
        void stripChanged(int bank, int strip, int control);
        void pathsChanged();
        void deckFocusChanged();
        void scenes(int direction); // zero loads the selected scene
        boolean feedback(int deck, int cc, int value);
    }

    static final int FILTER = 4;
    private static final RoutModulation.Parameter[] PARAMETERS = RoutModulation.Parameter.values();
    private static final int BANKS = GestureEngine.MIDI_BANKS, PATHS = GestureEngine.LANES;
    private final GestureEngine[] banks;
    private final Host host;
    private final int[] focus = {0, 4};
    private final int[][] paths = new int[2][BANKS];
    private final int[] physical = new int[256], written = new int[256], targets = new int[256];
    private final boolean[] down = new boolean[256];
    private final int[] sent = new int[256];
    private final float[][] sceneSpeed = new float[BANKS][PATHS];
    private boolean shift;
    private boolean percentDisplay = true, bankPercentDisplay = true;
    private int lastSource = -1, lastValue, pickupAt = -1;
    private final GestureEngine[] scrubBank = new GestureEngine[2];
    private final GestureEngine.Lane[] scrubLane = new GestureEngine.Lane[2];
    private static final int SIZE_DISPLAY_MS = 1500;
    private final long[] sizeUntil = new long[2];
    private final long[] scrubUntil = new long[2];

    RoutDj44(GestureEngine[] banks, Host host) {
        this.banks = banks;
        this.host = host;
        for (float[] speeds : sceneSpeed) Arrays.fill(speeds, 1);
        invalidateFeedback();
        resetPickup();
    }

    void disconnect(long now) {
        endScrubs(now);
        for (GestureEngine bank : banks) {
            bank.bankLoop.clear(now);
            for (GestureEngine.Lane lane : bank.lanes) {
                lane.pendingRegionIn = -1;
                lane.regionSize.capture(0);
                if (lane.loopOut == 0) continue;
                bank.setRegion(lane, 0, lane.duration, false, now);
                lane.loopOut = 0;
            }
        }
        Arrays.fill(sizeUntil, 0);
        Arrays.fill(down, false);
        shift = false;
        lastSource = pickupAt = -1;
        invalidateFeedback();
        resetPickup();
    }

    void endScrubs(long now) {
        for (int deck = 0; deck < 2; deck++) endScrub(deck, now);
    }

    private void endScrub(int deck, long now) {
        GestureEngine.Lane lane = scrubLane[deck];
        if (lane != null && lane.scrubPointer == 128 + deck) scrubBank[deck].endScrub(lane, now);
        scrubLane[deck] = null;
        scrubBank[deck] = null;
    }

    void tick(long now) {
        for (int deck = 0; deck < 2; deck++) {
            if (now >= sizeUntil[deck]) sizeUntil[deck] = 0;
            if (scrubLane[deck] != null && now >= scrubUntil[deck]) {
                endScrub(deck, now);
                host.pathsChanged();
            }
        }
    }

    void invalidateFeedback() { Arrays.fill(sent, -1); }

    boolean percentDisplay() { return percentDisplay; }

    boolean bankPercentDisplay() { return bankPercentDisplay; }

    void setDisplayScales(boolean pathPercent, boolean bankPercent) {
        percentDisplay = pathPercent;
        bankPercentDisplay = bankPercent;
        invalidateFeedback();
    }

    private static int displayValue(int number, boolean percentDisplay) {
        // Scale 1 bins 128 incoming values into 100 digits. Scale 9 takes the digit directly.
        return percentDisplay ? (number * 128 + 99) / 100 : number;
    }

    private int selectedPath(int deck) { return paths[deck][focus[deck]]; }

    String focusLabel(int deck) {
        return RoutPercussion.bankName(focus[deck]) + ":" + RoutPercussion.pathName(selectedPath(deck));
    }

    String deckMark(int bank, int path) {
        boolean left = focus[0] == bank && selectedPath(0) == path;
        boolean right = focus[1] == bank && selectedPath(1) == path;
        if (left && right) return "L/R";
        return left ? "L" : right ? "R" : "";
    }

    private void resetPickup() {
        Arrays.fill(physical, -1);
        Arrays.fill(written, -1);
        Arrays.fill(targets, -1);
    }

    void sceneSpeeds(GestureScenes.Scene scene) {
        Arrays.fill(sizeUntil, 0);
        for (int b = 0; b < BANKS; ++b) {
            GestureScenes.Scene bank = scene.bank(b);
            for (int p = 0; p < PATHS; ++p) {
                GestureEngine.Take take = bank == null ? null : bank.takes[p];
                sceneSpeed[b][p] = take == null ? 1 : take.speed;
            }
        }
        resetPickup();
    }

    // Arm on crossing the software value. Re-arm after another editor or a routing change.
    private boolean pickup(int source, int target, int current, int value) {
        int previous = targets[source] == target ? physical[source] : -1;
        boolean caught = previous >= 0 && written[source] == current;
        if (!caught) caught = Math.abs(value - current) <= 1
                || previous >= 0 && (previous - current) * (value - current) <= 0;
        physical[source] = value;
        targets[source] = target;
        written[source] = caught ? value : -1;
        if (!caught) pickupAt = current;
        return caught;
    }

    private boolean press(int source, int value) {
        source &= ~1; // A release can arrive on the shifted address.
        boolean held = value != 0, edge = held && !down[source];
        down[source] = held;
        return edge;
    }

    private static int percent(int midi) { return Math.round(100 * midi / 127f); }
    private static int midi(int percent) { return Math.round(127 * percent / 100f); }
    private static int relative(int value) { return value < 64 ? value : value - 128; }

    String inputReadout() {
        if (lastSource < 0) return "Move a DJ44 control";
        int channel = (lastSource >> 7) + 1, cc = lastSource & 127;
        String event = "CH " + channel + "  CC " + cc + "  " + lastValue;
        if (channel > 2) return event + "\nOutside preset channels";
        if (pickupAt >= 0) return event + "\nPick up at " + pickupAt + "%";
        if (cc == 92) return event + "\nCrossfade " + host.groups().cross + "%";
        return event;
    }

    void cc(int source, int value, long now) {
        lastSource = source;
        lastValue = value;
        pickupAt = -1;
        int deck = source >> 7, cc = source & 127;
        if (deck > 1) return;
        // The DJ44 global section selects either channel independently of its two decks.
        if (cc == 116) {
            shift = value != 0;
            return;
        }
        if (cc == 94) {
            int next = percent(value), current = host.mainLevel();
            if (pickup(source, 94, current, next) && next != current) host.setMainLevel(next);
            return;
        }
        if (cc == 102) {
            int step = relative(value);
            if (step != 0) host.scenes(step);
            return;
        }
        if (cc == 108 || cc == 110) {
            if (press(source, value)) host.scenes(0);
            return;
        }
        if (value == 0 && cc >= 30 && cc <= 87 && cc % 2 != 0) {
            press(source, value);
            return;
        }
        RoutBankGroups groups = host.groups();
        if (deck == 0 && cc == 52) {
            if (press(source, value)) host.mix(RoutModulation.CROSS_ENABLE, groups.enabled ? 0 : 100);
            return;
        }
        if (cc == 22 || cc == 92) {
            int target = cc == 92 ? RoutModulation.CROSSFADE : RoutModulation.GROUP_1 + deck;
            int current = cc == 92 ? groups.cross : deck == 0 ? groups.one : groups.two;
            if (pickup(source, target, current, percent(value))) host.mix(target, percent(value));
            return;
        }
        if (cc % 2 == 0 && (cc >= 2 && cc <= 8 || cc >= 30 && cc <= 36)) {
            boolean mute = cc >= 30;
            int index = deck * 4 + (cc - (mute ? 30 : 2)) / 2;
            GestureEngine fixed = banks[index];
            if (mute) {
                if (press(source, value) && fixed.noteMode())
                    host.mix(RoutModulation.BANK_MUTE + index, fixed.bankMuted ? 0 : 100);
            } else if (fixed.noteMode()) {
                int target = RoutModulation.MIX_BASE + index;
                int current = fixed.synthMode() ? fixed.synth.bankLevel : fixed.percussion.bankLevel;
                if (pickup(source, target, current, percent(value))) host.mix(target, percent(value));
            }
            return;
        }

        int b = focus[deck], p = paths[deck][b];
        GestureEngine bank = banks[b];
        if (cc == 78 || cc == 80 || cc == 79 || cc == 81) {
            if (!press(source, value)) return;
            int delta = cc < 80 ? -1 : 1;
            endScrub(deck, now);
            if (cc % 2 != 0 || shift) selectBank(deck, Math.floorMod(b + delta, BANKS));
            else {
                sizeUntil[deck] = 0;
                paths[deck][b] = Math.floorMod(p + delta, PATHS);
                host.deckFocusChanged();
            }
            return;
        }
        if (cc >= 58 && cc <= 65) {
            if (!press(source, value)) return;
            int slot = (cc - 58) / 2;
            if (cc % 2 != 0 || shift) {
                endScrub(deck, now);
                selectBank(deck, deck * 4 + slot);
            }
            else if (bank.noteMode() && !bank.clips.recording && bank.clips.points(slot) > 0) {
                bank.clips.select(slot, now);
                bank.clips.play(now);
                bank.clips.resume(now);
                bank.clips.restart(now);
                host.pathsChanged();
            }
            return;
        }
        if (cc >= 10 && cc <= 20 && cc % 2 == 0) {
            if (bank.noteMode()) strip(source, b, p, cc, percent(value), now);
            return;
        }
        GestureEngine.Lane lane = bank.lanes[p];
        switch (cc) {
            case 26: case 44: case 46: case 84:
                if (cc != 26 && !press(source, value)) return;
                endScrub(deck, now);
                if (cc == 44) {
                    sizeUntil[deck] = 0;
                    if (bank.bankLoop.markIn(now)) break;
                }
                if (cc == 26 && relative(value) == 0) return;
                if (bank.bankLoop.marked()) {
                    if (cc == 46) bank.bankLoop.markOut(now);
                    else if (cc == 84) bank.bankLoop.restart(now);
                    else if (cc == 26) bank.bankLoop.resize(relative(value), now);
                } else if (lane.duration > 0 && lane.pointer < 0 && lane.scrubPointer < 0) {
                    editRegion(bank, lane, cc, value, now);
                }
                boolean group = bank.bankLoop.marked();
                GestureEngine.LoopSize size = group ? bank.bankLoop.size : lane.regionSize;
                boolean active = group ? bank.bankLoop.active() : lane.regionPlaying;
                if (size.length > 0 && (cc == 26 || active)) {
                    sizeUntil[deck] = now + SIZE_DISPLAY_MS;
                    // The hardware can also write its own encoder display between feedback frames.
                    sent[deck * 128 + 26] = -1;
                } else sizeUntil[deck] = 0;
                break;
            case 56: case 74: case 82: case 48:
                if (!press(source, value)) return;
                endScrub(deck, now);
                if (lane.duration == 0 || lane.pointer >= 0 || lane.scrubPointer >= 0) return;
                if (cc == 56) bank.toggle(lane, now);
                else if (cc == 48) bank.setTransport(lane, sceneSpeed[b][p], lane.direction, lane.retrigger, now);
                else bank.rewind(lane, now);
                break;
            case 28: case 24:
                int delta = relative(value);
                if (delta == 0 || lane.pointer >= 0 || lane.duration == 0) return;
                if (lane.scrubPointer >= 0 && (lane != scrubLane[deck] || lane.scrubPointer != 128 + deck)) return;
                if (cc == 28) {
                    float speed = (float) (lane.speed * Math.pow(2, delta / 48.0));
                    bank.setTransport(lane, speed, lane.direction, lane.retrigger, now);
                } else if (lane.scrubPointer == 128 + deck || bank.beginScrub(lane, 128 + deck, now)) {
                    scrubBank[deck] = bank;
                    scrubLane[deck] = lane;
                    scrubUntil[deck] = now + 110;
                    float fraction = (lane.scrubPosition - lane.travelStart()) / lane.travelSpan() + delta / 96f;
                    fraction -= (float) Math.floor(fraction);
                    bank.scrubTo(lane, (lane.travelStart() + fraction * lane.travelSpan()) / lane.duration, now, true);
                }
                break;
            default: return;
        }
        host.pathsChanged();
    }

    private void editRegion(GestureEngine bank, GestureEngine.Lane lane, int cc, int value, long now) {
        if (cc == 44) {
            int cursor = bank.regionCursor(lane, now);
            if (lane.regionPlaying) bank.setRegion(lane, lane.loopIn, lane.loopOut, false, now);
            lane.regionSize.capture(0);
            lane.loopOut = 0;
            lane.pendingRegionIn = cursor;
            return;
        }
        if (cc == 46) {
            if (lane.regionPlaying) {
                bank.setRegion(lane, lane.loopIn, lane.loopOut, false, now);
                return;
            }
            if (lane.pendingRegionIn < 0) return;
            int cursor = bank.regionCursor(lane, now);
            int in = Math.min(lane.pendingRegionIn, cursor);
            int out = Math.max(lane.pendingRegionIn, cursor);
            if (out - in < Math.min(20, lane.duration)) return;
            lane.regionSize.capture(out - in);
            lane.pendingRegionIn = -1;
            bank.setRegion(lane, in, out, true, now);
        } else if (cc == 26) {
            if (lane.regionSize.turn(relative(value))) bank.setRegion(lane, lane.loopIn,
                    lane.loopIn + (int) lane.regionSize.length, lane.regionPlaying, now);
            return;
        } else {
            if (lane.regionSize.length == 0) return;
            if (!lane.regionPlaying) bank.setRegion(lane, lane.loopIn, lane.loopOut, true, now);
        }
        bank.rewind(lane, now);
        if (!lane.playing) bank.toggle(lane, now);
    }

    private void selectBank(int deck, int bank) {
        sizeUntil[deck] = 0;
        focus[deck] = bank;
        host.deckFocusChanged();
    }

    private void strip(int source, int bankIndex, int path, int cc, int percent, long now) {
        GestureEngine bank = banks[bankIndex];
        boolean synth = bank.synthMode();
        int strip = (path + (cc == 12 ? 2 : cc == 14 || cc == 20 ? 1 : 0)) % PATHS;
        int control;
        switch (cc) {
            case 10: case 12: control = RoutParameterClips.LEVEL; break;
            case 14: control = RoutParameterClips.DELAY; break;
            case 16: control = RoutParameterClips.REVERB; break;
            case 18: control = RoutParameterClips.PAN; break;
            default: control = synth ? FILTER : RoutParameterClips.REVERB;
        }
        int target = RoutModulation.target(bankIndex, synth, strip, PARAMETERS[control]);
        if (control == FILTER) {
            RoutDrumPatch patch = bank.synth.editPatch(strip);
            int hz = patch.shape(RoutDrumPatch.CUTOFF);
            int current = Math.round(100 * RoutModulation.cutoffPosition(hz));
            if (!pickup(source, target, current, percent) || current == percent) return;
            int next = Math.round(RoutModulation.cutoffHz(percent * .01f));
            bank.clips.record(RoutParameterClips.sound(true, strip, patch.engine, false, RoutDrumPatch.CUTOFF), now, hz, next);
            bank.synth.patches[strip] = patch.editShape(RoutDrumPatch.CUTOFF, next);
        } else {
            RoutPercussion kit = bank.percussion;
            int bus = control == RoutParameterClips.DELAY ? RoutPercussionMix.Bus.DELAY.ordinal()
                    : RoutPercussionMix.Bus.REVERB.ordinal();
            int current = synth ? bank.synth.mix[strip][control] : control == RoutParameterClips.LEVEL
                    ? kit.levels[strip] : control == RoutParameterClips.PAN ? kit.pans[strip] : kit.sends[strip][bus];
            boolean pan = control == RoutParameterClips.PAN;
            if (!pickup(source, target, pan ? (current + 100) / 2 : current, percent)) return;
            int next = pan ? 2 * percent - 100 : percent;
            if (current == next) return;
            bank.clips.record(RoutParameterClips.mix(synth, strip, control), now, current, next);
            if (synth) bank.synth.setMix(strip, RoutSynth.MIX[control], next);
            else {
                if (control == RoutParameterClips.LEVEL) kit.levels[strip] = next;
                else if (pan) kit.pans[strip] = next;
                else kit.sends[strip][bus] = next;
                kit.updateMix(strip);
            }
        }
        host.stripChanged(bankIndex, strip, control);
    }

    private void send(int deck, int cc, int value) {
        int address = deck * 128 + cc;
        if (sent[address] != value && host.feedback(deck, cc, value)) sent[address] = value;
    }

    void refresh() {
        RoutBankGroups groups = host.groups();
        for (int d = 0; d < 2; d++) {
            int b = focus[d], p = paths[d][b];
            GestureEngine bank = banks[b];
            for (int i = 0; i < 4; i++) {
                GestureEngine fixed = banks[4 * d + i];
                send(d, 30 + 2 * i, fixed.noteMode() && fixed.bankMuted ? 127 : 0);
                send(d, 58 + 2 * i, bank.clips.running() && bank.clips.selected == i ? 127 : 0);
            }
            boolean looping = bank.bankLoop.marked() ? bank.bankLoop.active() : bank.lanes[p].regionPlaying;
            send(d, 84, looping ? 127 : 0);
            send(d, 56, bank.lanes[p].playing ? 127 : 0);
            // The controller chooses CC26 or CC27 according to its physical Shift key.
            GestureEngine.LoopSize size = bank.bankLoop.marked() ? bank.bankLoop.size : bank.lanes[p].regionSize;
            int digit = sizeUntil[d] != 0 && size.length > 0 ? size.divisions : p + 1;
            send(d, 26, displayValue(digit, percentDisplay));
            send(d, 27, displayValue(b + 1, bankPercentDisplay));
            send(d, 22, midi(d == 0 ? groups.one : groups.two));
        }
        send(0, 52, groups.enabled ? 127 : 0);
    }
}
