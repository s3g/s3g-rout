package com.s3g.midixy;

import java.util.Arrays;
import static com.s3g.midixy.RoutSampler.Control.*;

/** Pitch-synchronous stereo overlap-add. All readers in a voice share the same source epochs. */
final class RoutFormantVoice {
    static final class Settings {
        final double shift, tune, travel, overlap, rough, sub;
        final int tracePercent;
        final int smoothMs, window;
        Settings(RoutSampler sampler, int path, RoutParameterClips clips, double now) {
            shift = Math.pow(2, sampler.value(path, FORM_SHIFT, clips, now) / 12.0);
            tune = .01 * sampler.value(path, FORM_TUNE, clips, now);
            travel = .01 * sampler.value(path, TRAVEL, clips, now);
            overlap = .01 * sampler.value(path, FORM_OVERLAP, clips, now);
            rough = .01 * sampler.value(path, FORM_ROUGH, clips, now);
            sub = .01 * sampler.value(path, FORM_SUB, clips, now);
            smoothMs = sampler.value(path, FORM_SMOOTH, clips, now);
            tracePercent = sampler.value(path, FORM_TRACE, clips, now);
            window = sampler.value(path, WINDOW, clips, now);
        }
    }

    /** Compute a local period and periodicity score every 20 ms during WAV decoding. */
    static final class PitchMap {
        final float[] period, confidence;
        final int stride;
        PitchMap(short[] pcm, int rate, int channel) {
            stride = Math.max(1, rate / 50);
            int frames = pcm.length / 2;
            period = new float[(frames + stride - 1) / stride];
            confidence = new float[period.length];
            int decimate = Math.max(1, rate / 4000);
            double analysisRate = rate / (double) decimate;
            float[] mono = new float[(frames + decimate - 1) / decimate];
            for (int i = 0; i < mono.length; i++) {
                int start = i * decimate, end = Math.min(frames, start + decimate), sum = 0;
                for (int n = start; n < end; n++) sum += pcm[n * 2 + channel];
                mono[i] = sum / (float)(end - start);
            }
            int minLag = Math.max(2, (int)(analysisRate / 1000));
            int maxLag = (int)Math.ceil(analysisRate / 55), window = (int)(analysisRate * .03);
            double[] scores = new double[maxLag + 2];
            for (int i = 0; i < period.length; i++) {
                period[i] = rate / 150f;
                int length = Math.min(window, mono.length - maxLag - 1);
                if (length < minLag * 3) continue;
                int begin = Math.max(0, Math.min(mono.length - length - maxLag - 1,
                        (i * stride + stride / 2) / decimate - (length + maxLag) / 2));
                double mean = 0, square = 0;
                for (int j = 0; j < length; j++) {
                    double a = mono[begin + j];
                    mean += a;
                    square += a * a;
                }
                double variance = square - mean * mean / length;
                if (variance < 4 * length) continue;
                double best = 0;
                for (int lag = minLag - 1; lag <= maxLag + 1; lag++) {
                    double cross = 0, sum = 0, energy = 0;
                    for (int j = 0; j < length; j++) {
                        double b = mono[begin + lag + j];
                        sum += b;
                        energy += b * b;
                        cross += b * mono[begin + j];
                    }
                    scores[lag] = (cross - mean * sum / length) /
                            Math.sqrt(variance * Math.max(1, energy - sum * sum / length));
                    if (lag >= minLag && lag <= maxLag) best = Math.max(best, scores[lag]);
                }
                for (int lag = minLag; lag <= maxLag; lag++) {
                    double c = scores[lag], a = scores[lag - 1], b = scores[lag + 1];
                    if (c < .60 || c < .93 * best || c < a || c <= b) continue;
                    double fraction = .5 * (a - b) / (a - 2 * c + b);
                    period[i] = (float)((lag + fraction) * decimate);
                    confidence[i] = (float)Math.min(1, c);
                    break;
                }
            }
        }
    }

    /** Track the complex amplitudes of the first eight harmonics in the played pitch's
     * rotating reference frame. Non-periodic energy averages out as the pitch moves. */
    static final class HarmonicTrace {
        private static final int PARTIALS = 8, BITS = 11, SIZE = 1 << BITS;
        private static final float[] SINE = new float[SIZE];
        static {
            for (int i = 0; i < SIZE; i++) SINE[i] = (float)Math.sin(2 * Math.PI * i / SIZE);
        }
        // Complex amplitudes of the two channels, interleaved to visit each partial once.
        private final float[] amplitudes = new float[4 * PARTIALS];
        private final float[] weights = new float[PARTIALS];
        private int phase, increment, count;
        private float alpha;
        float left, right;

        void reset() {
            Arrays.fill(amplitudes, 0);
            phase = count = 0;
        }

        void tune(double interval, int rate, float amount) {
            increment = (int)Math.round(4294967296.0 / interval);
            int audible = Math.min(PARTIALS, (int)(.48 * interval));
            if (audible < count) Arrays.fill(amplitudes, 4 * audible, 4 * count, 0);
            count = audible;
            for (int h = 1; h <= count; h++)
                weights[h - 1] = (float)Math.min(1, (.48 - h / interval) / .08);
            double memory = Math.max(2 * interval, (.018 + .12 * amount * amount) * rate);
            alpha = (float)-Math.expm1(-1 / memory);
        }

        void tick(float inputL, float inputR) {
            float l = 0, r = 0;
            int angle = phase;
            for (int h = 0; h < count; h++, angle += phase) {
                int bin = angle >>> (32 - BITS), j = 4 * h;
                float sin = SINE[bin], cos = SINE[(bin + SIZE / 4) & (SIZE - 1)];
                amplitudes[j] += alpha * (inputL * cos - amplitudes[j]);
                amplitudes[j + 1] += alpha * (inputL * sin - amplitudes[j + 1]);
                amplitudes[j + 2] += alpha * (inputR * cos - amplitudes[j + 2]);
                amplitudes[j + 3] += alpha * (inputR * sin - amplitudes[j + 3]);
                l += weights[h] * (amplitudes[j] * cos + amplitudes[j + 1] * sin);
                r += weights[h] * (amplitudes[j + 2] * cos + amplitudes[j + 3] * sin);
            }
            phase += increment;
            left = 2 * l;
            right = 2 * r;
        }
    }

    private static final int READERS = 10;
    private final double[] position = new double[READERS], step = new double[READERS];
    private final float[] phase = new float[READERS], delta = new float[READERS];
    private final HarmonicTrace harmonics = new HarmonicTrace();
    private float traceMix, traceTarget, traceStep;
    private int traceRamp;
    private RoutSampler.Bend bend;
    private double speed, fromSpeed, bendLogRatio, sourceHz;
    private long bendStart, bendFrames;
    private int active, random;
    private double period, next, jitter, subPhase, subStep;
    float left, right;

    void start(RoutSampler.Trigger hit) {
        active = 0;
        random = Math.max(1, hit.strike.seed) * 0x1f123bb5;
        speed = hit.speed;
        bend = null;
        bendFrames = 0;
        sourceHz = 0;
        traceMix = traceTarget = hit.strike.formant.tracePercent * .01f;
        traceRamp = 0;
        if (traceMix > 0) harmonics.reset();
        period = next = jitter = subPhase = subStep = 0;
    }

    private void followGate(RoutSampler.CellGate gate, long age, int rate) {
        RoutSampler.Bend target = gate.bend;
        // Evaluate the old glide first so a turn back mid-slide starts at the heard pitch.
        if (bendFrames > 0) {
            long elapsed = age - bendStart;
            if (elapsed >= bendFrames) {
                speed = bend.speed;
                bendFrames = 0;
            } else speed = fromSpeed * Math.exp(bendLogRatio * elapsed / bendFrames);
        }
        if (target != null && target != bend) {
            bend = target;
            fromSpeed = speed;
            bendStart = age;
            bendFrames = Math.max(1, Math.round(rate * target.milliseconds * .001));
            bendLogRatio = Math.log(target.speed / speed);
        }
    }

    private void launch(RoutSampler.Trigger hit, int rate, long age) {
        Settings s = hit.strike.formant;
        RoutSliceSample sample = hit.sample;
        int width = hit.end - hit.start;
        double t = hit.strike.position * (width - 1d) + age * s.travel * sample.rate / rate;
        double center = hit.start + t - width * Math.floor(t / width);
        PitchMap map = sample.pitchMap;
        int cell = Math.min(map.period.length - 1, (int)center / map.stride);
        double raw = map.period[cell];
        double voiced = Math.max(0, Math.min(1, (map.confidence[cell] - .60) / .25));
        if (raw > width) voiced = 0;
        voiced *= voiced * (3 - 2 * voiced);
        if (hit.gate != null) followGate(hit.gate, age, rate);
        double sourceStep = sample.rate / (double)rate;
        if (period == 0 || s.smoothMs == 0) period = raw;
        else period += (raw - period) * -Math.expm1(-1000 * period / (sample.rate * speed * s.smoothMs));
        double hz = sample.rate / period;
        if (voiced * s.tune > 0) hz *= Math.pow(261.625565 / hz, voiced * s.tune);
        float target = (hit.gate == null ? s.tracePercent : hit.gate.tracePercent) * .01f;
        if (traceTarget != target) {
            if (traceMix == 0 && target > 0) {
                harmonics.reset();
                sourceHz = 0;
            }
            traceTarget = target;
            traceRamp = Math.max(1, rate / 50);
            traceStep = (target - traceMix) / traceRamp;
        }
        float traceDepth = Math.max(traceMix, traceTarget);
        if (traceDepth > 0) {
            // Smooth the source estimate across voiced/noisy boundaries, independently of played-note glide.
            if (sourceHz == 0) sourceHz = hz;
            else {
                double elapsed = 1 / Math.max(20, sourceHz * speed);
                sourceHz += (hz - sourceHz) * -Math.expm1(-elapsed / (.10 * traceDepth));
            }
            hz = sourceHz;
        }
        double interval = rate / Math.max(20, Math.min(6000, hz * speed));
        if (traceDepth > 0) harmonics.tune(interval, rate, traceDepth);
        if (s.rough > 0) {
            random ^= random << 13;
            random ^= random >>> 17;
            random ^= random << 5;
            jitter += .55 * ((random >>> 8) / 8388608.0 - 1 - jitter);
        }
        double hop = Math.max(2, interval * (1 + .3 * s.rough * jitter));
        next += hop;
        subStep = .5 / hop;
        if (active == READERS) return;
        if (voiced > 0) {
            int[] marks = sample.cycleMaps[3];
            int index = Arrays.binarySearch(marks, (int)center);
            if (index < 0) index = -index - 1;
            double distance = raw;
            if (index < marks.length && marks[index] >= hit.start && marks[index] < hit.end) distance = marks[index] - center;
            if (index > 0 && marks[index - 1] >= hit.start && center - marks[index - 1] < Math.abs(distance))
                distance = marks[index - 1] - center;
            if (Math.abs(distance) <= raw * .65) center += voiced * distance;
        }
        int i = active++;
        step[i] = sourceStep * (speed + (s.shift - speed) * voiced);
        double length = Math.max(4, Math.min(6 * interval, s.overlap * period / step[i]));
        position[i] = center - .5 * (length - 1) * step[i];
        phase[i] = 0;
        delta[i] = (float)(1 / length);
    }

    void tick(RoutSampler.Trigger hit, int rate, long age) {
        if (age >= next) launch(hit, rate, age);
        float l = 0, r = 0, sum = 0;
        short[] pcm = hit.sample.pcm;
        for (int i = active - 1; i >= 0; i--) {
            float gain = RoutSampleStrike.envelope(hit.strike.formant.window, phase[i]);
            double at = position[i];
            sum += gain;
            if (at >= hit.start && at < hit.end) {
                int frame = (int)at, a = frame * 2, b = 2 * Math.min(frame + 1, hit.end - 1);
                float f = (float)(at - frame);
                double edge = Math.min(at - hit.start + 1, hit.end - at);
                gain *= (float)Math.min(1, edge / Math.max(1, Math.min(hit.sample.rate * .001, .25 * (hit.end - hit.start))));
                l += gain * (pcm[a] + f * (pcm[b] - pcm[a]));
                r += gain * (pcm[a + 1] + f * (pcm[b + 1] - pcm[a + 1]));
            }
            position[i] += step[i];
            phase[i] += delta[i];
            if (phase[i] >= 1) {
                int last = --active;
                position[i] = position[last]; step[i] = step[last];
                phase[i] = phase[last]; delta[i] = delta[last];
            }
        }
        float accent = 1 - (float)hit.strike.formant.sub * RoutSampleStrike.envelope(0, (float)subPhase);
        subPhase += subStep;
        if (subPhase >= 1) subPhase -= 1;
        float gain = accent / (32768 * Math.max(1, sum));
        left = l * gain;
        right = r * gain;
        if (traceRamp > 0) traceMix = --traceRamp == 0 ? traceTarget : traceMix + traceStep;
        if (traceMix > 0) {
            harmonics.tick(left, right);
            left += traceMix * (harmonics.left - left);
            right += traceMix * (harmonics.right - right);
            // Keep stereo balance if the reconstructed partials briefly sum above full scale.
            float peak = Math.max(Math.abs(left), Math.abs(right));
            if (peak > 1) { left /= peak; right /= peak; }
        }
    }
}
