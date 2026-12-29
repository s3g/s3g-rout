package com.s3g.midixy;

import java.util.Arrays;

/** Stereo strip processor. Rotary uses the two-speed horn/drum and opposed mic delays from SLAB. */
final class RoutInsertDsp {
    private final int rate;
    private final float slew;
    private final float[] lineL, lineR;
    private final float[] phaseL = new float[4], phaseR = new float[4];
    private int head, valid;
    private double sin, cos = 1, drumSin = 1, drumCos, hornHz = .8, drumHz = .656;
    private float low, fbL, fbR, depth, width, mix, cross, horn, drum, center, feedback, delay;
    private float period, targetPeriod, combFeedback, combDamping, dampL, dampR;
    private final RoutSynthVoices.LowPass envL = new RoutSynthVoices.LowPass(), envR = new RoutSynthVoices.LowPass();
    private float envelope, envAttack, envRelease, baseNote, envSpan, resonance, targetNote, bandBlend;
    private boolean bandPass;
    private int filterTick;
    private RoutInsert.Type current = RoutInsert.Type.OFF;

    RoutInsertDsp(int rate) {
        this.rate = rate;
        slew = (float)-Math.expm1(-1.0 / (.008 * rate));
        lineL = new float[(int)Math.ceil(.033 * rate) + 3];
        lineR = new float[lineL.length];
    }

    void clear() { if (active()) reset(RoutInsert.Type.OFF); }
    boolean active() { return current != RoutInsert.Type.OFF; }

    private void reset(RoutInsert.Type type) {
        current = type;
        head = valid = 0;
        mix = low = fbL = fbR = 0;
        Arrays.fill(phaseL, 0);
        Arrays.fill(phaseR, 0);
        sin = drumCos = 0;
        cos = drumSin = 1;
        period = dampL = dampR = envelope = bandBlend = 0;
        filterTick = 0;
        envL.reset();
        envR.reset();
        hornHz = .8;
        drumHz = .656;
    }

    private float read(float[] line, double seconds) {
        float samples = (float)(seconds * rate);
        return samples > valid ? 0 : RoutSynthBankFx.readDelay(line, head, samples);
    }

    private static float allpass(float input, float coefficient, float[] state) {
        for (int i = 0; i < state.length; i++) {
            float next = state[i] - coefficient * input;
            state[i] = input + coefficient * next;
            input = next;
        }
        return input;
    }

    // Bound the comb feedback smoothly when repeated strikes accumulate.
    private static float feedbackLimit(float sample) {
        float excess = Math.abs(sample) - .9f;
        return excess <= 0 ? sample : Math.copySign(.9f + .1f * excess / (.1f + excess), sample);
    }

    void process(float[] data, int frames, RoutInsert settings, int primary, int secondary) {
        int wet = settings.wetPercent(secondary);
        RoutInsert.Type want = settings.bypass || wet == 0 ? RoutInsert.Type.OFF : settings.type;
        if (!active() && want == RoutInsert.Type.OFF) return;
        boolean starting = !active();
        if (starting) reset(want);
        boolean switching = current != want;
        // Keep the outgoing algorithm and its parameters until the wet contribution fades out.
        if (!switching && current == RoutInsert.Type.COMB) {
            targetPeriod = (float)(rate / RoutInsert.hz(primary));
            if (starting) period = targetPeriod;
            combFeedback = (float)Math.min(.9995, Math.pow(.001, targetPeriod / (rate * .001 * settings.value(2))));
            combDamping = 1 - .0096f * settings.value(3);
        } else if (!switching && current == RoutInsert.Type.ENV_FILTER) {
            targetNote = primary * .1f;
            if (starting) baseNote = targetNote;
            envSpan = secondary * .6f;
            resonance = settings.value(2);
            envAttack = (float)-Math.expm1(-1000.0 / (rate * settings.value(3)));
            envRelease = (float)-Math.expm1(-1000.0 / (rate * settings.value(4)));
            bandPass = settings.value(5) != 0;
        } else if (!switching) {
            depth = settings.value(2) * .01f;
            width = settings.value(3) * .01f;
            if (current == RoutInsert.Type.ROTARY) {
                double ramp = rate * .001 * settings.value(4);
                double target = primary * .01;
                hornHz += (target - hornHz) * -Math.expm1(-frames / ramp);
                drumHz += (.82 * target - drumHz) * -Math.expm1(-frames / (1.6 * ramp));
                float balance = settings.value(5) * .01f;
                horn = (float)Math.sqrt(1 + balance);
                drum = (float)Math.sqrt(1 - balance);
                cross = (float)-Math.expm1(-2 * Math.PI * settings.value(6) / rate);
            } else {
                hornHz = primary * .01;
                feedback = settings.value(5) * .01f;
                if (current == RoutInsert.Type.PHASER) center = settings.value(4);
                else delay = settings.value(4) * .001f;
            }
        }
        float targetMix = switching ? 0 : wet * .01f;
        double h = 2 * Math.PI * hornHz / rate, d = 2 * Math.PI * drumHz / rate;
        boolean modulated = current == RoutInsert.Type.ROTARY || current == RoutInsert.Type.PHASER || current == RoutInsert.Type.CHORUS;
        double hs = modulated ? Math.sin(h) : 0, hc = modulated ? Math.cos(h) : 1;
        double ds = current == RoutInsert.Type.ROTARY ? Math.sin(d) : 0;
        double dc = current == RoutInsert.Type.ROTARY ? Math.cos(d) : 1;
        for (int frame = 0; frame < frames; frame++) {
            int i = 2 * frame;
            float l = data[i], r = data[i + 1];
            float wetL, wetR;
            double stereoMotion = sin + width * (cos - sin);
            switch (current) {
                case ROTARY:
                    float mid = .5f * (l + r), side = .5f * (l - r);
                    low += cross * (mid - low);
                    lineL[head] = low;
                    lineR[head] = mid - low;
                    double hl = .00085 * depth * cos, dl = .00038 * depth * drumCos;
                    double hp = .52 * depth * sin, dp = .34 * depth * drumSin;
                    float retained = side * (float)(.55 + .15 * depth * cos);
                    wetL = (float)(horn * (1 - hp) * read(lineR, .0032 + hl)
                            + drum * (1 - dp) * read(lineL, .0046 + dl)) + retained;
                    wetR = (float)(horn * (1 + hp) * read(lineR, .0032 - hl)
                            + drum * (1 + dp) * read(lineL, .0046 - dl)) - retained;
                    float m = .5f * (wetL + wetR), s = .5f * width * (wetL - wetR);
                    wetL = m + s; wetR = m - s;
                    break;
                case PHASER:
                    // Bilinear first-order all-pass approximation, kept away from Nyquist.
                    float gL = (float)(Math.PI / rate * center * (1 + .93 * depth * sin));
                    float gR = (float)(Math.PI / rate * center * (1 + .93 * depth * stereoMotion));
                    wetL = allpass(l + feedback * fbL, (1 - gL) / (1 + gL), phaseL);
                    wetR = allpass(r + feedback * fbR, (1 - gR) / (1 + gR), phaseR);
                    fbL = wetL; fbR = wetR;
                    wetL *= 1 - .55f * feedback; wetR *= 1 - .55f * feedback;
                    break;
                case COMB:
                    period += slew * (targetPeriod - period);
                    wetL = period <= valid ? RoutSynthBankFx.readDelay(lineL, head, period) : 0;
                    wetR = period <= valid ? RoutSynthBankFx.readDelay(lineR, head, period) : 0;
                    dampL += combDamping * (wetL - dampL);
                    dampR += combDamping * (wetR - dampR);
                    lineL[head] = feedbackLimit(l + combFeedback * dampL);
                    lineR[head] = feedbackLimit(r + combFeedback * dampR);
                    break;
                case ENV_FILTER:
                    float peak = Math.min(1, 4 * Math.max(Math.abs(l), Math.abs(r)));
                    envelope += (peak > envelope ? envAttack : envRelease) * (peak - envelope);
                    baseNote += slew * (targetNote - baseNote);
                    if ((filterTick++ & 7) == 0) {
                        envL.tune((float)RoutInsert.hz(baseNote + envSpan * envelope), resonance, rate);
                        envR.copyTuning(envL);
                    }
                    bandBlend += slew * ((bandPass ? 1 : 0) - bandBlend);
                    wetL = envL.tickBlend(l, bandBlend);
                    wetR = envR.tickBlend(r, bandBlend);
                    break;
                case CHORUS:
                    wetL = read(lineL, delay + .0035 * depth * sin);
                    wetR = read(lineR, delay + .0035 * depth * stereoMotion);
                    lineL[head] = l + feedback * wetL;
                    lineR[head] = r + feedback * wetR;
                    break;
                default:
                    throw new AssertionError(current);
            }
            mix += slew * (targetMix - mix);
            data[i] = l + mix * (wetL - l);
            data[i + 1] = r + mix * (wetR - r);
            if (++head == lineL.length) head = 0;
            if (valid < lineL.length - 1) valid++;
            if (modulated) {
                double next = cos * hc - sin * hs;
                sin = sin * hc + cos * hs; cos = next;
            }
            if (current == RoutInsert.Type.ROTARY) {
                double next = drumCos * dc - drumSin * ds;
                drumSin = drumSin * dc + drumCos * ds; drumCos = next;
            }
        }
        if (switching && mix < .0001f) reset(RoutInsert.Type.OFF);
    }
}
