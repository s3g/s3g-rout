package com.s3g.midixy;

/** TRKR's stereo Butterworth output filter with a slewed bypass and cutoff. */
final class RoutHighPass {
    static final int MIN_HZ = 20, MAX_HZ = 250, STEPS = MAX_HZ - MIN_HZ + 1;
    private static final double OFF_ZONE = .0625;
    private static final double RANGE = Math.log(MAX_HZ / (double) MIN_HZ);
    private static final float DAMPING = 1.41421356f;

    private final int rate;
    private final float slew;
    private final float[] bandState = new float[2], lowState = new float[2];
    private int cutoff;
    private float wet, targetWet, coefficient, targetCoefficient;
    private float a1 = 1, a2, a3;

    RoutHighPass(int rate) {
        this.rate = rate;
        slew = (float) -Math.expm1(-1.0 / (.006 * rate));
    }

    static int clamp(int hz) { return hz <= 0 ? 0 : Math.max(MIN_HZ, Math.min(MAX_HZ, hz)); }
    static int controlValue(int hz) { return hz == 0 ? 0 : hz - MIN_HZ + 1; }
    static int cutoffHz(int value) { return value == 0 ? 0 : value + MIN_HZ - 1; }

    static double sliderPosition(int value) {
        return value == 0 ? 0 : OFF_ZONE + (1 - OFF_ZONE) * Math.log(cutoffHz(value) / (double) MIN_HZ) / RANGE;
    }

    static int sliderValue(double fraction) {
        if (fraction < OFF_ZONE) return 0;
        return controlValue((int) Math.round(MIN_HZ * Math.exp(RANGE * (fraction - OFF_ZONE) / (1 - OFF_ZONE))));
    }

    void reset(int hz) {
        cutoff = 0;
        wet = targetWet = 0;
        bandState[0] = bandState[1] = lowState[0] = lowState[1] = 0;
        setCutoff(hz);
        wet = targetWet;
    }

    void setCutoff(int hz) {
        hz = clamp(hz);
        if (cutoff == hz) return;
        cutoff = hz;
        targetWet = hz > 0 ? 1 : 0;
        if (hz == 0) return;
        targetCoefficient = (float) Math.tan(Math.PI * hz / rate);
        if (wet == 0) {
            coefficient = targetCoefficient;
            updateCoefficients();
        }
    }

    void process(float[] stereo, int start, int end) {
        if (wet == 0 && targetWet == 0) return;
        for (int frame = start; frame < end; frame++) {
            if (wet != targetWet) {
                wet += (targetWet - wet) * slew;
                if (Math.abs(wet - targetWet) < .0001f) wet = targetWet;
                if (wet == 0) {
                    bandState[0] = bandState[1] = lowState[0] = lowState[1] = 0;
                    return;
                }
            }
            if (coefficient != targetCoefficient) {
                coefficient += (targetCoefficient - coefficient) * slew;
                if (Math.abs(coefficient - targetCoefficient) < 1e-7f) coefficient = targetCoefficient;
                updateCoefficients();
            }
            stereo[2 * frame] = channel(stereo[2 * frame], 0);
            stereo[2 * frame + 1] = channel(stereo[2 * frame + 1], 1);
        }
    }

    private void updateCoefficients() {
        a1 = 1 / (1 + coefficient * (coefficient + DAMPING));
        a2 = coefficient * a1;
        a3 = coefficient * a2;
    }

    private float channel(float input, int channel) {
        float difference = input - lowState[channel];
        float band = a1 * bandState[channel] + a2 * difference;
        float low = lowState[channel] + a2 * bandState[channel] + a3 * difference;
        float nextBand = 2 * band - bandState[channel];
        float nextLow = 2 * low - lowState[channel];
        bandState[channel] = Math.abs(nextBand) > 1e-20f ? nextBand : 0;
        lowState[channel] = Math.abs(nextLow) > 1e-20f ? nextLow : 0;
        return input - wet * (DAMPING * band + low);
    }
}
