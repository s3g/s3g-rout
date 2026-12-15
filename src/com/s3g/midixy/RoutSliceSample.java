package com.s3g.midixy;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Collections;
import java.util.List;

/** A break with native-rate stereo PCM and the original WAV cue offsets. */
final class RoutSliceSample {
    static final int MAX_SLICES = 128, MAX_SECONDS = 30;
    static final int MAX_FILE_BYTES = 24 * 1024 * 1024;
    final String id;
    final int rate;
    final short[] pcm;
    static final int PEAK_BIN = 64;
    final int[] starts, transients;
    private final int[][] detected;
    final List<RoutWavCues.Cue> markers;
    final short[] low, high;

    private RoutSliceSample(String id, int rate, short[] pcm, List<RoutWavCues.Cue> markers) {
        this.id = id;
        this.rate = rate;
        this.pcm = pcm;
        this.markers = Collections.unmodifiableList(markers);
        starts = new int[markers.size()];
        for (int i = 0; i < starts.length; i++) starts[i] = markers.get(i).frame;
        low = new short[(frames() + PEAK_BIN - 1) / PEAK_BIN];
        high = new short[low.length];
        detected = analyse();
        transients = detected[1];
    }

    int[] detected(int sensitivity) { return detected[sensitivity]; }

    private int[][] analyse() {
        int frames = frames(), window = Math.max(1, rate / 250);
        int[][] cuts = new int[3][MAX_SLICES];
        int[] counts = {1, 1, 1}, last = {-rate, -rate, -rate};
        int[] floors = {1400, 900, 500}, gaps = {rate / 15, rate / 23, rate / 40};
        float[] rise = {3.6f, 2.8f, 1.9f};
        int peak = 0;
        float baseline = 0;
        for (int frame = 0; frame < frames; frame++) {
            int a = pcm[2 * frame], b = pcm[2 * frame + 1];
            int bin = frame / PEAK_BIN;
            low[bin] = (short) Math.min(low[bin], Math.min(a, b));
            high[bin] = (short) Math.max(high[bin], Math.max(a, b));
            int amp = Math.max(Math.abs(a), Math.abs(b));
            peak = Math.max(amp, peak);
            if ((frame + 1) % window != 0) continue;
            int start = frame + 1 - window;
            for (int i = 0; i < cuts.length; i++) {
                if (peak >= floors[i] && peak > rise[i] * baseline + 500 && start - last[i] >= gaps[i]) {
                    int cut = Math.max(0, start - rate / 400);
                    if (cut > 0 && counts[i] < MAX_SLICES) cuts[i][counts[i]++] = cut;
                    last[i] = start;
                }
            }
            baseline += .16f * (peak - baseline);
            peak = 0;
        }
        for (int i = 0; i < cuts.length; i++) cuts[i] = java.util.Arrays.copyOf(cuts[i], counts[i]);
        return cuts;
    }

    int frames() { return pcm.length / 2; }

    int nearZero(int frame, int radius) {
        int nearest = frame, quietest = frame, cost = level(frame);
        int crossingDistance = Integer.MAX_VALUE;
        for (int at = Math.max(1, frame - radius); at <= Math.min(frames() - 1, frame + radius); at++) {
            int level = level(at);
            if (level < cost || level == cost && Math.abs(at - frame) < Math.abs(quietest - frame)) {
                cost = level;
                quietest = at;
            }
            int previous = 2 * (at - 1), current = 2 * at;
            if (!crosses(pcm[previous], pcm[current]) && !crosses(pcm[previous + 1], pcm[current + 1])) continue;
            int distance = Math.abs(at - frame);
            if (distance < crossingDistance || distance == crossingDistance && level < level(nearest)) {
                crossingDistance = distance;
                nearest = at;
            }
        }
        return crossingDistance == Integer.MAX_VALUE ? quietest : nearest;
    }

    private int level(int frame) { return Math.abs((int) pcm[2 * frame]) + Math.abs((int) pcm[2 * frame + 1]); }

    private static boolean crosses(int a, int b) { return a < 0 && b >= 0 || a > 0 && b <= 0; }

    interface Portable { void write(DataOutputStream out, String id) throws IOException; }

    private static RoutSliceSample decode(String id, byte[] source) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
        if (source.length < 12 || in.getInt(0) != 0x46464952 || in.getInt(8) != 0x45564157) {
            throw new IOException("Choose a RIFF WAV");
        }
        long end = 8 + Integer.toUnsignedLong(in.getInt(4));
        if (end > source.length || end < 12) throw new IOException("Incomplete WAV");
        int rate = 0, channels = 0, bits = 0, format = 0, align = 0, data = -1, dataBytes = 0;
        for (int at = 12; at < end;) {
            if (at + 8 > end) throw new IOException("Incomplete WAV chunk");
            int tag = in.getInt(at), size = in.getInt(at + 4), body = at + 8;
            long next = (long) body + size + (size & 1);
            if (size < 0 || next > end) throw new IOException("Incomplete WAV chunk");
            if (tag == 0x20746d66 && size >= 16) { // fmt
                format = Short.toUnsignedInt(in.getShort(body));
                channels = Short.toUnsignedInt(in.getShort(body + 2));
                rate = in.getInt(body + 4);
                align = Short.toUnsignedInt(in.getShort(body + 12));
                bits = Short.toUnsignedInt(in.getShort(body + 14));
                if (format == 0xfffe && size >= 40) format = Short.toUnsignedInt(in.getShort(body + 24));
            } else if (tag == 0x61746164 && data < 0) { // data
                data = body;
                dataBytes = size;
            }
            at = (int) next;
        }
        boolean pcm = format == 1 && (bits == 16 || bits == 24 || bits == 32);
        if (!(pcm || format == 3 && bits == 32) || channels < 1 || channels > 2
                || rate < 8000 || rate > 96000 || align != channels * (bits / 8)
                || data < 0 || dataBytes % align != 0) {
            throw new IOException("Use a mono or stereo PCM or float WAV");
        }
        int frames = dataBytes / align;
        if (frames < 1 || frames > MAX_SECONDS * rate) throw new IOException("Use a WAV up to 30 seconds");
        short[] stereo = new short[frames * 2];
        in.position(data);
        for (int frame = 0; frame < stereo.length; frame += 2) {
            stereo[frame] = readValue(in, format, bits);
            stereo[frame + 1] = channels == 1 ? stereo[frame] : readValue(in, format, bits);
        }
        return new RoutSliceSample(id, rate, stereo, RoutWavCues.read(source, frames));
    }

    private static short readValue(ByteBuffer in, int format, int bits) {
        if (bits == 16) return in.getShort();
        if (bits == 24) {
            in.get(); // The lower byte is below PCM16 resolution.
            return in.getShort();
        }
        if (format == 1) return (short) (in.getInt() >> 16);
        float sample = in.getFloat();
        return (short) Math.max(-32768, Math.min(32767, Math.round(sample * 32768)));
    }

    /** Scene files keep asset IDs; portable project archives carry the original WAV. */
    static final class Store {
        private final File directory;
        private final HashMap<String, WeakReference<RoutSliceSample>> cache = new HashMap<>();

        Store(File directory) { this.directory = directory; }

        synchronized RoutSliceSample load(InputStream source) throws IOException {
            if (source == null) throw new IOException("Cannot open WAV");
            try (InputStream input = source; ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] block = new byte[65536];
                int count;
                while ((count = input.read(block)) != -1) {
                    if (bytes.size() + count > MAX_FILE_BYTES) throw new IOException("WAV is too large");
                    bytes.write(block, 0, count);
                }
                return store(bytes.toByteArray(), null);
            }
        }

        synchronized RoutSliceSample read(DataInputStream in) throws IOException {
            String id = in.readUTF();
            int bytes = in.readInt();
            if (!validId(id) || bytes < 0 || bytes > MAX_FILE_BYTES) throw new IOException("Invalid sample asset");
            if (bytes > 0) {
                byte[] source = new byte[bytes];
                in.readFully(source);
                return store(source, id);
            }
            RoutSliceSample cached = cached(id);
            if (cached != null) return cached;
            File file = file(id);
            long length = file.length();
            if (length < 12 || length > MAX_FILE_BYTES) throw new IOException("Missing sample WAV");
            byte[] source = new byte[(int) length];
            try (DataInputStream wav = new DataInputStream(new FileInputStream(file))) {
                wav.readFully(source);
            }
            return store(source, id);
        }

        void writeMarkedWav(RoutSliceSample sample, java.io.OutputStream out, List<RoutWavCues.Cue> markers)
                throws IOException {
            File file = file(sample.id);
            long length = file.length();
            if (length < 12 || length > MAX_FILE_BYTES) throw new IOException("Missing sample WAV");
            byte[] source = new byte[(int) length];
            try (DataInputStream wav = new DataInputStream(new FileInputStream(file))) {
                wav.readFully(source);
            }
            RoutWavCues.write(source, out, markers, sample.frames());
        }

        Portable portable() {
            HashSet<String> included = new HashSet<>();
            return (out, id) -> {
                if (included.add(id)) writePortable(out, id);
                else out.writeInt(0);
            };
        }

        synchronized void writePortable(DataOutputStream out, String id) throws IOException {
            File file = file(id);
            long length = file.length();
            if (length < 12 || length > MAX_FILE_BYTES) throw new IOException("Missing sample WAV");
            out.writeInt((int) length);
            try (InputStream source = new FileInputStream(file)) {
                byte[] block = new byte[65536];
                int count;
                while ((count = source.read(block)) != -1) out.write(block, 0, count);
            }
        }

        private RoutSliceSample store(byte[] source, String expected) throws IOException {
            String id = hash(source);
            if (expected != null && !expected.equals(id)) throw new IOException("Slicer WAV checksum mismatch");
            RoutSliceSample sample = cached(id);
            if (sample == null) sample = decode(id, source);
            File file = file(id);
            if (!file.isFile()) {
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create sample storage");
                File temporary = File.createTempFile("sample-", ".part", directory);
                try {
                    try (FileOutputStream out = new FileOutputStream(temporary)) {
                        out.write(source);
                        out.getFD().sync();
                    }
                    if (!temporary.renameTo(file)) throw new IOException("Cannot save sample WAV");
                } finally {
                    temporary.delete();
                }
            }
            cache.entrySet().removeIf(entry -> entry.getValue().get() == null);
            cache.put(id, new WeakReference<>(sample));
            return sample;
        }

        private RoutSliceSample cached(String id) {
            WeakReference<RoutSliceSample> entry = cache.get(id);
            return entry == null ? null : entry.get();
        }

        private File file(String id) { return new File(directory, id + ".wav"); }

        private static boolean validId(String id) { return id.matches("[0-9a-f]{64}"); }

        private static String hash(byte[] source) throws IOException {
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(source);
                StringBuilder id = new StringBuilder(64);
                for (byte next : digest) {
                    id.append(Character.forDigit((next & 255) >> 4, 16));
                    id.append(Character.forDigit(next & 15, 16));
                }
                return id.toString();
            } catch (NoSuchAlgorithmException unavailable) {
                throw new IOException("SHA-256 unavailable", unavailable);
            }
        }
    }
}
