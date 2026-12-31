cmake_minimum_required(VERSION 3.25)
if(CMAKE_HOST_APPLE AND NOT DEFINED CMAKE_OSX_DEPLOYMENT_TARGET)
  set(CMAKE_OSX_DEPLOYMENT_TARGET 15.0 CACHE STRING "Minimum macOS version")
endif()
project(RoutPlugin VERSION 0.1.0 LANGUAGES C CXX)
if(APPLE)
  enable_language(OBJC OBJCXX)
endif()
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT APPLE AND NOT WIN32)
  message(FATAL_ERROR "ROUT supports macOS and Windows hosts")
endif()
if(MSVC)
  # The wrapper and both plugin formats must use the same C++ runtime.
  add_compile_definitions(NOMINMAX WIN32_LEAN_AND_MEAN)
  set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
  add_compile_options("$<$<COMPILE_LANGUAGE:CXX>:/utf-8>")
endif()
include(FetchContent)
FetchContent_Declare(clap GIT_REPOSITORY https://github.com/free-audio/clap.git GIT_TAG 1.2.10 GIT_SHALLOW TRUE)
FetchContent_Declare(steinberg GIT_REPOSITORY https://github.com/steinbergmedia/vst3sdk.git
  GIT_TAG v3.8.0_build_66 GIT_SHALLOW TRUE GIT_SUBMODULES base cmake public.sdk pluginterfaces vstgui4
  SOURCE_SUBDIR unused)
FetchContent_Declare(wrapper GIT_REPOSITORY https://github.com/free-audio/clap-wrapper.git GIT_TAG v0.18.0 GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(clap steinberg)
set(VST3_SDK_ROOT "${steinberg_SOURCE_DIR}")
FetchContent_MakeAvailable(wrapper)
set(VSTGUI_STANDALONE OFF CACHE BOOL "" FORCE)
set(VSTGUI_STANDALONE_EXAMPLES OFF CACHE BOOL "" FORCE)
set(VSTGUI_TOOLS OFF CACHE BOOL "" FORCE)
set(VSTGUI_DISABLE_UNITTESTS ON CACHE BOOL "" FORCE)
add_subdirectory("${steinberg_SOURCE_DIR}/vstgui4" vstgui4 EXCLUDE_FROM_ALL)


set(ROUT_CORE_DIR "" CACHE PATH "Directory containing both ROUT native libraries")
if(NOT ROUT_CORE_DIR)
  message(FATAL_ERROR "Build the ROUT native libraries first (see README.md)")
endif()
add_library(rout_plugin STATIC plugin.cpp instrument.cpp editor.cpp surface.cpp dj44.cpp)
if(APPLE)
  target_sources(rout_plugin PRIVATE pen.mm)
  target_link_libraries(rout_plugin PRIVATE "-framework CoreMIDI" "-framework CoreFoundation")
else()
  target_link_libraries(rout_plugin PRIVATE winmm)
endif()
target_include_directories(rout_plugin PRIVATE "${steinberg_SOURCE_DIR}/vstgui4")
target_link_libraries(rout_plugin PUBLIC clap PRIVATE vstgui)
set(resources "${CMAKE_CURRENT_BINARY_DIR}/resources")
file(MAKE_DIRECTORY "${resources}/Licenses" "${resources}/Fonts")
function(license_file source name)
  configure_file("${source}" "${resources}/Licenses/${name}.txt" COPYONLY)
endfunction()
license_file(../LICENSE ROUT)
license_file(../assets/fonts/OFL.txt IBM-Plex)
foreach(weight IN ITEMS Regular Medium)
  configure_file("../assets/fonts/IBMPlexMono-${weight}.ttf" "${resources}/Fonts/IBMPlexMono-${weight}.ttf" COPYONLY)
endforeach()
file(COPY "../assets/licenses/" DESTINATION "${resources}/Licenses")
license_file("${clap_SOURCE_DIR}/LICENSE" CLAP)
license_file("${wrapper_SOURCE_DIR}/LICENSE" clap-wrapper)
license_file("${steinberg_SOURCE_DIR}/LICENSE.txt" VST3)
license_file("${steinberg_SOURCE_DIR}/vstgui4/LICENSE" VSTGUI)
make_clapfirst_plugins(TARGET_NAME rout IMPL_TARGET rout_plugin OUTPUT_NAME "s3g ROUT"
  ENTRY_SOURCE entry.cpp BUNDLE_IDENTIFIER "com.s3g.rout" BUNDLE_VERSION "${PROJECT_VERSION}"
  PLUGIN_FORMATS CLAP VST3 COPY_AFTER_BUILD FALSE WINDOWS_FOLDER_VST3 TRUE
  RESOURCE_DIRECTORY "${resources}" ASSET_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/plugins")
include(vst3_outputs.cmake)



if(EXISTS "${ROUT_CORE_DIR}/Licenses")
  file(COPY "${ROUT_CORE_DIR}/Licenses/" DESTINATION "${resources}/Licenses")
endif()
if(APPLE)
foreach(format IN ITEMS rout_clap rout_vst3)
  set_property(TARGET ${format} APPEND PROPERTY LINK_DEPENDS "${ROUT_CORE_DIR}/libroutcore.dylib" "${ROUT_CORE_DIR}/librout_drums.dylib")
  add_custom_command(TARGET ${format} POST_BUILD
    COMMAND "${CMAKE_COMMAND}" -E make_directory "$<TARGET_BUNDLE_DIR:${format}>/Contents/Frameworks"
    COMMAND "${CMAKE_COMMAND}" -E copy_if_different "${ROUT_CORE_DIR}/libroutcore.dylib" "${ROUT_CORE_DIR}/librout_drums.dylib" "$<TARGET_BUNDLE_DIR:${format}>/Contents/Frameworks"
    COMMAND codesign --force --sign - "$<TARGET_BUNDLE_DIR:${format}>/Contents/Frameworks/libroutcore.dylib"
    COMMAND codesign --force --sign - "$<TARGET_BUNDLE_DIR:${format}>/Contents/Frameworks/librout_drums.dylib"
    COMMAND codesign --force --sign - "$<TARGET_BUNDLE_DIR:${format}>" VERBATIM)
endforeach()
else()
  foreach(format IN ITEMS rout_clap rout_vst3)
    add_custom_command(TARGET ${format} POST_BUILD
      COMMAND "${CMAKE_COMMAND}" -E make_directory "$<TARGET_FILE_DIR:${format}>/s3g-ROUT-Core"
      COMMAND "${CMAKE_COMMAND}" -E copy_if_different "${ROUT_CORE_DIR}/routcore.dll" "${ROUT_CORE_DIR}/rout_drums.dll" "$<TARGET_FILE_DIR:${format}>/s3g-ROUT-Core"
      COMMAND "${CMAKE_COMMAND}" -E copy_directory "${resources}/Fonts" "$<TARGET_FILE_DIR:${format}>/s3g-ROUT-Core/Fonts"
      COMMAND "${CMAKE_COMMAND}" -E copy_directory "${resources}/Licenses" "$<TARGET_FILE_DIR:${format}>/s3g-ROUT-Core/Licenses" VERBATIM)
  endforeach()
endif()
