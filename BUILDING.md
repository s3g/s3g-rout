# Build s3g ROUT for AYN Thor

Install JDK 17, Android SDK Platform 34, Build Tools 34.0.0, NDK 30.0.16248370 and a host C++17 compiler. The scripts use Bash, Zsh, curl, zip, unzip and shasum. Set `ANDROID_SDK_ROOT` if your SDK is outside its usual location or `ROUT_NDK_ROOT` to select an installed NDK. The first build downloads and verifies the pinned Shizuku libraries for USB MIDI.

From the repository root, run:

```sh
./scripts/build.sh
./scripts/test.sh
```

The build creates `build-thor/s3g-rout-thor.apk`. Connect Thor with USB debugging enabled and run `adb install -r build-thor/s3g-rout-thor.apk`. The Android package is `com.s3g.rout.thor`.

A personal build creates a local development key under `.debug/`. Set `ROUT_DEBUG_KEYSTORE` to reuse your existing development key. Export and verify a project backup before switching between APKs signed with different keys.

## Release assets

The maintainer builds the public APK with `./scripts/build.sh thor-release`, setting `ROUT_RELEASE_KEYSTORE` and `ROUT_RELEASE_KEY_PASSWORD` for the existing ROUT signing key. Its default alias is `rout-release`. Set `ROUT_RELEASE_KEY_ALIAS` to select another alias for the same key. The script checks the release certificate and APK alignment.

Distribute the signed APK with [ROUT-USB-MIDI.sh](docs/downloads/ROUT-USB-MIDI.sh) for Thor and [Mount-ROUT.command](scripts/Mount%20ROUT.command) for macOS. Include all three downloads in `SHA256SUMS.txt`.
