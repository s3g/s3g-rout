package com.s3g.midixy;

import java.util.Arrays;

/** Two-way waveguides and a modal surface, shared by the six PERC nodes in one bank. */
final class RoutMedium {
    private static final int POINTS = RoutPercussion.PADS;
    private static final int WAVE_ENERGY_INTERVAL = 8;
    private static final float WAVE_ENERGY_KNEE = .16f, MODAL_ENERGY_KNEE = .65f;
    private static final RoutDrumPatch DEFAULT = RoutDrumPatch.preset(
            RoutPercussion.Sound.TOM.ordinal(), RoutDrumPatch.Engine.MEDIUM);
    private static final float[] RATIOS = {1, 1.23f, 1.47f, 1.72f, 2.08f, 2.41f};
    private static final float[] X = {.18f, .49f, .82f, .20f, .55f, .79f};
    private static final float[] Y = {.26f, .32f, .24f, .75f, .70f, .74f};
    private static final int[] LEFT = {3, 0, 1, 4, 5, 2}, RIGHT = {1, 2, 5, 0, 3, 4};
    // A triangular prism has three waveguides at each point.
    private static final int[][] LINKS = {{0, 1}, {1, 2}, {2, 0}, {3, 4}, {4, 5}, {5, 3}, {0, 3}, {1, 4}, {2, 5}};
    private static final float[] LENGTH = {.83f, 1.05f, 1.31f, .91f, 1.13f, 1.41f, 1.04f, 1.26f, .93f};

    private final int rate, fadeFrames;
    private final float slew, dcSlew, radiationSlew, delayFadeStep, waveEnergySlew;
    private final Point[] points = new Point[POINTS];
    private final Connection[] connections = new Connection[LINKS.length];
    private final Modes modes = new Modes();
    final float[] rawL = new float[POINTS], rawR = new float[POINTS];
    final float[] left = new float[POINTS], right = new float[POINTS];
    private int write, remaining;
    private float tailGain, oldFade, waveEnergy;
    private RoutPercussion.Hit owner;
    private MediumMaterial material = MediumMaterial.STEEL;

    RoutMedium(int rate, RoutMixerEq.Table eq) {
        this.rate = rate;
        fadeFrames = Math.max(1, rate / 125);
        slew = Math.min(1f, 200f / rate);
        dcSlew = Math.min(1f, 75f / rate);
        radiationSlew = (float) -Math.expm1(-2 * Math.PI * 1200 / rate);
        delayFadeStep = Math.min(1f, 125f / rate);
        waveEnergySlew = (float) -Math.expm1(-WAVE_ENERGY_INTERVAL / (.008 * rate));
        Arrays.setAll(points, i -> new Point(eq));
        Arrays.setAll(connections, i -> new Connection(LINKS[i][0], LINKS[i][1], LENGTH[i]));
    }

    private void tune(boolean reset) {
        float root = 0, decay = 0, damping = 0;
        for (Point point : points) {
            root += point.patch.tone(MediumPatch.TUNE);
            decay += point.patch.tone(MediumPatch.DECAY);
            damping += point.patch.tone(MediumPatch.DAMP);
            point.coupling = point.patch.tone(MediumPatch.COUPLE) * .01f;
            point.targetRadiation = point.patch.tone(MediumPatch.RADIATION) * .01f;
            point.targetModal = point.patch.tone(MediumPatch.MODAL) * .01f;
        }
        for (Connection edge : connections) {
            RoutDrumPatch a = points[edge.a].patch, b = points[edge.b].patch;
            float hzA = a.tone(MediumPatch.TUNE) * RATIOS[edge.a];
            float hzB = b.tone(MediumPatch.TUNE) * RATIOS[edge.b];
            float delay = GestureEngine.bounded(rate * edge.length * .125f * (1 / hzA + 1 / hzB), 3, Path.MASK);
            edge.forward.tune(delay, edge.length, a, rate, reset);
            edge.backward.tune(delay, edge.length, b, rate, reset);
        }
        modes.tune(material, root / POINTS, decay * (.001f / POINTS), damping * (.01f / POINTS), rate, reset);
    }

    void strike(int index, RoutDrumPatch patch, float velocity, float size, RoutPercussion.Channel mix,
                RoutPercussion.Hit hit, int seed) {
        boolean reset = !active() || owner != hit && (hit == null || !hit.sameKit(owner));
        if (reset) {
            for (int i = 0; i < POINTS; i++) {
                Point point = points[i];
                point.oldRawL = active() ? rawL[i] : 0;
                point.oldRawR = active() ? rawR[i] : 0;
                point.oldLeft = active() ? left[i] : 0;
                point.oldRight = active() ? right[i] : 0;
                point.clear(hit == null ? patch : hit.mediumPatch(i, DEFAULT));
            }
            write = 0;
            waveEnergy = 0;
            oldFade = active() ? 1 : 0;
            tailGain = 1;
        }
        owner = hit;
        Point point = points[index];
        boolean settingsChanged = false;
        if (hit != null && !reset) {
            for (int i = 0; i < POINTS; i++) {
                Point next = points[i];
                RoutDrumPatch saved = hit.mediumPatch(i, DEFAULT);
                if (next.savedPatch == saved) continue;
                next.savedPatch = saved;
                next.patch = saved;
                settingsChanged = true;
            }
        }
        MediumMaterial selected = patch.tone(MediumPatch.MODAL) != 0
                ? MediumMaterial.VALUES[patch.tone(MediumPatch.MATERIAL)] : material;
        if (reset || settingsChanged || point.patch != patch || selected != material) {
            material = selected;
            point.patch = patch;
            tune(reset);
        }
        point.mix = mix;
        float hard = patch.tone(MediumPatch.HARD) * .01f;
        point.impulseStep = 1f / Math.max(1f, rate * (.0058f - .0051f * hard));
        point.grain = .14f + .76f * hard;
        point.noise = seed | 1;
        float force = patch.tone(MediumPatch.FORCE) * .009f * velocity * (.72f + .28f * size);
        point.force = force * excitationGain(point);
        point.previous = point.impact;
        point.impulsePhase = 0;
        float x = X[index] + (hit == null ? 0 : hit.strikeX * .12f);
        float y = Y[index] + (hit == null ? 0 : hit.strikeY * .12f);
        modes.contact(index, x, y);
        int longest = 0;
        for (Point next : points) longest = Math.max(longest, next.patch.tone(MediumPatch.DECAY));
        remaining = Math.max(remaining, (int) (rate * (.14f + longest * .00132f)));
    }

    private float excitationGain(Point struck) {
        float modalBlend = struck.targetModal;
        float pending = 0;
        for (Point point : points) {
            if (point == struck || point.mix == null) continue;
            modalBlend = Math.max(modalBlend, point.targetModal);
            // Budget for strikes whose energy has yet to enter the shared body.
            float pendingForce = point.force * (1 - Math.min(1f, point.impulsePhase));
            pending += pendingForce * pendingForce;
        }
        float waveLoad = waveEnergy / WAVE_ENERGY_KNEE;
        float modalLoad = modes.energy() * modalBlend / MODAL_ENERGY_KNEE;
        float excess = Math.max(waveLoad, modalLoad) + .65f * pending - 1f;
        // Reduce the new impulse without changing the ringing state or the decay.
        return excess > 0 ? 1f / (float) Math.sqrt(1f + excess * excess) : 1f;
    }

    void release() { remaining = Math.min(remaining, fadeFrames); }

    boolean active() { return remaining > 0; }

    boolean prepare() {
        if (owner != null && !owner.kitValid()) release();
        boolean wet = false;
        for (Point point : points) {
            if (point.mix == null) continue;
            point.route = point.mix.currentRoute();
            point.eq.prepare(point.route.eq);
            wet |= point.route.hasSends() || RoutDrumSynth.hasSends(point.sends);
        }
        return wet;
    }

    void tick() {
        tailGain = Math.min(tailGain + slew, Math.min(1f, (remaining - 1) / (float) fadeFrames));
        for (Point point : points) point.incoming = 0;
        for (Connection edge : connections) {
            edge.atA = edge.backward.read(write, slew, delayFadeStep);
            edge.atB = edge.forward.read(write, slew, delayFadeStep);
            points[edge.a].incoming += edge.atA;
            points[edge.b].incoming += edge.atB;
        }
        if ((write & (WAVE_ENERGY_INTERVAL - 1)) == 0) {
            float energy = 0;
            for (Connection edge : connections) energy += edge.atA * edge.atA + edge.atB * edge.atB;
            waveEnergy += waveEnergySlew * (energy - waveEnergy);
            if (waveEnergy < 1e-20f) waveEnergy = 0;
        }
        for (Point point : points) {
            // Medium's pressure-junction scatter, mixed with a closed reflection at COUPLE=0.
            point.excite();
            point.pressure = point.incoming * .6666667f;
            point.outgoing = point.pressure * point.coupling + point.impact * .57735027f;
            float contact = point.pressure + point.impact * .48f;
            point.radiationLow += radiationSlew * (contact - point.radiationLow);
            point.radiated = contact - point.radiationLow;
        }
        for (Connection edge : connections) {
            edge.forward.line[write] = guard(points[edge.a].outgoing - edge.atA);
            edge.backward.line[write] = guard(points[edge.b].outgoing - edge.atB);
        }
        modes.tick(points, slew);
        for (int i = 0; i < POINTS; i++) {
            Point point = points[i];
            rawL[i] = oldFade * point.oldRawL;
            rawR[i] = oldFade * point.oldRawR;
            left[i] = oldFade * point.oldLeft;
            right[i] = oldFade * point.oldRight;
            if (point.mix == null) continue;
            point.radiation += slew * (point.targetRadiation - point.radiation);
            point.modal += slew * (point.targetModal - point.modal);
            float local = wave(point, point.radiation);
            float pan = X[i] - .5f;
            float waveL = (local + .62f * wave(points[LEFT[i]], point.radiation)) * (.79f - pan);
            float waveR = (local + .62f * wave(points[RIGHT[i]], point.radiation)) * (.79f + pan);
            float sampleL = waveL, sampleR = waveR;
            if (point.modal > .0001f) {
                modes.pickup(i, point.radiation);
                sampleL += point.modal * (modes.left - waveL);
                sampleR += point.modal * (modes.right - waveR);
            }
            point.dcLeft += dcSlew * (sampleL - point.dcLeft);
            point.dcRight += dcSlew * (sampleR - point.dcRight);
            point.left += slew * (point.route.left - point.left);
            point.right += slew * (point.route.right - point.right);
            sampleL -= point.dcLeft;
            sampleR -= point.dcRight;
            if (point.eq.active()) {
                point.eq.stereo(sampleL, sampleR);
                sampleL = point.eq.left;
                sampleR = point.eq.right;
            }
            rawL[i] += sampleL * tailGain;
            rawR[i] += sampleR * tailGain;
            left[i] += sampleL * point.left * tailGain;
            right[i] += sampleR * point.right * tailGain;
        }
        oldFade = Math.max(0, oldFade - delayFadeStep);
        write = (write + 1) & Path.MASK;
        if (--remaining == 0) {
            owner = null;
            for (Point point : points) point.mix = null;
        }
    }

    private static float wave(Point point, float radiated) {
        float contact = point.pressure + point.impact * .48f;
        return contact + radiated * (point.radiated - contact);
    }

    private static float guard(float signal) {
        float magnitude = Math.abs(signal);
        if (magnitude <= 1f) return signal;
        float excess = magnitude - 1f;
        return Math.copySign(1f + excess / (1f + excess), signal);
    }

    RoutPercussion.Route route(int index) { return points[index].route; }
    float[] sends(int index) { return points[index].sends; }

    private static final class Connection {
        final int a, b;
        final float length;
        final Path forward = new Path(), backward = new Path();
        float atA, atB;

        Connection(int a, int b, float length) {
            this.a = a;
            this.b = b;
            this.length = length;
        }
    }

    /** Thiran fractional read with the Medium core's time-scaled losses. */
    private static final class Path {
        static final int MASK = 1023;
        final float[] line = new float[MASK + 1];
        private Tap current = new Tap(), next = new Tap();
        private float wanted, blend = 1, cutoff, gain, targetCutoff, targetGain, low;

        void tune(float delay, float length, RoutDrumPatch patch, int rate, boolean reset) {
            wanted = delay;
            float hz = (float) (20000 * Math.pow(.04, patch.tone(MediumPatch.DAMP) * length * .0085));
            targetCutoff = (float) -Math.expm1(-2 * Math.PI * Math.min(hz, rate * .45) / rate);
            targetGain = (float) Math.exp(-6907.755 * delay / (rate * patch.tone(MediumPatch.DECAY)));
            if (reset) {
                Arrays.fill(line, 0);
                current.configure(delay, 0);
                low = 0;
                gain = targetGain;
                cutoff = targetCutoff;
                blend = 1;
            }
        }

        float read(int write, float slew, float fadeStep) {
            if (blend == 1 && current.length != wanted) {
                next.configure(wanted, line[(write - (int) wanted) & MASK]);
                blend = 0;
            }
            float delayed = current.read(line, write);
            if (blend < 1) {
                float weight = blend * blend * (3 - 2 * blend);
                delayed += weight * (next.read(line, write) - delayed);
                blend = Math.min(1, blend + fadeStep);
                if (blend == 1) {
                    Tap previous = current;
                    current = next;
                    next = previous;
                }
            }
            cutoff += slew * (targetCutoff - cutoff);
            gain += slew * (targetGain - gain);
            low += cutoff * (delayed - low);
            return low * gain;
        }
    }

    private static final class Tap {
        float length, coefficient, previousInput, previousOutput;
        int whole;
        boolean fractional;

        void configure(float length, float sample) {
            this.length = length;
            whole = (int) length;
            float rest = length - whole;
            fractional = rest > .0005f;
            coefficient = (1 - rest) / (1 + rest);
            previousInput = previousOutput = sample;
        }

        float read(float[] line, int index) {
            float value = line[(index - whole) & Path.MASK];
            if (!fractional) return value;
            float result = coefficient * (value - previousOutput) + previousInput;
            previousInput = value;
            previousOutput = result;
            return result;
        }
    }

    /** One surface for all contacts. Paired shell modes and spatial weights follow Ambi Encoder Modal. */
    private static final class Modes {
        private static final int COUNT = 8;
        private final float[][] contacts = new float[POINTS][COUNT];
        private final float[][] pickupsL = new float[POINTS][COUNT], pickupsR = new float[POINTS][COUNT];
        private final float[] real = new float[COUNT], imaginary = new float[COUNT], force = new float[COUNT];
        float left, right;
        private final float[] cosine = new float[COUNT], sine = new float[COUNT], targetCos = new float[COUNT],
                targetSin = new float[COUNT], efficiency = new float[COUNT],
                targetEfficiency = new float[COUNT], weight = new float[COUNT], targetWeight = new float[COUNT];

        Modes() {
            for (int p = 0; p < POINTS; p++) {
                for (int k = 0; k < COUNT; k++) {
                    pickupsL[p][k] = pickup(k, X[p] - .09f, Y[p]);
                    pickupsR[p][k] = pickup(k, X[p] + .09f, Y[p]);
                }
            }
        }

        private static float pickup(int k, float x, float y) {
            return (k < 2 ? .14f : 0f) + .46f * shape(k, x, y) / (1 + .24f * k);
        }

        private static float shape(int k, float x, float y) {
            double phase = (k & 1) * .25, order = k / 2 + 2;
            return (float) (.70710678 * (Math.cos(2 * Math.PI * (order * x + phase))
                    + Math.cos(2 * Math.PI * (order * y + phase + .25))));
        }

        void tune(MediumMaterial material, float root, float decay, float damping, int rate, boolean reset) {
            for (int k = 0; k < COUNT; k++) {
                int pair = k / 2;
                float hz = material.ratios[k] * root;
                double angle = Math.PI * 2 * hz / rate;
                double duration = decay * Math.sqrt(material.decay / 8) * material.decayWeight[pair]
                        / Math.pow(1 + pair * (.6 + damping * 2.1), material.falloff + damping * .52);
                double radius = Math.exp(-6.907755 / (Math.max(.015, duration) * rate));
                targetCos[k] = (float) (Math.cos(angle) * radius);
                targetSin[k] = (float) (Math.sin(angle) * radius);
                targetEfficiency[k] = (float) Math.pow(hz / (hz + material.corner), material.radiation);
                targetWeight[k] = material.spectralWeight[pair];
                if (reset) {
                    real[k] = imaginary[k] = 0;
                    cosine[k] = targetCos[k];
                    sine[k] = targetSin[k];
                    efficiency[k] = targetEfficiency[k];
                    weight[k] = targetWeight[k];
                }
            }
            if (reset) for (float[] contact : contacts) Arrays.fill(contact, 0);
        }

        void contact(int point, float x, float y) {
            for (int k = 0; k < COUNT; k++) {
                float weight = shape(k, GestureEngine.clamp(x), GestureEngine.clamp(y));
                contacts[point][k] = (k < 2 ? .21f : 0f) + weight * (.20f / (1 + k * .16f));
            }
        }

        void tick(Point[] points, float slew) {
            Arrays.fill(force, 0);
            for (int p = 0; p < POINTS; p++) {
                float impulse = points[p].impact;
                if (impulse == 0) continue;
                float[] gains = contacts[p];
                for (int k = 0; k < COUNT; k++) force[k] += impulse * gains[k];
            }
            for (int k = 0; k < COUNT; k++) {
                cosine[k] += slew * (targetCos[k] - cosine[k]);
                sine[k] += slew * (targetSin[k] - sine[k]);
                efficiency[k] += slew * (targetEfficiency[k] - efficiency[k]);
                weight[k] += slew * (targetWeight[k] - weight[k]);
                float r = real[k], i = imaginary[k];
                real[k] = cosine[k] * r - sine[k] * i;
                imaginary[k] = cosine[k] * i + sine[k] * r + force[k] * .11f;
                if (Math.abs(real[k]) + Math.abs(imaginary[k]) > 1.5f) {
                    real[k] *= .985f;
                    imaginary[k] *= .985f;
                }
            }
        }

        float energy() {
            float energy = 0;
            for (int k = 0; k < COUNT; k++) energy += real[k] * real[k] + imaginary[k] * imaginary[k];
            return energy;
        }

        void pickup(int point, float radiation) {
            float left = 0, right = 0;
            float[] weightsL = pickupsL[point], weightsR = pickupsR[point];
            for (int k = 0; k < COUNT; k++) {
                float displacement = real[k];
                float radiated = -imaginary[k] * efficiency[k];
                float sample = weight[k] * (displacement + radiation * (radiated - displacement));
                left += weightsL[k] * sample;
                right += weightsR[k] * sample;
            }
            this.left = left;
            this.right = right;
        }
    }

    private static final class Point {
        final float[] sends = new float[RoutPercussionMix.BUSES.length];
        final RoutMixerEq.Filter eq;
        RoutDrumPatch patch, savedPatch;
        RoutPercussion.Channel mix;
        RoutPercussion.Route route = RoutPercussion.Route.SILENT;
        float coupling, modal, targetModal, radiation, targetRadiation;
        float incoming, pressure, outgoing, radiated, radiationLow;
        float impulsePhase = 1, impulseStep, grain, force, impact, previous;
        float left, right, dcLeft, dcRight, oldLeft, oldRight, oldRawL, oldRawR;
        int noise;

        Point(RoutMixerEq.Table eq) { this.eq = new RoutMixerEq.Filter(eq); }

        void clear(RoutDrumPatch next) {
            savedPatch = patch = next;
            Arrays.fill(sends, 0);
            mix = null;
            route = RoutPercussion.Route.SILENT;
            eq.reset(route.eq);
            impact = previous = radiationLow = 0;
            left = right = dcLeft = dcRight = 0;
            radiation = patch.tone(MediumPatch.RADIATION) * .01f;
            modal = patch.tone(MediumPatch.MODAL) * .01f;
            impulsePhase = 1;
        }

        void excite() {
            if (impulsePhase >= 1 && previous == 0) {
                impact = 0;
                return;
            }
            float phase = Math.min(1f, impulsePhase);
            noise ^= noise << 13;
            noise ^= noise >>> 17;
            noise ^= noise << 5;
            float random = (noise >>> 8) * (2f / 0xffffff) - 1;
            float window = 4 * phase * (1 - phase);
            float attack = Math.min(1f, phase * 12f);
            impact = force * window * ((1 - 2 * phase) * .69f + grain * random)
                    + previous * (1 - attack);
            if (attack == 1) previous = 0;
            impulsePhase += impulseStep;
        }
    }
}
