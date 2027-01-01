// Pass the CLAP executable and test-daw-state.zip from core_smoke.
#include <algorithm>
#include <array>
#include <cassert>
#include <clap/clap.h>
#include <cmath>
#include <cstdio>
#include <cstring>
#ifdef _WIN32
#include "touch_input.h"
#include <windows.h>
#else
#include <dlfcn.h>
#endif
#include <fstream>
#include <iterator>
#include <vector>
struct Stream {
  std::vector<unsigned char> bytes;
  size_t at = 0;
  clap_ostream_t out{
      this, [](const clap_ostream_t *s, const void *d, uint64_t n) -> int64_t {
        auto &b = static_cast<Stream *>(s->ctx)->bytes;
        auto p = static_cast<const unsigned char *>(d);
        b.insert(b.end(), p, p + n);
        return n;
      }};
  clap_istream_t in{
      this, [](const clap_istream_t *s, void *d, uint64_t n) -> int64_t {
        auto &v = *static_cast<Stream *>(s->ctx);
        n = std::min<uint64_t>(n, v.bytes.size() - v.at);
        std::memcpy(d, v.bytes.data() + v.at, n);
        v.at += n;
        return n;
      }};
};
int main(int argc, char **argv) {
  assert(argc == 3);
#ifdef _WIN32
  checkTouchInput();
  auto lib = LoadLibraryA(argv[1]);
  assert(lib);
  auto entry = reinterpret_cast<const clap_plugin_entry_t *>(GetProcAddress(lib, "clap_entry"));
#else
  auto lib = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
  assert(lib);
  auto entry =
      static_cast<const clap_plugin_entry_t *>(dlsym(lib, "clap_entry"));
#endif
  assert(entry && entry->init(argv[1]));
  auto factory = static_cast<const clap_plugin_factory_t *>(
      entry->get_factory(CLAP_PLUGIN_FACTORY_ID));
  clap_host_t host{
      CLAP_VERSION,
      nullptr,
      "ROUT test",
      "s3g",
      "",
      "1",
      [](const clap_host_t *, const char *) -> const void * { return nullptr; },
      [](const clap_host_t *) {},
      [](const clap_host_t *) {},
      [](const clap_host_t *) {}};
  auto make = [&] {
    auto p = factory->create_plugin(factory, &host, "com.s3g.rout.instrument");
    assert(p && p->init(p));
    return p;
  };
  const auto *a = make();
  auto state = static_cast<const clap_plugin_state_t *>(
      a->get_extension(a, CLAP_EXT_STATE));
  auto render = static_cast<const clap_plugin_render_t *>(
      a->get_extension(a, CLAP_EXT_RENDER));
  auto latency = static_cast<const clap_plugin_latency_t *>(
      a->get_extension(a, CLAP_EXT_LATENCY));
  Stream file;
  std::ifstream is(argv[2], std::ios::binary);
  file.bytes.assign(std::istreambuf_iterator<char>(is), {});
  assert(!file.bytes.empty() && state->load(a, &file.in));
#ifdef _WIN32
  auto gui = static_cast<const clap_plugin_gui_t *>(a->get_extension(a, CLAP_EXT_GUI));
  auto window = CreateWindowExW(0, L"STATIC", L"ROUT CLAP", WS_POPUP, 0, 0, 1317, 450,
                                nullptr, nullptr, GetModuleHandleW(nullptr), nullptr);
  assert(window && gui && gui->is_api_supported(a, CLAP_WINDOW_API_WIN32, false));
  clap_window_t parent{};
  parent.api = CLAP_WINDOW_API_WIN32;
  parent.win32 = window;
  for (unsigned height : {450u, 383u}) {
    assert(gui->create(a, parent.api, false));
    assert(gui->set_parent(a, &parent) && gui->show(a));
    uint32_t w = 2000, h = height;
    assert(gui->adjust_size(a, &w, &h) && gui->set_size(a, w, h));
    HWND child = GetWindow(window, GW_CHILD);
    assert(child);
    SendMessageW(child, WM_CANCELMODE, 0, 0);
    assert(gui->hide(a));
    gui->destroy(a);
  }
  DestroyWindow(window);
  puts("Win32 CLAP editor, reopen, resize and contact tracking passed.");
#endif
  assert(render->set(a, CLAP_RENDER_OFFLINE));
  std::array<float, 128> left{}, right{};
  float *channels[] = {left.data(), right.data()};
  clap_audio_buffer_t output{};
  output.channel_count = 2;
  output.data32 = channels;
  clap_process_t block{};
  block.frames_count = 128;
  block.audio_outputs = &output;
  block.audio_outputs_count = 1;
  clap_event_transport_t transport{};
  transport.header = {sizeof(transport), 0, CLAP_CORE_EVENT_SPACE_ID,
                      CLAP_EVENT_TRANSPORT, 0};
  block.transport = &transport;
  auto play = [&](bool playing) {
    transport.flags = playing ? CLAP_TRANSPORT_IS_PLAYING : 0;
    double energy = 0.;
    for (int i = 0; i < 1100; i++) {
      assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
      // Ignore priming and any release tail from a previous run.
      if (i > 600)
        for (unsigned j = 0; j < 128; j++)
          energy += fabs(left[j]) + fabs(right[j]);
    }
    printf("Host %s, energy %.6f\n", playing ? "Play" : "Stop", energy);
    fflush(stdout);
    assert(playing ? energy > .001 : energy < .00001);
  };
  struct Test {
    unsigned rate, maximum, latency;
  };
  for (Test test : {Test{48000, 128, 512}, Test{44100, 1000, 1024},
                    Test{96000, 256, 1024}, Test{192000, 128, 2048}}) {
    assert(a->activate(a, test.rate, 1, test.maximum));
    assert(latency->get(a) == test.latency && a->start_processing(a));
    play(false);
    play(true);
    // Hosts can call reset before sending the first stopped callback.
    a->reset(a);
    play(false);
    play(true);
    a->stop_processing(a);
    a->deactivate(a);
  }
  a->destroy(a);
  entry->deinit();
#ifdef _WIN32
  FreeLibrary(lib);
#else
  dlclose(lib);
#endif
}
