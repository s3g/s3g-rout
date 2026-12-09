#!/usr/bin/env python3
"""Replace the kernel in a legacy Android boot image without changing ramdisk."""

from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import struct
import sys


BOOT_MAGIC = b"ANDROID!"
ID_OFFSET = 576
ID_SIZE = 32


def align(value: int, page_size: int) -> int:
    return (value + page_size - 1) // page_size * page_size


def boot_id(kernel: bytes, ramdisk: bytes, second: bytes, dt: bytes) -> bytes:
    digest = hashlib.sha1()
    for payload in (kernel, ramdisk, second, dt):
        digest.update(payload)
        digest.update(struct.pack("<I", len(payload)))
    return digest.digest()


def parse_boot(image: bytes) -> dict[str, object]:
    if image[:8] != BOOT_MAGIC:
        raise ValueError("not a legacy Android boot image")

    (
        kernel_size,
        kernel_addr,
        ramdisk_size,
        ramdisk_addr,
        second_size,
        second_addr,
        tags_addr,
        page_size,
        dt_size,
    ) = struct.unpack_from("<9I", image, 8)

    if page_size < 512 or page_size & (page_size - 1):
        raise ValueError(f"invalid page size: {page_size}")
    if len(image) < page_size or ID_OFFSET + ID_SIZE > page_size:
        raise ValueError("boot header is truncated")

    kernel_offset = page_size
    ramdisk_offset = kernel_offset + align(kernel_size, page_size)
    second_offset = ramdisk_offset + align(ramdisk_size, page_size)
    dt_offset = second_offset + align(second_size, page_size)
    payload_end = dt_offset + align(dt_size, page_size)
    if payload_end > len(image):
        raise ValueError("boot payload is truncated")

    def segment(offset: int, size: int) -> bytes:
        return image[offset : offset + size]

    return {
        "header": image[:page_size],
        "kernel": segment(kernel_offset, kernel_size),
        "ramdisk": segment(ramdisk_offset, ramdisk_size),
        "second": segment(second_offset, second_size),
        "dt": segment(dt_offset, dt_size),
        "trailing": image[payload_end:],
        "page_size": page_size,
        "kernel_addr": kernel_addr,
        "ramdisk_addr": ramdisk_addr,
        "second_addr": second_addr,
        "tags_addr": tags_addr,
    }


def padded(payload: bytes, page_size: int) -> bytes:
    return payload + bytes(align(len(payload), page_size) - len(payload))


def repack(original: bytes, replacement_kernel: bytes) -> tuple[bytes, dict[str, object]]:
    parts = parse_boot(original)
    old_kernel = parts["kernel"]
    ramdisk = parts["ramdisk"]
    second = parts["second"]
    dt = parts["dt"]
    page_size = parts["page_size"]
    assert isinstance(old_kernel, bytes)
    assert isinstance(ramdisk, bytes)
    assert isinstance(second, bytes)
    assert isinstance(dt, bytes)
    assert isinstance(page_size, int)

    recorded_id = parts["header"][ID_OFFSET : ID_OFFSET + 20]
    expected_id = boot_id(old_kernel, ramdisk, second, dt)
    if recorded_id != expected_id:
        raise ValueError(
            "original boot ID does not match its payload; refusing to repack"
        )

    header = bytearray(parts["header"])
    struct.pack_into("<I", header, 8, len(replacement_kernel))
    new_id = boot_id(replacement_kernel, ramdisk, second, dt)
    header[ID_OFFSET : ID_OFFSET + ID_SIZE] = new_id + bytes(ID_SIZE - len(new_id))

    result = b"".join(
        (
            bytes(header),
            padded(replacement_kernel, page_size),
            padded(ramdisk, page_size),
            padded(second, page_size),
            padded(dt, page_size),
            parts["trailing"],
        )
    )
    details = {
        "old_kernel_size": len(old_kernel),
        "new_kernel_size": len(replacement_kernel),
        "ramdisk_size": len(ramdisk),
        "page_size": page_size,
        "trailing": parts["trailing"],
        "old_id": recorded_id.hex(),
        "new_id": new_id.hex(),
    }
    return result, details


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("original_boot", type=Path)
    parser.add_argument("replacement_kernel", type=Path)
    parser.add_argument("output_boot", type=Path)
    args = parser.parse_args()

    original = args.original_boot.read_bytes()
    replacement = args.replacement_kernel.read_bytes()
    result, details = repack(original, replacement)

    if args.output_boot.exists():
        raise FileExistsError(f"refusing to overwrite {args.output_boot}")
    args.output_boot.parent.mkdir(parents=True, exist_ok=True)
    with args.output_boot.open("xb") as output:
        output.write(result)
        output.flush()
        os.fsync(output.fileno())

    print(f"output={args.output_boot}")
    print(f"boot_size={len(result)}")
    print(f"kernel_size={details['new_kernel_size']}")
    print(f"ramdisk_size={details['ramdisk_size']}")
    print(f"page_size={details['page_size']}")
    print(f"boot_id={details['new_id']}")
    print(f"trailing={details['trailing']!r}")
    print(f"sha256={hashlib.sha256(result).hexdigest()}")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError) as error:
        print(f"error: {error}", file=sys.stderr)
        sys.exit(1)
