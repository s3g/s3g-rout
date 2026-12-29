package com.s3g.midixy;

import java.util.Arrays;

/** Traverses complete measured cycles. A process reads extra phases of the same stereo recording. */
final class RoutCycleReader {
    private final int[] order = new int[32];
    private int first, last, group, count, slot, pass, groupVisit, travelDirection, strongest, random;
    private int unit, start, end;
    private double frame, increment, fall, excess;
    private float omitGain, sampleL, sampleR;
    float left, right;

    void start(RoutSampler.Trigger hit, int rate, double step) {
        RoutSampleStrike.Settings s = hit.strike;
        int[] cuts = hit.sample.cycleMaps[s.detail];
        first = lower(cuts, hit.start);
        int finalCut = lower(cuts, hit.end + 1) - 1;
        count = Math.min(s.cycles, Math.max(0, finalCut - first));
        last = finalCut - count;
        int anchor = hit.start + (int) ((hit.end - hit.start - 1) * s.position);
        group = Math.max(first, Math.min(last, lower(cuts, anchor)));
        random = 0x39a1b51 ^ (s.seed * 65599 + hit.repeatIndex);
        if (random == 0) random = 1;
        if (count > 0 && s.wander > 0) group = first + Math.floorMod(group - first + jitter(s), last - first + 1);
        slot = pass = groupVisit = 0;
        travelDirection = s.direction == 1 ? -1 : 1;
        frame = 0;
        increment = step;
        excess = Math.pow(2, s.drop / 12d) - 1;
        fall = Math.exp(-5d / Math.max(1, hit.milliseconds * .001 * rate));
        prepareGroup(hit);
    }

    private static int lower(int[] map, int value) {
        int i = Arrays.binarySearch(map, value);
        return i < 0 ? -i - 1 : i;
    }

    private float noise() {
        random ^= random << 13;
        random ^= random >>> 17;
        random ^= random << 5;
        return (random >>> 8) / 16777216f;
    }

    private int jitter(RoutSampleStrike.Settings s) {
        return Math.round((2 * noise() - 1) * Math.min(32, last - first) * s.wander * .01f);
    }

    private void prepareGroup(RoutSampler.Trigger hit) {
        RoutSampleStrike.Settings s = hit.strike;
        short[] peaks = hit.sample.cyclePeaks[s.detail];
        strongest = group;
        boolean reverse = s.order == 1 || s.order == 2 && (groupVisit & 1) != 0;
        for (int i = 0; i < count; i++) {
            order[i] = group + (reverse ? count - i - 1 : i);
            if (peaks[group + i] > peaks[strongest]) strongest = group + i;
        }
        if (s.order == 3) {
            for (int i = count - 1; i > 0; i--) {
                int j = (int) (noise() * (i + 1));
                int swap = order[j];
                order[j] = order[i];
                order[i] = swap;
            }
        }
        beginUnit(hit);
    }

    private void beginUnit(RoutSampler.Trigger hit) {
        if (count == 0) {
            start = hit.start;
            end = hit.end;
            return;
        }
        unit = order[slot];
        int[] cuts = hit.sample.cycleMaps[hit.strike.detail];
        start = cuts[unit];
        end = cuts[unit + 1];
        omitGain = hit.strike.process == 1 && noise() < hit.strike.depth ? 1 - hit.strike.depth : 1;
    }

    private void next(RoutSampler.Trigger hit) {
        if (++slot < count) { beginUnit(hit); return; }
        slot = 0;
        RoutSampleStrike.Settings s = hit.strike;
        if (++pass < s.repeats || s.advance == 3) {
            if (pass >= s.repeats) pass = 0;
            beginUnit(hit);
            return;
        }
        pass = 0;
        groupVisit++;
        if (last > first) {
            int steps = s.stride * (s.advance == 0 ? 1 : count) * (s.advance == 2 ? s.repeats : 1);
            int target = group - first + steps * travelDirection;
            if (s.wander > 0) target += jitter(s);
            int range = last - first;
            if (s.direction == 2) {
                int folded = Math.floorMod(target, 2 * range);
                group = first + Math.min(folded, 2 * range - folded);
                if (folded == 0) travelDirection = 1;
                else if (folded == range) travelDirection = -1;
                else if (folded > range) travelDirection = -travelDirection;
            } else group = first + Math.floorMod(target, range + 1);
        }
        prepareGroup(hit);
    }

    private void read(short[] pcm, int lo, int hi, double phase, float join, boolean measured) {
        double at = Math.min(hi - lo - 1, Math.max(0, phase * (hi - lo)));
        int offset = (int) at;
        int a = 2 * (lo + offset), b = Math.min(2 * (hi - 1), a + 2);
        float interp = (float) (at - offset);
        sampleL = pcm[a] + (pcm[b] - pcm[a]) * interp;
        sampleR = pcm[a + 1] + (pcm[b + 1] - pcm[a + 1]) * interp;
        if (join > 0) {
            int head = lo * 2, tail = 2 * (hi - 1);
            float fraction = (float) (at / Math.max(1, hi - lo - 1));
            sampleL -= join * ((measured ? pcm[head] : 0) + fraction * (pcm[tail] - pcm[head]));
            sampleR -= join * ((measured ? pcm[head + 1] : 0) + fraction * (pcm[tail + 1] - pcm[head + 1]));
        }
        sampleL *= 1f / 32768;
        sampleR *= 1f / 32768;
    }

    private void other(RoutSampler.Trigger hit, int index, double phase, float join) {
        int[] cuts = hit.sample.cycleMaps[hit.strike.detail];
        read(hit.sample.pcm, cuts[index], cuts[index + 1], phase, join, true);
    }

    private static float smooth(float x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    // Fold inside the measured cycle; taper upper copies as their fundamental approaches Nyquist.
    private float copy(RoutSampler.Trigger hit, double phase, int multiple, double frequency) {
        float gain = smooth((float) ((.48 - frequency * multiple) / .13));
        if (gain > 0) {
            double p = phase * multiple;
            read(hit.sample.pcm, start, end, p - (int) p, 1, true);
        } else sampleL = sampleR = 0;
        return gain;
    }

    void tick(RoutSampler.Trigger hit) {
        RoutSampleStrike.Settings s = hit.strike;
        int length = end - start;
        double p = frame / length, speed = increment * (1 + excess);
        if (count > 0) speed = Math.min(speed, .45 * length);
        read(hit.sample.pcm, start, end, p, s.join, count != 0);
        left = sampleL;
        right = sampleR;
        float amount = s.depth;
        if (amount > 0 && count > 0) {
            switch (s.process) {
                case 1:
                    left *= omitGain;
                    right *= omitGain;
                    break;
                case 2:
                    other(hit, strongest, p, s.join);
                    blend(amount);
                    break;
                case 3: {
                    float sine = (float) Math.sin(Math.PI * p);
                    float gain = 1 + amount * (sine * sine - 1);
                    left *= gain;
                    right *= gain;
                    break;
                }
                case 4: {
                    double orderValue = 2 + 6d * amount;
                    int m = (int) orderValue;
                    float fraction = smooth((float) (orderValue - m));
                    float a = copy(hit, p, m, speed / length) * (1 - fraction);
                    float deltaL = (sampleL - left) * a, deltaR = (sampleR - right) * a;
                    if (fraction > 0) {
                        float b = copy(hit, p, m + 1, speed / length) * fraction;
                        deltaL += (sampleL - left) * b;
                        deltaR += (sampleR - right) * b;
                    }
                    left += amount * deltaL;
                    right += amount * deltaR;
                    break;
                }
                case 5: {
                    int adjacent = unit < last + count - 1 ? unit + 1 : first;
                    other(hit, adjacent, p, s.join);
                    blend(amount * (float) ((pass + p) / s.repeats));
                    break;
                }
                case 6: case 7: {
                    boolean fractal = s.process == 6;
                    double top = 2 + amount * 6d;
                    float sumL = left, sumR = right, norm = 1;
                    int max = fractal ? 16 : (int) Math.ceil(top);
                    for (int m = 2; m <= max; m = fractal ? m * 2 : m + 1) {
                        float gain = copy(hit, p, m, speed / length) / m;
                        if (gain <= 0) break;
                        if (!fractal && m > top) gain *= smooth((float) (top - (m - 1)));
                        sumL += gain * sampleL;
                        sumR += gain * sampleR;
                        norm += gain;
                    }
                    sampleL = sumL / norm;
                    sampleR = sumR / norm;
                    blend(amount);
                    break;
                }
                case 8: case 9:
                    other(hit, s.process == 8 ? order[count - 1 - slot] : unit, 1 - p, s.join);
                    blend(amount);
                    break;
                default: break;
            }
        }
        frame += speed;
        excess *= fall;
        while (frame >= end - start) {
            if (count == 0) { frame %= end - start; break; }
            frame -= end - start;
            next(hit);
        }
    }

    private void blend(float amount) {
        left += amount * (sampleL - left);
        right += amount * (sampleR - right);
    }
}
