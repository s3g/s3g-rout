#!/usr/bin/env python3
"""Validate Mac editor captures and produce a self-contained, two-panel visual review."""
import argparse
import base64
import hashlib
import html
import json
import struct
import subprocess
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FACES = {"Regular": "IBMPlexMono", "Medium": "IBMPlexMono-Medm"}
PAIRS = """field perc-field.png
field perc-sound.png
field-recording live-path-capture.webp
mix perc-mix.png
sends perc-sends.png
eq perc-eq.png
engine perc-engine.png
amp perc-amp.png
filter perc-filter.png
tempo perc-bpm.png
browser perc-browser.png
medium-browser medium-browser.png
medium-linked medium-body.png
fx perc-fx.png
drum perc-fx-detail.png
high-pass-active high-pass.png
space perc-space.png
rings rings.webp
sample-field sample-field.webp
sample-field sample-sound.webp
sample-browser sample-browser.webp
sample-oneshot sample-engine.png
sample-slices sample-slice-edit.png
sample-brush sample-brush.webp
synth synth-field.png
synth-sound synth-sound.png
synth-browser synth-browse.png
synth-engine synth-engine.png
synth-amp synth-amp.png
synth-filter synth-filter.png
synth-tempo synth-bpm.png
synth-mix synth-mix.png
synth-sends synth-sends.png
synth-eq synth-eq.png
synth-fx synth-fx.png
lanes lanes.webp
lanes-xy lanes-xy.png
groups-motion groups.webp
scenes scenes-first.png
chains chain-list.png
chain-editor scenes-chain.png
clips control-clip.png
midi-assignments cc-assignments.webp"""
REQUIRED = set("""draw-live draw-armed draw-recording draw-loop transport-paused amp bank banks browser chain-duration chain-editor chains clipboard clips create
delay delay-division dj44 dj44-scales drum duck engine engines eq field files filter fx groups high-pass high-pass-active
insert-bypass insert-phaser insert-types inserts lanes lanes-xy medium-browser medium-linked medium-independent midi-add midi-assignments
midi-cc midi-channels midi-learn-fader midi-learn midi-target-mix midi-target mix mod-edit mod-map
mod-routes mod-wire output outputs-banks output-routing output-channel perc-link reverb rings scenes sends settings setup
space submixes synth-amp synth-browser synth-drive synth-engine synth-ensemble synth-eq synth-filter
synth-fx synth-mix synth-sends synth-sound synth-tempo synth tempo tempo-wait tempo-daw tempo-change""".split())


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def image(path, *args):
    return subprocess.check_output(["magick", str(path), *args])


def thumbnail(path):
    data = image(path, "-resize", "1317x450!", "-sampling-factor", "4:4:4", "-quality", "91", "jpg:-")
    return "data:image/jpeg;base64," + base64.b64encode(data).decode()


def audit(fmt, directory, log, build):
    counts = Counter()
    sizes = {w: set() for w in FACES}
    labels = []
    shrink = []
    faces = []
    errors = []
    for weight, ps in FACES.items():
        name = "IBMPlexMono-" + weight + ".ttf"
        original = (ROOT / "assets/fonts" / name).read_bytes()
        shipped = (build / "plugins" / ("s3g ROUT." + fmt) / "Contents/Resources/Fonts" / name).read_bytes()
        require(original == shipped, "Font differs from Thor asset " + name)
        faces.append((weight, ps, hashlib.sha256(shipped).hexdigest()))
    content = log.read_text()
    for line in content.splitlines():
        if line.startswith("ROUT_FONT "):
            _, weight, size, resolved, where = line.split()
            require(where == "bundle" and resolved == FACES[weight], line)
            sizes[weight].add(float(size))
        if not line.startswith("ROUT_LABEL "):
            continue
        fields = line.split(maxsplit=12)
        x, y, width, height, text, preferred, actual = map(float, fields[4:11])
        labels.append(line)
        if width + 0.11 < text + 4 or height < actual + 1 or min(x, y) < 0 or x+width > 1317.2 or y+height > 450.2:
            errors.append(line)
        if actual < preferred:
            shrink.append(fields[-1])
        counts[fields[11]] += 1
    print(fmt, len(labels), "labels,", len(shrink), "fitted,", len(errors), "out of bounds")
    require(not errors, "\n".join(errors[:12]))
    require(len(labels) >= 1000 and all(sizes.values()) and all(counts[w] for w in FACES), "Incomplete font log")
    require(("VST3 native editor attached" if fmt == "vst3" else "Two isolated instances") in content, "Missing host completion")
    captures = {p.stem: p for p in directory.glob("*.png")}
    required = REQUIRED | set("keyboard key-dj44 key-sends key-tempo key-setup key-submix key-banks daw daw-macro".split())
    if fmt == "clap":
        required.update("groups-motion groups-blend rings-marked rings-loop rings-half rings-exit learn-captured learn-saved sample-engine sample-field sample-brush sample-browser sample-repeat sample-oneshot sample-slices".split())
    require(required <= set(captures), "Missing screens " + str(required - set(captures)))
    for expected in ("CAPTURE ON", "TARGET", "LIVE", "● REC", "Ⅱ 1.8S", "Waiting for DAW audio", "LINK NODES ON", "LINK NODES OFF", "PEAK CUTOFF", "BANK ROUTING",
                     "MIDI LEARN", "MOD MAP", "AMP ADSR", "FILTER ADSR", "SENDS"):
        require(expected in content, "Control missing from draw log: " + expected)
    for expected in ("DAW BPM", "WAITING FOR DAW  /  120", "GLOBAL BPM  132.5",
                     "GLOBAL BPM  97.125", "XFADE OFF", "MAIN + BANKS", "Banks follow submix levels, mutes and crossfades, before shared FX.", "MAIN ONLY"):
        require(any(line.endswith(" " + expected) for line in labels), f"{fmt} missing {expected}")
    if fmt == "clap":
        for x, text in ((16, "XFADE 75%"), (700, "XFADE 25%"), (16, "IN SET"),
                        (16, "M1  FULL"), (19, "EXIT"), (16, "M1  1/2")):
            require(any(float(line.split()[4]) == x and line.endswith(" " + text)
                        for line in labels), f"Rings missing {text} at {x}")
    # The keyboard and pointer must open the same panel. Compare a fixed
    # heading area, avoiding moving meters, paths and the current bank name.
    shortcuts = {"key-dj44": "dj44", "key-tempo": "tempo", "key-sends": "sends",
                 "key-banks": "banks", "key-submix": "submixes"}
    for key, pointer in shortcuts.items():
        w = struct.unpack(">I", captures[key].read_bytes()[16:20])[0]
        # The shared BANK MIX heading includes the selected tab on row two.
        crop = f"{round(w*0.28)}x{round(w*106/1317)}" if key in ("key-banks", "key-submix") else f"{round(w*0.085)}x{round(w*60/1317)}"
        def heading(where):
            return image(captures[where], "-crop", crop+"+0+0", "+repage", "rgb:-")
        require(heading(key) == heading(pointer), f"{fmt} wrong editor for {key}")
    duplicates = [{"synth", "synth-sound"}, {"field", "field-active"}, {"key-setup", "setup"}]
    duplicates.extend({k, v} for k, v in shortcuts.items())
    seen = {}
    for name, path in captures.items():
        digest = hashlib.sha256(path.read_bytes()).digest()
        if digest in seen:
            require({name, seen[digest]} in duplicates, f"Repeated frame {name} / {seen[digest]}")
        seen[digest] = name
    resolutions = set()
    for path in captures.values():
        with path.open("rb") as stream:
            head = stream.read(24)
        require(head.startswith(b"\x89PNG\r\n\x1a\n"), str(path))
        w, h = struct.unpack(">II", head[16:])
        require(abs(w - 1317*h/450) < 1 and path.stat().st_size > 5000, str(path))
        resolutions.add((w, h))
    require(len(resolutions) == 1, "Use one size throughout a run")
    w, h = resolutions.pop()
    rows = "".join("<tr><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td>%d</td></tr>" %
                   (fmt.upper(), weight, ps, ", ".join("%g" % i for i in sorted(sizes[weight])), counts[weight])
                   for weight, ps, digest in faces)
    return captures, rows, (w, h), faces, len(shrink)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("build", type=Path)
    parser.add_argument("captures", type=Path, help="contains clap/, vst3/ and audit-{clap,vst3}.log")
    parser.add_argument("out", type=Path)
    parser.add_argument("--prefix", default="", help="optional capture directory prefix")
    args = parser.parse_args()
    data = {}
    rows = ""
    intro = []
    for fmt in ("clap", "vst3"):
        files, detail, dims, faces, fits = audit(fmt, args.captures / (args.prefix + fmt),
            args.captures / ("audit-" + fmt + ".log"), args.build)
        rows += detail
        intro.append("%s · %d captures at %d × %d · %d labels auto-sized" % (fmt.upper(), len(files), *dims, fits))
        with ThreadPoolExecutor(max_workers=4) as worker:
            data[fmt] = dict(zip(files, worker.map(thumbnail, files.values())))
    refs = []
    for line in PAIRS.splitlines():
        key, file = line.split()
        src = ROOT / "docs/images" / file
        w, h = map(int, image(src, "-format", "%w %h", "info:").split())
        lower = w/h < 1.4 and file != "live-path-capture.webp"
        require(key in data["clap"], key)
        crop = ("-gravity", "North", "-crop", f"{w}x{round(h*.533)}+0+0", "+repage") if file == "live-path-capture.webp" else ()
        jpg = image(src, *crop, "-resize", "800x450", "-sampling-factor", "4:4:4", "-quality", "93", "jpg:-")
        refs.append([key, file, lower, "data:image/jpeg;base64," + base64.b64encode(jpg).decode()])
    print(len(refs), "Thor references.", *intro)
    doc = """<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>ROUT · Thor and plugin review</title>
<style>body{background:#131614;color:#eaf0e5;font:15px/1.55 system-ui;margin:2% auto;padding:0 2%;max-width:1650px}
h1,h2{font-weight:500;letter-spacing:-.03em} small,summary,label,button,select{font:13px monospace}
h2,small,label,summary{color:#d8f1a6}button,select{background:#1d231e;color:inherit;border:1px solid #516356;padding:10px;max-width:100%}
button,summary,select{cursor:pointer}main{display:grid;grid-template-columns:1fr 1fr;gap:12px}article{min-width:0}
section{max-width:1050px}img{display:block;width:100%}figure{margin:6px 0;background:#0c0f0d;overflow:hidden}
table{border-collapse:collapse;width:100%;font:13px/1.6 monospace}td,th{padding:7px;text-align:left;border:1px solid #3a453b}
details{overflow:auto;padding:12px 0}p{color:#bac8bc}nav{display:flex;gap:8px;flex-wrap:wrap;margin:18px 0}summary{padding:5px 0}
#pair.lower{max-width:1080px}#pair img{height:auto}#pair figure{aspect-ratio:800/450}#pair.lower figure{aspect-ratio:517/450}
#pair #plugin{width:164.625%}#pair.lower #plugin{width:254.7389%;transform:translateX(-60.7441%)}
@media(max-width:760px){main{grid-template-columns:1fr}}button:focus,select:focus{outline:2px solid #d8f1a6}</style>
<small>S3G ROUT &nbsp; / &nbsp; MACOS &nbsp; / &nbsp; EDITOR REVIEW</small>
<h1>Thor and plugin screens</h1><section>
<p>SUMMARY</p>
<p>The left image comes from the Thor manual. The right shows the matching panel from a running plugin.
Use the arrow keys to step through the references. The captures have different saved sounds, gestures and playback positions.
Some manual images predate Inserts, the high-first EQ order, Duck Key in SYNTH and the Lead presets. The current Thor source takes precedence.
The Rings reference also predates the M1 and M2 crossfade readouts. Open the CLAP gallery for the live loop states. The tempo page adds a plugin-only source selector.</p>
</section><nav><select aria-label="Thor screen" id="refs"></select><button id="prev">← Previous</button><button id="next">Next →</button></nav>
<main id="pair"><article><label id="caption"></label><figure><img id="thor" alt="Thor manual"></figure></article>
<article><label id="view"></label><figure><img id="plugin" alt="Matching plugin panel"></figure></article></main>
<details open><summary>Font and label checks</summary><section><p>Both formats shipped the original Thor IBM Plex Mono files.
Core Text reported the following PostScript names. All measured panel labels fit their control bounds.
The counts cover distinct label samples logged per page. They exclude text drawn inside the vector field.
Thor uses Android system monospace on some field, Space and Rings labels. The plugin uses Plex Regular there.
System symbols and rasterization can vary.</p></section>
<table><tr><th>Format</th><th>Weight</th><th>Resolved face</th><th>Logical sizes</th><th>Labels</th></tr>ROWS</table>
<pre>DIGEST</pre></details>
<h2>Full editor captures</h2><section><p>Compare the native VST3 and CLAP editors at a common width. CLAP also exercises a sample project and incoming MIDI. The DAW handles device selection, MIDI ports and capture. These are individual test-host captures and visual references. They do not establish pixel identity.</p></section>
<nav><select id="formats" aria-label="Plugin screen"></select><button id="before">← Previous</button><button id="after">Next →</button></nav>
<div id="all"></div>
<script>const screens=DATA, refs=REFS, el=id=>document.getElementById(id);
function menu(id,names,b,a,render){
 const s=el(id); names.forEach((name,i)=>s.add(new Option((i+1)+' / '+names.length+'   '+name,i)));
 function step(d){s.selectedIndex=(s.selectedIndex+d+names.length)%names.length;render(s.selectedIndex)}
 el(b).onclick=()=>step(-1);el(a).onclick=()=>step(1);s.onchange=()=>render(s.selectedIndex);render(0);return step}
const step=menu('refs',refs.map(r=>r[1].split('.')[0].toUpperCase().replaceAll('-',' ')),'prev','next',i=>{
 const [key,file,lower,img]=refs[i];el('pair').className=lower?'lower':'';
 el('caption').textContent='THOR  /  '+file;el('view').textContent='CLAP  /  '+(lower?'CONTROL PANEL':'PERFORMANCE PANEL');
 el('thor').src=img;el('plugin').src=screens.clap[key]});
const all=Array.from(new Set(Object.values(screens).flatMap(Object.keys))).sort();
const flip=menu('formats',all,'before','after',i=>{el('all').replaceChildren();
 for(const f of ['vst3','clap']){const img=screens[f][all[i]];if(!img)continue;
 const label=document.createElement('label');label.textContent=f.toUpperCase()+'  /  '+all[i];
 const pic=document.createElement('img');pic.src=img;pic.alt=label.textContent;el('all').append(label,pic)}});
document.onkeydown=e=>{if(e.target.tagName=='SELECT')return; const n=e.key==='ArrowLeft'?-1:e.key==='ArrowRight'?1:0;
 if(n)(el('formats').getBoundingClientRect().top<innerHeight/2?flip:step)(n)};
</script></html>"""
    hashes = "\n".join(weight + "  " + digest for weight, ps, digest in faces)
    args.out.write_text(doc.replace("ROWS", rows).replace("DIGEST", hashes)
                        .replace("SUMMARY", html.escape("  /  ".join(intro)))
                        .replace("REFS", json.dumps(refs)).replace("DATA", json.dumps(data)))


if __name__ == "__main__":
    main()
