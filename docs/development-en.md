# OFFKA — development

[Summary](../README-en.md) · [Polski](development.md) · [Usage](usage-en.md)

## Code

- `core/`: pure Kotlin, no Android. Decisions and all spoken and displayed Polish text.
- `app/`: the Android app.
- `experiments/`: measurement scripts and start-sound candidates; not part of the app.

## Build

You need a JDK (24 is tested) and an Android SDK with `platforms;android-37.1` and `build-tools;37.0.0`. Point `ANDROID_HOME` at the SDK, or put `sdk.dir=/path/to/sdk` in `local.properties`.

```sh
git clone https://github.com/kusznier/Offka.git
cd Offka
./gradlew build                 # everything, with tests and lint
./gradlew :app:installDebug     # install the debug build on a connected phone
```

The debug build is `app.kusz.offka.debug`. It installs next to the release build, `app.kusz.offka`.

## Release key

Android accepts an update only if it is signed with the same key as the installed app. Create the key once, keep it outside this repository and back it up together with its password. If it is lost, the app has to be uninstalled before a new version can be installed.

```sh
mkdir -p ~/.offka
keytool -genkeypair -keystore ~/.offka/release.p12 -storetype PKCS12 \
  -alias offka -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` asks for the password. In a PKCS12 file the key and the keystore share it.

## Signed release

Put these in `~/.gradle/gradle.properties`, which is outside the repository, or set environment variables with the same names:

```properties
OFFKA_KEYSTORE_FILE=/Users/you/.offka/release.p12
OFFKA_KEYSTORE_PASSWORD=...
OFFKA_KEY_ALIAS=offka
OFFKA_KEY_PASSWORD=...
```

```sh
./gradlew :app:assembleRelease
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs app/build/outputs/apk/release/app-release.apk
```

The `apksigner` command needs `ANDROID_HOME` to be set, even if `local.properties` names the SDK for Gradle.

Without these values the build still succeeds and produces `app-release-unsigned.apk`, which cannot be installed. With only some of them the build stops and names the missing ones.

Raise `versionCode` in `app/build.gradle.kts` for each release you install.

## Automatic builds and releases

The repository has two GitHub Actions workflows in `.github/workflows/`:

- **Build and test** (`android.yml`) — on every push to `main`, pull request and manual run: builds the project and runs tests and lint. It publishes no debug build.
- **Release signed APK** (`release.yml`) — on a `v*` tag or manual run: builds the signed APK, verifies its signature and, for tags, creates a GitHub Release with `app-release.apk` (the APK artifact is also available in Actions).

To publish a version:

1. Raise `versionCode` (and `versionName`) in `app/build.gradle.kts`.
2. In GitHub → Settings → Secrets and variables → Actions add secrets:
   - `OFFKA_KEYSTORE_BASE64` — the `.p12` keystore encoded in Base64: `base64 < ~/.offka/release.p12 | tr -d '\n' | pbcopy`,
   - `OFFKA_KEYSTORE_PASSWORD`, `OFFKA_KEY_ALIAS`, `OFFKA_KEY_PASSWORD`.
3. Create and push a tag: `git tag v0.2.0 && git push origin v0.2.0`.

Without signing secrets the release workflow stops with a clear error; ordinary builds and tests work without them.

## License

MIT, see [LICENSE](LICENSE). Copyright (c) 2026 kusz.
