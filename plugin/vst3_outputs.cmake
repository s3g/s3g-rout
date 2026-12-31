# clap-wrapper 0.18 advertises every output as main and suppresses processing
# if even one output is absent. ROUT needs optional stereo auxes. Adapt just
# this target's build copies, never the SDK checkout or another plugin.
set(adapter rout_vst3-clap-wrapper-vst3-lib)
get_target_property(wrapper_sources ${adapter} SOURCES)
function(rout_replace original replacement)
  string(FIND "${code}" "${original}" pos)
  if(pos EQUAL -1)
    message(FATAL_ERROR "Review ROUT's VST3 bus adapter for ${source}")
  endif()
  string(REPLACE "${original}" "${replacement}" updated "${code}")
  set(code "${updated}" PARENT_SCOPE)
endfunction()

set(adapted 0)
set(output_sources "")
foreach(source IN LISTS wrapper_sources)
  if(source MATCHES "/(wrapasvst3|detail/vst3/process)\\.cpp$")
    get_filename_component(parent "${source}" DIRECTORY)
    get_filename_component(name "${source}" NAME)
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${source}")
    file(READ "${source}" code)
    if(name STREQUAL "wrapasvst3.cpp")
      target_include_directories(${adapter} PRIVATE "${parent}")
      rout_replace("if (inc != numIns || ouc != numOuts) return kResultFalse;"
                   "if (inc != numIns || numOuts < 1 || numOuts > ouc || !outputs) return kResultFalse;")
      rout_replace("if (is_input && !(info->flags & CLAP_AUDIO_PORT_IS_MAIN))"
                   "if (!(info->flags & CLAP_AUDIO_PORT_IS_MAIN))")
      rout_replace("addAudioOutput(name16, spk, bustype, Vst::BusInfo::kDefaultActive);"
                   "addAudioOutput(name16, spk, bustype, index ? 0 : Vst::BusInfo::kDefaultActive);")
      rout_replace("bus.busType = Vst::kMain;  // outputs are always main"
                   "bus.busType = index ? Vst::kAux : Vst::kMain;
          if (index) bus.flags = 0;")
    else()
      # Only expose the wrapper's src directory to the target. Its detail/vst3
      # directory contains process.h, which shadows the Windows CRT header
      # and pulls in VST interfaces before the SDK renames its state methods.
      rout_replace([[#include "process.h"]] [[#include "detail/vst3/process.h"]])
      rout_replace([[#include "parameter.h"]] [[#include "detail/vst3/parameter.h"]])
      rout_replace([[#include "../clap/automation.h"]] [[#include "detail/clap/automation.h"]])
      # Keep the offsets of every scene recall, even inside one offline block.
      rout_replace("if (k->getPoint(nums - 1, offset, value) == kResultOk)
          {
            // create MIDI event"
          "for (int point = param->controller == Vst::ControllerNumbers::kCtrlProgramChange ? 0 : nums - 1;
               point >= 0 && point < nums; ++point)
          if (k->getPoint(point, offset, value) == kResultOk)
          {
            // create MIDI event")
      rout_replace("if (_vstdata->outputs && i < (uint32_t)_vstdata->numOutputs &&"
                   "_output_ports[i].data32 = nullptr;
      if (i && !_audiooutputs->at(i)->isActive()) continue;
      if (_vstdata->outputs && i < (uint32_t)_vstdata->numOutputs &&")
      rout_replace("_output_ports[i].data32 = _vstdata->outputs[i].channelBuffers32;
      }
      else"
                   "_output_ports[i].data32 = _vstdata->outputs[i].channelBuffers32;
        _vstdata->outputs[i].silenceFlags = 0;
      }
      else if (!i)")
    endif()
    set(source "${CMAKE_CURRENT_BINARY_DIR}/rout-${name}")
    file(CONFIGURE OUTPUT "${source}" CONTENT "@code@" @ONLY)
    math(EXPR adapted "${adapted} + 1")
  endif()
  list(APPEND output_sources "${source}")
endforeach()
if(NOT adapted EQUAL 2)
  message(FATAL_ERROR "Could not identify both ROUT VST3 bus adapter sources")
endif()
set_property(TARGET ${adapter} PROPERTY SOURCES "${output_sources}")
