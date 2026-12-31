#include "dj44.h"
#include <algorithm>
#include <cctype>
#ifdef __APPLE__
#include <CoreMIDI/CoreMIDI.h>
#include <fcntl.h>
#include <sys/file.h>
#include <unistd.h>
#else
#include <windows.h>

// WinMM uses the Win32 types declared above.
#include <mmsystem.h>
#endif

namespace desktop {
namespace {
using namespace std::chrono;
bool matches(std::string name) {
  name.erase(std::remove_if(name.begin(), name.end(),
                            [](unsigned char c) { return !std::isalnum(c); }),
             name.end());
  for (auto &c : name)
    c = char(std::tolower((unsigned char)c));
  return name.find("dj44") != std::string::npos;
}

// A process-local static lock would permit a CLAP and a VST3 to both drive
// the same displays. The OS releases this claim on process exit too.
struct Claim {
#ifdef __APPLE__
  int fd = -1;
  bool acquire() {
    auto file = "/tmp/s3g-rout-dj44-" + std::to_string(getuid()) + ".lock";
    fd = open(file.c_str(), O_CREAT | O_RDWR | O_NOFOLLOW | O_CLOEXEC, 0600);
    return fd >= 0 && flock(fd, LOCK_EX | LOCK_NB) == 0;
  }
  ~Claim() {
    if (fd >= 0)
      close(fd);
  }
#else
  HANDLE h = nullptr;
  bool acquire() {
    h = CreateMutexW(nullptr, FALSE, L"Local\\s3g-ROUT-DJ44");
    if (!h)
      return false;
    auto r = WaitForSingleObject(h, 0);
    if (r == WAIT_OBJECT_0 || r == WAIT_ABANDONED)
      return true;
    CloseHandle(h);
    h = nullptr;
    return false;
  }
  ~Claim() {
    if (h) {
      ReleaseMutex(h);
      CloseHandle(h);
    }
  }
#endif
};

#ifdef __APPLE__
std::string property(MIDIObjectRef obj, CFStringRef prop) {
  CFStringRef value = nullptr;
  if (!obj || MIDIObjectGetStringProperty(obj, prop, &value) != noErr || !value)
    return {};
  char text[512]{};
  bool ok = CFStringGetCString(value, text, sizeof text, kCFStringEncodingUTF8);
  CFRelease(value);
  return ok ? std::string(text) : std::string();
}
bool available(MIDIEndpointRef port) {
  SInt32 offline = 0;
  return port && (MIDIObjectGetIntegerProperty(port, kMIDIPropertyOffline,
                                               &offline) != noErr ||
                  !offline);
}
struct Driver {
  MIDIClientRef client = 0;
  MIDIEndpointRef source = 0, destination = 0;
  MIDIPortRef in = 0, out = 0;
  std::string name;
  bool multiple = false;
  Driver() {
    MIDIClientCreate(CFSTR("s3g ROUT DJ44"), nullptr, nullptr, &client);
  }
  ~Driver() {
    closeInput();
    if (client)
      MIDIClientDispose(client);
  }
  void closeOutput() {
    if (out)
      MIDIPortDispose(out);
    out = 0;
    destination = 0;
  }
  void closeInput() {
    closeOutput();
    if (in && source)
      MIDIPortDisconnectSource(in, source);
    if (in)
      MIDIPortDispose(in);
    in = 0;
    source = 0;
  }
  MIDIEndpointRef find(bool output) {
    MIDIEndpointRef found = 0;
    MIDIEntityRef owner = 0;
    if (output && source)
      MIDIEndpointGetEntity(source, &owner);
    if (!output)
      multiple = false;
    ItemCount count =
        output ? MIDIGetNumberOfDestinations() : MIDIGetNumberOfSources();
    for (ItemCount i = 0; i < count; ++i) {
      auto port = output ? MIDIGetDestination(i) : MIDIGetSource(i);
      if (!available(port))
        continue;
      MIDIEntityRef entity = 0;
      MIDIEndpointGetEntity(port, &entity);
      auto title = property(port, kMIDIPropertyDisplayName);
      if (title.empty())
        title = property(port, kMIDIPropertyName);
      if (output && owner) {
        if (owner != entity)
          continue;
      } else if (!matches(title) &&
                 !matches(property(port, kMIDIPropertyModel)) &&
                 !matches(property(entity, kMIDIPropertyName)))
        continue;
      if (found) {
        if (!output)
          multiple = true;
        return 0;
      }
      found = port;
      if (!output)
        name = title;
    }
    return found;
  }
  bool openInput(MIDIEndpointRef id, std::shared_ptr<DeckLink> dest) {
    if (!client)
      return false;
    if (MIDIInputPortCreateWithBlock(client, CFSTR("DJ44 controls"), &in,
                                     ^(const MIDIPacketList *list, void *) {
                                       auto *p = &list->packet[0];
                                       for (UInt32 i = 0; i < list->numPackets;
                                            ++i) {
                                         dest->parse(p->data, p->length);
                                         p = MIDIPacketNext(p);
                                       }
                                     }) != noErr)
      return false;
    if (MIDIPortConnectSource(in, id, nullptr) != noErr) {
      closeInput();
      return false;
    }
    source = id;
    return true;
  }
  bool openOutput(MIDIEndpointRef id) {
    if (!client ||
        MIDIOutputPortCreate(client, CFSTR("DJ44 indicators"), &out) != noErr)
      return false;
    destination = id;
    return true;
  }
  bool send(int event) {
    MIDIPacketList list{};
    Byte bytes[] = {Byte(0xb0 | (event >> 14)), Byte((event >> 7) & 127),
                    Byte(event & 127)};
    return MIDIPacketListAdd(&list, sizeof list, MIDIPacketListInit(&list), 0,
                             3, bytes) &&
           MIDISend(out, destination, &list) == noErr;
  }
};
#else
struct Driver {
  HMIDIIN in = nullptr;
  HMIDIOUT out = nullptr;
  unsigned source = 0, destination = 0;
  std::string name;
  bool multiple = false;
  std::shared_ptr<DeckLink> receiver;
  ~Driver() { closeInput(); }
  static void CALLBACK receive(HMIDIIN, UINT message, DWORD_PTR ref,
                               DWORD_PTR data, DWORD_PTR) {
    if ((message == MIM_DATA || message == MIM_MOREDATA) &&
        (data & 0xf0) == 0xb0)
      reinterpret_cast<DeckLink *>(ref)->cc(
          int(data & 15), int((data >> 8) & 127), int((data >> 16) & 127));
  }
  unsigned find(bool output) {
    unsigned found = 0;
    if (!output)
      multiple = false;
    unsigned count = output ? midiOutGetNumDevs() : midiInGetNumDevs();
    for (unsigned i = 0; i < count; i++) {
      MIDIINCAPSA a{};
      MIDIOUTCAPSA b{};
      if (output ? midiOutGetDevCapsA(i, &b, sizeof b)
                 : midiInGetDevCapsA(i, &a, sizeof a))
        continue;
      std::string title = output ? b.szPname : a.szPname;
      if (!matches(title))
        continue;
      if (found) {
        if (!output)
          multiple = true;
        return 0;
      }
      found = i + 1;
      if (!output)
        name = title;
    }
    return found;
  }
  void closeOutput() {
    if (out)
      midiOutClose(out);
    out = nullptr;
    destination = 0;
  }
  void closeInput() {
    closeOutput();
    if (in) {
      midiInStop(in);
      midiInReset(in);
      midiInClose(in);
    }
    in = nullptr;
    source = 0;
    receiver.reset();
  }
  bool openInput(unsigned id, std::shared_ptr<DeckLink> dest) {
    receiver = dest;
    if (midiInOpen(&in, id - 1, (DWORD_PTR)receive, (DWORD_PTR)dest.get(),
                   CALLBACK_FUNCTION) ||
        midiInStart(in)) {
      closeInput();
      return false;
    }
    source = id;
    return true;
  }
  bool openOutput(unsigned id) {
    if (midiOutOpen(&out, id - 1, 0, 0, CALLBACK_NULL))
      return false;
    destination = id;
    return true;
  }
  bool send(int event) {
    DWORD msg = (0xb0 | (event >> 14)) | (((event >> 7) & 127) << 8) |
                ((event & 127) << 16);
    return midiOutShortMsg(out, msg) == MMSYSERR_NOERROR;
  }
};
#endif
} // namespace

void Dj44Port::toggle(unsigned bit) {
  if (bit == On && !io.joinable()) {
    try {
      io = std::thread([this] { run(); });
    } catch (...) {
      report("Cannot start MIDI service");
      return;
    }
  }
  options.fetch_xor(bit);
  wake.notify_one();
}
Dj44Port::~Dj44Port() {
  done = true;
  wake.notify_one();
  if (io.joinable())
    io.join();
}
std::string Dj44Port::status() {
  std::lock_guard<std::mutex> guard(lock);
  return message;
}
void Dj44Port::report(std::string text) {
  std::lock_guard<std::mutex> guard(lock);
  message = std::move(text);
}
void Dj44Port::run() {
  using namespace std::chrono;
  while (!done) {
    if (!(options & On)) {
      std::unique_lock<std::mutex> guard(lock);
      wake.wait_for(guard, milliseconds(100),
                    [&] { return done || (options & On); });
      continue;
    }
    Claim claim;
    if (!claim.acquire()) {
      report("DJ44 busy · release it in the other ROUT instance");
      options.fetch_and(~On);
      continue;
    }
    Driver port;
    std::shared_ptr<DeckLink> device;
    auto scan = steady_clock::time_point{};
    while (!done && (options & On)) {
      auto now = steady_clock::now();
      bool feedback = (options & Feedback) != 0;
      if (now >= scan || (!feedback && port.destination)) {
        scan = now + milliseconds(500);
        auto input = port.find(false);
        if (port.source != input) {
          std::atomic_store(&link, std::shared_ptr<DeckLink>());
          port.closeInput();
          device.reset();
          if (input) {
            auto next = std::make_shared<DeckLink>();
            if (port.openInput(input, next)) {
              device = next;
              std::atomic_store(&link, next);
            }
          }
        }
        if (!device)
          report(port.multiple
                     ? "Multiple DJ44 inputs · connect one controller"
                     : input ? "DJ44 input unavailable · check DAW port use"
                             : "Waiting for DJ44");
        else {
          auto output = feedback ? port.find(true) : 0;
          if (output != port.destination) {
            device->feedbackReady = false;
            port.closeOutput();
            if (output && port.openOutput(output)) {
              device->invalidate = true;
              device->feedbackReady = true;
            }
          }
          report((!feedback || port.destination ? "Connected · "
                                                : "Input only · ") +
                 port.name);
        }
      }
      if (device) {
        for (int i = 0; i < 128; i++) {
          int event = device->output.pop();
          if (event < 0)
            break;
          if (!feedback || !port.destination)
            continue;
          if (port.send(event))
            ++device->sent;
          else {
            device->feedbackReady = false;
            port.closeOutput();
            report("Display port unavailable · retrying");
            break;
          }
        }
      }
      std::unique_lock<std::mutex> guard(lock);
      wake.wait_for(guard, device ? milliseconds(3) : milliseconds(100));
    }
    std::atomic_store(&link, std::shared_ptr<DeckLink>());
    port.closeInput();
    test = false;
    report("OFF");
  }
}
} // namespace desktop
