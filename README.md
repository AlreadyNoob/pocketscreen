# VScreen

## AFK virtual display sessions

VScreen provides one interface for sessions, the viewer, profiles, Saver,
diagnostics, and settings:

- hidden hosted-app launch support and virtual displays
- Shizuku and root backends
- AFK profiles, schedules, Saver, guards, and history
- Recents hiding
- back and keyboard viewer controls
- configurable display refresh-rate preference
- memory/CPU stats preference
- screen-off freeze preference

Run Android apps on **virtual displays** and view/control them through VScreen. Whether a hosted app remains active depends on Android version, OEM policy, and the selected privileged backend; VScreen cannot guarantee that every device will keep an app alive.

VScreen creates virtual displays, launches apps on them, and lets you inspect and control them through a viewer. Hidden-display support and background execution vary across Android releases and OEM implementations.

> **Status:** personal project, built and tested mostly on one device. Expect rough edges and please open an issue with the details if something breaks.

## Requirements

- Android 8.0 or newer (`minSdk` 26). Hidden displays are driven with `am` commands, so newer Android versions are more likely to behave.
- Either [Shizuku](https://shizuku.rikka.app/) installed and running (wireless debugging is enough), or a rooted device with root access granted to VScreen.
- Shizuku permission when using the Shizuku backend. VScreen has a button to request it.

## Install

1. Download the latest `VScreen-<version>.apk` from the [Releases](../../releases) page.
2. Debug APKs use the debug key. Release APKs can update an existing release only when signed with the same established production certificate.
3. Start the selected backend. With Shizuku, open VScreen, tap **Grant Shizuku permission**, then **Connect service** if needed; with root, grant root access when prompted.

## Using it

1. Tap **Launch app**, pick an app, choose **Portrait** or **Landscape**, and confirm. A hidden display is created and the app starts on it.
2. The app appears under **Running now** with its display, size, how long it has been running and, if a time limit applies, how long is left.
3. Tap a running app to open the **viewer**: it mirrors the display and sends your touches and keys to the app. The keyboard icon in the viewer opens the on-screen keyboard.
4. Use the app's **⋮** menu for the rest: mute, auto-stop, stop the app.

### Features

- **One app per hidden display**, with orientation and size you choose.
- **Quick launch:** save an app with its orientation and size, then start it with one tap.
- **Per-app size:** a custom resolution and DPI for one app. Settings holds the default for everything else.
- **Refresh rate:** Auto (the phone's own rate), 30/60/90/120/144 Hz or any custom value, per app with a default in Settings. Needs Android 14+; Android rounds it to a rate the screen can show, so it can't exceed the phone's own maximum. Applies at launch.
- **Mute per app** (the app is unmuted on every launch; mute it again from its menu).
- **Auto-stop** per app, with defaults in Settings: stop at a battery level (when not charging) and/or after running for a set time. Presets or any custom value. Stopping an app also removes its display.
- **Stats:** approximate memory (PSS) and CPU share per app. CPU is an average over the last few minutes, as a share of the whole CPU.
- **Cleanup:** displays with nothing on them are removed automatically after about 30 seconds.
- **Viewer options:** the back gesture can control the app or be ignored, and the keyboard can be kept from popping up unless you ask for it.
- **Look:** Material-style light and dark themes that follow the system.
- **Debug log:** off by default, writes to a file only, and can be shared from Settings.

### Recents

By default apps are launched with the "exclude from Recents" flag so hidden apps do not clutter Recents. Turn off **Hide apps from Recents** in Settings if you would rather see them there.

Changes up to 0.20 are in [CHANGELOG.md](CHANGELOG.md). From 1.0.0 on, each release page lists what changed.

## How it works

VScreen has two halves:

- **The app** (`MainActivity`, `DisplayViewerActivity`, `DisplayKeepAliveService`) draws the interface, keeps a foreground notification while display sessions exist, and monitors schedules and session policies.
- **The privileged display service** (`DisplayUserService`) runs through Shizuku or the root backend. It creates virtual displays, reads frames, injects touch and key events, and runs narrowly scoped system commands. The app and service communicate over `IDisplayService.aidl`. The legacy VScreen display service remains in `VdService`.

## Building

The project is a standard Gradle Android project (Kotlin, no XML layouts).

```bash
gradle assembleDebug     # Gradle 8.10+, JDK 17
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions (`.github/workflows/build.yml`) runs lint and unit tests and uploads a debug APK on pushes to `main`/`master` and pull requests. The separate `.github/workflows/release.yml` workflow, manually dispatched from `main`, verifies the established signing certificate and built APK, publishes the replacement GitHub Release, then deletes prior release entries and assets while preserving their tags. Android instrumentation tests are not run in CI.

Versions follow `major.minor.patch` and are worked out from the commit messages since the last release (`.github/scripts/version.sh`):

| Commit message starts with | Raises |
| --- | --- |
| `feat!:` or has `BREAKING CHANGE` | major |
| `feat:` | minor |
| `fix:`, or anything else | patch |

The highest one in a push wins. The release notes are built from the same messages ("New", "Fixed", "Other"), so write them as a short sentence of what changed. The first release uses `appVersion` in `gradle.properties`. The Android version code is the CI run number, so every build installs over the last one.

Debug builds always use the Android debug signing key. Local release builds require the established production keystore and matching `POCKETSCREEN_KEYSTORE`, `POCKETSCREEN_STORE_PASSWORD`, `POCKETSCREEN_KEY_ALIAS`, and `POCKETSCREEN_KEY_PASSWORD` environment values. A manual GitHub Actions release build requires the existing `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` secrets plus a `VSCREEN_CERT_SHA256` repository variable matching the established certificate. The workflow verifies both the configured key and the built APK signature. Never generate a replacement or commit, print, or expose signing material. If the established key or its identity cannot be verified, do not build a release APK.

The exported parking activity is required because the privileged display service starts it on a virtual display. It rejects launches unless they carry a one-time, per-display token generated and stored by the app.

## Project layout

| File | What it does |
| --- | --- |
| `MainActivity.kt` | Main screen, session controls, settings, and profile workflows |
| `DisplayViewerActivity.kt` | Unified virtual-display viewer |
| `DisplayUserService.kt`, `IDisplayService.aidl` | Privileged display service and app-to-service interface |
| `ShizukuBridge.kt` | Shizuku/root connection and service calls |
| `DisplayKeepAliveService.kt` | Session monitoring, auto-stop, schedules, and recovery |
| `SessionStore.kt`, `GameProfile.kt` | Persisted sessions and profiles |
| `Vd.kt`, `VdService.kt`, `IVdService.aidl` | Legacy VScreen display service components |

## Limitations

- It depends on hidden Android behavior, so it may not work the same on every phone or Android version.
- Memory and CPU are read from `dumpsys`, whose output differs between devices. A value that cannot be read is simply left out.
- Auto-stop only knows about apps VScreen launched, and it needs the privileged backend service to be connected.
- Checks run every 30 seconds while the screen is on. With the screen off they run every 2 to 10 minutes, depending on the limits and how fast the battery is draining, so a stop can be that late. VScreen does not force device-wide Doze or modify the Doze whitelist from Saver; Android and OEM background policies may delay checks.
- Resource Saver uses Android Game Mode and standby-bucket controls only when the original state can be read. It verifies readback and restores only when the current value still matches VScreen's recorded value; unsupported or conflicting values remain reported for follow-up.
- Game AFK reliability controls may modify package-scoped AppOps, standby bucket, and Doze whitelist settings. Audio muting uses the global `PLAY_AUDIO` AppOp for that package, so it also affects audio on the phone's main display.
- Scheduled profile launches depend on Android alarm delivery, backend availability, and valid profile data. Review the saved schedule and grant any requested alarm/notification permissions; OEM battery management can still delay background execution.

## System-state safety

- Saver never runs `cmd deviceidle force-idle` or `unforce`; these are device-wide operations and cannot be safely owned across service or process restarts.
- Saver does not edit Doze whitelist entries. Game AFK reliability settings may still use package-scoped background controls when explicitly enabled; Android/OEM behavior can vary.

## License

VScreen is source-available under the [PolyForm Strict License 1.0.0](LICENSE). You may read the code and use the app for any noncommercial purpose, such as personal use, study or hobby projects. You may not copy, redistribute, modify or build new works from it, and you may not use it commercially. For anything else, ask first.
