# s3g ROUT

ROUT is a six-lane gestural MIDI instrument for the dual-screen AYN THOR.
The THOR is the primary development platform: the performance Field, Rings, or Space
view fills the upper display while the fixed Lanes, Groups, Create, and Setup pages
keep capture, editing, scene, and MIDI controls on the lower display without
scrolling. The six lane players stay visible across all four pages. Tap a
player to pause or resume its loop on the current page. Tap a lane trace to
open its Path, Scale/Rotate, and XY tabs below the strip.

[Download for AYN Thor](https://github.com/s3g/s3g-rout/releases/latest) · [Illustrated ROUT manual](https://s3g.github.io/s3g-rout/) · [Build and test](DEVELOPMENT.md)

The original single-screen build remains in the repository as an
**experimental older-hardware build** for Android 6.0+ tablets. It was developed
on the Samsung Galaxy Tab S (SM-T700); the [kernel notes](kernel/README.md)
describe the USB-MIDI repair specific to that tablet. The original four-pad XY
test app is also retained.

## ROUT

ROUT is a separate Android app that plays one continuous multitouch
surface. Six lanes share the surface and can play independently. A new touch
uses the selected empty lane for Path capture, or the next free lane when no
empty target is selected.

- Select **Path** and tap **Capture off** to arm. Optionally tap any empty lane
  first; it changes to **Target**, and the next path is recorded into that slot.
  Draw anywhere and lift to start the loop. Each take captures up to 20 seconds
  in the timing you played it.
- Use the transport button below each strip to pause or resume. Hold that
  button to delete only that lane. Tap the strip to open that loop's editor;
  **Delete lane** on the **Path** tab provides the same explicit action.
- **Path**, **Scale/Rotate**, and **XY** each show their own playhead on a
  timeline. **Scale/Rotate** and **XY** also show the recorded curves, with
  their own **Play/Pause**, **Clear**, rate, and direction on the same tab.
  A paused loop holds its marker at the paused position.
- Adjust speed from 0.25× to 4× or cycle through Forward, Reverse, and
  Ping-pong. Retrigger releases the gate briefly at the seam. Continuous
  keeps the gate up and joins the ends with a short interpolation. The
  moving dot stays visible as an outline when the gate drops at a seam.
  XYZ playback, including pressure, uses bounded Catmull–Rom interpolation
  to soften changes while passing through the recorded points. Segment bounds
  prevent spline drift.
- Timing changes keep each loop at its current playhead and are retained in scenes.
- After recording, **Normalize Z** on the **Path** tab expands that lane's
  recorded pressure low and high to the full 0–1 Z plane. A centered pressure
  filter smooths touchscreen steps without lag or changes to XY and timing.
  The underlying take is unchanged, scenes retain the mapping, and **Reset**
  restores the original pressure range.
- The **Scale** and **Angle** sliders on **Scale/Rotate** set exact base transforms.
  Angle rotates from −180° to +180° around the path's center. Rotation affects
  the drawn line and emitted XY and velocity. **Reset** restores the base
  placement and Z gain.
- With **Controls** capture armed, the selected lane automatically becomes
  editable on the Field: pinch and twist to record Scale/rotate, or use three
  fingers to record or overdub a separate **XY** loop. **Delete lane** removes
  that path and all its automation. **Clear XY** removes only the recorded
  movement.
- Hold a playing loop's strip or tap **Takeover**, then touch the field
  to drive that lane. On release, the recorded loop returns at its current
  phase. Turn capture off to play live on the remaining empty lanes.
- **Clear Bank** erases the recorded loops in the active Thor bank, including paused loops.
- Select **Controls**, arm capture, and open **Scale/Rotate** for a lane. Move **Scale**
  or **Angle**, or use a two-finger pinch and twist on the Field.
  ROUT records the two parameters together and loops them when you lift.
  The first pass sets the loop length. Later passes overdub at the current
  playhead. A slider writes its own curve while you hold it, and a pinch
  and twist can write Scale and Angle together. The rest of the loop keeps
  its values. An overdub on a paused loop starts at its held position and
  leaves it paused at the end of the pass.
  The lane's **Controls** button pauses or resumes this layer independently
  of the path, and **Clear controls** restores the base placement. With capture
  off, moving a transform slider pauses its existing control loop for live editing.
- **Settings** sets the full-scale contact size and MIDI CC format. The
  trace thickens with contact size. Use **Landscape** or **Portrait** to
  switch views.
- Open **Setup → MIDI** on the Thor to see the latest outgoing CC channel,
  controller, and value beneath the Setup buttons. Pausing the monitor
  freezes the readout while ROUT keeps sending. Paired
  14-bit CCs appear as separate MIDI messages in the monitor.
- Switch between **Field**, **Rings**, and **Space** to view the same takes. **Space**
  renders X/Y position with pressure as the Z axis; drag to orbit and pinch to zoom.
  Its camera controls are read-only and do not alter the recorded path or MIDI output. Ring 1
  is outermost and the top marker is the start of the loop. Tap a ring
  to cue a position, hold to stop it under your finger, or drag around
  it to scrub in either direction. Release to resume a playing lane
  from that position. A paused lane can be scrubbed and stays paused
  on release. Several rings can be held independently.
- Lane selection exposes the same **Path**, **Scale/Rotate**, and **XY**
  tabs in Field, Rings, and Space. Takeover, gesture capture, and drawing
  paths use the Field.
- Tap **Random path**, tap at least two points, then choose **Make loop**.
  **Wander** sets the amount of seeded deviation between points. The new
  path plays in the next free lane as an editable take.
- Tap **Fill lanes** to generate and play varied paths in all free lanes.
  It uses the current Wander value and leaves existing lanes in place.
- On the Thor, open **Groups** and pick **G1–G4**. Tap a lane trace to
  assign it to that group or to unassign it. Each lane belongs to one group.
  **Unassign** clears the selected group's assignments. The single-screen
  tablet uses **Group** for G1.
- On the Field, drag to move the selected group, pinch to scale it, or twist
  to rotate it. With **Controls** and capture on, these gestures record a group
  motion loop. The first pass sets the length and later passes overdub the
  controls you move. The Scale/Rotate and XY playheads share a clock within
  each group. **Play/Pause**, **Clear**, **Rate** (0.25×–4×), and **Forward / Reverse /
  Ping-pong** act on the selected group's motion. Scenes save group membership,
  motion, rate, and direction. Earlier scenes restore their group as G1.
- With two or more recorded lanes assigned to a group, open **Blend**. Tap
  **From** or **To** and select a recorded lane from that group. Then drag the
  mix fader. The From lane's timing and MIDI output drive the blend. At 100%,
  the From lane plays the To path at the From lane's speed and phase. The To lane
  keeps its own transport and can be paused while it supplies its shape.
  Changing either endpoint resets the fader to zero. **Motion** returns to
  the group playheads. Scenes save each pair and mix.

## Scenes and project backups

- Open **Setup → Scenes → New Scene** to name and save the current lanes,
  automation, group motion and blends, and pressure calibration. Tap a saved
  scene to recall, update, rename, or delete it. The library has no fixed slot
  limit and offers a name filter as it grows. Earlier numbered slots appear as
  named scenes.
- Open **Setup → Scenes → Project** to back up or restore. The first time,
  choose **Documents** in Android Files. ROUT creates **Documents / s3g ROUT**
  and reuses the folder for future backups. **Change backup folder** moves the
  destination for future exports.
- A **.routproject** backup is a versioned ZIP bundle containing the working
  lanes, all named scenes, and MIDI assignments and settings. Copy it from
  **Documents / s3g ROUT** to another device or drive. **Restore project** opens
  the working lanes and MIDI settings from the file and adds the backed-up
  scenes to your library. Scenes with the same name are added as numbered copies.

## Build and install

See [DEVELOPMENT.md](DEVELOPMENT.md) for the JDK and Android SDK requirements.
Build and install the primary Thor APK with USB debugging enabled.

```sh
./scripts/build-thor.sh
adb install --no-streaming -r build-thor/s3g-rout-thor.apk
```

The THOR application ID is `com.s3g.rout.thor`. It has its own app data and
version sequence, so it can coexist with the experimental tablet build. ROUT
prefers Android's USB peripheral MIDI port and can also open an attached USB
MIDI device with an input port. To connect the Thor to a computer, follow
the [USB MIDI setup guide](docs/midi.html#usb-mode), then select the Thor as
the MIDI source in your host. Play a lane and open **Setup → MIDI** to see
the outgoing CC messages.

Build the experimental tablet APK with the following commands.

```sh
./scripts/build.sh gesture
adb install --no-streaming -r build-gesture/s3g-rout.apk
```

Its application ID is `com.s3g.midigesture`. In **Settings**, turn **14-bit CC**
off for standard 7-bit output. Open **CC assignments**, select a lane, and
edit X, Y, Z, VX, VY, Gate, or Ready. Use 0–119 or leave a field blank to
disable it. Tap **Done**, then **Apply** in Settings. Assignments must be
unique across the six lanes. The defaults are X 16–21, Y 22–27, Z 70–75,
VX 76–81, VY 102–107, Gate 108–113, and Ready 114–119.

**14-bit CC** is the default. The **CC assignments** view shows the
automatic MSB and LSB for each lane. ROUT assigns each LSB at MSB + 32,
using the channel-1 controller pairs and gates expected by the six-sensor
Trill patch. Select the Samsung USB MIDI port in Max.

| Per-lane signal | CC MSBs, lanes 1–6 | CC LSBs |
| --- | --- | --- |
| X position | 0–5 | 32–37 |
| Y position, increasing upward | 6–11 | 38–43 |
| Z contact size | 12–17 | 44–49 |
| X velocity | 18–23 | 50–55 |
| Y velocity, increasing upward | 24–29 | 56–61 |
| Touch gate | 80–85 | |
| Lane ready | 90–95 | |

Velocity is centered at 8192 in 14-bit mode and 64 in 7-bit mode, with positive
and negative full scale at two
surface widths or heights per second. The touch gate is 127 while live or
during the active part of a loop. Z returns to 0 on release. Max can decode
the axis pairs with its existing `xctlin` objects, using MSB-first order.

Format and custom assignments persist across restarts and apply to every scene.
When routing changes during playback, ROUT releases the old controllers before
sending the current loop state on the new ones.

Enable **Spatial MIDI** in Settings for the optional channel-2 controls.
They follow the selected format and use the MSB column alone in 7-bit mode.

| Signal | CC MSB / LSB |
| --- | --- |
| Active-lane centroid X | 0 / 32 |
| Active-lane centroid Y | 1 / 33 |
| Spatial spread | 2 / 34 |
| Mean motion magnitude | 3 / 35 |
| Peak Z | 4 / 36 |
| Active-lane count (0–6) | 80 (7-bit) |

On the SM-T700, Linux reports ten independently tracked slots, raw X/Y
ranges of 0–1599 and 0–2559, and major/minor contact dimensions. Android
reports pressure as 1.0 during physical contact on this device. ROUT
derives Z from the geometric mean of the reported major and minor dimensions.
The 14-bit MIDI values preserve the available input precision and support
interpolated playback. Actual live resolution depends on the touchscreen.

## Original four-pad app

A dependency-free Android MIDI test instrument for the Samsung SM-T700. The
full-screen interface contains four multitouch XY pads that send MIDI Control
Change messages through Android's USB peripheral MIDI port.

| Pad | X axis | Y axis |
| --- | --- | --- |
| 1 | CC 16 | CC 17 |
| 2 | CC 18 | CC 19 |
| 3 | CC 20 | CC 21 |
| 4 | CC 22 | CC 23 |

All messages use MIDI channel 1. Y is `127` at the top and `0` at the bottom.
The app automatically opens Android's `USB Peripheral Port` and supports one
finger per pad simultaneously.

Build and install the four-pad test APK with the following commands.

```sh
./scripts/build.sh
./scripts/install.sh
```

The signed APK is written to `build/s3g-midi-xy.apk`. USB must be in MIDI mode
for the app to open the peripheral port.

To send a one-time diagnostic sequence (`CC 119 = 1, 64, 127`) when the USB
MIDI port opens:

```sh
adb shell am force-stop com.s3g.midixy
adb shell am start -n com.s3g.midixy/.MainActivity --ez midi_test true
```

The header's `TX` counter and the `S3GMidiXY` logcat tag confirm messages were
accepted by Android's MIDI input port.

## SM-T700 LineageOS 21 USB-MIDI verification

The patched `klimtwifi` LineageOS 21 kernel sends USB-MIDI to macOS in
`midi,adb` mode. CoreMIDI received the CC 119 diagnostic and changing values
for CC 16–23 when each of the four pads was swiped.

The original kernel stalled tablet-to-host transfers in the Exynos USB
controller. The working build assigns transfer resources during controller
initialization. See the [kernel patches and build notes](kernel/README.md).

## License

ROUT uses the [BSD 3-Clause License](LICENSE). See
[third-party notices](THIRD_PARTY_NOTICES.md) for the bundled fonts and the
optional Linux kernel patches.
