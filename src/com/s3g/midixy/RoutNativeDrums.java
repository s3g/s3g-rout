package com.s3g.midixy;

/** Block interface to TRKR's FULL engines. One pool belongs to each audio stream. */
final class RoutNativeDrums implements AutoCloseable {
    static { System.loadLibrary("rout_drums"); }

    private final long handle;

    RoutNativeDrums(int rate, int voices) {
        handle = create(rate, voices);
        if (handle == 0) throw new IllegalStateException("Could not allocate FULL drum voices");
    }

    void strike(int slot, RoutDrumPatch patch, int seed, float frequency) {
        strike(slot, patch, seed, frequency, 1);
    }

    void strike(int slot, RoutDrumPatch patch, int seed, float frequency, float velocity) {
        strike(slot, patch, seed, frequency, velocity, 0, 0);
    }

    void strike(int slot, RoutDrumPatch patch, int seed, float frequency, float velocity,
                float strikeX, float strikeY) {
        patch.startFull(this, slot, seed, frequency, velocity, strikeX, strikeY);
    }

    void strike(int slot, int engine, int[] tone, int seed, float frequency, float velocity,
                float strikeX, float strikeY) {
        strike(handle, slot, engine, tone, seed, frequency, velocity, strikeX, strikeY);
    }

    void contact(int slot, float pressure) { contact(handle, slot, pressure); }

    void update(int slot, int[] tone, float frequency) { update(handle, slot, tone, frequency); }

    boolean render(int slot, float[] output, int frames) { return render(handle, slot, output, frames); }

    void density(int slot, float[] input, float[] gains, int frames, int amount, boolean restart) {
        density(handle, slot, input, gains, frames, amount, restart);
    }

    @Override public void close() { destroy(handle); }

    private static native long create(int rate, int voices);
    private static native void destroy(long handle);
    private static native void strike(long handle, int slot, int engine, int[] tone, int seed,
                                      float frequency, float velocity, float strikeX, float strikeY);
    private static native void contact(long handle, int slot, float pressure);
    private static native void update(long handle, int slot, int[] tone, float frequency);
    private static native boolean render(long handle, int slot, float[] output, int frames);
    private static native void density(long handle, int slot, float[] input, float[] gains,
                                       int frames, int amount, boolean restart);
}
