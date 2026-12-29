package com.s3g.midixy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Project-wide output channels, numbered 1–16 as displayed on the instrument. */
final class RoutBankChannels {
    enum Role {
        NOTES("Notes"), PATH("Path CC"), SPATIAL("Spatial CC");
        final String label;
        Role(String label) { this.label = label; }
    }

    private static final Role[] ROLES = Role.values();
    static final RoutBankChannels DEFAULT = defaults();
    private final int[] channels;

    private RoutBankChannels(int[] channels) { this.channels = channels; }

    private static RoutBankChannels defaults() {
        int[] values = new int[GestureEngine.MIDI_BANKS * ROLES.length];
        for (int bank = 0; bank < GestureEngine.MIDI_BANKS; bank++)
            for (Role role : ROLES)
                values[index(bank, role)] = 2 * bank + (role == Role.SPATIAL ? 2 : 1);
        return new RoutBankChannels(values);
    }

    private static int index(int bank, Role role) { return bank * ROLES.length + role.ordinal(); }

    int get(int bank, Role role) { return channels[index(bank, role)]; }

    RoutBankChannels with(int bank, Role role, int channel) {
        if (channel < 1 || channel > 16) throw new IllegalArgumentException("MIDI channel");
        if (get(bank, role) == channel) return this;
        int[] copy = channels.clone();
        copy[index(bank, role)] = channel;
        return new RoutBankChannels(copy);
    }

    boolean isDefault() { return Arrays.equals(channels, DEFAULT.channels); }

    String preference() {
        StringBuilder out = new StringBuilder();
        for (int channel : channels) out.append(Character.forDigit(channel - 1, 16));
        return out.toString();
    }

    static RoutBankChannels fromPreference(String value) {
        if (value == null || value.length() != DEFAULT.channels.length) return DEFAULT;
        int[] values = new int[value.length()];
        for (int i = 0; i < values.length; i++) {
            int digit = Character.digit(value.charAt(i), 16);
            if (digit < 0) return DEFAULT;
            values[i] = digit + 1;
        }
        return new RoutBankChannels(values);
    }

    void write(DataOutputStream out) throws IOException {
        for (int channel : channels) out.writeByte(channel);
    }

    static RoutBankChannels read(DataInputStream in) throws IOException {
        int[] values = new int[DEFAULT.channels.length];
        for (int i = 0; i < values.length; i++) {
            values[i] = in.readUnsignedByte();
            if (values[i] < 1 || values[i] > 16) throw new IOException("Invalid bank MIDI channel");
        }
        return new RoutBankChannels(values);
    }
}
