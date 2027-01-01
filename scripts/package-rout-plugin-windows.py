#!/usr/bin/env python3
"""Build the Windows x64 archive and test its extracted binaries before delivery."""
import argparse
import hashlib
import math
import os
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import wave
import zipfile

ROOT = Path(__file__).resolve().parents[1]
RUNTIME = "s3g-ROUT-Core"
LIBRARIES = ("routcore.dll", "rout_drums.dll")
CLAP = Path("CLAP/s3g ROUT/s3g ROUT.clap")
VST3 = Path("VST3/s3g ROUT.vst3/Contents/x86_64-win/s3g ROUT.vst3")


def check_dll(path):
    with path.open("rb") as fp:
        if fp.read(2) != b"MZ":
            raise ValueError(f"Missing DOS header in {path}")
        fp.seek(60)
        fp.seek(struct.unpack("<I", fp.read(4))[0])
        header = fp.read(26)
        if (len(header) != 26 or header[:6] != b"PE\0\0\x64\x86" or
                not header[23] & 0x20 or header[24:26] != b"\x0b\x02"):
            raise ValueError(f"Expected x64 PE32+ DLL in {path}")


def runtime_files(root):
    files = [Path(name) for name in LIBRARIES]
    for name in LIBRARIES:
        check_dll(root / name)
    for directory in ("Fonts", "Licenses"):
        files.extend(p.relative_to(root) for p in sorted((root / directory).rglob("*")) if p.is_file())
    for required in ("Fonts/IBMPlexMono-Regular.ttf", "Fonts/IBMPlexMono-Medium.ttf",
                     "Licenses/GraalVM/LICENSE_NATIVEIMAGE.txt", "Licenses/ROUT.txt",
                     "Licenses/Thru-Reverb-LICENSE.txt", "Licenses/IBM-Plex.txt",
                     "Licenses/CLAP.txt", "Licenses/clap-wrapper.txt",
                     "Licenses/VST3.txt", "Licenses/VSTGUI.txt"):
        if not (root / required).stat().st_size:
            raise ValueError(f"Empty resource {root / required}")
    if not any(p.parts[:3] == ("Licenses", "GraalVM", "legal") for p in files):
        raise ValueError(f"Missing GraalVM notices in {root}")
    return {p: hashlib.sha256((root / p).read_bytes()).digest() for p in files}


def assemble(archive, clap, vst3):
    if clap.name != CLAP.name or vst3.parts[-4:] != VST3.parts[-4:]:
        raise ValueError(f"Unexpected CLAP or VST3 layout: {clap}, {vst3}")
    expected = None
    with zipfile.ZipFile(archive, "x", zipfile.ZIP_DEFLATED) as z:
        for source, destination in ((clap, CLAP), (vst3, VST3)):
            check_dll(source)
            runtime = source.parent / RUNTIME
            files = runtime_files(runtime)
            if expected is not None and expected != files:
                raise ValueError("CLAP and VST3 runtime files differ")
            expected = files
            z.write(source, Path(archive.stem) / destination)
            for path in files:
                z.write(runtime / path, Path(archive.stem) / destination.parent / RUNTIME / path)
        for filename in ("LICENSE", "THIRD_PARTY_NOTICES.md"):
            z.write(ROOT / filename, Path(archive.stem) / filename)
        z.write(ROOT / "plugin/windows/START HERE.txt", Path(archive.stem) / "START HERE.txt")


def check_extracted(archive, core, transport, vst):
    work = archive.parent / "smoke"
    work.mkdir()
    with zipfile.ZipFile(archive) as z:
        z.extractall(work)
    directory = work / archive.stem
    runtime = (directory / CLAP).parent / RUNTIME
    # A short test signal for ROUT's sample import and state round-trip.
    sample = work / "sample.wav"
    with wave.open(str(sample), "wb") as wav:
        wav.setparams((1, 2, 48000, 0, "NONE", "NONE"))
        wav.writeframes(b"".join(struct.pack("<h", int(15000 * math.sin(i * .1))) for i in range(2400)))
    # Only the C regression links the import library. Give each plug-in host
    # its normal PATH so a missing sidecar cannot be hidden by this test.
    env = dict(os.environ, PATH=str(runtime) + os.pathsep + os.environ["PATH"])
    subprocess.run([core, runtime / "rout_drums.dll", work, work / "test.routproject", sample],
                   cwd=work, env=env, check=True)
    state = work / "test-daw-state.zip"
    for host, binary in ((transport, CLAP), (vst, VST3)):
        subprocess.run([host, directory / binary, state], cwd=work, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("clap", "vst3", "output", "core_test", "transport_test", "vst3_test"):
        parser.add_argument(arg, type=lambda p: Path(p).resolve())
    args = parser.parse_args()
    cmake = (ROOT / "plugin/CMakeLists.txt").read_text(encoding="utf-8")
    version = re.search(r"project\(RoutPlugin VERSION ([\d.]+)", cmake).group(1)
    name = f"s3g-ROUT-plugin-{version}-Windows-x64-experimental.zip"
    args.output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.output.parent) as temp:
        candidate = Path(temp) / name
        assemble(candidate, args.clap, args.vst3)
        check_extracted(candidate, args.core_test, args.transport_test, args.vst3_test)
        digest = hashlib.sha256(candidate.read_bytes()).hexdigest()
        candidate.replace(args.output / name)
        (args.output / (name + ".sha256")).write_bytes(f"{digest}  {name}\n".encode("ascii"))
        print(f"Verified {name}  SHA-256 {digest}")


if __name__ == "__main__":
    main()
