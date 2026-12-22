# Developing s3g ROUT

For shared Thor controls, layout measurements and on-device comparison checks, see the [Thor GUI style guide](THOR_GUI_STYLE.md).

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

The Thor build compiles the FULL drum engines for arm64 using Android NDK
30.0.16248370. Set `ROUT_NDK_VERSION` to choose another installed NDK or
`ROUT_NDK_ROOT` to point to its directory.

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

Run the regression suite with a host C++17 compiler and build both variants
before publishing a THOR change. Set `CXX` to select the host compiler.

```sh
./scripts/test.sh
./scripts/build-thor.sh
./scripts/build.sh gesture
```

On the THOR, confirm that Field and Rings occupy the upper display, the lower
console remains touchable after sleep/wake and rotation events, and MIDI reaches
the intended host or attached USB MIDI device. A successful APK build alone
does not verify dual-display or MIDI behavior on hardware.

Development builds use a local debug key. Keep the public release key
separate from the repository and reuse it for every published Thor APK.

## Release files

Set `ROUT_RELEASE_KEYSTORE` to the PKCS #12 keystore and supply
`ROUT_RELEASE_KEY_PASSWORD` through the environment from a password store.
The default alias is `rout-release`. Set `ROUT_RELEASE_KEY_ALIAS` if the key
uses a different alias.

```sh
./scripts/build.sh thor-release
```

The release build writes a versioned APK to `build-thor/`. Run
`apksigner verify --verbose --print-certs` and `zipalign -c -p 4` on that APK
before uploading it. Publish it as an asset on a GitHub Release tagged with
the app version. Include its SHA-256 checksum and the two USB helpers.

- [ROUT-USB-MIDI.sh](docs/downloads/ROUT-USB-MIDI.sh) switches USB MIDI from a
  computer with ADB. See the [offline MIDI guide](docs/midi.html#offline-midi).
- [Mount ROUT.command](scripts/Mount%20ROUT.command) mounts the linked ROUT folder in Finder. See [Web transfer](docs/projects.html#web-transfer).

Use the same signed APK for GitHub and itch.io. Android checks the signing
certificate when updating an installed app. Save a `.routproject` backup
before replacing a local debug build with the release APK. Verify the backup before uninstalling a test build. Test-to-test updates use the same local signing key. Set `ROUT_DEBUG_KEYSTORE` to reuse that key from another checkout. Public-to-public updates use the release key. The build verifies its fingerprint against the published Thor 0.48 APK.
