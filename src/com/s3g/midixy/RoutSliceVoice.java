package com.s3g.midixy;

import java.util.Arrays;

/** Native-rate playback with short edge envelopes and a decaying tail on a retrigger. */
final class RoutSliceVoice {
    private final RoutMixerEq.Filter eq;
    private final RoutSynthVoices.LowPass filterLeft = new RoutSynthVoices.LowPass();
    private final RoutSynthVoices.LowPass filterRight = new RoutSynthVoices.LowPass();
    private final float msPerSample;
    private final int rate, fade;
    final float[] sends = new float[4], tailSends = new float[4];
    RoutPercussion.Hit hit;
    RoutPercussion.Route route;
    int bank = -1, tailBank = -1;
    float left, right, tailLeft, tailRight;
    private int age, limit, segmentStart;
    private float gain, levelLeft, levelRight;
    private double position, step, join;

    RoutSliceVoice(int rate, RoutMixerEq.Table table) {
        this.rate = rate;
        msPerSample = 1000f / rate;
        fade = Math.max(1, rate / 800);
        eq = new RoutMixerEq.Filter(table);
    }

    void start(RoutPercussion.Hit next) {
        release();
        hit = next;
        RoutSampler.Trigger take = next.slice;
        boolean reverse = take.mode == RoutSampler.Mode.REVERSE;
        step = (reverse ? -1 : 1) * take.speed * take.sample.rate / rate;
        position = reverse ? take.end - 1d : take.start;
        segmentStart = take.start;
        join = take.mode == RoutSampler.Mode.LOOP
                ? Math.min((take.end - take.loop - 1) * .5, take.join * .001 * rate * step) : 0;
        if (join < Math.abs(step)) join = 0;
        limit = take.mode == RoutSampler.Mode.LOOP ? take.milliseconds * rate / 1000
                : Math.max(1, (int) Math.ceil((take.end - take.start) / Math.abs(step)));
        if (take.contour != null) {
            if (take.contour.ampEnabled) {
                limit = Math.min(limit, Math.max(1, (int) Math.ceil(take.contour.amp.end() / msPerSample)));
            }
            if (take.contour.filterEnabled) {
                filterLeft.reset();
                filterRight.reset();
            }
        }
        gain = .66f * next.velocity;
        age = 0;
        route = next.mix.currentRoute();
        levelLeft = route.left;
        levelRight = route.right;
        Arrays.fill(sends, 0);
        bank = next.mix.bank;
        eq.reset(route.eq);
    }

    void prepare() {
        if (hit == null) return;
        if (!hit.kitValid()) {
            release();
            return;
        }
        route = hit.mix.currentRoute();
        eq.prepare(route.eq);
    }

    boolean wet() {
        return hit != null && (route.hasSends() || hasSends(sends))
                || (tailLeft != 0 || tailRight != 0) && hasSends(tailSends);
    }

    private static boolean hasSends(float[] values) { return values[0] + values[1] + values[2] + values[3] > 0; }

    void release() {
        if (hit == null) return;
        if (left != 0 || right != 0) {
            tailLeft = Math.max(-1, Math.min(1, tailLeft + left));
            tailRight = Math.max(-1, Math.min(1, tailRight + right));
            tailBank = hit.mix.bank;
            System.arraycopy(sends, 0, tailSends, 0, sends.length);
        }
        hit = null;
        left = right = 0;
    }

    void tick() {
        tailLeft = decay(tailLeft);
        tailRight = decay(tailRight);
        if (hit == null) {
            left = right = 0;
            return;
        }
        RoutSampler.Trigger trigger = hit.slice;
        double read = Math.max(trigger.start, Math.min(trigger.end - 1, position));
        int frame = (int) read;
        int next = Math.min(trigger.end - 1, frame + 1);
        float mix = (float) (read - frame);
        short[] samples = trigger.sample.pcm;
        double edge = trigger.mode == RoutSampler.Mode.LOOP && join == 0
                ? Math.min(position - segmentStart, trigger.end - position) / step : fade;
        int edgeFade = Math.max(1, Math.min(fade, (limit + 1) / 2));
        float envelope = (float) Math.min(edgeFade, Math.min(edge + 1, Math.min(age + 1, limit - age))) / edgeFade;
        float a = (samples[frame * 2] + (samples[next * 2] - samples[frame * 2]) * mix) / 32768f;
        float b = (samples[frame * 2 + 1] + (samples[next * 2 + 1] - samples[frame * 2 + 1]) * mix) / 32768f;
        if (join > 0 && position >= trigger.end - join) {
            double intoJoin = position - (trigger.end - join);
            double head = trigger.loop + intoJoin;
            int headFrame = (int) head;
            float headMix = (float) (head - headFrame);
            int offset = headFrame * 2;
            float headLeft = (samples[offset] + (samples[offset + 2] - samples[offset]) * headMix) / 32768f;
            float headRight = (samples[offset + 1] + (samples[offset + 3] - samples[offset + 1]) * headMix) / 32768f;
            float blend = (float) (intoJoin / join);
            a += (headLeft - a) * blend;
            b += (headRight - b) * blend;
        }
        RoutSampler.Contour contour = trigger.contour;
        if (contour != null) {
            float ms = age * msPerSample;
            if (contour.filterEnabled) {
                if ((age & 15) == 0) {
                    filterLeft.tune(contour.cutoffAt(ms), contour.resonance, rate);
                    filterRight.copyTuning(filterLeft);
                }
                a = filterLeft.tick(a);
                b = filterRight.tick(b);
            }
            if (contour.ampEnabled) envelope *= contour.amp.level(ms);
        }
        a *= envelope * gain;
        b *= envelope * gain;
        if (eq.active()) {
            eq.stereo(a, b);
            a = eq.left;
            b = eq.right;
        }
        levelLeft += .005f * (route.left - levelLeft);
        levelRight += .005f * (route.right - levelRight);
        left = a * levelLeft;
        right = b * levelRight;
        position += step;
        if (trigger.mode == RoutSampler.Mode.LOOP && position >= trigger.end) {
            segmentStart = trigger.loop;
            double restart = trigger.loop + join;
            position = restart + (position - trigger.end) % (trigger.end - restart);
        }
        if (++age == limit) {
            // Keep this sample available for the mixer until the next tick.
            hit = null;
        }
    }

    private static float decay(float sample) { return Math.abs(sample) < .00002f ? 0 : sample * .94f; }
}
