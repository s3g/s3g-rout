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

## Drum and sustained synthesis

The PERC voices adapt FM LITE, RESON LITE, NOISE LITE, and WT LITE from
[s3g TRKR](https://github.com/s3g/s3g-trkr). Copyright © 2026 Shawn Greenlee.
The FULL versions reuse TRKR’s native engine adapters and Thru’s FM, NOISE,
RESON, and TABLE synthesis cores. The preset and parameter-page data also come
from TRKR. The SYNTH voices also use TRKR’s LOWFORM adapter and Thru’s
LOWFORM oscillator, filter, and parameter sources. SCANNED uses Thru’s
string model and waveform projection. These components are distributed under the
[BSD 3-Clause License](LICENSE). [Thru notice](native/thru/LICENSE) ·
[Source revisions](native/README.md)

PERC's stereo Membrane Kick voice and recipes adapt the Ambi Encoder Membrane
Kick from [s3g-dsp](https://github.com/s3g/s3g-dsp). Copyright © 2026 Shawn
Greenlee. They use the [BSD 3-Clause License](LICENSE).
MEDIUM adapts the waveguide delays and scattering from Ambi Encoder Medium,
plus the material tables and distributed pickup method from Ambi Encoder Modal.
These components use the same BSD 3-Clause terms.

SCANNED's STRING model adapts the Karplus Field DSP from
[s3g-mc](https://github.com/s3g/s3g-mc) under
[Zero-Clause BSD](https://github.com/s3g/s3g-mc/blob/e5be9b8/LICENSE).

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

## Linux kernel patches

The patch series under `kernel/` modifies the Linux 3.4 kernel used by the
SM-T700 LineageOS build. The patches use the kernel's GPL-2.0-only terms.
The pinned source and the upstream DWC3 commit are linked in the
[kernel build notes](kernel/README.md). See the [kernel license](kernel/COPYING).
