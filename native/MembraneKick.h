// Stereo adaptation of s3g-dsp's Ambi Membrane Kick.
// Copyright (c) 2026, Shawn Greenlee. BSD 3-Clause, see ../LICENSE.
#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>

namespace rout {

class MembraneKick {
public:
    enum Field {
        Tune, Drop, Sweep, Decay, Damp, Punch, Click, Drive,
        Shape, Amount, StrikeMode, StrikeX, StrikeY, Velocity, Width, Output,
        HighPass, FieldCount // HighPass is applied by ROUT before the node mixer.
    };

    void start(const int* tone, uint32_t seed, float tune, float velocity, float rate,
               float strikeX, float strikeY)
    {
        constexpr float percent = 0.01f;
        const auto shape = static_cast<unsigned>(tone[Shape]);
        const float amount = tone[Amount] * percent;
        const float damp = tone[Damp] * percent;
        const float punch = tone[Punch] * percent;
        const float decay = tone[Decay] * 0.001f;
        const float sensitivity = tone[Velocity] * percent;
        const float force = 1.0f - sensitivity + sensitivity * velocity * velocity;
        phaseStep_ = std::clamp(tune, 20.0f, 180.0f) / rate;
        sweep_ = tone[Drop] / 120.0;
        sweepFall_ = std::exp(-1000.0 / (double(rate) * tone[Sweep]));
        click_ = force * tone[Click] * percent;
        clickLow_ = 0.0f;
        clickFall_ = std::exp(-1.0f / (rate * 0.0065f));
        drive_ = 1.0f + tone[Drive] * percent * 8.0f;
        output_ = std::pow(10.0f, tone[Output] * 0.005f);
        const float pickupGain = 0.22f * 0.25f / saturate(drive_);
        limiter_ = 1.0f;
        limiterRelease_ = 1.0f - std::exp(-1.0f / (rate * 0.090f));
        noise_ = seed == 0 ? 0x6d2b79f5u : seed;
        const int strikeMode = tone[StrikeMode];
        float x = strikeMode == 3 ? strikeX : tone[StrikeX] * percent;
        float y = strikeMode == 3 ? strikeY : tone[StrikeY] * percent;
        float radius = std::sqrt(x * x + y * y);
        if (strikeMode == 1 || strikeMode == 2) {
            uint32_t random = noise_ ^ 0x91e10da5u;
            if (random == 0) random = 0x91e10da5u;
            const float angle = unitRandom(random) * 2 * pi;
            const float radialUnit = unitRandom(random);
            radius = strikeMode == 2 ? 0.68f + radialUnit * 0.28f
                                            : std::sqrt(radialUnit) * 0.94f;
            x = std::cos(angle) * radius;
            y = std::sin(angle) * radius;
        } else if (radius > 0.98f) {
            x *= 0.98f / radius;
            y *= 0.98f / radius;
            radius = 0.98f;
        }
        const float theta = std::atan2(y, x);
        for (unsigned mode = 0; mode < modes; ++mode) {
            const float modeWeight = modeShape(mode, radius, theta);
            const float ratio = ratios[0][mode] + (ratios[shape][mode] - ratios[0][mode]) * amount;
            const float spectrum = 1.0f / std::pow(ratio, 1.12f + damp * 0.72f);
            const float weight = mode == 0 ? 1.0f + punch * 0.86f : 0.42f + std::fabs(modeWeight) * 0.72f;
            const float amplitude = force * spectrum * weight * (mode == 0 ? 1.0f : modeWeight);
            const float modeDecay = decay / (1.0f + (ratio - 1.0f) * (0.10f + damp * 1.34f));
            state_[mode] = {0.0f, amplitude, ratio, std::exp(-1.0f / (rate * modeDecay))};
        }

        const float width = tone[Width] * percent;
        for (unsigned pickup = 0; pickup < pickups; ++pickup) {
            const auto point = pickupPosition(pickup, shape, amount);
            const float dx = point[0] - x, dy = point[1] - y;
            clickWeights_[pickup] = 0.82f * std::exp(-std::sqrt(dx * dx + dy * dy) * 3.8f);
            const float pan = std::clamp(point[0] * width * 0.5f + 0.5f, 0.0f, 1.0f) * pi * 0.5f;
            leftWeights_[pickup] = std::cos(pan) * pickupGain;
            rightWeights_[pickup] = std::sin(pan) * pickupGain;
            const float r = std::min(1.0f, std::sqrt(point[0] * point[0] + point[1] * point[1]));
            const float angle = std::atan2(point[1], point[0]);
            for (unsigned mode = 0; mode < modes; ++mode) {
                pickupModes_[mode][pickup] = modeShape(mode, r, angle);
            }
        }
        active_ = force > 0.0f;
    }

    static void initialize() { (void)sineTable(); }
    bool active() const { return active_; }

    std::array<float, 2> tick(float, float)
    {
        if (!active_) return {};
        const float step = phaseStep_ * std::exp2(sweep_);
        sweep_ *= sweepFall_;
        const float white = 2.0f * unitRandom(noise_) - 1.0f;
        clickLow_ += (white - clickLow_) * 0.11f;
        click_ *= clickFall_;
        const float click = (white - clickLow_) * click_;
        std::array<float, pickups> surface;
        for (unsigned pickup = 0; pickup < pickups; ++pickup) {
            surface[pickup] = click * clickWeights_[pickup];
        }
        float amplitude = click_;
        for (unsigned mode = 0; mode < modes; ++mode) {
            auto& state = state_[mode];
            state.phase += std::min(0.43f, step * state.ratio);
            if (state.phase >= 1.0f) state.phase -= 1.0f;
            state.amplitude *= state.fall;
            amplitude = std::max(amplitude, std::fabs(state.amplitude));
            const float sample = sine(state.phase) * state.amplitude;
            for (unsigned pickup = 0; pickup < pickups; ++pickup) {
                surface[pickup] += sample * pickupModes_[mode][pickup];
            }
        }
        // The voice is below the audible range by the time it leaves the mixer.
        active_ = amplitude > 0.00001f;
        float left = 0.0f, right = 0.0f;
        for (unsigned pickup = 0; pickup < pickups; ++pickup) {
            const float sample = saturate(surface[pickup] * drive_);
            left += sample * leftWeights_[pickup];
            right += sample * rightWeights_[pickup];
        }
        left *= output_;
        right *= output_;
        const float peak = std::max(std::fabs(left), std::fabs(right));
        const float target = peak > 0.96f ? 0.96f / peak : 1.0f;
        limiter_ = std::min(target, limiter_ + (1.0f - limiter_) * limiterRelease_);
        return {left * limiter_, right * limiter_};
    }

private:
    static constexpr float pi = 3.14159265358979323846f;
    static constexpr unsigned modes = 12, pickups = 16, sineSteps = 2048;

    static float saturate(float value) { return value / std::sqrt(1.0f + value * value); }

    static float unitRandom(uint32_t& state)
    {
        state ^= state << 13u;
        state ^= state >> 17u;
        state ^= state << 5u;
        return float(state & 0x00ffffffu) / 16777215.0f;
    }

    static const std::array<float, sineSteps + 1>& sineTable()
    {
        static const auto table = [] {
            std::array<float, sineSteps + 1> values {};
            for (unsigned i = 0; i < sineSteps; ++i) values[i] = std::sin(2 * pi * i / sineSteps);
            return values;
        }();
        return table;
    }

    static float sine(float phase)
    {
        const float position = phase * sineSteps;
        const auto index = static_cast<unsigned>(position);
        const auto& table = sineTable();
        return table[index] + (table[index + 1] - table[index]) * (position - index);
    }

    static float modeShape(unsigned mode, float radius, float theta)
    {
        constexpr unsigned angular[] = {0, 1, 1, 0, 2, 2, 1, 1, 3, 3, 0, 4};
        constexpr unsigned radial[] = {1, 1, 1, 2, 1, 1, 2, 2, 1, 1, 3, 1};
        constexpr bool sineVariant[] = {false, false, true, false, false, true,
                                        false, true, false, true, false, false};
        const float radialShape = std::cos(radius * (radial[mode] - 0.5f) * pi);
        const unsigned order = angular[mode];
        if (order == 0) return radialShape;
        const float angle = order * theta;
        const float angularShape = sineVariant[mode] ? std::sin(angle) : std::cos(angle);
        return radialShape * angularShape
            * std::pow(std::max(0.03f, radius), std::min(2.0f, order * 0.52f));
    }

    static std::array<float, 2> pickupPosition(unsigned pickup, unsigned shape, float amount)
    {
        const unsigned ring = pickup / 4, spoke = pickup % 4;
        const float radius = 0.18f + ring * 0.22f;
        const float theta = spoke * pi * 0.5f + (ring & 1) * pi * 0.25f;
        const float cos = std::cos(theta), sin = std::sin(theta);
        const float x = radius * cos, y = radius * sin;
        switch (shape) {
        case 1: // Ellipse
            return {x * (1.0f + amount * 0.42f), y * (1.0f - amount * 0.30f)};
        case 2: { // Square
            const float boundary = 1.0f / std::max(0.001f, std::max(std::fabs(cos), std::fabs(sin)));
            const float scale = 1.0f + (boundary - 1.0f) * amount;
            return {x * scale, y * scale};
        }
        case 3: { // Triangle
            const float local = std::remainder(theta, 2.0f * pi / 3.0f);
            const float boundary = 0.5f / std::max(0.51f, std::cos(pi / 3.0f - std::fabs(local)));
            const float scale = 1.0f + (boundary - 1.0f) * amount;
            return {x * scale, y * scale};
        }
        case 4: { // Irregular
            const float wobble = 1.0f + amount * (0.17f * std::sin(theta * 3.0f + 0.7f)
                + 0.09f * std::sin(theta * 5.0f - 0.4f));
            return {x * wobble + amount * y * y * 0.10f, y * wobble - amount * x * 0.08f};
        }
        default:
            return {x, y};
        }
    }

    static constexpr float ratios[5][modes] = {
        {1.000f, 1.593f, 1.593f, 2.135f, 2.295f, 2.295f, 2.653f, 2.653f, 2.918f, 2.918f, 3.500f, 3.600f},
        {1.000f, 1.470f, 1.735f, 2.090f, 2.180f, 2.455f, 2.545f, 2.830f, 2.900f, 3.180f, 3.410f, 3.790f},
        {1.000f, 1.581f, 1.581f, 2.000f, 2.236f, 2.236f, 2.550f, 2.550f, 2.915f, 2.915f, 3.000f, 3.162f},
        {1.000f, 1.528f, 1.528f, 2.000f, 2.082f, 2.082f, 2.517f, 2.517f, 2.646f, 3.000f, 3.055f, 3.055f},
        {1.000f, 1.421f, 1.786f, 2.041f, 2.267f, 2.491f, 2.612f, 2.847f, 3.011f, 3.196f, 3.437f, 3.821f},
    };

    struct Mode {
        double phase;
        float amplitude, ratio, fall;
    };

    std::array<Mode, modes> state_;
    std::array<std::array<float, pickups>, modes> pickupModes_;
    std::array<float, pickups> clickWeights_, leftWeights_, rightWeights_;
    double sweep_, sweepFall_;
    float phaseStep_, click_, clickLow_, clickFall_;
    float drive_, output_, limiter_, limiterRelease_;
    uint32_t noise_;
    bool active_ = false;
};

} // namespace rout
