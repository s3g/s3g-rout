# s3g ROUT

s3g ROUT is a path-based instrument and USB MIDI controller for the dual-screen
AYN Thor. Draw and loop paths to play drums and synths on the Thor or control
external gear over USB MIDI.

ROUT has eight banks, A–H. Set each bank independently to **MIDI CC**,
**PERC**, **SYNTH**, or **SAMPLE**. You can use several banks in the same mode or mix modes
in any combination. All eight banks can play together.

- **MIDI CC** sends gestures through a computer or dedicated USB MIDI host to
  control an external synth, effect, or other MIDI instrument.
- **PERC** triggers six drum sounds as paths cross their strike zones.
- **SAMPLE** assigns Oneshot or Slicer and a WAV to each of six strike zones.
- **SYNTH** plays melodic paths through pitch and rest cells or records timed notes
  from the touchscreen keyboard. Assign Formant or Wavesets to individual paths to play WAVs on the same pitch field and time them with PERC LINK.

PERC and SYNTH can play ROUT’s internal engines, send MIDI notes, or do both.

**Compatibility**
The dual-screen AYN Thor is the tested device. The current APK requires a second display for the control panel, so single-screen Android devices are unsupported.

[Download the Thor APK](https://github.com/s3g/s3g-rout/releases/latest) ·
[Read the manual](https://s3g.github.io/s3g-rout/) · [Build from source](BUILDING.md)

Download the APK and optionally donate to support the project on [itch.io](https://s3g-dsp.itch.io/s3g-rout).

<img src="docs/images/field-performance.webp" width="560" alt="Six colored paths in ROUT’s Field above the lower-screen lane controls">

Draw, generate, scrub, rotate, and blend paths in Field, Rings, and Space.
Record brush and mixer automation into clips inside scenes. Arrange scenes in
chains, and record stereo WAV audio or both
screens with animated controls.

[Thor control map](https://s3g.github.io/s3g-rout/interface.html#displays) ·
[Performance teaser](https://www.youtube.com/shorts/FsuRG6mKREk) ·
[Percussion preview](https://www.youtube.com/shorts/RTGlD-dHK_0)

To use USB MIDI, connect the Thor to a MIDI host. On AYN Thor
firmware 1.0.0.377, **MIDI** is missing from Android’s **Use USB for** menu.
Follow the [Shizuku setup steps](https://s3g.github.io/s3g-rout/midi.html#missing-midi)
to enable USB MIDI in s3g ROUT.

[BSD 3-Clause License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Citation](CITATION.cff)
