package com.s3g.midixy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class RoutMidiClockTest {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static void grid() {
        for (int bpm : new int[]{30, 73, 120, 157, 300}) {
            long start = 1_000_000_000;
            RoutMidiClock.Grid grid = new RoutMidiClock.Grid();
            grid.set(bpm, start, start);
            for (int n = 0; n < 24 * 600; n++) {
                long due = start + Math.round(n * 60_000_000_000d / (24 * bpm));
                check(grid.deadline() == due && !grid.due(due - 1), "fractional deadline or early pulse");
                check(grid.due(due + 300_000) && !grid.due(due + 300_000), "one tick per slot");
            }
        }
        RoutMidiClock.Grid g = new RoutMidiClock.Grid();
        // At 125 BPM each clock is 20 ms. Stall until 119 ms; do not send a clump.
        g.set(125, 0, 0);
        check(g.due(0) && !g.due(119_000_000) && g.deadline() == 120_000_000, "skip overdue ticks");
        check(g.due(120_000_000) && g.deadline() == 140_000_000, "recover on grid");
        RoutMidiClock.Grid jitter = new RoutMidiClock.Grid();
        jitter.set(125, 0, 0);
        check(jitter.due(0) && jitter.due(32_000_000) && jitter.deadline() == 40_000_000,
                "a 12 ms wakeup delay does not discard a 20 ms clock tick");
        // Double tempo halfway between ticks 6 and 7, preserving the beat of the banks.
        g.set(250, 65_000_000, 130_000_000);
        check(g.deadline() == 135_000_000 && g.due(135_000_000), "continuous phase across tempo edit");
        g.set(250, 65_000_000, 135_000_000);
        check(!g.due(135_000_000) && g.deadline() == 145_000_000, "grid refresh cannot duplicate a tick");
    }

    private static final class Port implements RoutMidiClock.Output {
        final List<Integer> transport = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch ticks = new CountDownLatch(3);
        volatile int count;
        @Override public boolean send(byte[] message, long timestamp) {
            check(message.length == 1 && timestamp <= System.nanoTime() + 8_000_000, "one realtime byte within the scheduling window");
            int status = message[0] & 255;
            if (status == 0xf8) { count++; ticks.countDown(); }
            else transport.add(status);
            return true;
        }
    }

    private static void output() throws Exception {
        RoutMidiClock clock = new RoutMidiClock();
        clock.grid(300, System.nanoTime());
        Port a = new Port(), b = new Port();
        clock.output(a);
        clock.play(true);
        check(a.count == 0 && a.transport.isEmpty(), "off by default");
        clock.mode(RoutMidiClock.Mode.CLOCK);
        check(a.ticks.await(2, TimeUnit.SECONDS), "independent clock worker");
        clock.stop(false);
        check(a.transport.isEmpty(), "clock-only never sends transport");
        clock.mode(RoutMidiClock.Mode.RUN);
        check(a.transport.isEmpty(), "changing mode while paused cannot start the receiver");
        clock.play(false); clock.play(false);
        clock.stop(false); clock.stop(false);
        int stopped = a.count;
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (a.count == stopped && System.nanoTime() < deadline) Thread.sleep(2);
        check(a.count > stopped, "clock continues through a pause");
        clock.play(false);
        clock.stop(true);
        clock.play(false);
        clock.output(b);
        check(a.transport.equals(java.util.Arrays.asList(0xfa,0xfc,0xfb,0xfc,0xfa,0xfc)), "start, pause, continue, fresh start, detach");
        check(b.ticks.await(2, TimeUnit.SECONDS) && b.transport.equals(Collections.singletonList(0xfa)), "new port starts fresh");
        int oldCount = a.count;
        clock.mode(RoutMidiClock.Mode.OFF);
        check(b.transport.equals(java.util.Arrays.asList(0xfa,0xfc)), "disable stops a running receiver");
        int disabled = b.count;
        Thread.sleep(40);
        check(oldCount == a.count && disabled == b.count, "no pulses on the disabled or previous port");
        clock.output(null);
        clock.mode(RoutMidiClock.Mode.RUN);
        CountDownLatch failed = new CountDownLatch(1);
        clock.output((message, time) -> { failed.countDown(); return false; });
        check(failed.await(1, TimeUnit.SECONDS), "output failure observed");
        clock.output(null);
        clock.stop(true);

        GestureEngine[] empty = {new GestureEngine()};
        check(!GestureEngine.togglePathTransport(empty, false, 0, false)
                && GestureEngine.togglePathTransport(empty, false, 10, true)
                && !GestureEngine.togglePathTransport(empty, true, 20, false), "empty scene can play, pause and resume external gear");
    }

    public static void main(String[] args) throws Exception {
        grid(); output();
        System.out.println("MIDI clock passed: 24 PPQN, tempo edits, missed deadlines, output modes, transport and reconnect.");
    }
}
