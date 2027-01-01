# s3g ROUT plugin

[Illustrated plugin manual](https://s3g.github.io/s3g-rout/plugin.html) · [Project exchange](https://s3g.github.io/s3g-rout/projects.html#exchange) · [Build and test](#build-and-test)

The VST3 and CLAP plugin puts ROUT’s field and control panel side by side. Each plugin instance has its own eight banks, scene library, mixer and transport. The path engine, percussion voices, synth voices, WAV playback and project codec come from the Thor app.

The editor opens at 1317 × 450. Drag a corner to resize both screens together. The performance screen on the left keeps Thor’s 16:9 proportions and the control panel on the right keeps its 31:27 proportions. To compare ROUT and FIZR at the same text size, set their windows to the same height.

## First path

1. Insert **s3g ROUT** as a stereo instrument. In REAPER, enable the track’s input monitoring to play while the DAW transport is stopped.
2. **Bank A → PERC → Field** opens with six strike zones. With **Capture Off**, drag through the zones to play. Click **Capture Off** to arm recording, draw a path, and release to loop it. The matching playhead button pauses and resumes that path.
3. Use **Field**, **Rings** and **Space** on the right panel to switch the performance view on the left. Drag a ring to scrub. Click a path tile to select it. In PERC and SAMPLE, the separate **N1–N6** row selects the sound to edit.
4. Open **PERC → Mix** for pan, levels, mute and solo. **EQ**, **Ins** and **Sends** open the corresponding node controls. For bank levels and crossfading, open **Bank A → Mix All → Banks / Submixes**.
5. Open **Sound → Browse Sounds**, choose an engine and preset, audition, then **Load**. **Edit N1** opens the hit and envelope pages. In SAMPLE, choose **Oneshot** or **Slicer** and **Load Node WAV** or **Load Bank WAV**. A node WAV takes priority. Choose **Use Bank WAV** to return the selected node to the shared source. **Slice Edit** opens the waveform, slice markers, zoom, audition, undo and map controls. **Apply** commits the draft to its sample source. **Save WAV Copy** writes a marked WAV.
6. In SYNTH, switch between **Draw** and **Keys** on the Sound page. Open **BPM → PERC Link** on a path to follow a recorded PERC phrase.

## Direct touch in CLAP and VST3

On a touchscreen, use one finger per stroke in **Field → Path**. With Capture on, overlapping strokes use separate free paths (up to six). Each path ends when its finger lifts. Undo removes the overlapping take together. You can also draw while adjusting an available slider on the right.

- In **Rings**, use a different finger for each recorded ring. Lift one to leave the others under your fingers.
- In **Groups**, drag with one finger to move an assigned group. Spread or pinch two fingers to scale it and twist to rotate it. Lift one finger to keep moving the group. **Controls** with Capture on records the motion.
- Lift before changing banks, pages or recording mode. **Space**, cell placement and individual path control edits take one gesture at a time.

The editor tracks up to ten direct contacts per instance with AppKit on macOS 27 and Windows pointer input. The host must forward direct touch to the embedded editor. A trackpad or a host that sends only mouse events retains mouse operation. Physical touchscreen and pen behavior in DAWs still needs verification.

## Drawing and Capture

- Choose **Field → Path**. Click an empty P1–P6 tile to target it. With **Capture Off** the stroke plays live and fades. Arm **Capture On** to keep it. The tile shows **REC** during the stroke and its duration after release. A path must last at least 80 ms. If the selected path already contains a loop, ROUT uses the next free slot. Clear a path first if all six are full.
- **Setup → Settings → Draw Pressure / Z** defaults to **Motion / Pen**. Slow mouse strokes broaden the line and increase contact, fast strokes narrow it. A supported pen can supply pressure from a Mac tablet event or Windows pen input. **Fixed 65%** keeps Z constant on new strokes. Existing recordings keep their original pressure.
- In **SYNTH → Keys**, play several notes with Capture on. Click Capture again to finish the phrase, including any gap after the last release. **PERC Link** uses its source phrase clock and needs audio processing to advance.
- To move an existing loop, select its tile, switch **Path** to **Controls** and arm Capture. Drag on the field for XY or **Shift-drag** for scale and rotation. Switching between Path and Controls keeps ordinary Capture armed. Finish a Keys or linked take before switching.
- You can draw paths and capture unlinked notes even if the DAW stops processing the instrument. **Waiting for DAW audio** means the take can be stored, but ROUT needs audio blocks to sound and advance playback. Monitor the instrument track or start the DAW. A new path can play while earlier paths remain paused.

## Move paths together

In **Groups**, select G1–G4 and click recorded path traces above the playheads to assign them. Click a trace again to remove it. **Unassign** removes every member of the selected group.

- On the **Field**, drag to move the group. **Shift-drag** right or left to rotate around the group center, up to enlarge or down to shrink. Diagonal moves combine rotation and scale.
- You can also drag on either timeline without a modifier. The top timeline controls scale and angle. The bottom one controls X and Y. You can keep dragging outside the box.
- For a repeating gesture, choose **Controls** in the footer, turn **Capture** on, then drag. The first pass sets the duration. Overdub the other axes on the next pass, then turn Capture off. **Play/Pause**, **Clear**, **Rate** and direction affect the motion. Clear preserves the paths.
- Choose **Blend** to interpolate two assigned paths. Click **From** and **To** to cycle through members, then drag **Mix**. Choose **Motion** to return.

## Keyboard and DAW controls

Click inside the editor and press **K** for the key list. **M** opens Mixer, **S** Sends, **I** Inserts, **F** FX, **B** Browse, **E** Edit, **L** Scenes, **C** Control Clip and **U** Setup. Use **G** for the crossfader and Submixes, **T** for Tempo and **J** for DJ44.

Press **D** for **Setup → Settings → DAW**. Enable MIDI Program Change on channel 1 to recall scenes in the order shown in Scenes. Program 0 recalls the first scene. Choose immediate, quarter-note or bar launches, reset playing paths and Control Clips on host Play, or fit Control Clips to 1, 2, 4, 8 or 16 beats. The defaults preserve immediate launches, resume and stored clip durations.

Click a label under **Macro 1–8** to assign a target, then move or automate the macro. **FX Outs** adds Drum Bus on 19–20, Delay on 21–22 and Reverb on 23–24, independently of bank outputs. The complete mix stays on 1–2. The DAW session stores these choices per instance.

## MIDI, transport and automation

- Play MIDI notes 36–41 to strike the selected PERC or SAMPLE bank’s six nodes. SYNTH accepts pitched notes and Note Off.
- In **Setup → MIDI I/O**, click **Internal** to cycle through MIDI Note, Both and Internal. Route the plugin’s MIDI output to a receiving instrument in a host that forwards instrument output events. In a MIDI CC bank, choose 7-bit or paired 14-bit output, toggle Spatial, edit CC Assignments and inspect MIDI Monitor. Channels sets Notes, Path CC and Spatial CC independently for all eight banks. CC Output switches among DAW MIDI, Internal and Both. The DAW routes ordinary MIDI. The optional DJ44 connection uses its own port.
- DAW Play and Stop start or pause the paths. A saved DAW session restored with the host stopped holds the enabled paths until you press **RUN** next to **Field / Rings / Space** or start the DAW. **RUN** becomes **PAUSE** while paths are playing. Use it to compose locally, including while the host stays stopped. The next DAW Play or Stop transition takes control again. Keep the track processing audio. If **Waiting for DAW audio** appears, enable monitoring or arm the track in REAPER.
- Open **BPM** in PERC, SAMPLE or SYNTH. **Internal** is the default and lets you edit the scene tempo. **DAW BPM** follows host tempo changes across all banks, including fractional BPM, within ROUT’s 30–300 BPM range. The global slider becomes a readout. Path rates and PERC Link still apply.
- **Waiting for DAW** means the host has yet to send a valid tempo. ROUT uses the scene tempo until it receives one, then holds the last valid value between updates. Switching back to **Internal** restores the current scene’s own tempo. The DAW saves this choice per instance. Thor projects keep the internal tempo.
- This setting follows tempo only. It preserves the path phase through tempo changes and leaves Play and Stop behavior unchanged. Moving the DAW playhead does not reposition ROUT paths.
- In **Bank → Mix All → Submixes**, assign banks to Mix 1 or Mix 2. **Rings** shows the crossfader position on each side. A setting of 25% reads 75% on M1 and 25% on M2. Both sides read **XFADE OFF** when bypassed. These percentages describe position, before mix levels and the equal-power fade curve.
- In **Rings**, click **IN** to mark the playing paths of one mix, then **OUT** to start the loop. Click **EXIT** to release it. **Restart** brings the captured loop back, and **½** and **×2** change its length. **Full** means the original duration. **Rewind** returns the group’s paths to their start.
- **Main level**, **Bus 1 level**, **Bus 2 level** and **Crossfader** are DAW automation parameters. Bus assignments and crossfader enable are part of the ROUT scene.
- Each instance renders on its own worker. With host blocks up to 512 samples at 48 kHz, ROUT reports 512 samples of latency (10.7 ms). Higher rates and larger host blocks can increase this. The latency is fixed on activation. Offline renders wait for the same scheduler.
- **Setup → Settings** shows latency in samples and the longest worker render in microseconds. **Late Blocks** counts missed output deadlines. **Dropped Blocks** counts work lost before submission or when rendering fails. **Event Overflow** counts events that did not fit. Click **Reset Counters** before a test.
- During DAW saves and project export ROUT takes a snapshot and writes the archive on a separate thread. Allow time for large WAV files. The host can still wait for the completed archive.

## Faderfox DJ44

1. Connect the DJ44 over USB. Use setup **4**, decks A/B, FX 1/2, hotcues 1–4, momentary CC buttons and relative encoders. Leave the DJ44 out of the DAW track's MIDI inputs and outputs. If the DAW has exclusive access to the DJ44, release both ports there. Other controllers, notes and MIDI Learn keep using the track.
2. Open **Setup → DJ44**. The button is also visible on the **MIDI I/O** page. Switch **DJ44 ON**. ROUT looks for a single connected DJ44. The direct connection starts off on each new instance. Enable it on one instance at a time. Turn it off there before enabling it on another. The controller stays active with the editor closed and reconnects when plugged back in. Hardware settings apply to this open instance and stay out of Thor projects.
3. Watch **RX** as you sweep the crossfader. Move through the saved value to pick it up. On the **Bank → Mix All → Submixes** page, assign banks to Mix 1 and Mix 2 and enable **Xfade**. **Split 4+4** assigns A–D and E–H. Direct banks bypass the crossfade. An empty bank or a bank set to MIDI CC has no audio strip.
4. With **Feedback On**, **Test LCD + Bars** shows 02 and 06 for ten seconds. Hold Shift to see 03 and 08. If digits disagree, use **Browser + Tree** on the DJ44 to check the normal and shifted scales with the right Size encoder. Match **Paths** and **Banks** separately to **1 Percent** or **9 Direct** in ROUT. Use bar mode 6 for filled bars. If TX stays at zero, check the return port. An input-only connection can still control the instrument.
5. Enable **Follow Editor** to bring up Mix, EQ, Sends and Bank Mix as you use the corresponding knobs. Press **Back** to leave the DJ44 settings first. The editor keeps the settings, drawing gestures and modal choices in place during adjustments. Changing deck bank while a strip page is open retargets that page even with Follow off. The L/R readout identifies each deck's bank, strip, Mix or Sends layer and playhead. The path and strip selections move independently.

| DJ44 | ROUT |
| --- | --- |
| Upper four knobs and keys per deck | Levels and mutes for A–D on the left, E–H on the right |
| Vertical faders, Kill, horizontal fader, Main | Mix 1 and 2 levels, submix mutes, crossfade and Main output |
| − / + and Shift + − / + | Select a playhead or step through the deck's assigned submix banks |
| Hotcues 1–4 and Shift + hotcue | Launch the focused bank's Control Clip or select a bank directly |
| FX Assign arrows or Shift + Seek | Select a node or synth strip independently of the playhead |
| Gain, High, Mid, Low, Filter, Pan | Level, high, mid, low, mid frequency and pan |
| Filter key | Switch to Sends. High, Mid, Low and Filter control delay, reverb, drum bus or synth ensemble, and duck key |
| Play, Seek, Pitch, Sync | Toggle the path, scrub or press to rewind, vary speed, rewind the submix |
| In, Out, Size | Mark all currently playing paths in the submix, engage or exit the loop, resize or press to restart. These are the same loops as Rings |
| Browser turn, Load | Browse saved scenes, then recall the selected scene |

The [Thor DJ44 control diagram](https://s3g.github.io/s3g-rout/dj44.html) shows the physical layout. The plugin finds the controller directly through CoreMIDI on macOS or WinMM on Windows. Keep track processing enabled for audio while composing with the DAW stopped. Offline renders ignore incoming hardware gestures.

## Record separate banks

Open **Setup → Output → Audio → DAW Outputs**. The plugin always offers twelve stereo pairs in a fixed order. The DAW decides which pairs to connect. Changing scenes or bank types leaves DAW wiring intact.

| Choice | Main 1–2 | Bank A–H |
| --- | --- | --- |
| Main Only · default | Full stereo performance | Silent |
| Main + Banks | Full stereo performance | Each bank follows submix levels, mutes and crossfades |

The bank outputs include the local mix, EQ, inserts, bank fader and bank-specific processing. Shared Duck, Drum Bus, Delay and Reverb, the output high pass, Main fader and final limiter stay on Main. Leave headroom on bank tracks. The sum of individual banks can sound different from Main. MIDI CC banks have no audio of their own.

| Main | Bank A | Bank B | Bank C | Bank D | Bank E | Bank F | Bank G | Bank H |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1–2 | 3–4 | 5–6 | 7–8 | 9–10 | 11–12 | 13–14 | 15–16 | 17–18 |

For example, to record PERC on A and SYNTH on B, choose **Main + Banks**. Enable the A and B stereo pairs in the host and route each pair to a separate track. In REAPER, allow at least six track channels for this example or eighteen for all banks. Check the FX output pins. Send channels 3–4 and 5–6 to channels 1–2 of two different tracks and record their stereo outputs. Monitor either Main or those tracks to avoid hearing both at once. The DAW saves this choice with that instance. If a host cached the older two-channel layout, rescan ROUT.

## Thor project exchange

**Setup → Files → Load Project / Save Project** reads and writes Thor `.routproject` files with the working scene, named scenes, chains, bank settings and sample sources. DAW session state also carries the project.

Open **Scenes** to name a new scene with **Save As**, recall it from a tile, or replace the recalled version with **Update**. **Chains** opens the chain list, transport and scene-chain editor. Set a step to beats or phrase repeats, move it in the list, or open **Cue** for its crossfader and per-bank clip recalls. **Control Clip** opens the selected bank’s four automation clips. Click **Record** to return to the parameter page and move a control. The recording indicator in the editor header also stops recording.

The two Thor screens share one resizable plugin window. The plugin uses the DAW’s audio and musical MIDI ports, an optional direct DJ44 connection and the operating system’s file picker. The footer Clipboard copies paths, sounds and banks. Sound Copy To can include mixer and send settings and paste with variation. Scene Library supports Update, Duplicate, Rename and confirmed Delete. Double-click an engine parameter, insert parameter or mixer dial to restore its default. The editor uses the same bundled IBM Plex Mono Regular and Medium files as Thor. A few small canvas labels use Plex Regular in place of Android’s system monospace.

## Editor and routing

- **Setup → MIDI Learn → Add** opens a mapping. Click **Learn CC**, move the controller, choose a target, set Range or Offset, then save. The plugin receives one MIDI stream per instance. Imported controller names remain in the project, but matching uses channel and CC on the DAW input. Select physical inputs on the track.
- **MIDI CC → Mod Map** connects a path signal to a destination. Select a source, choose a bank and strip, then select a destination. Use **Edit** for depth or range and **Routes** to inspect existing connections. Choose an output that includes Internal to hear the modulation. The mixer shows live marks, and the SYNTH filter envelope indicates the effective cutoff.
- **Output → Bank Routing** selects Internal, MIDI Note or Both for PERC and SYNTH. **Audio** includes bank level, main level, and access to the output high pass. Your DAW controls the audio buffer and device.
- **PERC → Browse Sounds → Medium** supports **Load All 6**. Open the engine editor to toggle linked node edits. Paged engines have previous and next controls above the parameters. Use the screen controls or arrow keys and Enter. Space toggles playback when the host forwards the key.
- **SYNTH → FX** includes Drive and Ensemble. Open **Ins** on a sound bank to choose, bypass or edit a strip effect. The first two insert controls can be recorded into a Control Clip. Mint readouts identify automated parameters during playback.

Hardware shortcuts and Android file management differ in a DAW. The DJ44 has a dedicated feedback connection in the plugin. Keep copies of your original projects when testing round trips.

## Build and test

Use CMake 3.25 or later, a C++17 compiler, Python 3, GraalVM Community JDK 21 with Native Image, and an Android SDK platform jar. The SDK jar is used only by the build. The distributed Mac plugins contain their native runtime.

On macOS, point `JAVA_HOME` at the GraalVM home for the architecture you are building and `ANDROID_JAR` at the Android SDK’s `android.jar`. The Mac package targets macOS 15 or later.

```sh
python3 plugin/build_core.py /tmp/rout-core
cmake -S plugin -B /tmp/rout-plugin -DCMAKE_BUILD_TYPE=Release -DROUT_CORE_DIR=/tmp/rout-core
cmake --build /tmp/rout-plugin --target rout_clap rout_vst3 -j 6
```

For a universal Mac build, run the core builder once with the arm64 JDK and once with the Intel JDK. Use `lipo -create` to combine the two copies of each dylib in one core directory, alongside its Licenses folder. Configure CMake with `-DCMAKE_OSX_ARCHITECTURES='arm64;x86_64'` and that directory. After testing, package the bundles with `python3 scripts/package-rout-plugin-macos.py /tmp/rout-plugin /tmp/rout-packages --release`.

### Windows x64 (experimental)

From an **x64 Native Tools Command Prompt for VS 2022** with the C++ desktop tools and Windows SDK, use Python 3.9+, Git, CMake 3.25+ and GraalVM Community JDK 21 for Windows x64. Set `JAVA_HOME` to the GraalVM directory and either `ANDROID_HOME` to an Android SDK with platform 34 or `ANDROID_JAR` to its `android.jar`. Use a short checkout path. From the repository root run the following commands.

```bat
python plugin\build_core.py build\core
cmake -S plugin -B build\desktop -G "Visual Studio 17 2022" -A x64 "-DROUT_CORE_DIR:PATH=%CD%\build\core" -DBUILD_TESTING=ON
cmake --build build\desktop --config Release --target rout_windows --parallel 3
ctest --test-dir build\desktop -C Release --no-tests=error -V
```

The [Windows workflow](../.github/workflows/windows-plugin.yml) runs the same build. The test assembles an archive, extracts it into a fresh directory and runs the core, CLAP transport and VST3 editor tests there. Both hosts open, resize and reopen the Win32 editor. The tests check state recall, playback and contact tracking. A passing run writes the experimental ZIP and its SHA-256 checksum to `build/desktop/windows-package`. The archive includes both plugin formats, fonts, notices and native libraries.

Follow [START HERE](windows/START%20HERE.txt) when installing a tested build. The engine requires the [Microsoft Visual C++ v14 x64 Redistributable](https://learn.microsoft.com/en-us/cpp/windows/latest-supported-vc-redist?view=msvc-170). Keep each `s3g-ROUT-Core` directory beside the matching binary. On a Windows touchscreen, verify overlapping paths and independent ring scrubbing in the target DAW. The automated tests cannot confirm hardware input or DAW behavior.

### Regression harnesses

The native regression in `tests/core_smoke.c` checks path audio, WAV and scene exchange, synth playback and MIDI note ownership. It accepts the native drum library, a temporary working directory, an output project and a short non-silent test WAV. The macOS harness in `tests/host_smoke.mm` opens the Cocoa editor and checks independent instances, MIDI timing, host automation and state restoration. Pass the CLAP bundle’s executable path to that harness.

Build `tests/transport.cpp` with the CLAP headers and assertions enabled. Pass the CLAP executable and `test-daw-state.zip` from the core regression. It checks parked restore, Play, reset followed by Stop, restart and reported latency at 44.1, 48, 96 and 192 kHz.


### Check the DJ44 connection

The core regression exercises the shared Thor mapping. To test the USB adapter without hardware, disconnect the physical DJ44 and build both Mac editor test hosts with `-DROUT_DJ44_TEST -fblocks`, including `plugin/dj44.cpp` and linking CoreMIDI. This test creates temporary virtual endpoints visible to MIDI clients. Use the CLAP host with its `live` argument and the VST3 host with just its bundle executable path. Set `ROUT_DJ44_CLOSE_ACTIVE=1` to test teardown with the surface enabled. Use the regular host builds for the full editor audit.

### Repeat the macOS GUI review

Build the Objective-C++ hosts in `plugin/tests` with assertions enabled. Pass the bundle executable path to each. Set `ROUT_EDITOR_AUDIT=1` and `ROUT_EDITOR_CAPTURES` to fresh `clap` and `vst3` directories under the same review directory. Save stdout and stderr to `audit-clap.log` and `audit-vst3.log` there. Set `ROUT_EDITOR_PROJECT` on the CLAP run to the sample project produced by the native regression. The review script uses ImageMagick and Python 3.

```sh
python3 plugin/tests/parity.py /tmp/rout-plugin /tmp/rout-review /tmp/rout-review/report.html
```

The review verifies the font files, resolved Core Text faces, control label bounds, screen coverage and aspect ratios. Compare the paired panels visually. Presets, playhead positions and the revision of the Thor manual images can vary.
