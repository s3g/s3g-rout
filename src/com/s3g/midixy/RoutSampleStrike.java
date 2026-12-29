package com.s3g.midixy;

import java.util.Arrays;
import static com.s3g.midixy.RoutSampler.Control.*;

/** Per-hit granular and waveset readers. The sample voice owns their envelopes, EQ and routing. */
final class RoutSampleStrike {
    static final class Cloud {
        final int origin, process, regions, voices, bias;
        final float travel, amount, sizeVar, levelVar, stereo, reverse, timeScatter, skew;
        final boolean perGrain, legacy;
        final int low, high, seam;
        final int[] ranking;

        Cloud(RoutSampler node, int zone, RoutParameterClips clips, double at, float position, int size) {
            origin = node.value(zone, ORIGIN, clips, at);
            process = node.value(zone, GRAIN_PROCESS, clips, at);
            regions = node.value(zone, REGIONS, clips, at);
            voices = 4 << node.value(zone, QUALITY, clips, at);
            bias = node.value(zone, SPRAY_BIAS, clips, at);
            travel = node.value(zone, TRAVEL, clips, at) * .01f;
            amount = node.value(zone, PROCESS_AMT, clips, at) * .01f;
            sizeVar = node.value(zone, SIZE_VAR, clips, at) * .01f;
            levelVar = node.value(zone, LEVEL_VAR, clips, at) * .01f;
            stereo = node.value(zone, STEREO, clips, at) * .01f;
            reverse = node.value(zone, REVERSE_CHANCE, clips, at) * .01f;
            timeScatter = node.value(zone, TIME_SCATTER, clips, at) * .01f;
            skew = node.value(zone, WINDOW_SKEW, clips, at) * .01f;
            perGrain = node.value(zone, STEP_ORIGIN, clips, at) != 0;
            int field = node.value(zone, FIELD, clips, at);
            RoutSampler.Source source = node.source(zone);
            int start = node.rangeStart(zone, source, clips, at), end = node.rangeEnd(zone, source, clips, at, start);
            int width = Math.max(1, Math.round((end - start) * (field * .01f)));
            low = Math.max(start, Math.min(end - width, start + Math.round((end - start) * position) - width / 2));
            high = low + width;
            seam = Math.min((width - 1) / 4, Math.max(1, source.sample.rate / 500));
            ranking = process == 4 ? source.sample.rankRegions(low, high, regions) : null;
            legacy = origin == 0 && process == 0 && field == 100 && voices == 8 && bias == 0
                    && sizeVar == 0 && levelVar == 0 && stereo == 0 && reverse == 0 && timeScatter == 0 && skew == 0 && size <= 90;
        }
    }

    static final class Settings {
        final boolean grains;
        final RoutFormantVoice.Settings formant;
        final Cloud cloud;
        final int process, order, detail, advance;
        final float depth;
        final boolean cycleReader;
        final float position, scatter, attack, join;
        final int size, density, spread, window, cycles, repeats, stride, direction, drop, wander, seed;

        Settings(RoutSampler sampler, int zone, RoutParameterClips clips, double at, RoutPercussion.Hit hit) {
            grains = sampler.engine(zone) == RoutSampler.Engine.GRAINS;
            float depth = sampler.value(zone, PATH_DEPTH, clips, at) * .01f;
            position = unit(sampler.value(zone, BODY_POS, clips, at) * .01f + .5f * depth * hit.strikeX);
            seed = sampler.value(zone, SEED, clips, at);
            formant = sampler.engine(zone) == RoutSampler.Engine.FORMANT
                    ? new RoutFormantVoice.Settings(sampler, zone, clips, at) : null;
            if (formant != null) {
                cloud = null;
                process = order = detail = advance = size = density = spread = window = 0;
                cycles = repeats = stride = direction = drop = wander = 0;
                this.depth = join = scatter = attack = 0;
                cycleReader = false;
            } else if (grains) {
                size = sampler.value(zone, GRAIN_SIZE, clips, at);
                density = sampler.value(zone, DENSITY, clips, at);
                spread = sampler.value(zone, PITCH_SPREAD, clips, at);
                window = sampler.value(zone, WINDOW, clips, at);
                scatter = unit(sampler.value(zone, SCATTER, clips, at) * .01f
                        * (1 + depth * (2 * unit(hit.size) - 1)));
                attack = sampler.value(zone, ATTACK_MIX, clips, at) * .01f;
                cloud = new Cloud(sampler, zone, clips, at, position, size);
                process = order = detail = advance = 0;
                this.depth = 0;
                cycleReader = false;
                cycles = repeats = stride = direction = drop = wander = 0;
                join = 0;
            } else {
                cloud = null;
                process = sampler.value(zone, CYCLE_PROCESS, clips, at);
                order = sampler.value(zone, CYCLE_ORDER, clips, at);
                detail = sampler.value(zone, DETAIL, clips, at);
                advance = sampler.value(zone, CYCLE_ADVANCE, clips, at);
                this.depth = sampler.value(zone, CYCLE_DEPTH, clips, at) * .01f;
                cycleReader = process != 0 || order != 0 || detail != 0 || advance != 0;
                cycles = Math.max(1, Math.min(32, (int) Math.round(sampler.value(zone, CYCLES, clips, at)
                        * Math.pow(2, 2 * depth * hit.strikeY))));
                repeats = sampler.value(zone, REPEATS, clips, at);
                stride = sampler.value(zone, STRIDE, clips, at);
                direction = sampler.value(zone, DIRECTION, clips, at);
                drop = sampler.value(zone, PITCH_DROP, clips, at);
                join = sampler.value(zone, CYCLE_JOIN, clips, at) * .01f;
                wander = sampler.value(zone, WANDER, clips, at);
                size = density = spread = window = 0;
                scatter = attack = 0;
            }
        }
    }

    private static float unit(float value) { return Math.max(0f, Math.min(1f, value)); }
    private static final float PCM = 1f / 32768;
    private static final int MAX_GRAINS = 16, TABLE_SIZE = 512;
    private static final float[][] WINDOWS = windows();

    private static float[][] windows() {
        float[][] table = new float[7][TABLE_SIZE + 1];
        for (int i = 0; i <= TABLE_SIZE; i++) {
            double phase = i / (double) TABLE_SIZE;
            double edge = Math.min(phase, 1 - phase);
            table[0][i] = (float) (.5 - .5 * Math.cos(2 * Math.PI * phase));
            double triangle = 2 * edge;
            table[3][i] = (float) (triangle > .5 ? 1 - 6 * (1 - triangle) * (1 - triangle) * triangle
                    : 2 * triangle * triangle * triangle);
            table[4][i] = (float) Math.sin(Math.PI * phase);
            double z = (phase - .5) / .18, t = Math.min(1, edge / .05);
            table[5][i] = (float) (Math.exp(-.5 * z * z) * t * t * (3 - 2 * t));
            table[6][i] = (float) (triangle * triangle * (3 - 2 * triangle));
            table[1][i] = (float) (2 * edge);
            table[2][i] = edge >= .125 ? 1 : (float) (.5 - .5 * Math.cos(8 * Math.PI * edge));
        }
        return table;
    }

    static float envelope(int shape, float phase) {
        float index = Math.min(TABLE_SIZE, Math.max(0, phase * TABLE_SIZE));
        int lo = Math.min(TABLE_SIZE - 1, (int)index);
        float[] window = WINDOWS[shape];
        return window[lo] + (index - lo) * (window[lo + 1] - window[lo]);
    }

    private final RoutFormantVoice formant = new RoutFormantVoice();
    private final int rate;
    private final double[] grainPos = new double[MAX_GRAINS], grainStep = new double[MAX_GRAINS];
    private final float[] grainPhase = new float[MAX_GRAINS], phaseStep = new float[MAX_GRAINS];
    private final RoutCycleReader cycleReader = new RoutCycleReader();
    private final float[] gainL = new float[MAX_GRAINS], gainR = new float[MAX_GRAINS];
    private double elapsedOrigin, anchor;
    private int event;
    private int active, random, attackFrames;
    private double nextGrain, spacing, baseStep;
    private int firstCut, lastGroup, group, width, passes, direction, start, end;
    private double phase, excessRate, dropDecay;
    private float baseL, baseR, slopeL, slopeR;
    float left, right;

    RoutSampleStrike(int rate) { this.rate = rate; }

    void start(RoutSampler.Trigger hit) {
        Settings s = hit.strike;
        random = (s.seed * 0x1f123bb5) ^ ((hit.repeatIndex + 1) * 0x6c8e9cf5);
        if (random == 0) random = 1;
        baseStep = hit.speed * hit.sample.rate / rate;
        if (s.formant != null) {
            formant.start(hit);
        } else if (s.grains) {
            active = 0;
            nextGrain = elapsedOrigin = anchor = 0;
            event = 0;
            // Space launches evenly when the requested overlap would exhaust the reader pool.
            spacing = Math.max(rate / (double) s.density, (rate * s.size / 1000 + 1d) / s.cloud.voices);
            attackFrames = Math.max(1, Math.min(rate / 60, (int) Math.ceil((hit.end - hit.start) / baseStep)));
        } else if (s.cycleReader) {
            cycleReader.start(hit, rate, baseStep);
        } else {
            int[] cuts = hit.sample.risingCrossings;
            firstCut = lowerBound(cuts, hit.start);
            int finalCut = lowerBound(cuts, hit.end + 1) - 1;
            width = Math.min(s.cycles, Math.max(0, finalCut - firstCut));
            lastGroup = finalCut - width;
            int anchor = hit.start + (int) ((hit.end - hit.start - 1) * s.position);
            group = Math.max(firstCut, Math.min(lastGroup, lowerBound(cuts, anchor)));
            direction = s.direction == 1 ? -1 : 1;
            if (width > 0 && s.wander > 0) group = wrap(group + displacement(s.wander), firstCut, lastGroup);
            phase = 0;
            passes = 0;
            excessRate = Math.pow(2, s.drop / 12d) - 1;
            dropDecay = Math.exp(-5d / Math.max(1, hit.milliseconds * .001 * rate));
            selectGroup(hit);
        }
    }

    private static int lowerBound(int[] values, int value) {
        int i = Arrays.binarySearch(values, value);
        return i >= 0 ? i : -i - 1;
    }

    private float bipolar() {
        random ^= random << 13;
        random ^= random >>> 17;
        random ^= random << 5;
        return (random >>> 8) * (2f / 16777216) - 1;
    }

    private int displacement(int amount) {
        return Math.round(bipolar() * Math.min(32, lastGroup - firstCut) * amount * .01f);
    }

    private static int wrap(int value, int lo, int hi) { return lo + Math.floorMod(value - lo, hi - lo + 1); }

    private double launch(RoutSampler.Trigger hit, long age) {
        Settings s = hit.strike;
        Cloud c = s.cloud;
        boolean paired = c.process == 3 && (event & 1) != 0;
        double interval = spacing;
        if (c.process == 3) interval *= paired ? .5 + .4 * c.amount : .5 - .4 * c.amount;
        if (c.timeScatter > 0) interval *= 1 + bipolar() * c.timeScatter * .9;
        if (active >= c.voices) return Math.max(1, interval);

        double speed = baseStep * Math.pow(2, bipolar() * s.spread / 12d);
        int region = c.high - c.low;
        double pos;
        int length;
        if (c.legacy) {
            length = Math.max(1, Math.min(rate * s.size / 1000, (int) Math.ceil(region / speed)));
            double travel = Math.max(0, region - 1 - (length - 1) * speed);
            pos = c.low + travel * unit(s.position + bipolar() * s.scatter);
        } else {
            double width = hit.end - hit.start;
            double phase = (hit.start + width * s.position - c.low) / region;
            // Freeze anchors at POSITION. Continuous and event stepping use independent travel and read rates.
            double moving = phase + (c.perGrain ? elapsedOrigin : age) * c.travel * hit.sample.rate / (rate * (double) region);
            moving -= Math.floor(moving);
            switch (c.origin) {
                case 1: phase = moving; break;
                case 2: phase = .5 + .5 * bipolar(); break;
                case 3: phase = (Math.floor(moving * c.regions) + .5) / c.regions; break;
                default: break;
            }
            float spray = bipolar();
            if (c.bias == 1) spray = Math.abs(spray);
            if (c.bias == 2) spray = -Math.abs(spray);
            phase = Math.max(0, Math.min(1, phase + .5 * spray * s.scatter));
            if (c.process == 4) {
                double ranked = (c.ranking[event % c.regions] + .5) / c.regions;
                phase += c.amount * (ranked - phase);
            }
            pos = c.low + phase * (region - 1);
            if (c.process == 1) {
                int count = 1 + Math.round(15 * c.amount);
                if (event % count == 0) anchor = pos;
                pos = anchor;
            } else if (paired) pos = anchor;
            else anchor = pos;
            double sizeScale = c.sizeVar == 0 ? 1 : 1 + .9 * c.sizeVar * bipolar();
            if (c.process == 2) sizeScale *= 1 - .85 * c.amount * (event % 8) / 7;
            length = Math.max(1, (int) (rate * .001 * s.size * sizeScale));
            if (c.reverse > 0 && (1 + bipolar()) * .5 < c.reverse) speed = -speed;
        }
        float level = c.levelVar == 0 ? 1 : 1 - .5f * (1 + bipolar()) * c.levelVar;
        double angle = c.stereo == 0 ? 0 : (1 + c.stereo * bipolar()) * Math.PI / 4;
        gainL[active] = c.stereo == 0 ? level : (float) (level * 1.414213562 * Math.cos(angle));
        gainR[active] = c.stereo == 0 ? level : (float) (level * 1.414213562 * Math.sin(angle));
        grainPos[active] = pos;
        grainStep[active] = speed;
        phaseStep[active] = TABLE_SIZE / (float) length;
        grainPhase[active] = .5f * phaseStep[active];
        active++;
        if (!paired) elapsedOrigin += spacing;
        event++;
        return Math.max(1, interval);
    }

    void tick(RoutSampler.Trigger hit, long age, int duration) {
        if (hit.strike.formant != null) {
            formant.tick(hit, rate, age);
            left = formant.left;
            right = formant.right;
        } else if (hit.strike.grains) grains(hit, age);
        else if (hit.strike.cycleReader) {
            cycleReader.tick(hit);
            left = cycleReader.left;
            right = cycleReader.right;
        } else wavesets(hit);
        if (hit.gate != null) return;
        float tail = 1 - age / (float) duration;
        left *= tail;
        right *= tail;
    }

    private void grains(RoutSampler.Trigger hit, long age) {
        if (age >= nextGrain) {
            nextGrain += launch(hit, age);
        }
        float sumL = 0, sumR = 0, weight = 0;
        Cloud cloud = hit.strike.cloud;
        float[] window = WINDOWS[hit.strike.window];
        short[] pcm = hit.sample.pcm;
        for (int i = active - 1; i >= 0; i--) {
            double pos = grainPos[i];
            int frame = Math.min(cloud.high - 1, (int) pos);
            int next = Math.min(frame + 1, cloud.high - 1);
            float part = (float) (pos - frame);
            float shaped = grainPhase[i];
            if (cloud.skew != 0) {
                float u = shaped / TABLE_SIZE, t = cloud.skew > 0 ? u : 1 - u;
                float square = t * t;
                shaped = TABLE_SIZE * (u + (cloud.skew > 0 ? square * square - u : 1 - square * square - u)
                        * Math.abs(cloud.skew));
            }
            int w = Math.min(TABLE_SIZE - 1, (int) shaped);
            float gain = window[w] + (window[w + 1] - window[w]) * (shaped - w);
            float sampleL = interpolate(pcm, frame, next, part, 0);
            float sampleR = interpolate(pcm, frame, next, part, 1);
            if (!cloud.legacy && cloud.seam > 0) {
                boolean forward = grainStep[i] > 0;
                double distance = forward ? cloud.high - pos : pos - cloud.low;
                if (distance < cloud.seam) {
                    // Both reads move in the same direction through the wrap.
                    int skip = cloud.high - cloud.low - cloud.seam;
                    int other = frame + (forward ? -skip : skip);
                    int after = Math.min(cloud.high - 1, other + 1);
                    float blend = 1 - (float) (distance / cloud.seam);
                    blend *= blend * (3 - 2 * blend);
                    sampleL += blend * (interpolate(pcm, other, after, part, 0) - sampleL);
                    sampleR += blend * (interpolate(pcm, other, after, part, 1) - sampleR);
                }
            }
            sumL += sampleL * gain * gainL[i];
            sumR += sampleR * gain * gainR[i];
            weight += gain;
            pos += grainStep[i];
            if (!cloud.legacy && (pos < cloud.low || pos >= cloud.high)) {
                int span = cloud.high - cloud.low - cloud.seam;
                int base = grainStep[i] > 0 ? cloud.low + cloud.seam : cloud.low;
                pos -= span * Math.floor((pos - base) / span);
            }
            grainPos[i] = pos;
            grainPhase[i] += phaseStep[i];
            if (grainPhase[i] >= TABLE_SIZE) {
                --active;
                grainPos[i] = grainPos[active];
                grainStep[i] = grainStep[active];
                gainL[i] = gainL[active];
                gainR[i] = gainR[active];
                grainPhase[i] = grainPhase[active];
                phaseStep[i] = phaseStep[active];
            }
        }
        float norm = PCM / Math.max(1, weight);
        left = sumL * norm;
        right = sumR * norm;
        if (age < attackFrames && hit.strike.attack > 0) {
            double read = Math.min(hit.end - 1, hit.start + age * baseStep);
            int frame = (int) read, next = Math.min(hit.end - 1, frame + 1);
            float part = (float) (read - frame);
            float dry = hit.strike.attack * (1 - age / (float) attackFrames);
            left += dry * (PCM * interpolate(pcm, frame, next, part, 0) - left);
            right += dry * (PCM * interpolate(pcm, frame, next, part, 1) - right);
        }
    }

    private static float interpolate(short[] pcm, int frame, int next, float part, int ch) {
        int a = pcm[2 * frame + ch], b = pcm[2 * next + ch];
        return a + (b - a) * part;
    }

    private void selectGroup(RoutSampler.Trigger hit) {
        int[] cuts = hit.sample.risingCrossings;
        start = width > 0 ? cuts[group] : hit.start;
        end = width > 0 ? cuts[group + width] : hit.end;
        short[] pcm = hit.sample.pcm;
        // When the crop has no complete cycle, play the crop without cancelling a constant signal.
        float join = hit.strike.join;
        baseL = width > 0 ? pcm[2 * start] * join : 0;
        baseR = width > 0 ? pcm[2 * start + 1] * join : 0;
        float scale = join / Math.max(1, end - start - 1);
        slopeL = (pcm[2 * (end - 1)] - pcm[2 * start]) * scale;
        slopeR = (pcm[2 * (end - 1) + 1] - pcm[2 * start + 1]) * scale;
    }

    private void advance(RoutSampler.Trigger hit) {
        if (width == 0 || lastGroup == firstCut) return;
        if (++passes < hit.strike.repeats) return;
        passes = 0;
        int steps = direction * hit.strike.stride;
        if (hit.strike.wander > 0) steps += displacement(hit.strike.wander);
        if (hit.strike.direction == 2) {
            int range = lastGroup - firstCut;
            int next = Math.floorMod(group - firstCut + steps, 2 * range);
            group = firstCut + (next <= range ? next : 2 * range - next);
            if (next == 0) direction = 1;
            else if (next == range) direction = -1;
            else if (next > range) direction = -direction;
        } else {
            group = wrap(group + steps, firstCut, lastGroup);
        }
        selectGroup(hit);
    }

    private void wavesets(RoutSampler.Trigger hit) {
        int offset = Math.min(end - start - 1, (int) phase);
        int frame = start + offset, next = Math.min(end - 1, frame + 1);
        float part = (float) (phase - offset);
        float local = (float) Math.min(end - start - 1, phase);
        left = PCM * (interpolate(hit.sample.pcm, frame, next, part, 0) - baseL - slopeL * local);
        right = PCM * (interpolate(hit.sample.pcm, frame, next, part, 1) - baseR - slopeR * local);
        phase += baseStep * (1 + excessRate);
        excessRate *= dropDecay;
        while (phase >= end - start) {
            if (width == 0) {
                phase %= end - start;
                break;
            }
            phase -= end - start;
            advance(hit);
        }
    }
}
