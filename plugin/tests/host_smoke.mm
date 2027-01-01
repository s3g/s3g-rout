#ifdef ROUT_DJ44_TEST
#include "dj44_virtual.h"
#endif
#include "editor_checks.h"
#import <Cocoa/Cocoa.h>
#include <algorithm>
#include <array>
#include <cassert>
#include <chrono>
#include <clap/clap.h>
#include "touch_input.h"
#include <cmath>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <fstream>
#include <iterator>
#include <thread>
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
  checkTouchInput();
  void *lib = nullptr;
  @autoreleasepool {
    assert(argc == 2 || argc == 3);
    const bool realtime = argc == 3 && std::strcmp(argv[2], "live") == 0;
    [NSApplication sharedApplication];
    lib = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    assert(lib);
    auto entry =
        static_cast<const clap_plugin_entry_t *>(dlsym(lib, "clap_entry"));
    assert(entry && entry->init(argv[1]));
    auto factory = static_cast<const clap_plugin_factory_t *>(
        entry->get_factory(CLAP_PLUGIN_FACTORY_ID));
    clap_host_t host{CLAP_VERSION,
                     nullptr,
                     "ROUT test",
                     "s3g",
                     "",
                     "1",
                     [](const clap_host_t *, const char *) -> const void * {
                       return nullptr;
                     },
                     [](const clap_host_t *) {},
                     [](const clap_host_t *) {},
                     [](const clap_host_t *) {}};
    auto make = [&] {
      auto p =
          factory->create_plugin(factory, &host, "com.s3g.rout.instrument");
      assert(p && p->init(p));
      return p;
    };
    const auto *a = make();
    const auto *b = make();
    auto gui = static_cast<const clap_plugin_gui_t *>(
        a->get_extension(a, CLAP_EXT_GUI));
    assert(gui->create(a, CLAP_WINDOW_API_COCOA, false));
    NSWindow *win =
        [[NSWindow alloc] initWithContentRect:NSMakeRect(0, 0, 1317, 450)
                                    styleMask:NSWindowStyleMaskTitled
                                      backing:NSBackingStoreBuffered
                                        defer:NO];
    clap_window_t parent{};
    parent.api = CLAP_WINDOW_API_COCOA;
    parent.cocoa = (__bridge void *)win.contentView;
    assert(gui->set_parent(a, &parent) && gui->show(a));
    clap_gui_resize_hints_t hints{};
    assert(gui->get_resize_hints(a, &hints) && hints.preserve_aspect_ratio &&
           hints.aspect_ratio_width == 79 && hints.aspect_ratio_height == 27);
    uint32_t originalW = 0, originalH = 0;
    assert(gui->get_size(a, &originalW, &originalH));
    assert(originalW == 1317 && originalH == 450);
    for (uint32_t rows : {315u, 383u, 450u, 540u, 720u, 1080u, 1350u}) {
      uint32_t tw = 5000, th = rows;
      assert(gui->adjust_size(a, &tw, &th));
      assert(tw == std::lround(rows * 79. / 27.) && th == rows);
      const auto fitted = tw;
      assert(gui->adjust_size(a, &tw, &th) && tw == fitted && th == rows);
      assert(gui->set_size(a, tw, th));
      uint32_t actualW = 0, actualH = 0;
      assert(gui->get_size(a, &actualW, &actualH));
      assert(actualW == fitted && actualH == rows);
    }
    assert(gui->set_size(a, originalW, originalH));
    [win.contentView displayIfNeeded];
    assert(win.contentView.subviews.count > 0);
    auto params = static_cast<const clap_plugin_params_t *>(
        a->get_extension(a, CLAP_EXT_PARAMS));
    auto state = static_cast<const clap_plugin_state_t *>(
        a->get_extension(a, CLAP_EXT_STATE));
    auto render = static_cast<const clap_plugin_render_t *>(
        a->get_extension(a, CLAP_EXT_RENDER));
    assert(
        render->set(a, realtime ? CLAP_RENDER_REALTIME : CLAP_RENDER_OFFLINE) &&
        a->activate(a, 48000, 1, 256) && a->start_processing(a));
#ifdef ROUT_DJ44_TEST
    assert(realtime);
    testDeck(win.contentView);
    double cross=0;
    assert(params->get_value(a,3,&cross) && cross==100);
    a->stop_processing(a);
    a->deactivate(a);
    gui->hide(a);
    gui->destroy(a);
    b->destroy(b);
    a->destroy(a);
    entry->deinit();
#else
    clap_event_note_t note{};
    note.header = {sizeof(note), 110, CLAP_CORE_EVENT_SPACE_ID,
                   CLAP_EVENT_NOTE_ON, 0};
    note.key = 36;
    note.velocity = .8;
    clap_event_param_value_t level{};
    level.header = {sizeof(level), 0, CLAP_CORE_EVENT_SPACE_ID,
                    CLAP_EVENT_PARAM_VALUE, 0};
    level.param_id = 0;
    level.value = 64;
    struct Events {
      const clap_event_header_t *data[2];
      unsigned n;
    };
    Events ev{{&level.header, &note.header}, 2};
    clap_input_events_t inputs{
        &ev,
        [](const clap_input_events_t *e) {
          return static_cast<Events *>(e->ctx)->n;
        },
        [](const clap_input_events_t *e, uint32_t index) {
          return static_cast<Events *>(e->ctx)->data[index];
        }};
    std::array<float, 256> left{}, right{};
    float *channels[] = {left.data(), right.data()};
    clap_audio_buffer_t output{};
    output.channel_count = 2;
    output.data32 = channels;
    clap_process_t block{};
    block.in_events = &inputs;
    block.frames_count = 256;
    block.audio_outputs = &output;
    block.audio_outputs_count = 1;
    double energy = 0;
    int first = -1;
    for (int i = 0; i < 120; i++) {
      assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
      ev.n = 0;
      if (realtime)
        std::this_thread::sleep_for(std::chrono::microseconds(5333));
      for (int j = 0; j < 256; j++) {
        auto v = left[j];
        assert(std::isfinite(v));
        energy += v * v;
        if (first < 0 && std::abs(v) > .00001)
          first = i * 256 + j;
      }
    }
    auto latency = static_cast<const clap_plugin_latency_t *>(a->get_extension(a, CLAP_EXT_LATENCY));
    assert(latency && latency->get(a) == 512 && energy > .001);
    assert(first >= 512 + 110 && first < 512 + 128);
    if (!realtime) checkDirectTouch(win.contentView);
    if (!realtime && std::getenv("ROUT_EDITOR_CAPTURES")) {
      [win orderFront:nil];
      capturePanel(win.contentView, "field-empty");
      checkParkedDrawing(win.contentView);
      tapPanel(win.contentView, 861, 424);
      for (int lane = 0; lane < 6; lane++) {
        tapPanel(win.contentView, 850 + 81 * lane, 124);
        for (int point = 0; point <= 54; point++) {
          double phase = point * 6.283185307 / 54;
          double x = std::clamp(145. + 250 * (lane % 3) +
                                    112 * std::sin(phase + .28 * lane) +
                                    41 * std::cos(phase * 2),
                                15., 785.);
          double y = std::clamp(119. + 208 * (lane / 3) +
                                    74 * std::sin(phase * 2 + .5 * lane),
                                14., 435.);
          pointerPanel(win.contentView, x, y,
                       point == 0 ? NSEventTypeLeftMouseDown
                                  : point == 54 ? NSEventTypeLeftMouseUp
                                                : NSEventTypeLeftMouseDragged, 0,
                       10. + lane * 5. + point * (8 + lane) * 256. / 48000.);
          if (lane == 5 && point == 32) capturePanel(win.contentView, "field-recording");
          for (int blockIndex = 0; blockIndex < 8 + lane; blockIndex++)
            assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
        }
      }
      tapPanel(win.contentView, 861, 424);
      tapPanel(win.contentView, 850, 124);
      capturePanel(win.contentView, "field-active");
    }
    auto tempo = [&](double bpm) {
      clap_event_transport_t t{};
      t.header = {sizeof(t), 61, CLAP_CORE_EVENT_SPACE_ID, CLAP_EVENT_TRANSPORT, 0};
      t.flags = CLAP_TRANSPORT_HAS_TEMPO;
      t.tempo = bpm;
      if (bpm > 100) {
        t.header.time = 0;
        block.transport = &t;
      } else {
        ev.data[0] = &t.header;
        ev.n = 1;
      }
      assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
      block.transport = nullptr;
      ev.n = 0;
      // Invalid metadata cannot reset a tempo already supplied by the DAW.
      t.tempo = NAN;
      block.transport = &t;
      assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
      block.transport = nullptr;
    };
    std::function<void()> runLoop;
    if (!realtime && std::getenv("ROUT_EDITOR_CAPTURES"))
      runLoop = [&] {
        for (int i = 0; i < 75; i++)
          assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
      };
    auto bankAudio = [&] {
      auto ports = static_cast<const clap_plugin_audio_ports_t *>(
          a->get_extension(a, CLAP_EXT_AUDIO_PORTS));
      assert(ports && ports->count(a, false) == 12 && ports->count(a, true) == 0);
      clap_audio_buffer_t outs[12]{};
      double data[24][256]{};
      double *channels64[24];
      for (int i = 0; i < 24; i++) channels64[i] = data[i];
      for (int i = 0; i < 12; i++) {
        clap_audio_port_info_t port{};
        assert(ports->get(a, i, false, &port));
        assert(port.channel_count == 2 && port.id == unsigned(i));
        assert(bool(port.flags & CLAP_AUDIO_PORT_IS_MAIN) == (i == 0));
        assert(port.name == (i==9 ? "Drum Bus Return" : i==10 ? "Delay Return" : i==11 ? "Reverb Return" : i ? std::string("Bank ") + char('A' + i - 1)
                               : std::string("Main")));
        outs[i].channel_count = 2;
        outs[i].data64 = channels64 + 2 * i;
      }
      block.audio_outputs = outs;
      block.audio_outputs_count = 12;
      ev.data[0] = &note.header;
      ev.n = 1;
      double levels[12]{};
      for (int i = 0; i < 32; ++i) {
        assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
        ev.n = 0;
        if (realtime)
          std::this_thread::sleep_for(std::chrono::microseconds(5333));
        for (int ch = 0; ch < 24; ++ch)
          for (double v : data[ch]) levels[ch / 2] += v * v;
      }
      assert(levels[0] > .0001 && levels[1] > .0001);
      for (int i = 2; i < 12; ++i) assert(levels[i] == 0);
      block.audio_outputs = &output;
      block.audio_outputs_count = 1;
      puts("CLAP stereo-only and 12 stereo pairs, f32/f64 and Bank A isolation passed.");
    };
    exerciseEditor(win.contentView, tempo, bankAudio, runLoop);
    if (!realtime && std::getenv("ROUT_EDITOR_CAPTURES")) {
      // Actual CLAP MIDI -> Learn -> MIX ALL > Crossfade, including a
      // second controller event after committing the assignment.
      auto panel = win.contentView;
      tapPanel(panel, 1130, 26);
      tapPanel(panel, 979, 283);
      tapPanel(panel, 95, 88);
      tapPanel(panel, 196, 182);
      clap_event_midi_t cc{};
      cc.header = {sizeof(cc), 0, CLAP_CORE_EVENT_SPACE_ID, CLAP_EVENT_MIDI, 0};
      cc.data[0] = 0xb1;
      cc.data[1] = 92;
      cc.data[2] = 31;
      auto sendCc = [&] {
        ev.data[0] = &cc.header;
        ev.n = 1;
        for (int i = 0; i < 12; i++) {
          assert(a->process(a, &block) != CLAP_PROCESS_ERROR);
          ev.n = 0;
        }
        settle(panel);
      };
      sendCc();
      tapPanel(panel, 402, 179);
      tapPanel(panel, 736, 95);
      tapPanel(panel, 492, 241);
      capturePanel(panel, "learn-captured");
      tapPanel(panel, 555, 308);
      cc.data[2] = 127;
      sendCc();
      double value = 0;
      assert(params->get_value(a, 3, &value) && value == 100);
      capturePanel(panel, "learn-saved");
    }
    a->stop_processing(a);
    a->deactivate(a);
    Stream data;
    assert(state->save(a, &data.out));
    assert(data.bytes.size() > 100 && data.bytes[0] == 'P');
    double value = 0;
    assert(params->get_value(b, 0, &value) && value == 100);
    assert(state->load(b, &data.in));
    assert(params->get_value(b, 0, &value) && value == 64);
    Stream bad;
    bad.bytes = {1, 2, 3};
    assert(!state->load(b, &bad.in));
    assert(params->get_value(b, 0, &value) && value == 64);
    assert(gui->hide(a));
    gui->destroy(a);
    if (auto projectPath = std::getenv("ROUT_EDITOR_PROJECT")) {
      std::ifstream project(projectPath, std::ios::binary);
      assert(project);
      Stream projectState;
      projectState.bytes.assign(std::istreambuf_iterator<char>(project), {});
      assert(state->load(b, &projectState.in));
      assert(gui->create(b, CLAP_WINDOW_API_COCOA, false));
      assert(gui->set_parent(b, &parent) && gui->show(b));
      tapPanel(win.contentView, 850, 226);
      capturePanel(win.contentView, "sample-field");
      tapPanel(win.contentView, 1114, 338);
      capturePanel(win.contentView, "sample-browser");
      tapPanel(win.contentView, 880, 335);
      auto sample = capturePanel(win.contentView, "sample-engine");
      tapPanel(win.contentView, 580, 84);
      capturePanel(win.contentView, "sample-brush");
      tapPanel(win.contentView, 711, 84);
      capturePanel(win.contentView, "sample-repeat");
      tapPanel(win.contentView, 329, 84);
      tapPanel(win.contentView, 638, 411);
      auto editor = capturePanel(win.contentView, "sample-slices");
      assert(![sample isEqual:editor]);
      tapPanel(win.contentView, 705, 38);
      tapPanel(win.contentView, 451, 412);
      tapPanel(win.contentView, 146, 94);
      tapPanel(win.contentView, 660, 225);
      capturePanel(win.contentView, "sample-oneshot");
      gui->hide(b);
      gui->destroy(b);
    }
    b->destroy(b);
    a->destroy(a);
    entry->deinit();
    std::printf("Two isolated instances, Cocoa editor, MIDI onset %d, stereo "
                "render, automation and state exchange passed.\n",
                first);
#endif
  }
  dlclose(lib);
  return 0;
}
