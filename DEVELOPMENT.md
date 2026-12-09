# Developing s3g ROUT

## Platform builds

Use Bash, Zsh, JDK 17, Android SDK Platform 34, Build Tools 34.0.0, and
`zip`. Set `JAVA_HOME` if JDK 17 is installed outside the system paths.
Set `ANDROID_SDK_ROOT` or `ANDROID_HOME` if the SDK is outside the usual
home-directory location. Put `adb` on your PATH to install on a device.
When more than one device is connected, set `ANDROID_SERIAL` to the serial
shown by `adb devices`.

```sh
./scripts/build-thor.sh
```

This creates `build-thor/s3g-rout-thor.apk`. The primary THOR package is
`com.s3g.rout.thor`; its activity stays on the upper display and presents the
fixed, non-scrolling page console on the lower display. Lane editors are child
pages of the selected lane rather than a separate top-level destination.

The Thor build uses AIDL and the Shizuku SDK for its optional USB MIDI
switch. The first build uses `curl`, `unzip`, and `shasum` to fetch and
verify the pinned SDK files. Verified downloads are cached in
`build/shizuku`. Set `ROUT_SHIZUKU_CACHE` to reuse a different cache.

The experimental single-screen tablet package is deliberately separate:

```sh
./scripts/build.sh gesture
```

It creates `build-gesture/s3g-rout.apk` with package
`com.s3g.midigesture`. Keep that variant functional, but do not make its
screen shape, old GPU behavior, or Samsung-specific USB kernel workarounds the
default design constraints for new ROUT features.

## Checks

Run the engine regression suite and build both variants before publishing a
THOR change:

```sh
./scripts/test.sh
./scripts/build-thor.sh
./scripts/build.sh gesture
```

On the THOR, confirm that Field and Rings occupy the upper display, the lower
console remains touchable after sleep/wake and rotation events, and MIDI reaches
the intended host or attached USB MIDI device. A successful APK build alone
does not verify dual-display or MIDI behavior on hardware.

APK builds create a local debug signing key and include the project license.
Use GitHub Releases for any APKs you choose to distribute.

## Release files

Attach [ROUT-USB-MIDI.sh](docs/downloads/ROUT-USB-MIDI.sh) alongside the Thor
APK on GitHub and itch.io. It is the same download used by the
[manual’s offline MIDI instructions](docs/midi.html#offline-midi).

Also attach [ROUT-USB-Share.py](docs/downloads/ROUT-USB-Share.py) for
[browser transfer over USB](docs/projects.html#web-transfer).
