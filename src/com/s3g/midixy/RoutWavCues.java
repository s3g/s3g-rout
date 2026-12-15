package com.s3g.midixy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.TreeMap;

/** RIFF marker codec adapted from the WAV marker editor in s3g TRKR. */
final class RoutWavCues {
    static final int MAX_CUES = 128;
    private static final int RIFF = tag("RIFF"), WAVE = tag("WAVE"), CUE = tag("cue "),
        DATA = tag("data"), LIST = tag("LIST"), ADTL = tag("adtl"), LABEL = tag("labl"), PLAYLIST = tag("plst");

    static final class Cue {
        final int frame;
        final String name;
        Cue(int frame, String name) { this.frame = frame; this.name = cleanName(name); }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Cue)) return false;
            Cue cue = (Cue) other;
            return frame == cue.frame && name.equals(cue.name);
        }

        @Override public int hashCode() { return 31 * frame + name.hashCode(); }
    }

    private static final Cue IMPLICIT_START = new Cue(0, "");

    private static final class Chunk {
        final int start, size, type;
        Chunk(int start, int size, int type) { this.start = start; this.size = size; this.type = type; }
        int end() { return start + size; }
        int padded() { return size + (size & 1); }
    }

    static List<Cue> read(byte[] source, int frames) throws IOException {
        ByteBuffer raw = little(source);
        TreeMap<Integer, Integer> idsByFrame = new TreeMap<>();
        HashMap<Integer, String> names = new HashMap<>();
        for (Chunk chunk : chunks(raw)) {
            if (chunk.type == CUE && chunk.size >= 4) {
                long count = Integer.toUnsignedLong(raw.getInt(chunk.start));
                if (count > (chunk.size - 4) / 24) continue;
                for (int i = 0; i < count; ++i) {
                    int at = chunk.start + 4 + 24 * i;
                    if (raw.getInt(at + 8) != DATA || raw.getInt(at + 12) != 0 || raw.getInt(at + 16) != 0) continue;
                    int frame = raw.getInt(at + 20);
                    if (frame >= 0 && frame < frames) {
                        idsByFrame.putIfAbsent(frame, raw.getInt(at));
                        if (idsByFrame.size() > MAX_CUES) idsByFrame.pollLastEntry();
                    }
                }
            } else if (isMarkerList(raw, chunk)) {
                for (int at = chunk.start + 4; at + 8 <= chunk.end();) {
                    int size = raw.getInt(at + 4), body = at + 8;
                    if (size < 0 || (long) body + size + (size & 1) > chunk.end()) break;
                    if (raw.getInt(at) == LABEL && size >= 5) {
                        int text = body + 4, length = 0;
                        while (length < Math.min(23, size - 4) && source[text + length] != 0) ++length;
                        names.put(raw.getInt(body), new String(source, text, length, StandardCharsets.US_ASCII));
                    }
                    at = body + size + (size & 1);
                }
            }
        }
        ArrayList<Cue> result = new ArrayList<>();
        if (idsByFrame.isEmpty()) return result;
        if (!idsByFrame.containsKey(0)) result.add(IMPLICIT_START);
        idsByFrame.forEach((frame, id) -> {
            if (result.size() < MAX_CUES) result.add(new Cue(frame, names.getOrDefault(id, "")));
        });
        return result;
    }

    static void write(byte[] source, OutputStream out, List<Cue> markers, int frames) throws IOException {
        if (out == null) throw new IOException("Cannot open WAV destination");
        validate(markers, frames);
        int labelsSize = 4;
        for (Cue cue : markers) {
            if (!cue.name.isEmpty()) {
                int bytes = 5 + cue.name.length();
                labelsSize += 8 + bytes + (bytes & 1);
            }
        }
        ByteBuffer raw = little(source);
        List<Chunk> all = chunks(raw);
        int dataChunks = 0, riffSize = 4 + 8 + 4 + 24 * markers.size();
        if (labelsSize > 4) riffSize += 8 + labelsSize;
        ArrayList<Chunk> keep = new ArrayList<>();
        for (Chunk chunk : all) {
            if (chunk.type == DATA) ++dataChunks;
            if (chunk.type == CUE || chunk.type == PLAYLIST || isMarkerList(raw, chunk)) continue;
            keep.add(chunk);
            riffSize += 8 + chunk.padded();
        }
        if (dataChunks != 1) throw new IOException("Use a WAV with one audio data chunk");
        ints(out, RIFF, riffSize, WAVE);
        for (Chunk chunk : keep) out.write(source, chunk.start - 8, 8 + chunk.padded());
        ints(out, CUE, 4 + 24 * markers.size(), markers.size());
        for (int i = 0; i < markers.size(); ++i) {
            int frame = markers.get(i).frame;
            ints(out, i + 1, frame, DATA, 0, 0, frame);
        }
        if (labelsSize == 4) return;
        ints(out, LIST, labelsSize, ADTL);
        for (int i = 0; i < markers.size(); ++i) {
            String name = markers.get(i).name;
            if (name.isEmpty()) continue;
            byte[] text = name.getBytes(StandardCharsets.US_ASCII);
            int length = 5 + text.length;
            ints(out, LABEL, length, i + 1);
            out.write(text);
            out.write(0);
            if ((length & 1) != 0) out.write(0);
        }
    }

    static void validate(List<Cue> markers, int frames) throws IOException {
        if (markers.isEmpty() || markers.size() > MAX_CUES || markers.get(0).frame != 0) {
            throw new IOException("Invalid WAV marker map");
        }
        int previous = -1;
        for (Cue cue : markers) {
            if (cue.frame <= previous || cue.frame >= frames) throw new IOException("Invalid WAV marker position");
            previous = cue.frame;
        }
    }

    private static List<Chunk> chunks(ByteBuffer raw) throws IOException {
        if (raw.capacity() < 12 || raw.getInt(0) != RIFF || raw.getInt(8) != WAVE)
            throw new IOException("Choose a RIFF WAV file");
        long end = Integer.toUnsignedLong(raw.getInt(4)) + 8;
        if (end < 12 || end > raw.capacity()) throw new IOException("WAV length is inconsistent");
        ArrayList<Chunk> result = new ArrayList<>();
        for (int at = 12; at < end;) {
            if (at + 8 > end || result.size() >= 10000) throw new IOException("Invalid WAV chunks");
            int size = raw.getInt(at + 4), body = at + 8;
            if (size < 0 || (long) body + size + (size & 1) > end) throw new IOException("Truncated WAV chunk");
            result.add(new Chunk(body, size, raw.getInt(at)));
            at = body + size + (size & 1);
        }
        return result;
    }

    private static boolean isMarkerList(ByteBuffer raw, Chunk chunk) {
        return chunk.type == LIST && chunk.size >= 4 && raw.getInt(chunk.start) == ADTL;
    }

    private static int tag(String text) {
        return little(text.getBytes(StandardCharsets.US_ASCII)).getInt();
    }

    private static ByteBuffer little(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }

    private static void ints(OutputStream out, int... values) throws IOException {
        ByteBuffer raw = ByteBuffer.allocate(4 * values.length).order(ByteOrder.LITTLE_ENDIAN);
        for (int value : values) raw.putInt(value);
        out.write(raw.array());
    }

    private static String cleanName(String name) {
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < name.length() && clean.length() < 23; ++i) {
            char c = name.charAt(i);
            clean.append(c >= 32 && c < 127 ? c : '?');
        }
        return clean.toString();
    }

    private RoutWavCues() {}
}
