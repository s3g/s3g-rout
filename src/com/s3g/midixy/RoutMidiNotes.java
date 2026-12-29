package com.s3g.midixy;

import java.util.Arrays;

/** Note ownership for a single bank. Drum gates retrigger, while lanes may share a sustained pitch. */
final class RoutMidiNotes {
    enum Output {
        INTERNAL("Internal"), MIDI("MIDI Note"), BOTH("Both");

        final String label;
        Output(String label) { this.label = label; }
        boolean internal() { return this != MIDI; }
        boolean midi() { return this != INTERNAL; }
    }

    interface Wire { void send(int status, int note, int velocity); }

    /** All banks share one port. Send the final Note Off only after its last owner lets go. */
    static final class Gates {
        private final int[][] owners = new int[16][128];
        private int usedChannels;

        void press(int ch, int pitch, int velocity, Wire wire) {
            usedChannels |= 1 << ch;
            if (owners[ch][pitch]++ == 0) wire.send(0x90 | ch, pitch, velocity);
        }

        void allNotesOff(RoutMidiNotes[] banks, boolean everyChannel, Wire wire) {
            int channels = everyChannel ? 0xffff : usedChannels;
            usedChannels = 0;
            // Release owned gates first for receivers that only understand Note Off.
            for (RoutMidiNotes bank : banks) bank.releaseForStop(wire);
            for (int ch = 0; ch < 16; ch++) {
                if ((channels & (1 << ch)) == 0) continue;
                wire.send(0xb0 | ch, 64, 0);
                wire.send(0xb0 | ch, 123, 0);
            }
        }

        void lift(int ch, int pitch, Wire wire) {
            if (--owners[ch][pitch] == 0) wire.send(0x80 | ch, pitch, 0);
        }
    }

    private final Gates gates;
    private int channel;
    private final int[] laneNotes = new int[GestureEngine.LANES];
    // A manual All Notes Off may interrupt a held key while transport keeps running.
    private final int[] silencedNotes = new int[GestureEngine.LANES];
    private final int[] drums = new int[128];
    private int strikeId;

    RoutMidiNotes(int bank) {
        this(RoutBankChannels.DEFAULT.get(bank, RoutBankChannels.Role.NOTES), new Gates());
    }

    RoutMidiNotes(int channelNumber, Gates gates) {
        this.gates = gates;
        channel = channelNumber - 1;
        Arrays.fill(laneNotes, RoutSynth.REST);
        Arrays.fill(silencedNotes, RoutSynth.REST);
    }

    void setChannel(int channelNumber, Wire wire) {
        if (channel == channelNumber - 1) return;
        clear(wire);
        channel = channelNumber - 1;
    }

    void pitch(int lane, int note, int velocity, Wire wire) {
        if (note >= 0 && note == silencedNotes[lane]) return;
        silencedNotes[lane] = RoutSynth.REST;
        int old = laneNotes[lane];
        if (old == note) return;
        laneNotes[lane] = RoutSynth.REST;
        if (old >= 0) gates.lift(channel, old, wire);
        if (note < 0) return;
        laneNotes[lane] = note;
        gates.press(channel, note, velocity, wire);
    }

    int hit(int pitch, int velocity, Wire wire) {
        if (drums[pitch] != 0) gates.lift(channel, pitch, wire);
        if (++strikeId == 0) strikeId = 1;
        int id = strikeId;
        drums[pitch] = id;
        gates.press(channel, pitch, velocity, wire);
        return id;
    }

    void releaseHit(int pitch, int id, Wire wire) {
        if (drums[pitch] != id) return;
        drums[pitch] = 0;
        gates.lift(channel, pitch, wire);
    }

    void clear(Wire wire) {
        for (int lane = 0; lane < laneNotes.length; lane++) pitch(lane, RoutSynth.REST, 0, wire);
        clearDrums(wire);
    }

    private void releaseForStop(Wire wire) {
        for (int lane = 0; lane < laneNotes.length; lane++) {
            int note = laneNotes[lane];
            if (note < 0) continue;
            pitch(lane, RoutSynth.REST, 0, wire);
            silencedNotes[lane] = note;
        }
        clearDrums(wire);
    }

    private void clearDrums(Wire wire) {
        for (int note = 0; note < drums.length; note++) {
            if (drums[note] != 0) releaseHit(note, drums[note], wire);
        }
    }
}
