#ifdef ROUT_DJ44_TEST
#include "dj44_virtual.h"
#endif
#include "editor_checks.h"
#include "pluginterfaces/base/ipluginbase.h"
#include "pluginterfaces/gui/iplugview.h"
#include "pluginterfaces/vst/ivstcomponent.h"
#include "pluginterfaces/vst/ivstaudioprocessor.h"
#include "pluginterfaces/vst/ivstprocesscontext.h"
#include "pluginterfaces/vst/ivstevents.h"
#include <thread>
#include <chrono>
#include "pluginterfaces/vst/ivsteditcontroller.h"
#import <Cocoa/Cocoa.h>
#include <dlfcn.h>
#include <filesystem>
using namespace Steinberg;
using namespace Steinberg::Vst;
struct Strike : IEventList {
  tresult queryInterface(const TUID, void **) override { return kNoInterface; }
  uint32 addRef() override { return 1; }
  uint32 release() override { return 1; }
  int32 getEventCount() override { return 1; }
  tresult getEvent(int32 i, Event &e) override {
    if (i != 0) return kResultFalse;
    e = {};
    e.type = Event::kNoteOnEvent;
    e.noteOn.pitch = 36;
    e.noteOn.velocity = .9;
    e.noteOn.noteId = 9;
    return kResultOk;
  }
  tresult addEvent(Event &) override { return kResultFalse; }
};
int main(int argc, char **argv) {
  assert(argc == 2);
  @autoreleasepool {
    [NSApplication sharedApplication];
    NSWindow *window =
        [[NSWindow alloc] initWithContentRect:NSMakeRect(0, 0, 1317, 450)
                                    styleMask:NSWindowStyleMaskTitled
                                      backing:NSBackingStoreBuffered
                                        defer:NO];
    auto path = std::filesystem::path(argv[1])
                    .parent_path()
                    .parent_path()
                    .parent_path()
                    .string();
    auto url =
        [NSURL fileURLWithPath:[NSString stringWithUTF8String:path.c_str()]];
    auto bundle = CFBundleCreate(nullptr, (__bridge CFURLRef)url);
    void *library = dlopen(argv[1], RTLD_LOCAL | RTLD_NOW);
    assert(bundle && library);
    assert(reinterpret_cast<bool (*)(CFBundleRef)>(
        dlsym(library, "bundleEntry"))(bundle));
    auto factory = reinterpret_cast<IPluginFactory *(*)()>(
        dlsym(library, "GetPluginFactory"))();
    PClassInfo info{};
    assert(factory && factory->getClassInfo(0, &info) == kResultOk);
    IComponent *component = nullptr;
    assert(factory->createInstance(info.cid, IComponent::iid,
                                   (void **)&component) == kResultOk);
    assert(component->initialize(nullptr) == kResultOk);
    IEditController *controller = nullptr;
    assert(component->queryInterface(IEditController::iid,
                                     (void **)&controller) == kResultOk);
    IMidiMapping *mapping = nullptr;
    assert(controller->queryInterface(IMidiMapping::iid, (void **)&mapping) ==
           kResultOk);
    ParamID channelOne, channelTwo;
    assert(mapping->getMidiControllerAssignment(0, 0, 92, channelOne) ==
           kResultTrue);
    assert(mapping->getMidiControllerAssignment(0, 1, 92, channelTwo) ==
           kResultTrue);
    assert(channelOne != channelTwo && channelTwo != kNoParamId);
    mapping->release();
    puts("VST3 CC 92 is addressable separately on channels 1 and 2");
    auto view = controller->createView(ViewType::kEditor);
    assert(view && view->attached((__bridge void *)window.contentView,
                                  kPlatformTypeNSView) == kResultOk);
    IAudioProcessor *audio = nullptr;
    assert(component->queryInterface(IAudioProcessor::iid, (void **)&audio) ==
           kResultOk);
    assert(component->getBusCount(kAudio, kOutput) == 12);
    for (int i = 0; i < 12; ++i) {
      BusInfo port{};
      assert(component->getBusInfo(kAudio, kOutput, i, port) == kResultOk);
      assert(port.channelCount == 2 && port.busType == (i ? kAux : kMain));
      assert(bool(port.flags & BusInfo::kDefaultActive) == !i);
      if (i && i<=8) assert(port.name[5] == 'A' + i - 1);
      assert(component->activateBus(kAudio, kOutput, i, i <= 2) == kResultOk);
    }
    ProcessSetup setup{kRealtime, kSample32, 256, 48000};
    assert(audio->setupProcessing(setup) == kResultOk);
    assert(component->setActive(true) == kResultOk);
    assert(audio->setProcessing(true) == kResultOk);
    assert(audio->getLatencySamples() == 512);
#ifdef ROUT_DJ44_TEST
    testDeck(window.contentView);
#else
    checkDirectTouch(window.contentView);
    checkParkedDrawing(window.contentView);
    exerciseEditor(window.contentView, [&](double bpm) {
      float left[256]{}, right[256]{};
      float *channels[]{left, right};
      AudioBusBuffers out{};
      out.numChannels = 2;
      out.channelBuffers32 = channels;
      ProcessContext ctx{};
      ctx.sampleRate = 48000;
      ctx.state = ProcessContext::kTempoValid;
      ctx.tempo = bpm;
      ProcessData block{};
      block.processContext = &ctx;
      block.numSamples = 256;
      block.numOutputs = 1;
      block.outputs = &out;
      assert(audio->process(block) == kResultOk);
      ctx.state = 0;
      ctx.tempo = 72; // invalid flag, keep last valid BPM
      assert(audio->process(block) == kResultOk);
    }, [&] {
      // Connect only A and B in addition to Main. Later tempo events
      // exercise the same instance with just the main pair supplied.
      Strike hit;
      float data[6][256]{};
      float *channels[6];
      for (int i = 0; i < 6; ++i) channels[i] = data[i];
      AudioBusBuffers outputs[3]{};
      for (int i = 0; i < 3; ++i) {
        outputs[i].numChannels = 2;
        outputs[i].channelBuffers32 = channels + 2 * i;
      }
      ProcessData block{};
      block.inputEvents = &hit;
      block.outputs = outputs;
      block.numOutputs = 3;
      block.numSamples = 256;
      double power[3]{};
      for (int i = 0; i < 32; ++i) {
        assert(audio->process(block) == kResultOk);
        block.inputEvents = nullptr;
        std::this_thread::sleep_for(std::chrono::microseconds(5333));
        for (int ch = 0; ch < 6; ++ch)
          for (float v : data[ch]) power[ch / 2] += v * v;
      }
      assert(power[0] > .0001 && power[1] > .0001 && power[2] == 0);
      puts("VST3 stereo Main, eleven optional auxes and isolated Bank A passed.");
    });
#endif
    assert(audio->setProcessing(false) == kResultOk);
    assert(component->setActive(false) == kResultOk);
    audio->release();
    assert(view->removed() == kResultOk);
    view->release();
    controller->release();
    component->terminate();
    component->release();
    factory->release();
    reinterpret_cast<bool (*)()>(dlsym(library, "bundleExit"))();
    CFRelease(bundle);
    dlclose(library);
    puts("VST3 native editor attached, exercised and detached");
  }
}
