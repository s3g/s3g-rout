#pragma once
#include "dj44.h"
#include "daw_clock.h"
#include <algorithm>
#include <array>
#include <atomic>
#include <clap/clap.h>
#include <cmath>
#include <condition_variable>
#include <deque>
#include <filesystem>
#include <functional>
#include <future>
#include <mutex>
#include <thread>
#include <vector>
namespace desktop {
extern const clap_plugin_gui_t gui;
class Instrument;
void closeEditor(Instrument &);
struct Core;
class Instrument {
public:
  explicit Instrument(const clap_host_t *);
  ~Instrument();
  const clap_host_t *host;
  clap_plugin_t plugin{};
  void *editor = nullptr;
  static constexpr unsigned Buses = 12, Channels = 2 * Buses;
  static constexpr unsigned Block = 128;
  unsigned latency() const { return buffered * Block; }
  std::atomic<unsigned> late{0}, dropped{0}, overflow{0}, peakUs{0}, revision{0};
  void clearReport() { late = 0; dropped = 0; overflow = 0; peakUs = 0; }
  using View = std::array<float, 132128>;
  Dj44Port controller;
  std::atomic<bool> controllerDirty{false};
  void controllerCallback();
  void view(View &out);
  std::atomic<bool> viewing{false};
  std::array<int, 8> panelState{{5, 0, 0, 0, 0, 0, 0, 0}};
  bool ready();
  void changed();
  void gesture(int, int);
  void feedback(const clap_output_events_t *);
  void uiParam(int, float);
  static constexpr int Params = 12;
  std::array<std::atomic<int>, Params> gestures{{0, 0, 0, 0}},
      edited{{100, 100, 100, 50}};
  std::array<std::atomic<int>, Params> values{{100, 100, 100, 50}},
      pending{{-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1}};
  void flush(int id, double v);
  bool activate(double rate, uint32_t maximum);
  void reset();
  bool file(bool save, const std::filesystem::path &);
  bool named(int, const std::string &);
  bool wav(const std::filesystem::path &, bool shared = false);
  bool state(bool save, std::vector<uint8_t> &);
  void command(int op, int value = 0, float x = 0, float y = 0,
               int64_t stamp = -1, float pressure = -1);
  std::string message();
  clap_process_status process(const clap_process_t &);
  std::atomic<bool> offline{false};

private:
  struct Event {
    int offset, op, value;
    float x, y;
  };
  struct Midi {
    int offset, data;
  };
  // Reserve the original 128 input events even at one tempo change per sample.
  using Events = std::array<Event, 128 + Block>;
  struct BlockJob {
    std::atomic<int> state{0};
    uint64_t index = 0;
    unsigned events = 0, midiCount = 0;
    std::array<Midi, 1024> midi{};
    Events changes{};
    std::array<float, Block * Channels> sound{};
  };
  unsigned buffered = 4, priming = 4;
  std::array<BlockJob, 96> jobs{};
  Events changes{};
  std::array<float, Block * Channels> output{};
  std::array<Midi, 1024> outgoing{};
  unsigned outgoingCount = 0, outgoingPos = 0;
  uint64_t index = 0;
  unsigned cursor = 0, eventCount = 0;
  DawClock daw;
  int hostPlaying = -1;
  bool resyncTransport = true;
  int hostTempo = 0, queuedTempo = -1; // thousandths of a beat per minute
  bool resetting = false;
  std::thread worker;
  std::atomic<bool> stopping{false};
  std::mutex mutex, viewMutex;
  std::condition_variable wake;
  std::deque<std::function<void(Core &)>> requests;
  std::filesystem::path dir;
  View screen{};
  std::string status;
  // Only the worker accesses archive. The caller waits for the ZIP, audio
  // continues, and scene-library edits remain queued until the writer exits.
  std::shared_ptr<std::promise<bool>> archive;
  bool exportSnapshot(const std::filesystem::path &, bool);
  void run();
  bool call(std::function<bool(Core &)>);
  void post(std::function<void(Core &)>);
  void addEvent(int, int, float = 0, float = 0);
  void getBlock();
  void submit();
};
} // namespace desktop
