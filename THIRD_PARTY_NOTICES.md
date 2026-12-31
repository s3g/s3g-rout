# Third-party notices

ROUT's original application code and standalone tools use the
[BSD 3-Clause License](LICENSE). The components below retain their own terms.

## IBM Plex Mono

The Thor APK includes IBM Plex Mono Regular and Medium. The manual
uses Regular. Copyright © 2017
IBM Corp., with reserved font name “Plex”. The fonts use the
[SIL Open Font License 1.1](assets/fonts/OFL.txt), included in the APK.

## Shizuku API

The Thor APK bundles the Shizuku API, provider, shared, and AIDL libraries
(version 13.1.5) for the optional USB MIDI switch. Copyright © 2021 RikkaW.
The libraries use the [MIT License](assets/licenses/Shizuku-API-LICENSE.txt).
[Shizuku API source](https://github.com/RikkaApps/Shizuku-API)

## Comb insert

ROUT adapts the tuned delay, frequency-dependent decay and bounded feedback from the [s3g FIZR insert patchbay](https://github.com/s3g/s3g-fizr/blob/main/native/fizr_insert_bay.h) for stereo strips.

## Rotary insert

ROUT adapts the stereo horn and drum modulation from [s3g SLAB](https://github.com/s3g/s3g-slab) for individual mixer strips. SLAB’s starting point was the [s3g Thru DSP](https://github.com/s3g/s3g-thru). Its [license is bundled with the app](assets/licenses/Thru-Reverb-LICENSE.txt).

## Drum and sustained synthesis

The PERC voices adapt FM LITE, RESON LITE, NOISE LITE, and WT LITE from
[s3g TRKR revision 5a3e8d8](https://github.com/s3g/s3g-trkr/tree/5a3e8d8). Copyright © 2026 Shawn Greenlee.
The FULL versions reuse TRKR’s native engine adapters and Thru’s FM, NOISE,
RESON, and TABLE synthesis cores. The preset and parameter-page data also come
from TRKR. Its Thru core revision is `f57f032`. The SYNTH voices also use TRKR’s LOWFORM adapter and Thru’s
LOWFORM oscillator, filter, and parameter sources. SCANNED uses Thru revision `e3588fb` for its
string model and waveform projection. These components are distributed under the
[BSD 3-Clause License](LICENSE). [Thru notice](native/thru/LICENSE)

PERC's stereo Membrane Kick voice and recipes adapt the Ambi Encoder Membrane
Kick from [s3g-dsp](https://github.com/s3g/s3g-dsp). Copyright © 2026 Shawn
Greenlee. They use the [BSD 3-Clause License](LICENSE).
MEDIUM adapts the waveguide delays and scattering from Ambi Encoder Medium,
plus the material tables and distributed pickup method from Ambi Encoder Modal.
These components use the same BSD 3-Clause terms.

SCANNED's STRING model adapts the Karplus Field DSP from
[s3g-mc](https://github.com/s3g/s3g-mc) under
[Zero-Clause BSD](https://github.com/s3g/s3g-mc/blob/e5be9b8/LICENSE).

## Sample processing

FORMANT adapts [Thru’s pitch-synchronous stereo reader](https://github.com/s3g/s3g-thru/blob/main/include/thru_formant.h)
and the scan, grain window and period controls in [SLAB’s Formant voice](https://github.com/s3g/s3g-slab/blob/main/corpus/src/com/s3g/midixy/NoutCorpusVoices.java).
The legacy GRAINS voice adapts the grain processes and cloud controls in s3g Thru’s
[sample engine](https://github.com/s3g/s3g-thru/blob/main/include/sample_motion_app.h).
WAVESETS adapts its cycle processors and
[filtered crossing analysis](https://github.com/s3g/s3g-thru/blob/main/include/thru_waveset_map.h).
Copyright © 2026 Shawn Greenlee. [Thru BSD 3-Clause notice](native/thru/LICENSE)

## Android NDK runtime

The Thor APK statically links the Android NDK C++ runtime. Builds whose NDK
provides `NOTICE.toolchain` include it in
`assets/licenses/Android-NDK-NOTICE.toolchain.txt` inside the APK.

## Percussion mix effects

The Drum Bus, duck processor, and stereo output High Pass adapt
[s3g TRKR’s mixer](https://github.com/s3g/s3g-trkr). Plate and Room
adapt s3g Thru's reverb, distributed under its
[BSD 3-Clause notice](assets/licenses/Thru-Reverb-LICENSE.txt).

## Manual assets

The stylesheet, image viewer, and AYN Thor drawing adapt the
[s3g TRKR manual](https://github.com/s3g/s3g-trkr/tree/main/docs).
Copyright © 2026 Shawn Greenlee. These assets use the
[BSD 3-Clause License](LICENSE).

## ROUT plugin

The plugin uses the CLAP SDK and clap-wrapper for its plugin interfaces, Steinberg’s VST3 SDK for VST3 hosting compatibility, and VSTGUI for the editor. The SDK license texts are included in each bundle. [CLAP](https://github.com/free-audio/clap) · [clap-wrapper](https://github.com/free-audio/clap-wrapper) · [VST3 SDK](https://github.com/steinbergmedia/vst3sdk) · [VSTGUI](https://github.com/steinbergmedia/vstgui)

The native ROUT engine is compiled with GraalVM Community Edition and includes portions of the Native Image runtime and OpenJDK. Their license and third-party notices accompany the plugin under Licenses/GraalVM. The macOS 0.1.0 release uses GraalVM Community JDK 21.0.2. [GraalVM Community JDK 21.0.2 sources and distribution](https://github.com/graalvm/graalvm-ce-builds/releases/tag/jdk-21.0.2)
