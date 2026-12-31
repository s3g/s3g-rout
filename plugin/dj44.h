#pragma once
#include <array>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

namespace desktop {
// Bounded queues. Device callbacks only parse and enqueue short CCs. The
// render worker owns the mapping, a separate service owns the OS ports.
struct DeckLink {
  struct Queue {
    std::array<int, 1024> entries{};
    std::atomic<unsigned> read{0}, write{0};
    bool push(int event) {
      auto p = write.load(std::memory_order_relaxed);
      if (p - read.load(std::memory_order_acquire) >= entries.size())
        return false;
      entries[p % entries.size()] = event;
      write.store(p + 1, std::memory_order_release);
      return true;
    }
    int pop() {
      auto p = read.load(std::memory_order_relaxed);
      if (write.load(std::memory_order_acquire) == p)
        return -1;
      auto event = entries[p % entries.size()];
      read.store(p + 1, std::memory_order_release);
      return event;
    }
  } input, output;
  std::atomic<unsigned> received{0}, sent{0}, dropped{0};
  std::atomic<bool> feedbackReady{false}, invalidate{false};
  unsigned char status = 0;
  int key = -1;
  void cc(int channel, int number, int value) {
    if (!input.push((channel << 14) | (number << 7) | value))
      ++dropped;
    ++received;
  }
  // Running status survives packet boundaries and real-time bytes.
  void parse(const unsigned char *bytes, size_t count) {
    for (size_t i = 0; i < count; ++i) {
      auto b = bytes[i];
      if (b >= 0xf8)
        continue;
      if (b & 128) {
        status = b;
        key = -1;
        continue;
      }
      if ((status & 0xf0) != 0xb0)
        continue;
      if (key < 0)
        key = b;
      else {
        cc(status & 15, key, b);
        key = -1;
      }
    }
  }
};

class Dj44Port {
public:
  enum Bit {
    On = 1,
    Follow = 2,
    Feedback = 4,
    DirectPath = 8,
    DirectBank = 16,
    Test = 32,
    Sync = 64
  };
  std::atomic<unsigned> options{Feedback};
  std::atomic<bool> test{false};
  void toggle(unsigned bit);
  ~Dj44Port();
  std::string status();
  std::shared_ptr<DeckLink> current() const { return std::atomic_load(&link); }

private:
  std::shared_ptr<DeckLink> link;
  std::string message = "OFF";
  std::thread io;
  std::mutex lock;
  std::condition_variable wake;
  std::atomic<bool> done{false};
  void report(std::string text);
  void run();
};
} // namespace desktop
