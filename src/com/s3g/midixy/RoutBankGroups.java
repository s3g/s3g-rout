package com.s3g.midixy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Immutable scene mix. Tag 0 passes directly to the shared mix. */
final class RoutBankGroups {
    static final int BANKS = GestureEngine.MIDI_BANKS;
    static final RoutBankGroups DIRECT = new RoutBankGroups(0, 100, 100, false, 50, 0);
    final int tags, one, two, cross, muteMask;
    final boolean enabled;
    private final float leftGain, rightGain;

    private RoutBankGroups(int tags, int one, int two, boolean enabled, int cross, int muteMask) {
        this.tags = tags;
        this.one = one;
        this.two = two;
        this.enabled = enabled;
        this.cross = cross;
        this.muteMask = muteMask;
        double angle = cross * Math.PI / 200;
        leftGain = muted(1) ? 0 : one * .01f * (!enabled ? 1 : cross == 100 ? 0 : (float)Math.cos(angle));
        rightGain = muted(2) ? 0 : two * .01f * (!enabled ? 1 : (float)Math.sin(angle));
    }

    int group(int bank) { return (tags >>> (2 * bank)) & 3; }
    /** With no assigned groups, each deck browses its four physical banks. */
    int nextBankForDeck(int deck, int current, int direction) {
        for (int step = 1; step <= BANKS; step++) {
            int bank = Math.floorMod(current + step * direction, BANKS);
            int member = tags == 0 ? bank / (BANKS / 2) + 1 : group(bank);
            if (member == deck + 1) return bank;
        }
        return -1;
    }

    float gain(int bank) {
        int group = group(bank);
        return group == 0 ? 1f : group == 1 ? leftGain : rightGain;
    }

    RoutBankGroups assign(int bank, int group) {
        int shift = 2 * bank;
        return new RoutBankGroups((tags & ~(3 << shift)) | (group << shift), one, two, enabled, cross, muteMask);
    }

    RoutBankGroups split() {
        int split = 0;
        for (int bank = 0; bank < BANKS; bank++) split |= (bank < BANKS / 2 ? 1 : 2) << (2 * bank);
        return new RoutBankGroups(split, one, two, enabled, cross, muteMask);
    }

    RoutBankGroups level(int group, int value) {
        return new RoutBankGroups(tags, group == 1 ? value : one, group == 2 ? value : two, enabled, cross, muteMask);
    }

    RoutBankGroups fade(boolean on, int position) { return new RoutBankGroups(tags, one, two, on, position, muteMask); }

    boolean muted(int group) { return (muteMask & (1 << (group - 1))) != 0; }

    RoutBankGroups mute(int group, boolean muted) {
        int bit = 1 << (group - 1);
        return new RoutBankGroups(tags, one, two, enabled, cross, muted ? muteMask | bit : muteMask & ~bit);
    }

    boolean same(RoutBankGroups next) {
        return next.muteMask == muteMask && next.tags == tags && next.one == one && next.two == two && next.cross == cross && next.enabled == enabled;
    }

    void write(DataOutputStream out, boolean withMutes) throws IOException {
        out.writeShort(tags);
        out.writeByte(one);
        out.writeByte(two);
        out.writeBoolean(enabled);
        out.writeByte(cross);
        if (withMutes) out.writeByte(muteMask);
    }

    static RoutBankGroups read(DataInputStream in, boolean withMutes) throws IOException {
        int tags = in.readUnsignedShort(), one = in.readUnsignedByte(), two = in.readUnsignedByte();
        int on = in.readUnsignedByte(), cross = in.readUnsignedByte();
        int mutes = withMutes ? in.readUnsignedByte() : 0;
        if (mutes > 3 || one > 100 || two > 100 || on > 1 || cross > 100) throw new IOException("Invalid bank group mix");
        RoutBankGroups state = new RoutBankGroups(tags, one, two, on == 1, cross, mutes);
        for (int bank = 0; bank < BANKS; bank++)
            if (state.group(bank) == 3) throw new IOException("Invalid bank group assignment");
        return state;
    }

    /** One shared gain per bank and sample, including when a render block splits on a strike. */
    static final class Ramp {
        private final int length;
        private final float[] current = new float[BANKS], target = new float[BANKS], delta = new float[BANKS];
        private final int[] remaining = new int[BANKS];
        private final float[][] block = new float[BANKS][RoutPercussionMix.BLOCK];
        private final boolean[] moving = new boolean[BANKS];
        private RoutBankGroups previous;

        Ramp(int rate) {
            length = Math.max(1, rate / 200);
            Arrays.fill(current, 1f);
            Arrays.fill(target, 1f);
        }

        void begin(RoutBankGroups scene, int size) {
            for (int bank = 0; bank < BANKS; bank++) {
                if (scene != previous && scene.gain(bank) != target[bank]) {
                    target[bank] = scene.gain(bank);
                    remaining[bank] = length;
                    delta[bank] = (target[bank] - current[bank]) / length;
                }
                moving[bank] = remaining[bank] > 0;
                if (!moving[bank]) continue;
                for (int i = 0; i < size; i++) {
                    if (remaining[bank] > 0)
                        current[bank] = --remaining[bank] == 0 ? target[bank] : current[bank] + delta[bank];
                    block[bank][i] = current[bank];
                }
            }
            previous = scene;
        }

        float at(int bank, int offset) {
            return bank < 0 ? 1f : moving[bank] ? block[bank][offset] : current[bank];
        }
    }
}
