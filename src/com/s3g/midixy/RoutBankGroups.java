package com.s3g.midixy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Immutable scene mix. Tag 0 passes directly to the shared mix. */
final class RoutBankGroups {
    static final int BANKS = GestureEngine.MIDI_BANKS;
    static final RoutBankGroups DIRECT = new RoutBankGroups(0, 100, 100, false, 50);
    final int tags, one, two, cross;
    final boolean enabled;
    private final float leftGain, rightGain;

    private RoutBankGroups(int tags, int one, int two, boolean enabled, int cross) {
        this.tags = tags;
        this.one = one;
        this.two = two;
        this.enabled = enabled;
        this.cross = cross;
        double angle = cross * Math.PI / 200;
        leftGain = one * .01f * (!enabled ? 1 : cross == 100 ? 0 : (float)Math.cos(angle));
        rightGain = two * .01f * (!enabled ? 1 : (float)Math.sin(angle));
    }

    int group(int bank) { return (tags >>> (2 * bank)) & 3; }
    float gain(int bank) {
        int group = group(bank);
        return group == 0 ? 1f : group == 1 ? leftGain : rightGain;
    }

    RoutBankGroups assign(int bank, int group) {
        int shift = 2 * bank;
        return new RoutBankGroups((tags & ~(3 << shift)) | (group << shift), one, two, enabled, cross);
    }

    RoutBankGroups split() {
        int split = 0;
        for (int bank = 0; bank < BANKS; bank++) split |= (bank < BANKS / 2 ? 1 : 2) << (2 * bank);
        return new RoutBankGroups(split, one, two, enabled, cross);
    }

    RoutBankGroups level(int group, int value) {
        return new RoutBankGroups(tags, group == 1 ? value : one, group == 2 ? value : two, enabled, cross);
    }

    RoutBankGroups fade(boolean on, int position) { return new RoutBankGroups(tags, one, two, on, position); }

    boolean same(RoutBankGroups next) {
        return next.tags == tags && next.one == one && next.two == two && next.cross == cross && next.enabled == enabled;
    }

    void write(DataOutputStream out) throws IOException {
        out.writeShort(tags);
        out.writeByte(one);
        out.writeByte(two);
        out.writeBoolean(enabled);
        out.writeByte(cross);
    }

    static RoutBankGroups read(DataInputStream in) throws IOException {
        int tags = in.readUnsignedShort(), one = in.readUnsignedByte(), two = in.readUnsignedByte();
        int on = in.readUnsignedByte(), cross = in.readUnsignedByte();
        if (one > 100 || two > 100 || on > 1 || cross > 100) throw new IOException("Invalid bank group mix");
        RoutBankGroups state = new RoutBankGroups(tags, one, two, on == 1, cross);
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
