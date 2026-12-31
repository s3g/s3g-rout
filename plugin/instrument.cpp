#include "instrument.h"
#ifdef _WIN32
#include <windows.h>
#else
#include <dlfcn.h>
#ifdef __APPLE__
#include <pthread/qos.h>
#endif
#endif
#include <chrono>
#include <cstring>
#include <cstdlib>
#include <fstream>
#include <iterator>
#include <random>
#include <stdexcept>
namespace desktop {
namespace fs = std::filesystem;
struct Core {
  void *lib = nullptr, *thread = nullptr;
  int rate = 0;
  fs::path folder, dir;
  using Ptr = void *;
  int (*create)(Ptr, Ptr *, Ptr *) = nullptr;
  int (*tear)(Ptr) = nullptr;
  int (*init)(Ptr, int, const char *, const char *) = nullptr;
  void (*close)(Ptr) = nullptr;
  int (*renderMix)(Ptr, int, float *, int *, int) = nullptr;
  int (*edit)(Ptr, int, int, float, float) = nullptr;
  int (*gesture)(Ptr, int, int, float, float, int64_t, float) = nullptr;
  int (*midi)(Ptr, int *, int) = nullptr;
  int (*dj44)(Ptr, int, int, int *) = nullptr;
  int (*project)(Ptr, int, const char *) = nullptr;
  int (*view)(Ptr, float *, int) = nullptr;
  int (*error)(Ptr, char *, int) = nullptr;
  template <class T> void bind(T &f, const char *name) {
#ifdef _WIN32
    f = reinterpret_cast<T>(GetProcAddress(static_cast<HMODULE>(lib), name));
#else
    f = reinterpret_cast<T>(dlsym(lib, name));
#endif
    if (!f)
      throw std::runtime_error(name);
  }
  explicit Core(fs::path root) : dir(std::move(root)) {
#ifdef _WIN32
    HMODULE module = nullptr;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS |
                                GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                            reinterpret_cast<LPCWSTR>(&closeEditor), &module))
      throw std::runtime_error("Cannot locate ROUT plugin");
    wchar_t filename[32768]{};
    if (!GetModuleFileNameW(module, filename, 32768))
      throw std::runtime_error("Cannot locate ROUT plugin");
    fs::path binary(filename);
    folder = binary.parent_path() / "s3g-ROUT-Core";
    lib = LoadLibraryExW((folder / L"routcore.dll").c_str(), nullptr,
                         LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR |
                             LOAD_LIBRARY_SEARCH_DEFAULT_DIRS);
    if (!lib)
      throw std::runtime_error("Cannot load the ROUT native core");
#else
    Dl_info info{};
    if (!dladdr(reinterpret_cast<void *>(&closeEditor), &info))
      throw std::runtime_error("Cannot locate ROUT bundle");
    folder =
        fs::path(info.dli_fname).parent_path().parent_path() / "Frameworks";
    lib = dlopen((folder / "libroutcore.dylib").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!lib)
      throw std::runtime_error(dlerror());
#endif
    bind(create, "graal_create_isolate");
    bind(tear, "graal_tear_down_isolate");
    bind(init, "rout_init");
    bind(close, "rout_close");
    bind(renderMix, "rout_render_outputs");
    bind(edit, "rout_command");
    bind(gesture, "rout_gesture");
    bind(midi, "rout_midi");
    bind(dj44, "rout_dj44");
    bind(project, "rout_project");
    bind(view, "rout_view");
    bind(error, "rout_error");
  }
  std::string details() {
    char txt[512]{};
    if (thread)
      error(thread, txt, sizeof(txt));
    return txt;
  }
  void stop() {
    if (thread) {
      close(thread);
      tear(thread);
      thread = nullptr;
      rate = 0;
    }
  }
  double ratio = 1, phase = 0;
  static constexpr unsigned Channels = Instrument::Channels;
  std::array<float, Channels> previous{}, current{};
  int render(int n, float *dst) {
    if (ratio == 1)
      return renderMix(thread, n, dst, nullptr, 0);
    // The Thor engines operate at a conventional audio rate. Convert unusual
    // host rates here.
    std::array<float, Channels * 256> source{};
    int index = 0, count = 0;
    for (int i = 0; i < n; i++) {
      phase += ratio;
      while (phase >= 1) {
        if (index == count) {
          count = std::min(
              256, int(std::floor(phase + (n - 1 - i) * ratio + 1.e-9)));
          index = 0;
          if (count < 1 || renderMix(thread, count, source.data(), nullptr, 0) < 0)
            return -1;
        }
        previous = current;
        std::copy_n(&source[Channels * index], Channels, current.begin());
        index++;
        phase -= 1;
      }
      for (unsigned ch = 0; ch < Channels; ch++)
        dst[Channels * i + ch] =
            float(previous[ch] + phase * (current[ch] - previous[ch]));
    }
    return 0;
  }
  bool start(double hostRate) {
    int hz = std::clamp(int(std::lround(hostRate)), 8000, 192000);
    ratio = hz / hostRate;
    phase = 0;
    previous = {};
    current = {};
    if (thread && rate == hz)
      return true;
    bool restore = thread != nullptr;
    auto prior = dir / "rate.routproject";
    if (restore && project(thread, 4, prior.u8string().c_str()) < 0)
      return false;
    stop();
    Ptr isolate = nullptr;
    if (create(nullptr, &isolate, &thread) != 0)
      return false;
#ifdef _WIN32
    const char *drums = "rout_drums.dll";
#else
    const char *drums = "librout_drums.dylib";
#endif
    if (init(thread, hz, (folder / drums).u8string().c_str(),
             dir.u8string().c_str()) != 0)
      throw std::runtime_error(details());
    rate = hz;
    return !restore || project(thread, 8, prior.u8string().c_str()) == 0;
  }
  ~Core() {
    stop();
#ifdef _WIN32
    if (lib)
      FreeLibrary(static_cast<HMODULE>(lib));
#else
    if (lib)
      dlclose(lib);
#endif
  }
};
Instrument::Instrument(const clap_host_t *h) : host(h) {
  for (int i=4;i<Params;++i) values[i] = edited[i] = gestures[i] = 0;
  std::random_device entropy;
  for (int attempt = 0; attempt < 16; attempt++) {
    auto path =
        fs::temp_directory_path() / ("s3g-rout-" + std::to_string(entropy()) +
                                     "-" + std::to_string(entropy()));
    if (fs::create_directory(path)) {
      dir = path;
      break;
    }
  }
  if (dir.empty())
    throw std::runtime_error("Cannot create ROUT working directory");
  worker = std::thread([this] { run(); });
}
Instrument::~Instrument() {
  if (editor)
    closeEditor(*this);
  stopping = true;
  wake.notify_one();
  if (worker.joinable())
    worker.join();
  std::error_code e;
  fs::remove_all(dir, e);
}
void Instrument::post(std::function<void(Core &)> fn) {
  {
    std::lock_guard<std::mutex> l(mutex);
    requests.push_back(std::move(fn));
  }
  wake.notify_one();
}
bool Instrument::call(std::function<bool(Core &)> fn) {
  auto p = std::make_shared<std::promise<bool>>();
  auto result = p->get_future();
  {
    std::lock_guard<std::mutex> l(mutex);
    if (stopping)
      return false;
    requests.push_back([this, fn = std::move(fn), p](Core &c) {
      bool ok = false;
      try {
        ok = fn(c);
        if (!ok) {
          std::lock_guard<std::mutex> g(viewMutex);
          status = c.details();
        }
      } catch (const std::exception &e) {
        std::lock_guard<std::mutex> g(viewMutex);
        status = e.what();
      }
      p->set_value(ok);
    });
  }
  wake.notify_one();
  while (result.wait_for(std::chrono::milliseconds(50)) !=
         std::future_status::ready)
    if (stopping)
      return false;
  return result.get();
}
void Instrument::run() {
  try {
    Core c(dir);
#ifdef __APPLE__
    pthread_set_qos_class_self_np(QOS_CLASS_USER_INTERACTIVE, 0);
#elif defined(_WIN32)
    SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_ABOVE_NORMAL);
#endif
    auto nextView = std::make_unique<View>();
    auto next = std::chrono::steady_clock::now();
    auto lastAudio = next, nextDeck = next;
    std::shared_ptr<DeckLink> deck;
    unsigned previousOptions = 0;
    std::array<int,261> packet{};
    std::array<std::chrono::steady_clock::time_point,Params> releaseAt{};
    bool wasOffline = false;
    bool shown = false;
    while (!stopping) {
      bool worked = false;
      if (c.thread)
        for (int i = 0; i < Params; i++) {
          int n = pending[i].exchange(-1);
          if (n >= 0)
            c.edit(c.thread, i < 4 ? 22 : 184, i < 4 ? i : i - 4, float(n), 0);
        }
      BlockJob *first = nullptr;
      for (auto &j : jobs)
        if (j.state.load(std::memory_order_acquire) == 1 &&
            (!first || j.index < first->index))
          first = &j;
      if (first) {
        auto began = std::chrono::steady_clock::now();
        auto &j = *first;
        unsigned pos = 0;
        j.midiCount = 0;
        auto drain = [&](int offset) {
          std::array<int, 1024> data;
          int n = c.midi(c.thread, data.data(), int(data.size() - j.midiCount));
          for (int i = 0; i < n; i++)
            j.midi[j.midiCount++] = {offset, data[i]};
        };
        // Mix parameters retain their sample offsets without reevaluating
        // the eight banks per point. MIDI and transport are hard boundaries.
        std::array<int, 3 * std::tuple_size<Events>::value> automation;
        int count = 0;
        auto renderTo = [&](unsigned end) {
          if (end == pos) return;
          auto *dst = &j.sound[Channels * pos];
          int result = count ? c.renderMix(c.thread, end - pos, dst, automation.data(), count)
                             : c.render(end - pos, dst);
          if (result < 0) {
            std::fill_n(dst, (end - pos) * Channels, 0.f);
            ++dropped;
          }
          drain(pos);
          pos = end;
          count = 0;
        };
        for (unsigned i = 0; i < j.events; i++) {
          auto &e = j.changes[i];
          if (e.op == 22 && c.ratio == 1 && unsigned(e.offset) > pos) {
            // A non-mix command at this same offset must observe preceding
            // values. Apply the whole timestamp in order in that case.
            unsigned k = i;
            while (k < j.events && j.changes[k].offset == e.offset &&
                   j.changes[k].op == 22) ++k;
            if (k == j.events || j.changes[k].offset != e.offset) {
              for (; i < k; ++i) {
                auto &m = j.changes[i];
                automation[3 * count] = m.offset - int(pos);
                automation[3 * count + 1] = m.value;
                automation[3 * count + 2] = int(m.x);
                ++count;
              }
              --i;
              continue;
            }
          }
          renderTo(e.offset);
          c.edit(c.thread, e.op, e.value, e.x, e.y);
        }
        renderTo(Block);
        j.state.store(2, std::memory_order_release);
        lastAudio = std::chrono::steady_clock::now();
        auto cost = unsigned(std::chrono::duration_cast<std::chrono::microseconds>(lastAudio - began).count());
        if (cost > peakUs.load(std::memory_order_relaxed)) peakUs.store(cost);
        worked = true;
      }
      if (archive) {
        int result = c.project(c.thread, 7, "");
        if (result <= 0) {
          if (result < 0) {
            std::lock_guard<std::mutex> g(viewMutex);
            status = c.details();
          }
          archive->set_value(result == 0);
          archive.reset();
        }
      }
      std::function<void(Core &)> request;
      if (!archive) {
        std::lock_guard<std::mutex> l(mutex);
        if (!requests.empty()) {
          request = std::move(requests.front());
          requests.pop_front();
        }
      }
      if (request) {
        request(c);
        worked = true;
      }
      auto now = std::chrono::steady_clock::now();
      // DJ44 is an independent surface, never mixed into the track MIDI
      // port. Only this worker enters the native core. No MIDI API call,
      // file operation or controller mutex runs in the audio callback.
      unsigned options = controller.options.load(std::memory_order_relaxed);
      if (c.thread && !archive && (deck || (options & Dj44Port::On)) &&
          now >= nextDeck) {
        nextDeck = now + std::chrono::milliseconds(4);
        auto active = (options & Dj44Port::On) ? controller.current() : nullptr;
        if (active != deck) {
          if (deck)
            c.dj44(c.thread, 0, 0, packet.data());
          deck = active;
          previousOptions = 0;
          next = now;
        }
        if (deck) {
          if (offline) {
            // Ignore physical gestures during an offline bounce.
            for (int i = 0; i < 128 && deck->input.pop() >= 0; ++i) {
            }
            wasOffline = true;
          } else {
            if (!deck->feedbackReady)
              options &= ~Dj44Port::Feedback;
            int count = 0;
            while (count < 128) {
              int event = deck->input.pop();
              if (event < 0)
                break;
              packet[count++] = event;
            }
            int flags = int(options);
            if (deck->invalidate.exchange(false) || wasOffline)
              flags |= Dj44Port::Sync;
            wasOffline = false;
            if (controller.test.exchange(false))
              flags |= Dj44Port::Test;
            int n = c.dj44(c.thread, flags, count, packet.data());
            if (n < 0) {
              std::lock_guard<std::mutex> guard(viewMutex);
              status = c.details();
              deck->invalidate = true;
            } else {
              for (int i = 0; i < n; ++i) {
                if (!deck->output.push(packet[5 + i])) {
                  ++deck->dropped;
                  deck->invalidate = true;
                  break;
                }
              }
              for (int id = 0; id < 4; ++id)
                if (packet[0] & (1 << id)) {
                  values[id] = edited[id] = packet[1 + id];
                  bool begin = releaseAt[id] == decltype(now){};
                  releaseAt[id] = now + std::chrono::milliseconds(220);
                  gestures[id].fetch_or(begin ? 3 : 2,
                                        std::memory_order_release);
                }
              if (packet[0] && !controllerDirty.exchange(true))
                host->request_callback(host);
              if (count)
                host->request_process(host);
              if (previousOptions != options)
                next = now;
              else if (count)
                next = std::min(next, now + std::chrono::milliseconds(16));
              previousOptions = options;
            }
          }
        }
      }
      for (int i = 0; i < Params; ++i) {
        if (releaseAt[i] != decltype(now){} && (!deck || now >= releaseAt[i])) {
          releaseAt[i] = {};
          gestures[i].fetch_or(4, std::memory_order_release);
          if (!controllerDirty.exchange(true))
            host->request_callback(host);
        }
      }
      const bool visible = viewing.load();
      if (c.thread && (now >= next || (visible && (!shown || request)))) {
        shown = visible;
        auto &v = *nextView;
        auto capacity = visible ? v.size() : size_t(Params);
        if (c.view(c.thread, v.data(), capacity) > 0) {
          std::lock_guard<std::mutex> g(viewMutex);
          if (capacity > 8192) {
            // Some hosts keep sending stopped blocks. Only warn if the
            // worker really has received no audio to process for a while.
            v[8247] = now - lastAudio >= std::chrono::milliseconds(500);
            if (std::memcmp(screen.data(), v.data(), sizeof(View)) != 0) {
              screen = v;
              revision.fetch_add(1, std::memory_order_release);
            }
          }
          for (int i = 0; i < Params; i++)
            if (pending[i].load() < 0)
              values[i] = int(v[!visible ? i : i < 4 ? 8100 + i : 132105 + i]);
        }
        // Use the faster cadence only for an open performance view.
        bool moving = capacity > 8192 && (v[8235] || v[3] || v[8227]);
        next = now + std::chrono::milliseconds(moving ? 16 : 33);
      }
      if (!worked) {
        std::unique_lock<std::mutex> l(mutex);
        wake.wait_for(l, std::chrono::milliseconds(1));
      }
    }
  } catch (const std::exception &e) {
    std::lock_guard<std::mutex> g(viewMutex);
    status = e.what();
    stopping = true;
  }
}
bool Instrument::ready() {
  return call([](Core &c) { return c.start(48000); });
}
bool Instrument::activate(double hz, uint32_t maximum) {
  if (!std::isfinite(hz) || hz < 1000 || hz > 2000000)
    return false;
  // The adapter can only change reported latency at activation. Allow at
  // least a whole host callback and keep time headroom at higher rates.
  unsigned frames = std::max(std::min(maximum, 8192u),
      hz <= 48000 ? 512u : hz <= 96000 ? 1024u : 2048u);
  unsigned old = buffered;
  buffered = (frames + Block - 1) / Block;
  if (old != buffered)
    if (auto *h = static_cast<const clap_host_latency_t *>(host->get_extension(host, CLAP_EXT_LATENCY)))
      if (h->changed) h->changed(host);
  clearReport();
  reset();
  resyncTransport = true;
  hostTempo = 0;
  daw = {};
  daw.sampleRate = hz;
  return call([hz](Core &c) { return c.start(hz); });
}
void Instrument::flush(int id, double v) {
  if (id >= 0 && id < Params && std::isfinite(v)) {
    int n = std::clamp(int(std::lround(v)), 0, 100);
    values[id] = n;
    pending[id] = n;
    wake.notify_one();
  }
}
void Instrument::reset() {
  index += jobs.size();
  priming = buffered;
  cursor = eventCount = outgoingCount = outgoingPos = 0;
  // Keep the previous transport edge. A reset often precedes Stop.
  queuedTempo = -1;
  output.fill(0);
  resetting = true;
}
void Instrument::view(View &out) {
  std::lock_guard<std::mutex> g(viewMutex);
  out = screen;
}
std::string Instrument::message() {
  std::lock_guard<std::mutex> g(viewMutex);
  return status;
}
void Instrument::command(int op, int value, float x, float y, int64_t stamp,
                         float pressure) {
  post([=](Core &c) {
    if (!c.thread) return;
    if (stamp >= 0)
      c.gesture(c.thread, op, value, x, y, stamp, pressure);
    else
      c.edit(c.thread, op, value, x, y);
  });
  // A full pen trajectory can contain hundreds of samples per second.
  // Wake processing on contact and mark the finished gesture once.
  if (op == 3) {
    host->request_process(host);
    return;
  }
  if (op == 4 || op == 31) return;
  switch (op) {
  case 42:
  case 49:
  case 50:
  case 51:
  case 52:
  case 54:
  case 55:
  case 81:
  case 84:
  case 88:
  case 93:
  case 94:
  case 120:
  case 121:
  case 151:
  case 152:
  case 153:
  case 154:
  case 159:
  case 163:
  case 160:
    return;
  default:
    changed();
  }
}
void Instrument::gesture(int id, int flags) {
  gestures[id].fetch_or(flags, std::memory_order_release);
  if (auto *ext = static_cast<const clap_host_params_t *>(
          host->get_extension(host, CLAP_EXT_PARAMS)))
    ext->request_flush(host);
}
void Instrument::feedback(const clap_output_events_t *out) {
  if (!out)
    return;
  for (unsigned i = 0; i < Params; i++) {
    int bits = gestures[i].exchange(0);
    if (!bits)
      continue;
    clap_event_param_gesture_t edge{};
    edge.param_id = i;
    edge.header = {sizeof(edge), 0, CLAP_CORE_EVENT_SPACE_ID,
                   CLAP_EVENT_PARAM_GESTURE_BEGIN, 0};
    if (bits & 1)
      out->try_push(out, &edge.header);
    if (bits & 2) {
      clap_event_param_value_t v{};
      v.header = {sizeof(v), 0, CLAP_CORE_EVENT_SPACE_ID,
                  CLAP_EVENT_PARAM_VALUE, 0};
      v.param_id = i;
      v.note_id = v.port_index = v.channel = v.key = -1;
      v.value = edited[i].load();
      out->try_push(out, &v.header);
    }
    if (bits & 4) {
      edge.header.type = CLAP_EVENT_PARAM_GESTURE_END;
      out->try_push(out, &edge.header);
    }
  }
}
void Instrument::uiParam(int id, float n) {
  edited[id] = int(std::lround(n));
  command(id < 4 ? 22 : 184, id < 4 ? id : id - 4, n);
  gesture(id, 2);
}
void Instrument::controllerCallback() {
  if (!controllerDirty.exchange(false)) return;
  if (auto *ext = static_cast<const clap_host_params_t *>(
          host->get_extension(host, CLAP_EXT_PARAMS)))
    ext->request_flush(host);
  changed();
}
void Instrument::changed() {
  if (auto *ext = static_cast<const clap_host_state_t *>(
          host->get_extension(host, CLAP_EXT_STATE)))
    ext->mark_dirty(host);
  host->request_process(host);
}
bool Instrument::named(int op, const std::string &name) {
  bool ok = call(
      [&](Core &c) { return c.project(c.thread, 10 + op, name.c_str()) == 0; });
  if (ok)
    changed();
  return ok;
}
bool Instrument::wav(const fs::path &p, bool shared) {
  bool ok = call([&](Core &c) {
    return c.project(c.thread, shared ? 3 : 2, p.u8string().c_str()) == 0;
  });
  if (ok)
    changed();
  return ok;
}
bool Instrument::exportSnapshot(const fs::path &file, bool hostState) {
  auto done = std::make_shared<std::promise<bool>>();
  auto result = done->get_future();
  post([this, file, hostState, done](Core &c) {
    if (c.thread && c.project(c.thread, hostState ? 6 : 5, file.u8string().c_str()) == 0) {
      archive = done;
      return;
    }
    std::lock_guard<std::mutex> g(viewMutex);
    status = c.details();
    done->set_value(false);
  });
  while (result.wait_for(std::chrono::milliseconds(50)) != std::future_status::ready)
    if (stopping) return false;
  return result.get();
}
bool Instrument::file(bool save, const fs::path &path) {
  if (!save) {
    bool ok = call([&](Core &c) { return c.project(c.thread, 0, path.u8string().c_str()) == 0; });
    if (ok) changed();
    return ok;
  }
  auto temp = path.parent_path() / (dir.filename().string() + ".partial");
  try {
    if (fs::exists(temp)) {
      std::lock_guard<std::mutex> g(viewMutex);
      status = "Temporary export already exists";
      return false;
    }
    if (exportSnapshot(temp, false)) {
#ifdef _WIN32
      if (!MoveFileExW(temp.c_str(), path.c_str(), MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH))
        throw std::runtime_error("Could not replace project file");
#else
      fs::rename(temp, path);
#endif
      return true;
    }
  } catch (const std::exception &e) {
    std::lock_guard<std::mutex> g(viewMutex);
    status = e.what();
  }
  std::error_code error;
  fs::remove(temp, error);
  return false;
}
bool Instrument::state(bool save, std::vector<uint8_t> &bytes) {
  auto path = dir / "host.routproject";
  if (save) {
    if (!exportSnapshot(path, true)) return false;
    std::ifstream in(path, std::ios::binary | std::ios::ate);
    auto n = in.tellg();
    if (n <= 0 || n > 256 * 1024 * 1024) return false;
    bytes.resize(size_t(n));
    return bool(in.seekg(0).read(reinterpret_cast<char *>(bytes.data()), n));
  }
  return call([&](Core &c) {
    std::ofstream out(path, std::ios::binary | std::ios::trunc);
    out.write(reinterpret_cast<const char *>(bytes.data()), bytes.size());
    out.close();
    if (!out || c.project(c.thread, 8, path.u8string().c_str()) != 0)
      return false;
    std::array<float, Params> v{};
    if (c.view(c.thread, v.data(), v.size()) < 0)
      return false;
    for (int i = 0; i < Params; i++)
      values[i] = int(v[i]);
    return true;
  });
}
void Instrument::addEvent(int op, int value, float x, float y) {
  if (eventCount < changes.size())
    changes[eventCount++] = {int(cursor), op, value, x, y};
  else ++overflow;
}
void Instrument::getBlock() {
  output.fill(0);
  outgoingCount = outgoingPos = 0;
  if (priming) { --priming; return; }
  auto expected = index - buffered;
  auto &j = jobs[expected % jobs.size()];
  if (offline)
    while (j.state.load(std::memory_order_acquire) == 1 && !stopping)
      std::this_thread::yield();
  if (j.state.load(std::memory_order_acquire) == 2 && j.index == expected) {
    output = j.sound;
    outgoingCount = j.midiCount;
    std::copy_n(j.midi.begin(), outgoingCount, outgoing.begin());
    j.state.store(0, std::memory_order_release);
  } else ++late;
}
void Instrument::submit() {
  auto &j = jobs[index % jobs.size()];
  if (j.state.load(std::memory_order_acquire) != 1) {
    j.index = index;
    j.events = eventCount;
    std::copy_n(changes.begin(), eventCount, j.changes.begin());
    j.state.store(1, std::memory_order_release);
    wake.notify_one();
  } else {
    ++dropped;
    queuedTempo = -1; // Retry a tempo change lost with a late block.
  }
  eventCount = 0;
  cursor = 0;
  ++index;
}
clap_process_status Instrument::process(const clap_process_t &b) {
  if (stopping || !b.audio_outputs_count || !b.audio_outputs ||
      b.audio_outputs[0].channel_count < 2)
    return CLAP_PROCESS_ERROR;
  // VST3 may omit or deactivate any auxiliary pair. Never reassign its
  // channel indices to another bank. CLAP may use f32 or f64 per port.
  float *out32[Channels]{};
  double *out64[Channels]{};
  auto buses = std::min(b.audio_outputs_count, Buses);
  for (unsigned bus = 0; bus < buses; ++bus) {
    auto &dest = b.audio_outputs[bus];
    dest.constant_mask = 0;
    for (unsigned c = 0; c < std::min(2u, dest.channel_count); c++) {
      if (dest.data32)
        out32[2 * bus + c] = dest.data32[c];
      else if (dest.data64)
        out64[2 * bus + c] = dest.data64[c];
    }
  }
  // Host transport and tempo source are independent. Cache valid tempo
  // even on stopped blocks so switching to DAW BPM works immediately.
  double rampStart = 0, rampStep = 0;
  unsigned rampOffset = 0;
  auto observeTempo = [&](double bpm) {
    if (std::isfinite(bpm) && bpm > 0)
      hostTempo = int(std::lround(std::clamp(bpm, 30., 300.) * 1000.));
  };
  auto transport = [&](const clap_event_transport_t &t, unsigned offset) {
    if ((t.flags & CLAP_TRANSPORT_HAS_TEMPO) && std::isfinite(t.tempo) &&
        t.tempo > 0) {
      observeTempo(t.tempo);
      rampStart = t.tempo;
      rampStep = std::isfinite(t.tempo_inc) ? t.tempo_inc : 0;
      rampOffset = offset;
    }
    bool ready = daw.ready();
    daw.observe(t);
    if (ready != daw.ready() || resyncTransport) addEvent(182, daw.ready());
    int p = bool(t.flags & CLAP_TRANSPORT_IS_PLAYING);
    // A reactivated core may have been reconstructed at a new rate.
    // Initial stopped callbacks must leave the local Run override alone.
    if (p != hostPlaying || (resyncTransport && p)) {
      if (hostPlaying != -1 || p)
        addEvent(12, p);
      hostPlaying = p;
    }
    resyncTransport = false;
  };
  if (resetting) {
    addEvent(14, 0);
    resetting = false;
  }
  feedback(b.out_events);
  if (b.transport)
    transport(*b.transport, 0);
  uint32_t event = 0, count = b.in_events ? b.in_events->size(b.in_events) : 0;
  for (unsigned i = 0; i < b.frames_count; i++) {
    if (cursor == 0)
      getBlock();
    while (event < count) {
      auto *h = b.in_events->get(b.in_events, event);
      if (!h || h->time > i)
        break;
      ++event;
      if (h->space_id != CLAP_CORE_EVENT_SPACE_ID)
        continue;
      if (h->type == CLAP_EVENT_PARAM_VALUE) {
        auto &a = *reinterpret_cast<const clap_event_param_value_t *>(h);
        if (a.param_id < Params && std::isfinite(a.value)) {
          int n = std::clamp(int(std::lround(a.value)), 0, 100);
          values[a.param_id] = n;
          if (a.param_id < 4) addEvent(22, a.param_id, float(n));
          else addEvent(184, a.param_id - 4, float(n));
        }
      }
      if (h->type == CLAP_EVENT_TRANSPORT)
        transport(*reinterpret_cast<const clap_event_transport_t *>(h), i);
      if (h->type == CLAP_EVENT_NOTE_ON) {
        auto &n = *reinterpret_cast<const clap_event_note_t *>(h);
        addEvent(15, n.key, float(n.velocity));
      }
      if (h->type == CLAP_EVENT_NOTE_OFF || h->type == CLAP_EVENT_NOTE_CHOKE) {
        auto &n = *reinterpret_cast<const clap_event_note_t *>(h);
        addEvent(16, n.key);
      }
      if (h->type == CLAP_EVENT_MIDI) {
        auto &m = *reinterpret_cast<const clap_event_midi_t *>(h);
        if (h->size < sizeof(m) || m.port_index) continue;
        if (m.data[0] == 0xc0 && m.data[1] < 128)
          addEvent(181, m.data[1]);
        else if ((m.data[0] & 240) == 144 && m.data[2])
          addEvent(15, m.data[1], m.data[2] / 127.f);
        else if ((m.data[0] & 240) == 128 || (m.data[0] & 240) == 144)
          addEvent(16, m.data[1]);
        else if ((m.data[0] & 240) == 176 &&
                 (m.data[1] == 123 || m.data[1] == 120))
          addEvent(16, -1);
        else if ((m.data[0] & 240) == 176 && m.data[1] < 128 && m.data[2] < 128)
          addEvent(150, ((m.data[0] & 15) << 7) | m.data[1], m.data[2]);
      }
    }
    // Apply ramps at worker block boundaries and explicit changes at
    // their sample offsets. Retry next block if the event queue was full.
    if (cursor == 0 && rampStep != 0)
      observeTempo(rampStart + (i - rampOffset) * rampStep);
    if (hostTempo != queuedTempo && eventCount < changes.size()) {
      addEvent(13, hostTempo);
      queuedTempo = hostTempo;
    }
    if (int boundary = daw.tick()) addEvent(183, boundary);
    while (outgoingPos < outgoingCount &&
           outgoing[outgoingPos].offset <= int(cursor)) {
      int data = outgoing[outgoingPos++].data;
      clap_event_midi_t ev{};
      ev.header = {sizeof(ev), i, CLAP_CORE_EVENT_SPACE_ID, CLAP_EVENT_MIDI, 0};
      for (int k = 0; k < 3; k++)
        ev.data[k] = (data >> (8 * k)) & 255;
      if (b.out_events)
        b.out_events->try_push(b.out_events, &ev.header);
    }
    for (unsigned ch = 0; ch < 2 * buses; ch++) {
      float v = output[Channels * cursor + ch];
      if (out32[ch])
        out32[ch][i] = v;
      else if (out64[ch])
        out64[ch][i] = v;
    }
    if (++cursor == Block)
      submit();
  }
  return CLAP_PROCESS_CONTINUE;
}
} // namespace desktop
