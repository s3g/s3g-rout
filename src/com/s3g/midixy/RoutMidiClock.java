package com.s3g.midixy;

/** Channel-free MIDI output, timed against the same quarter-note grid as the banks. */
final class RoutMidiClock {
    enum Mode {
        OFF("Off"), CLOCK("Clock"), RUN("Clock + Run");
        final String label;
        Mode(String label) { this.label = label; }
        static Mode saved(String value) {
            for (Mode mode : values()) if (mode.name().equals(value)) return mode;
            return OFF;
        }
    }

    interface Output { boolean send(byte[] message, long nanos); }

    private static final byte[] TICK = {(byte) 0xf8}, START = {(byte) 0xfa},
            CONTINUE = {(byte) 0xfb}, STOP = {(byte) 0xfc};

    static final class Grid {
        private long origin, next, last;
        private double period = 60_000_000_000d / (24 * RoutPercussion.DEFAULT_BPM);
        private boolean sent;

        void set(int bpm, long beatZeroNanos, long now) {
            period = 60_000_000_000d / (24 * bpm);
            origin = beatZeroNanos;
            align(now);
        }

        void align(long now) {
            next = (long) Math.ceil((now - origin) / period);
            if (sent && deadline() - last < period / 2) next++;
        }

        long deadline() { return origin + Math.round(next * period); }

        long lookahead() { return Math.min(8_000_000L, (long) (period * .75)); }

        boolean due(long now) {
            if (now < deadline()) return false;
            // Skip elapsed slots after a scheduler stall. Never replay a backlog.
            if (now - deadline() >= period) {
                next = Math.round((now - origin) / period);
                if (now < deadline()) return false;
            }
            last = deadline();
            next++;
            sent = true;
            return true;
        }
    }

    private final Grid grid = new Grid();
    private Mode mode = Mode.OFF;
    private Output output;
    private Thread worker;
    private boolean running, receiverRunning, canContinue;
    private long pulses;

    synchronized Mode mode() { return mode; }
    synchronized boolean running() { return running; }
    synchronized long pulses() { return pulses; }

    synchronized void grid(int bpm, long beatZeroNanos) {
        grid.set(bpm, beatZeroNanos, System.nanoTime());
        notifyAll();
    }

    synchronized void mode(Mode next) {
        if (next == mode) return;
        if (mode == Mode.RUN) stopReceiver();
        mode = next;
        canContinue = false;
        configure();
    }

    synchronized void output(Output next) {
        stopReceiver();
        canContinue = false;
        output = next;
        pulses = 0;
        configure();
    }

    private void configure() {
        if (output != null && mode != Mode.OFF) {
            grid.align(System.nanoTime());
            if (mode == Mode.RUN && running) sendRun(true);
            if (worker == null) {
                worker = new Thread(this::clockLoop, "ROUT MIDI clock");
                worker.setDaemon(true);
                worker.start();
            }
        }
        notifyAll();
    }

    synchronized void play(boolean fromStart) {
        if (running && !fromStart) return;
        running = true;
        if (mode == Mode.RUN && output != null) sendRun(fromStart);
    }

    synchronized void stop(boolean rewind) {
        running = false;
        stopReceiver();
        if (rewind) canContinue = false;
    }

    private void sendRun(boolean fresh) {
        receiverRunning = send(fresh || !canContinue ? START : CONTINUE);
        canContinue = receiverRunning;
    }

    private void stopReceiver() {
        if (receiverRunning) send(STOP);
        receiverRunning = false;
    }

    private boolean send(byte[] message) { return send(message, System.nanoTime()); }

    private boolean send(byte[] message, long timestamp) {
        if (output != null && output.send(message, timestamp)) return true;
        output = null;
        canContinue = receiverRunning = false;
        return false;
    }

    private synchronized void clockLoop() {
        try {
            while (output != null && mode != Mode.OFF) {
                long now = System.nanoTime();
                long lead = grid.lookahead();
                // Submit at most one future tick to Android's timestamped MIDI queue.
                if (grid.due(now + lead)) {
                    if (send(TICK, Math.max(now, grid.last))) pulses++;
                    continue;
                }
                long waitNanos = grid.deadline() - lead - System.nanoTime();
                if (waitNanos > 0) wait(waitNanos / 1_000_000, (int) (waitNanos % 1_000_000));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            worker = null;
        }
    }
}
