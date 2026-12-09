#!/bin/sh
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
BUILD_ROOT=${SMT700_KERNEL_BUILD_ROOT:-$SCRIPT_DIR/../build-kernel}
KERNEL_SOURCE=${SMT700_KERNEL_SOURCE:-$BUILD_ROOT/android_kernel_samsung_exynos5420}
TOOLCHAIN="$BUILD_ROOT/toolchains/arm-linux-androideabi-4.9"
OUTPUT=${SMT700_KERNEL_OUTPUT:-$BUILD_ROOT/out-midi-512}
PATCH_FILE="$SCRIPT_DIR/0001-usb-gadget-f_midi-use-512-byte-high-speed-bulk-packets.patch"
EXTRA_PATCH=${SMT700_KERNEL_EXTRA_PATCH:-}
EXTRA_PATCHES=${SMT700_KERNEL_EXTRA_PATCHES:-}
HOST_TOOLS="$SCRIPT_DIR/host-tools"

EXPECTED_KERNEL_COMMIT=ece5708530bb80a85b26edeee568733b14740239
EXPECTED_TOOLCHAIN_COMMIT=9aa1ef21f0105883a7ec90c19a1e2f03b4dce937

if [ "$(git -C "$KERNEL_SOURCE" rev-parse HEAD)" != "$EXPECTED_KERNEL_COMMIT" ]; then
	echo "Unexpected kernel revision" >&2
	exit 1
fi

if [ "$(git -C "$TOOLCHAIN" rev-parse HEAD)" != "$EXPECTED_TOOLCHAIN_COMMIT" ]; then
	echo "Unexpected toolchain revision" >&2
	exit 1
fi

apply_patch_once() {
	patch_path=$1
	if git -C "$KERNEL_SOURCE" apply --reverse --check "$patch_path" >/dev/null 2>&1; then
		echo "Patch is already applied: $patch_path"
	elif git -C "$KERNEL_SOURCE" apply --check "$patch_path"; then
		git -C "$KERNEL_SOURCE" apply "$patch_path"
	else
		echo "Kernel tree cannot accept patch: $patch_path" >&2
		exit 1
	fi
}

apply_patch_once "$PATCH_FILE"
if [ -n "$EXTRA_PATCH" ]; then
	apply_patch_once "$EXTRA_PATCH"
fi
for patch_path in $EXTRA_PATCHES; do
	apply_patch_once "$patch_path"
done
for patch_path in "$@"; do
	apply_patch_once "$patch_path"
done

if [ -e "$OUTPUT/arch/arm/boot/zImage" ] || [ -e "$OUTPUT/vmlinux" ]; then
	echo "Refusing to reuse populated kernel output: $OUTPUT" >&2
	echo "Set SMT700_KERNEL_OUTPUT to a new empty path" >&2
	exit 1
fi

mkdir -p "$OUTPUT"

CROSS_COMPILE="$TOOLCHAIN/bin/arm-linux-androideabi-"
HOST_CFLAGS="-Wall -Wmissing-prototypes -Wstrict-prototypes -O2 -fomit-frame-pointer -I$BUILD_ROOT/host-include"

env PATH="$HOST_TOOLS:$PATH" \
	KBUILD_BUILD_USER=nobody \
	KBUILD_BUILD_HOST=android-build \
	KBUILD_BUILD_VERSION=1 \
	KBUILD_BUILD_TIMESTAMP='Wed Oct 7 15:04:04 CEST 2026' \
	gmake -C "$KERNEL_SOURCE" O="$OUTPUT" ARCH=arm CROSS_COMPILE="$CROSS_COMPILE" \
	HOSTCC='clang -arch x86_64' HOSTCXX='clang++ -arch x86_64' \
	HOSTCFLAGS="$HOST_CFLAGS" HOSTLDFLAGS='-Wl,-no_pie' \
	lineageos_klimtwifi_defconfig

CONFIG_HASH=$(LC_ALL=C sort "$OUTPUT/.config" | shasum -a 256 | awk '{print $1}')
EXPECTED_CONFIG_HASH=0ed495c2606902e1051677c6a75b2f31a6eb382c0e4c275b7a8c2c7069525a65
if [ "$CONFIG_HASH" != "$EXPECTED_CONFIG_HASH" ]; then
	echo "Generated config does not match the running SM-T700 config" >&2
	exit 1
fi

env PATH="$HOST_TOOLS:$PATH" \
	KBUILD_BUILD_USER=nobody \
	KBUILD_BUILD_HOST=android-build \
	KBUILD_BUILD_VERSION=1 \
	KBUILD_BUILD_TIMESTAMP='Wed Oct 7 15:04:04 CEST 2026' \
	gmake -C "$KERNEL_SOURCE" -j8 O="$OUTPUT" ARCH=arm CROSS_COMPILE="$CROSS_COMPILE" \
	HOSTCC='clang -arch x86_64' HOSTCXX='clang++ -arch x86_64' \
	HOSTCFLAGS="$HOST_CFLAGS" HOSTLDFLAGS='-Wl,-no_pie' \
	zImage

ZIMAGE="$OUTPUT/arch/arm/boot/zImage"
IMAGE="$OUTPUT/arch/arm/boot/Image"
PIGGY="$OUTPUT/arch/arm/boot/compressed/piggy.lzma"
IMAGE_SIZE=$(/usr/bin/stat -f '%z' "$IMAGE")
TRAILER_SIZE=$(tail -c 4 "$PIGGY" | od -An -tu4 | tr -d ' ')
if [ "$TRAILER_SIZE" != "$IMAGE_SIZE" ]; then
	echo "Invalid zImage uncompressed-size trailer" >&2
	exit 1
fi

echo "Built $ZIMAGE"
echo "Config SHA-256: $CONFIG_HASH"
echo "Uncompressed size trailer: $TRAILER_SIZE"
shasum -a 256 "$ZIMAGE"
