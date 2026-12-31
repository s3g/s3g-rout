#include "instrument.h"
#include <cstdio>
#include <cstring>

namespace desktop {
namespace {
const char *const features[] = {CLAP_PLUGIN_FEATURE_INSTRUMENT,
                                CLAP_PLUGIN_FEATURE_STEREO, nullptr};
const clap_plugin_descriptor_t description = {CLAP_VERSION,
                                              "com.s3g.rout.instrument",
                                              "s3g ROUT",
                                              "s3g",
                                              "https://s3g.github.io/s3g-rout/",
                                              "https://s3g.github.io/s3g-rout/",
                                              "",
                                              "0.1.0",
                                              "Eight-bank path instrument",
                                              features};
Instrument &self(const clap_plugin_t *p) {
  return *static_cast<Instrument *>(p->plugin_data);
}

const clap_plugin_audio_ports_t audio = {
    [](const clap_plugin_t *, bool input) -> uint32_t { return input ? 0 : Instrument::Buses; },
    [](const clap_plugin_t *, uint32_t index, bool input,
       clap_audio_port_info_t *info) {
      if (input || index >= Instrument::Buses)
        return false;
      *info = {};
      info->id = index;
      if (index >= 9)
        std::snprintf(info->name, sizeof(info->name), "%s Return",
                      index == 9 ? "Drum Bus" : index == 10 ? "Delay" : "Reverb");
      else if (index)
        std::snprintf(info->name, sizeof(info->name), "Bank %c", 'A' + int(index) - 1);
      else
        std::snprintf(info->name, sizeof(info->name), "Main");
      info->flags = CLAP_AUDIO_PORT_SUPPORTS_64BITS;
      if (index == 0)
        info->flags |= CLAP_AUDIO_PORT_IS_MAIN;
      info->channel_count = 2;
      info->port_type = CLAP_PORT_STEREO;
      info->in_place_pair = CLAP_INVALID_ID;
      return true;
    }};
const clap_plugin_note_ports_t notes = {
    [](const clap_plugin_t *, bool in) -> uint32_t { return 1; },
    [](const clap_plugin_t *, uint32_t index, bool in,
       clap_note_port_info_t *info) {
      if (index)
        return false;
      *info = {};
      info->id = 0;
      info->supported_dialects =
          in ? CLAP_NOTE_DIALECT_MIDI | CLAP_NOTE_DIALECT_CLAP
             : CLAP_NOTE_DIALECT_MIDI;
      info->preferred_dialect = CLAP_NOTE_DIALECT_MIDI;
      std::snprintf(info->name, sizeof(info->name),
                    in ? "Notes / PERC nodes 36-41" : "Path notes and CC");
      return true;
    }};
const char *const names[] = {"Main level", "Bus 1 level", "Bus 2 level",
                             "Crossfader"};
const clap_plugin_params_t params = {
    [](const clap_plugin_t *) -> uint32_t { return Instrument::Params; },
    [](const clap_plugin_t *, uint32_t i, clap_param_info_t *out) {
      if (i >= Instrument::Params)
        return false;
      *out = {};
      out->id = i;
      out->flags = CLAP_PARAM_IS_AUTOMATABLE | CLAP_PARAM_IS_STEPPED;
      out->max_value = 100;
      out->default_value = i >= 4 ? 0 : i == 3 ? 50 : 100;
      if (i >= 4) std::snprintf(out->name, sizeof(out->name), "Macro %u", i - 3);
      else std::snprintf(out->name, sizeof(out->name), "%s", names[i]);
      return true;
    },
    [](const clap_plugin_t *p, clap_id i, double *out) {
      if (i >= Instrument::Params)
        return false;
      *out = self(p).values[i].load();
      return true;
    },
    [](const clap_plugin_t *, clap_id i, double v, char *dst, uint32_t n) {
      if (i >= Instrument::Params || !n)
        return false;
      std::snprintf(dst, n, "%.0f %%", v);
      return true;
    },
    [](const clap_plugin_t *, clap_id i, const char *src, double *v) {
      char *end;
      *v = std::strtod(src, &end);
      return i < Instrument::Params && end != src && std::isfinite(*v) &&
             *v >= 0 && *v <= 100;
    },
    [](const clap_plugin_t *p, const clap_input_events_t *in,
       const clap_output_events_t *out) {
      self(p).feedback(out);
      for (uint32_t i = 0; in && i < in->size(in); i++) {
        auto *e = in->get(in, i);
        if (e && e->space_id == CLAP_CORE_EVENT_SPACE_ID &&
            e->type == CLAP_EVENT_PARAM_VALUE) {
          auto *a = reinterpret_cast<const clap_event_param_value_t *>(e);
          self(p).flush(a->param_id, a->value);
        }
      }
    }};
const clap_plugin_latency_t latency = {
    [](const clap_plugin_t *p) -> uint32_t { return self(p).latency(); }};
const clap_plugin_render_t render = {
    [](const clap_plugin_t *) { return false; },
    [](const clap_plugin_t *p, clap_plugin_render_mode mode) {
      self(p).offline = mode == CLAP_RENDER_OFFLINE;
      return true;
    }};
const clap_plugin_state_t state = {
    [](const clap_plugin_t *p, const clap_ostream_t *out) {
      try {
        std::vector<uint8_t> bytes;
        if (!self(p).state(true, bytes))
          return false;
        size_t pos = 0;
        while (pos < bytes.size()) {
          auto n = out->write(out, bytes.data() + pos, bytes.size() - pos);
          if (n <= 0 || uint64_t(n) > bytes.size() - pos)
            return false;
          pos += n;
        }
        return true;
      } catch (...) {
        return false;
      }
    },
    [](const clap_plugin_t *p, const clap_istream_t *in) {
      try {
        std::array<uint8_t, 16384> buf;
        std::vector<uint8_t> bytes;
        while (true) {
          auto n = in->read(in, buf.data(), buf.size());
          if (!n)
            break;
          if (n < 0 || size_t(n) > buf.size() ||
              bytes.size() + n > 256u * 1024 * 1024)
            return false;
          bytes.insert(bytes.end(), buf.begin(), buf.begin() + n);
        }
        return self(p).state(false, bytes);
      } catch (...) {
        return false;
      }
    }};
const void *extension(const clap_plugin_t *, const char *id) {
  if (!std::strcmp(id, CLAP_EXT_AUDIO_PORTS))
    return &audio;
  if (!std::strcmp(id, CLAP_EXT_NOTE_PORTS))
    return &notes;
  if (!std::strcmp(id, CLAP_EXT_PARAMS))
    return &params;
  if (!std::strcmp(id, CLAP_EXT_LATENCY))
    return &latency;
  if (!std::strcmp(id, CLAP_EXT_RENDER))
    return &render;
  if (!std::strcmp(id, CLAP_EXT_STATE))
    return &state;
  if (!std::strcmp(id, CLAP_EXT_GUI))
    return &gui;
  return nullptr;
}
const clap_plugin_factory_t factory = {
    [](const clap_plugin_factory_t *) -> uint32_t { return 1; },
    [](const clap_plugin_factory_t *,
       uint32_t i) -> const clap_plugin_descriptor_t * {
      return i ? nullptr : &description;
    },
    [](const clap_plugin_factory_t *, const clap_host_t *h,
       const char *id) -> const clap_plugin_t * {
      if (!h || !clap_version_is_compatible(h->clap_version) ||
          std::strcmp(id, description.id))
        return nullptr;
      try {
        auto f = std::make_unique<Instrument>(h);
        f->plugin = {&description,
                     f.get(),
                     [](const clap_plugin_t *p) { return self(p).ready(); },
                     [](const clap_plugin_t *p) { delete &self(p); },
                     [](const clap_plugin_t *p, double sr, uint32_t, uint32_t maximum) {
                       return self(p).activate(sr, maximum);
                     },
                     [](const clap_plugin_t *) {},
                     [](const clap_plugin_t *) { return true; },
                     [](const clap_plugin_t *) {},
                     [](const clap_plugin_t *p) { self(p).reset(); },
                     [](const clap_plugin_t *p, const clap_process_t *b) {
                       return self(p).process(*b);
                     },
                     extension,
                     [](const clap_plugin_t *p) { self(p).controllerCallback(); }};
        return &f.release()->plugin;
      } catch (...) {
        return nullptr;
      }
    }};
} // namespace
} // namespace desktop
bool CLAP_ABI routInit(const char *) { return true; }
void CLAP_ABI routDeinit() {}
const void *CLAP_ABI routFactory(const char *id) {
  return id && !std::strcmp(id, CLAP_PLUGIN_FACTORY_ID) ? &desktop::factory
                                                        : nullptr;
}
