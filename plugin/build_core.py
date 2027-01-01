#!/usr/bin/env python3
"""Build the Thor instrument as a native shared library for one host architecture."""
import argparse
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import sys

here = Path(__file__).resolve().parent
repo = here.parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("output", type=Path)
parser.add_argument("--android-jar", type=Path, default=os.environ.get("ANDROID_JAR"))
args = parser.parse_args()
out = args.output.resolve()
out.mkdir(parents=True, exist_ok=True)
jdk = Path(os.environ["JAVA_HOME"])
windows = sys.platform == "win32"
if not windows and sys.platform != "darwin":
    parser.error("Supported hosts are macOS and Windows x64")
android_home = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
                    or Path.home() / "Library/Android/sdk")
android = (args.android_jar or android_home / "platforms/android-34/android.jar").resolve()
if not Path(android).is_file():
    parser.error("Set ANDROID_JAR to the Android SDK platform android.jar (compile-time only)")
package = Path("com/s3g/midixy")
source = repo / "src" / package
generated = out / "generated" / package
generated.mkdir(parents=True, exist_ok=True)

# Compile the same library that Thor uses. Substitute only its platform file,
# logging and library-loading calls. Project validation and the audio codec stay shared.
scene = (source / "RoutSceneLibrary.java").read_text(encoding="utf-8")
for old, new in [
        ("import android.util.AtomicFile;", ""), ("import android.util.Log;", ""),
        ("AtomicFile", "PluginAtomicFile"), ("new ZipEntry(", "PluginZip.entry(")]:
    if old not in scene:
        raise SystemExit("Review the ROUT platform adapter after a scene library change: " + old)
    scene = scene.replace(old, new)
scene = re.sub(r'Log\.w\("S3GROUT", (.*), \w+\);', r'System.err.println(\1);', scene)
# Project contents stay byte-compatible with Thor. Only DAW snapshots
# carry the instance-specific output preference in a standard ZIP comment.
opening = "try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {"
if opening not in scene[scene.index("    void exportProject("):]:
    raise SystemExit("Check ROUT project archive adapter")
scene = scene.replace("final class RoutSceneLibrary {", "final class RoutSceneLibrary { String pluginComment; RoutSceneLibrary archiveReader() { return new RoutSceneLibrary(files); }")
scene = scene.replace(opening, opening + " if (pluginComment!=null) zip.setComment(pluginComment);", 1)
# Batch small point/parameter writes before compression. Keep ZIP boundaries
# identical to the Thor project format and flush the batch at each boundary.
start = scene.index("    void exportProject(")
end = scene.index("    Project importProject(", start)
export = scene[start:end]
if export.count("new DataOutputStream(zip)") != 1 or export.count("zip.closeEntry();") != 4:
    raise SystemExit("Review project stream buffering")
export = export.replace("new DataOutputStream(zip)", "new DataOutputStream(new BufferedOutputStream(zip, 65536))")
export = export.replace("zip.closeEntry();", "out.flush(); zip.closeEntry();")
scene = scene[:start] + export + scene[end:]
(generated / "RoutSceneLibrary.java").write_text(scene, encoding="utf-8")
drums = (source / "RoutNativeDrums.java").read_text(encoding="utf-8")
loader = 'System.loadLibrary("rout_drums")'
if drums.count(loader) != 1:
    raise SystemExit("Review the native drum library loader")
(generated / "RoutNativeDrums.java").write_text(drums.replace(loader, 'System.load(System.getProperty("s3g.rout.drums"))'), encoding="utf-8")
# Use the shipping Thor vector renderers, including their hit testing and projection.
# Adapt the small drawing API at compile time so the plugin has no Android dependency.
for name in ("RoutPercussionField", "RoutSynthField", "GestureRingsView", "GestureSpaceView", "RoutSliceEditor", "RoutHighPassPlot"):
    ui = (source / (name + ".java")).read_text(encoding="utf-8")
    ui = re.sub(r"import android\.[^;]+;\n", "", ui)
    ui = ui.replace("package com.s3g.midixy;", "package com.s3g.midixy;\nimport com.s3g.midixy.ThorCanvas.*;")
    ui = ui.replace("PanelStyle.", "ThorCanvas.PanelStyle.").replace("android.os.SystemClock.uptimeMillis()", "drawTime")
    if name == "RoutSliceEditor":
        # The native editor supplies pointer, wheel and zoom controls. The marker,
        # viewport, waveform, undo and audition code stays in the Thor class.
        start = ui.index("        pinch = new ScaleGestureDetector")
        end = ui.index("        pinch.setQuickScaleEnabled(false);", start)
        ui = ui[:start] + ui[end + len("        pinch.setQuickScaleEnabled(false);"):]
        ui = ui.replace("private final ScaleGestureDetector pinch;", "").replace("pinch.onTouchEvent(event);", "")
        ui = ui.replace("SystemClock.uptimeMillis()", "drawTime")
    (generated / (name + ".java")).write_text(ui, encoding="utf-8")
activity = (source / "GestureActivity.java").read_text(encoding="utf-8")
def method_section(first, after):
    start = activity.index(first, activity.index("private final class SurfaceView extends View"))
    return activity[start:activity.index(after, start)]
trace = method_section("        private void drawPath(Canvas", "        private float normalizedX(")
field = (here / "thor-field.java.in").read_text(encoding="utf-8").replace("/* THOR PATH PAINTER */", trace)
(generated / "PluginField.java").write_text(field, encoding="utf-8")
# The same page catalog and waveform / trim handlers are compiled on both platforms.
sample_pages = activity[activity.index("    private enum SamplePage {"):activity.index("    private enum SynthEffect")]
controls = activity[activity.index("        private RoutSampler.Control[] controls(boolean sliced)"):activity.index("        void refresh()", activity.index("        private RoutSampler.Control[] controls(boolean sliced)"))]
controls = controls.replace("private RoutSampler.Control[] controls(boolean sliced)", "static RoutSampler.Control[] controls(RoutSampler sampler, int zone, SamplePage page, boolean sliced)")
sample_range = activity[activity.index("    private final class SampleRangeView extends View"):activity.index("    private TextView sampleFileLabel")]
sample_range = sample_range.replace("private final class SampleRangeView", "final class SampleRangeView")
sample_range = sample_range.replace("super(GestureActivity.this)", "super(new Context())").replace("sampleNodePanel == null", "!current(this)").replace("sampleNodePanel.editTrim", "editTrim")
sample_range = sample_range.replace("PanelStyle.", "ThorCanvas.PanelStyle.")
per_sample = (here / "thor-sample.java.in").read_text(encoding="utf-8").replace("/* SAMPLE PAGES */", sample_pages.replace("private enum", "enum")).replace("/* PAGE FIELDS */", controls).replace("/* RANGE VIEW */", sample_range)
(generated / "PluginSample.java").write_text(per_sample, encoding="utf-8")
classes = out / "classes"
classes.mkdir(exist_ok=True)
def run(args):
    subprocess.run([str(a) for a in args], cwd=out, check=True)
run([jdk / "bin" / ("javac.exe" if windows else "javac"), "-encoding", "UTF-8", "-classpath", android,
     "-sourcepath", os.pathsep.join(map(str, [out / "generated", here / "java", repo / "src"])),
     "-d", classes, here / "java" / package / "PluginBridge.java", *generated.glob("*.java")])
if windows:
    run(["cl", "/nologo", "/LD", "/MT", "/utf-8", "/O2", "/std:c++17", "/EHsc", "/D_USE_MATH_DEFINES", "/DNOMINMAX",
         "/I" + str(jdk / "include"), "/I" + str(jdk / "include/win32"),
         repo / "native/RoutNativeDrums.cpp", "/link", "/OUT:" + str(out / "rout_drums.dll")])
else:
    arch = subprocess.check_output(["lipo", "-archs", jdk / "bin/java"], text=True).strip()
    if arch not in ("arm64", "x86_64"):
        parser.error("Use a single-architecture GraalVM distribution")
    run(["clang++", "-arch", arch, "-mmacosx-version-min=15.0", "-O2", "-std=c++17", "-dynamiclib",
         "-I" + str(jdk / "include"), "-I" + str(jdk / "include/darwin"), repo / "native/RoutNativeDrums.cpp",
         "-o", out / "librout_drums.dylib"])
image = jdk / "bin" / ("native-image.cmd" if windows else "native-image")
run([image, "-J-Xmx4g", "--parallelism=4", "-H:TempDirectory=" + str(out / "tmp"), "--shared",
     "--no-fallback", "-O1", "-march=compatibility", "--initialize-at-run-time=com.s3g.midixy.RoutNativeDrums",
     "-cp", classes, "-o", out / ("routcore" if windows else "libroutcore")])
if windows:
    for required in ("routcore.dll", "rout_drums.dll", "routcore.h", "routcore.lib"):
        if not (out / required).is_file():
            raise SystemExit(f"Missing Windows core output {required} in {out}")
licenses = out / "Licenses/GraalVM"
licenses.mkdir(parents=True, exist_ok=True)
shutil.copyfile(jdk / "LICENSE_NATIVEIMAGE.txt", licenses / "LICENSE_NATIVEIMAGE.txt")
# Some JDK notices are read-only. Replace changed generated files via a temporary
# sibling so incremental builds work with the original license permissions.
def copy_notice(source, destination):
    dest = Path(destination)
    if dest.is_file() and dest.read_bytes() == Path(source).read_bytes():
        return destination
    temp = dest.with_suffix(dest.suffix + ".tmp")
    shutil.copyfile(source, temp)
    temp.replace(dest)
    return destination

shutil.copytree(jdk / "legal", licenses / "legal", dirs_exist_ok=True, copy_function=copy_notice)
