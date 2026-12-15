// ROUT single-string adapter for s3g Thru's Scanned model.
// Copyright (c) 2026, Shawn Greenlee. BSD 3-Clause, see thru/LICENSE.
#pragma once

#include "thru/thru_scanned_voice.h"
#include "KarplusString.h"

#include <variant>

namespace rout {

class ScannedVoice {
public:
    // Keep these indices in the order of ScannedPatch.java.
    enum Field {
        Excite, Pick, Hit, Motion, Damp, Bright, Drive, Touch,
        Profile, Mass, Tension, Anchor, Freeze, Model, Decay, Dispersion, FieldCount
    };

    static void initialize() { (void)s3g_thru_scanned::Prepared::get(); }

    void start(const int* tone, uint32_t seed, float hz, float rate) {
        if (tone[Model] == 1) {
            model_.emplace<KarplusString>().start(stringControls(tone), seed, hz, rate);
            return;
        }
        auto& scanned = model_.emplace<s3g_thru_scanned::Model>();
        update(tone);
        config_.v[s3g_thru_scanned::seed] = float(seed & 65535);
        scanned.reset(config_);
        frequency_ = std::clamp(hz, 5.f, rate * .35f);
        scanned.project(frequency_, rate);
        // Stagger the heavier spectrum projections of simultaneous paths.
        scanned.projection = 1 + int(seed & 3);
    }

    void update(const int* tone) {
        if (auto* pluck = std::get_if<KarplusString>(&model_)) {
            pluck->configure(stringControls(tone));
            return;
        }
        using namespace s3g_thru_scanned;
        config_.v[excitation] = tone[Excite];
        config_.v[pick] = tone[Pick];
        config_.v[hit] = tone[Hit];
        config_.v[motion] = tone[Motion] * .01f;
        config_.v[damping] = tone[Damp];
        config_.v[brightness] = tone[Bright];
        config_.v[force] = tone[Drive];
        config_.v[pressure] = tone[Touch];
        config_.v[profile] = tone[Profile];
        config_.v[mass] = tone[Mass];
        config_.v[tension] = tone[Tension];
        config_.v[center] = tone[Anchor];
        config_.v[freeze] = tone[Freeze];
        std::get<s3g_thru_scanned::Model>(model_).target = config_;
    }

    void contact(float pressure) { pressure_ = pressure; }

    std::array<float, 2> tick(float hz, float rate) {
        if (auto* pluck = std::get_if<KarplusString>(&model_)) {
            const float sample = pluck->tick(hz, rate, pressure_);
            return {sample, sample};
        }
        using namespace s3g_thru_scanned;
        auto& scanned = std::get<s3g_thru_scanned::Model>(model_);
        const float target = std::clamp(hz, 5.f, rate * .35f);
        if (clock_ <= 0) {
            scanned.target.v[force] = pressure_ < 0 ? 0.f : config_.v[force];
            scanned.step(std::max(0.f, pressure_), true, target, rate);
            clock_ += rate / physicsRate;
        }
        clock_ -= 1;
        frequency_ += (target - frequency_) * .005f;
        const float increment = frequency_ / (rate * 2);
        float result = 0;
        for (int sub = 0; sub < 2; ++sub) {
            result = decimator_.tick(scanned.read(phase_));
            phase_ += increment;
            if (phase_ >= 1) phase_ -= 1;
        }
        scanned.temporal = std::min(1.f, scanned.temporal + physicsRate / (4 * rate));
        return {result, result};
    }

private:
    static KarplusString::Controls stringControls(const int* tone) {
        return {tone[Excite], tone[Pick] * .01f, tone[Hit] * .01f, tone[Damp] * .01f,
            tone[Bright] * .01f, tone[Drive] * .01f, tone[Touch] * .01f,
            tone[Decay] * .001f, tone[Dispersion] * .01f};
    }

    s3g_thru_scanned::Config config_{};
    // The patch's model is fixed for each note, including its release tail.
    std::variant<std::monostate, s3g_thru_scanned::Model, KarplusString> model_{};
    s3g_thru_table::Decimator decimator_{};
    float clock_ = 0, pressure_ = 0, phase_ = 0, frequency_ = 0;
};

} // namespace rout
