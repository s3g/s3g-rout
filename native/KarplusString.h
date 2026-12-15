// Real-time string adapted from s3g-mc's offline Karplus Field renderer.
// Copyright (c) 2026, Shawn Greenlee. See ../LICENSE.
#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>

namespace rout {

class KarplusString {
public:
    struct Controls {
        int exciter;
        float pick, hit, damping, brightness, drive, touch, decay, dispersion;
    };

    void start(Controls controls, uint32_t seed, float hz, float rate) {
        random_ = seed ? seed : 1;
        configure(controls);
        tune(hz, rate);
        delay_ = targetDelay_;
        damping_ = targetDamping_;
        loopTone_ = targetLoopTone_;
        brightness_ = targetBrightness_;
        dispersion_ = targetDispersion_;
        feedback_ = targetFeedback_;
        const int length = int(std::ceil(delay_)) + 2;
        float mean = 0, noise = 0;
        for (int i = 0; i < length; ++i) {
            const float phase = float(i) / length;
            const float distance = std::fabs(phase - controls.pick);
            const float width = .11f + .18f * (1 - controls.brightness);
            const float pick = controls.exciter == 2 ? .5f : controls.pick;
            const float pluck = (phase < pick ? phase / pick : (1 - phase) / (1 - pick)) * 2 - 1;
            const float head = std::max(0.f, 1 - std::min(distance, 1 - distance) / width);
            const float newNoise = noiseSample();
            noise += (.09f + .74f * controls.brightness) * (newNoise - noise);
            float excitation;
            switch (controls.exciter) {
                case 1: excitation = head * head + .25f * noise; break;
                case 2: excitation = noise + .22f * pluck; break;
                default: excitation = .82f * pluck + .34f * controls.brightness * noise; break;
            }
            const float sample = excitation * (.95f * controls.hit);
            line_[(i - length) & mask] = sample;
            mean += sample;
        }
        mean /= length;
        for (int i = 0; i < length; ++i) line_[(i - length) & mask] -= mean;
    }

    void configure(Controls controls) {
        controls_ = controls;
        targetDamping_ = .025f + .47f * controls.damping;
        targetBrightness_ = .055f + .85f * controls.brightness * controls.brightness;
        targetDispersion_ = -.68f * controls.dispersion;
        lastHz_ = 0;
    }

    float tick(float hz, float rate, float contact) {
        if (hz != lastHz_) tune(hz, rate);
        delay_ += (targetDelay_ - delay_) * .0018f;
        damping_ += (targetDamping_ - damping_) * .003f;
        loopTone_ += (targetLoopTone_ - loopTone_) * .003f;
        brightness_ += (targetBrightness_ - brightness_) * .003f;
        dispersion_ += (targetDispersion_ - dispersion_) * .003f;
        feedback_ += (targetFeedback_ - feedback_) * .003f;
        const float targetForce = contact < 0 ? 0 : controls_.drive + controls_.touch * contact;
        force_ += (targetForce - force_) * .0022f;

        // Karplus Field's weighted adjacent-sample loss, with a tuned moving read.
        const int whole = static_cast<int>(delay_);
        const float fraction = delay_ - whole;
        const float a = line_[(write_ - whole) & mask];
        const float b = line_[(write_ - whole - 1) & mask];
        const float delayed = a + fraction * (b - a);
        const float loss = delayed + damping_ * (lastRead_ - delayed);
        lastRead_ = delayed;
        loopLow_ += loopTone_ * (loss - loopLow_);
        const float dispersed = dispersion_ * loopLow_ + allpassIn_ - dispersion_ * allpassOut_;
        allpassIn_ = loopLow_;
        allpassOut_ = dispersed;

        // A low-level pitched drive can maintain the resonance under a held touch.
        phase_ += phaseStep_;
        if (phase_ >= 1) phase_ -= 1;
        const float triangle = 1 - 4 * std::fabs(phase_ - .5f);
        const float input = dispersed * feedback_ + .015f * force_ * triangle;
        const float square = input * input;
        line_[write_] = input * (27 + square) / (27 + 9 * square);
        write_ = (write_ + 1) & mask;

        color_ += brightness_ * (delayed - color_);
        dc_ += dcSlew_ * (color_ - dc_);
        return (color_ - dc_) * .9f;
    }

private:
    void tune(float hz, float rate) {
        lastHz_ = hz;
        hz = std::clamp(hz, 8.f, rate / 16);
        const float period = rate / hz;
        // Compensate for the near-fundamental delays of the two loss filters.
        const float dispersionDelay = (1 - targetDispersion_) / (1 + targetDispersion_);
        const float cutoff = std::max(hz * 1.45f, 17500.f * std::pow(.034f, controls_.damping));
        targetLoopTone_ = -std::expm1(-6.2831853f * cutoff / rate);
        const float loopDelay = (1 - targetLoopTone_) / targetLoopTone_;
        targetDelay_ = std::clamp(period - dispersionDelay - targetDamping_ - loopDelay, 4.f, float(mask - 1));
        targetFeedback_ = std::exp(-6.907755f / (hz * controls_.decay));
        phaseStep_ = hz / rate;
        dcSlew_ = std::min(1.f, 38.f / rate);
    }

    float noiseSample() {
        random_ ^= random_ << 13;
        random_ ^= random_ >> 17;
        random_ ^= random_ << 5;
        return float(random_ >> 8) * (2.f / 16777215.f) - 1;
    }

    static constexpr int mask = 8191;
    std::array<float, mask + 1> line_{};
    Controls controls_{};
    uint32_t random_ = 1;
    int write_ = 0;
    float delay_ = 0, targetDelay_ = 0, feedback_ = 1, targetFeedback_ = 1;
    float damping_ = 0, targetDamping_ = 0, brightness_ = 0, targetBrightness_ = 0;
    float loopTone_ = 0, targetLoopTone_ = 0, loopLow_ = 0;
    float dispersion_ = 0, targetDispersion_ = 0, force_ = 0;
    float allpassIn_ = 0, allpassOut_ = 0, lastRead_ = 0, color_ = 0, dc_ = 0, dcSlew_ = 0;
    float lastHz_ = 0, phase_ = 0, phaseStep_ = 0;
};

} // namespace rout
