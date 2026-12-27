// Original ROUT pitched voices. The shared path amp/filter envelopes follow these sources.
#pragma once
#include <algorithm>
#include <array>
#include <cmath>

namespace rout::club {
constexpr float pi = 3.14159265f;

// Correct the two discontinuities of a pulse independently, including during PWM.
inline float blep(float phase, float step) {
    if (phase < step) {
        float x = phase / step;
        return 2 * x - x * x - 1;
    }
    if (phase > 1 - step) {
        float x = (phase - 1) / step;
        return x * x + 2 * x + 1;
    }
    return 0;
}

struct Osc {
    float phase = 0;
    float advance(float step) {
        float old = phase;
        phase += step;
        if (phase >= 1)
            phase -= 1;
        return old;
    }
    float sawPulse(float step, float width, float mix) {
        step = std::clamp(step, .000001f, .44f);
        float p = advance(step);
        float edge = blep(p, step);
        float saw = 2 * p - 1 - edge;
        float shifted = p - width;
        if (shifted < 0)
            shifted += 1;
        float pulse = (p < width ? -1.f : 1.f) + 2 * width - 1 - edge + blep(shifted, step);
        return saw + mix * (pulse - saw);
    }
    float sine(float step) {
        // Parabolic sine with a curvature correction. Continuous at the wrap.
        float x = 2 * advance(std::min(.44f, step)) - 1;
        float y = 4 * x * (1 - std::abs(x));
        return y + .225f * (y * std::abs(y) - y);
    }
};

inline float saturate(float x) { return x / (1 + std::abs(x)); }
inline float ratio(float semitones) { return std::exp2(semitones / 12); }
inline float decay(float milliseconds, float rate) { return std::exp(-1000 / (milliseconds * rate)); }
inline float coefficient(float cutoff, float rate) {
    return std::tan(pi * std::clamp(cutoff / rate, .0001f, .38f));
}

// Filter envelope and coefficient updates run at control rate. Oscillator and filter
// memories survive updates from the editor or Control Clips.
struct EditTransition {
    float last = 0, previous = 0, remaining = 0, increment = 0;
    bool edited = false;
    void prepare(float rate) { increment = 1.f / (rate * .002f); }
    std::array<float, 2> output(float sample) {
        if (edited) {
            previous = last;
            remaining = 1;
            edited = false;
        }
        last = sample + remaining * (previous - sample);
        remaining = std::max(0.f, remaining - increment);
        return {last, last};
    }
};

struct LadderBass {
    EditTransition edge;
    std::array<float, 4> z{};
    Osc main, second, sub;
    float rate, shape, level2, tuning, subLevel, drive, cutoff, feedback, track, sweep, fall, lowReturn;
    float envelope = 1, gain = 0, g4 = 0;
    unsigned clock = 0;

    void start(const int* p, int, float, float sampleRate) {
        rate = sampleRate;
        edge.prepare(rate);
        update(p);
    }
    void update(const int* p) {
        edge.edited = true;
        shape = p[0] * .01f;
        level2 = p[1] * .01f;
        tuning = ratio(p[2] + .01f * p[3]);
        subLevel = p[4] * .01f;
        drive = 1 + .055f * p[5];
        cutoff = p[6];
        feedback = .036f * p[7];
        track = p[8] * .01f;
        sweep = p[9];
        fall = decay(p[10], rate);
        lowReturn = p[11] * .01f;
    }
    std::array<float, 2> tick(float hz, float) {
        if ((clock++ & 15u) == 0) {
            float key = std::pow(std::max(1.f, hz) / 110, track);
            float t = coefficient(cutoff * key * ratio(envelope * sweep), rate);
            gain = t / (1 + t);
            g4 = gain * gain * gain * gain;
        }
        float step = hz / rate;
        float foundation = sub.sine(step * .5f);
        float mix = main.sawPulse(step, .5f, shape) +
                    level2 * second.sawPulse(step * tuning, .43f, shape) + subLevel * foundation;
        // Solve the four trapezoidal stages' current-sample feedback before updating state.
        float memory = (1 - gain) * (((z[0] * gain + z[1]) * gain + z[2]) * gain + z[3]);
        float x = (saturate(drive * .72f * mix) - feedback * memory) / (1 + feedback * g4);
        for (float& state : z) {
            float v = gain * (x - state);
            x = state + v;
            state = x + v;
        }
        envelope = envelope > 1.e-8f ? envelope * fall : 0;
        float out = 1.35f * saturate((1 + .65f * feedback) * x + lowReturn * .65f * foundation);
        return edge.output(out);
    }
};

struct StateFilter {
    float a = 0, b = 0;
    float tick(float input, float g, float k, float h, int mode) {
        float band = (a + g * (input - b)) * h;
        float low = b + g * band;
        a = 2 * band - a;
        b = 2 * low - b;
        if (mode == 2)
            return k * band;
        if (mode == 3)
            return input - k * band - low;
        return low;
    }
};

struct CircuitBass {
    EditTransition edge;
    Osc main, second, sub, lfo;
    StateFilter first, secondStage;
    float rate, shape, balance, tuning, pwm, lfoStep, subLevel, cutoff, damping, drive, sweep, fall;
    float envelope = 1, g = 0, h = 1;
    int mode;
    unsigned clock = 0;
    void start(const int* p, int, float, float sampleRate) {
        rate = sampleRate;
        edge.prepare(rate);
        update(p);
    }
    void update(const int* p) {
        edge.edited = true;
        shape = .01f * p[0];
        balance = .01f * p[1];
        tuning = ratio(p[2]);
        pwm = .0035f * p[3];
        lfoStep = p[4] * .1f / rate;
        subLevel = .01f * p[5];
        cutoff = p[6];
        damping = 1.8f / (1 + .085f * p[7]);
        mode = p[8];
        drive = 1 + .05f * p[9];
        sweep = p[10];
        fall = decay(p[11], rate);
    }
    std::array<float, 2> tick(float hz, float) {
        if ((clock++ & 15u) == 0) {
            g = coefficient(cutoff * ratio(envelope * sweep), rate);
            h = 1 / (1 + g * (g + damping));
        }
        float motion = lfo.sine(lfoStep) * pwm, step = hz / rate;
        float a = main.sawPulse(step, .47f + motion, shape);
        float b = second.sawPulse(step * tuning, .51f - motion, .65f + .35f * shape);
        float input = a + (b - a) * balance + .65f * subLevel * sub.sawPulse(step * .5f, .5f, 1);
        float y = first.tick(1.5f * saturate(drive * input), g, damping, h, mode);
        // Keep the second stage warm when switching slopes during a held note.
        float cascade = secondStage.tick(y, g, .9f, 1 / (1 + g * (g + .9f)), 0);
        envelope = envelope > 1.e-8f ? envelope * fall : 0;
        float out = 1.5f * saturate(mode == 1 ? cascade : y);
        return edge.output(out);
    }
};

struct ClubStack {
    EditTransition edge;
    Osc fundamental, brassA, brassB, reed, vibrato;
    float rate, subLevel, brass, reedLevel, interval, detune, width, bend, bendFall, vibratoDepth,
        vibratoStep, drive, reedFall;
    float attack = 1, reedEnv = 1, pitchRatio = 1;
    unsigned clock = 0;
    void start(const int* p, int, float, float sampleRate) {
        rate = sampleRate;
        edge.prepare(rate);
        update(p);
    }
    void update(const int* p) {
        edge.edited = true;
        static constexpr float intervals[] = {1.f, 1.4983071f, 2.f};
        subLevel = .01f * p[0];
        brass = .01f * p[1];
        reedLevel = .01f * p[2];
        interval = intervals[std::clamp(p[3], 0, 2)];
        detune = ratio(.01f * p[4]);
        width = .01f * p[5];
        bend = p[6];
        bendFall = decay(p[7], rate);
        vibratoDepth = .01f * p[8];
        vibratoStep = p[9] * .1f / rate;
        drive = 1 + .045f * p[10];
        reedFall = decay(p[11], rate);
    }
    std::array<float, 2> tick(float hz, float) {
        float wobble = vibrato.sine(vibratoStep);
        if ((clock++ & 7u) == 0)
            pitchRatio = ratio(bend * attack + vibratoDepth * wobble * (1 - attack));
        float step = hz * pitchRatio / rate;
        float low = fundamental.sine(step);
        float horn = .5f * (brassA.sawPulse(step, .5f, 0) + brassB.sawPulse(step * detune, .5f, 0));
        float bite = reed.sawPulse(step * interval, width, 1) * (.18f + .82f * reedEnv);
        attack = attack > 1.e-8f ? attack * bendFall : 0;
        reedEnv = reedEnv > 1.e-8f ? reedEnv * reedFall : 0;
        // Give the bass its own clean path under the driven harmonics.
        float out = 1.2f * saturate(.96f * subLevel * low +
                                    1.8f * saturate(drive * (brass * horn + reedLevel * bite)));
        return edge.output(out);
    }
};
} // namespace rout::club
