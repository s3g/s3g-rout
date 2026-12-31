# s3g ROUT

Draw a line through six drums and hear the rhythm it makes. Loop it, move it across
different sounds, or drag a ring to scrub through the beat. ROUT is a path-based
instrument for the dual-screen **AYN Thor** and a **VST3 and CLAP plugin** for macOS.

[Illustrated manual](https://s3g.github.io/s3g-rout/) ·
[Plugin 0.1.0](https://github.com/s3g/s3g-rout/releases/tag/plugin-v0.1.0) ·
[Thor APK 0.50](https://github.com/s3g/s3g-rout/releases/tag/v0.50) ·
[Plugin guide](https://s3g.github.io/s3g-rout/plugin.html) ·
[Project exchange](https://s3g.github.io/s3g-rout/projects.html#exchange)

![ROUT plugin showing six paths crossing the PERC field and the matching playheads in the control panel](docs/images/plugin-field-active.webp)

## Play a bank

Each of the eight banks A–H has six paths and its own mode. All eight can play together.

- **PERC** plays a drum each time a path crosses its strike zone.
- **SAMPLE** plays a WAV from each zone as a one-shot, loop or slice.
- **SYNTH** plays the pitch and rest cells under each path. Draw melodies or play timed chords on Keys. Formant and Wavesets bring a WAV into the pitch field. [PERC Link](https://s3g.github.io/s3g-rout/synth.html#perc-link) ties a phrase to a drum path.
- **MIDI CC** turns the same gestures into controller messages for other instruments and effects.

Start in **PERC → Field**. Turn **Capture** on, draw through a few drums and
release. Add a second path with a different length. In **Groups**, move the two
paths together to change which drums they hit. In **Rings**, scrub or loop the result.

Record changes to sounds and mix settings in four Control Clips per bank.
Save scenes and arrange them in chains with clip and crossfader cues.
A [Faderfox DJ44](https://s3g.github.io/s3g-rout/dj44.html) can play paths,
launch clips and mix banks from its two decks.

## ROUT plugin

[Download VST3 and CLAP](https://github.com/s3g/s3g-rout/releases/tag/plugin-v0.1.0)
for macOS 15 or later on Apple silicon or Intel. The ZIP includes a per-user
installer. See the [plugin guide](https://s3g.github.io/s3g-rout/plugin.html)
for installation, transport, MIDI and routing.

- Insert **s3g ROUT** on an instrument track. Enable monitoring and click **Run** to work with the DAW stopped. Choose **Internal** or **DAW BPM** on the BPM page.
- Press **K** for [keyboard navigation](https://s3g.github.io/s3g-rout/plugin.html#keys) and **D** for [DAW settings](https://s3g.github.io/s3g-rout/plugin.html#daw). Queue scenes and clips on the beat or bar, recall scenes by MIDI, sync clip lengths, automate eight macros and record stereo effects returns.
- Keep the stereo mix or enable [separate stereo bank outputs](https://s3g.github.io/s3g-rout/plugin.html#outputs) to record up to eight banks individually.
- Use **Setup → Files** to exchange an editable `.routproject` with Thor, including scenes, chains, clips and WAVs.

## ROUT on Thor

[Download the signed APK](https://github.com/s3g/s3g-rout/releases/tag/v0.50)
or download it and optionally donate on [itch.io](https://s3g-dsp.itch.io/s3g-rout).
The app requires a second display for the control panel. The AYN Thor is the tested device.

<img src="docs/images/field-performance.webp" width="560" alt="Six colored paths in ROUT’s Field above the lower-screen lane controls">

Draw on the upper screen while controlling the playheads on the lower screen.
Record stereo WAV audio or capture both screens with animated controls.
To send MIDI to a computer or dedicated USB MIDI host, follow the
[USB setup guide](https://s3g.github.io/s3g-rout/midi.html#usb-mode).
On Thor firmware 1.0.0.377, Android hides **MIDI** in **Use USB for**.
The [Shizuku steps](https://s3g.github.io/s3g-rout/midi.html#missing-midi) enable it.

[Thor control map](https://s3g.github.io/s3g-rout/interface.html#displays) ·
[Performance teaser](https://www.youtube.com/shorts/FsuRG6mKREk) ·
[Percussion preview](https://www.youtube.com/shorts/RTGlD-dHK_0)

## Source and credits

[Build the Thor app](BUILDING.md) · [Build and test the plugin](plugin/README.md#build-and-test) ·
[BSD 3-Clause License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Citation](CITATION.cff)
