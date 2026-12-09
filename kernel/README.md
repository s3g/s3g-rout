# SM-T700 USB-MIDI kernel patches

This optional patch series is for the Galaxy Tab S SM-T700 (`klimtwifi`)
running LineageOS 21. The Android app builds separately. See [COPYING](COPYING)
for the Linux kernel license.

## Source and toolchain

- [Linux 3.4 source at the tested revision](https://github.com/retiredcrave/android_kernel_samsung_exynos5420/tree/ece5708530bb80a85b26edeee568733b14740239)
- `lineageos_klimtwifi_defconfig`, checked against the running tablet configuration
- AOSP Darwin ARM GCC 4.9 at `9aa1ef21f0105883a7ec90c19a1e2f03b4dce937`
- [Upstream DWC3 transfer-resource fix](https://github.com/torvalds/linux/commit/c450960187f45d4260db87c7dd4fc0bceb5565d8)
  backported by patch 0004

The build preserves the ROM's kernel release and build metadata for module
compatibility. The ROM kernel was built on Linux. The macOS build uses a
Darwin-hosted compiler of the same generation.

## Build and repack

Use a case-sensitive build directory on macOS. Put the pinned source checkout
under `android_kernel_samsung_exynos5420` and the compiler checkout under
`toolchains/arm-linux-androideabi-4.9` inside that directory. The script also
accepts `SMT700_KERNEL_SOURCE` to use a different source checkout.

Run from the ROUT repository root with a fresh kernel worktree and empty
output directory.

```sh
export SMT700_KERNEL_BUILD_ROOT=/path/to/case-sensitive/build
export SMT700_KERNEL_OUTPUT="$SMT700_KERNEL_BUILD_ROOT/out-midi"
./kernel/build-midi-kernel.sh \
  "$PWD"/kernel/0002-*.patch \
  "$PWD"/kernel/0003-*.patch \
  "$PWD"/kernel/0004-*.patch
```

The script applies patch 0001 first, then the patches supplied on the command
line. It checks the source and compiler revisions, the device configuration,
and the uncompressed-size trailer. The new kernel is
`$SMT700_KERNEL_OUTPUT/arch/arm/boot/zImage`.

The repacker preserves the ramdisk and original address fields, recalculates
the boot ID, and keeps the Samsung `SEANDROIDENFORCE` trailer. Validate it
against your original boot image before preparing a new one.

```sh
./kernel/repack-boot.py ORIGINAL_BOOT ORIGINAL_EXTRACTED_ZIMAGE CONTROL_BOOT
cmp ORIGINAL_BOOT CONTROL_BOOT
./kernel/repack-boot.py ORIGINAL_BOOT "$SMT700_KERNEL_OUTPUT/arch/arm/boot/zImage" CANDIDATE_BOOT
```

## Hardware result

Patch 0001 corrects the high-speed USB bulk descriptor. Patch 0002 traces
the legacy Exynos transfer path. Patch 0003 prevents the MIDI function from
activating its endpoints twice. Those changes exposed a transfer-resource
failure that still stalled MIDI input on the USB host.

Patch 0004 assigns persistent transfer resources after `DEPSTARTCFG(0)`.
With the full series, the SM-T700 booted LineageOS 21 in `midi,adb` mode and
macOS CoreMIDI received the CC 119 diagnostic and changing values on all
eight controls of the four-pad test app. The tested build allocates resources
for physical endpoints 0–20. EP10 IN (physical endpoint 21) remains untested.

## Diagnostic capture

Install the original four-pad app, select MIDI USB mode, and temporarily
enable **Rooted debugging** on the patched tablet. Set `ANDROID_SERIAL` to
the tablet shown by `adb devices`, then run the capture on a Mac.

```sh
ANDROID_SERIAL=YOUR_TABLET_SERIAL ./kernel/capture-midi-kernel-trace.sh
```

The script saves the CoreMIDI capture, Android log, kernel log, and MIDI
service state under `build/kernel-traces/`. Set `SMT700_TRACE_ROOT` to use
another location. The script returns ADB to non-root mode on exit.
