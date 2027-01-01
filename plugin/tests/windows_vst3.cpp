// Exercise the packaged VST3 in a fresh Win32 host process, separate from CLAP.
#include "pluginterfaces/base/ipluginbase.h"
#include "pluginterfaces/gui/iplugview.h"
#include "pluginterfaces/vst/ivstaudioprocessor.h"
#include "pluginterfaces/vst/ivsteditcontroller.h"
#include "pluginterfaces/vst/ivstprocesscontext.h"
#include "public.sdk/source/common/memorystream.h"
#include <cassert>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iterator>
#include <vector>
#include <windows.h>

using namespace Steinberg;
using namespace Steinberg::Vst;

int main(int argc, char **argv) {
  assert(argc == 3);
  auto lib = LoadLibraryA(argv[1]);
  assert(lib);
  auto init = reinterpret_cast<bool (*)()>(GetProcAddress(lib, "InitDll"));
  auto exitDll = reinterpret_cast<bool (*)()>(GetProcAddress(lib, "ExitDll"));
  auto getFactory = reinterpret_cast<IPluginFactory *(*)()>(GetProcAddress(lib, "GetPluginFactory"));
  assert(init && exitDll && getFactory && init());
  auto *factory = getFactory();
  PClassInfo info{};
  IComponent *component = nullptr;
  assert(factory && factory->getClassInfo(0, &info) == kResultOk);
  assert(factory->createInstance(info.cid, IComponent::iid, (void **)&component) == kResultOk);
  assert(component->initialize(nullptr) == kResultOk);
  std::ifstream file(argv[2], std::ios::binary);
  std::vector<char> state(std::istreambuf_iterator<char>(file), {});
  assert(!state.empty());
  MemoryStream stream(state.data(), static_cast<TSize>(state.size()));
  assert(component->setState(&stream) == kResultOk);

  IEditController *controller = nullptr;
  assert(component->queryInterface(IEditController::iid, (void **)&controller) == kResultOk);
  HWND parent = CreateWindowExW(0, L"STATIC", L"ROUT VST3", WS_POPUP, 0, 0, 1317, 450,
                                nullptr, nullptr, GetModuleHandleW(nullptr), nullptr);
  assert(parent);
  for (int height : {450, 383}) {
    auto *view = controller->createView(ViewType::kEditor);
    assert(view && view->attached(parent, kPlatformTypeHWND) == kResultOk);
    ViewRect size{0, 0, height == 450 ? 1317 : 1121, height};
    assert(view->onSize(&size) == kResultOk && GetWindow(parent, GW_CHILD));
    assert(view->removed() == kResultOk);
    view->release();
  }
  DestroyWindow(parent);
  controller->release();

  IAudioProcessor *audio = nullptr;
  assert(component->queryInterface(IAudioProcessor::iid, (void **)&audio) == kResultOk);
  assert(component->getBusCount(kAudio, kOutput) == 12);
  for (int i = 0; i < 12; ++i) {
    BusInfo port{};
    assert(component->getBusInfo(kAudio, kOutput, i, port) == kResultOk);
    assert(port.channelCount == 2 && port.busType == (i ? kAux : kMain));
    assert(bool(port.flags & BusInfo::kDefaultActive) == !i);
    assert(component->activateBus(kAudio, kOutput, i, !i) == kResultOk);
  }
  ProcessSetup setup{kOffline, kSample32, 256, 48000};
  assert(audio->setupProcessing(setup) == kResultOk);
  assert(component->setActive(true) == kResultOk && audio->setProcessing(true) == kResultOk);
  assert(audio->getLatencySamples() == 512);
  float left[256]{}, right[256]{};
  float *channels[] = {left, right};
  AudioBusBuffers out{};
  out.numChannels = 2;
  out.channelBuffers32 = channels;
  ProcessContext context{};
  context.sampleRate = 48000;
  context.state = ProcessContext::kPlaying;
  ProcessData block{};
  block.processContext = &context;
  block.processMode = kOffline;
  block.numSamples = 256;
  block.numOutputs = 1;
  block.outputs = &out;
  double energy = 0;
  for (int i = 0; i < 512; ++i) {
    assert(audio->process(block) == kResultOk);
    for (int k = 0; k < 256; ++k)
      energy += std::abs(left[k]) + std::abs(right[k]);
    context.projectTimeSamples += block.numSamples;
  }
  assert(std::isfinite(energy) && energy > .001);
  assert(audio->setProcessing(false) == kResultOk && component->setActive(false) == kResultOk);
  audio->release();
  component->terminate();
  component->release();
  factory->release();
  exitDll();
  FreeLibrary(lib);
  puts("Win32 VST3 editor, resize, reopen, state, audio and optional outputs passed.");
}
