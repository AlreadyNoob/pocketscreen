<div align="center">

<img src="docs/icon.png" alt="PocketScreen" width="128" height="128">

# PocketScreen

**Run Android apps on hidden screens, so they keep running in the background.**

[![Latest release](https://img.shields.io/github/v/release/AlreadyNoob/pocketscreen?style=flat-square&color=14B89A&label=release)](../../releases/latest)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#requirements)
[![Needs Shizuku](https://img.shields.io/badge/needs-Shizuku-0A5C50?style=flat-square)](https://shizuku.rikka.app/)
[![No root](https://img.shields.io/badge/root-not%20needed-2ea043?style=flat-square)](#requirements)
[![License](https://img.shields.io/badge/license-PolyForm%20Strict-lightgrey?style=flat-square)](LICENSE)

[Download](../../releases/latest) · [How to use it](#using-it) · [Features](#features) · [How it works](#how-it-works) · [Report a bug](../../issues)

</div>

---

Some phones, like the Tecno CAMON 40 Pro, have a system freezer ("Hiber") that freezes any app a few seconds after it leaves the foreground, no matter what the battery settings say. An app running on its **own hidden display** never counts as "in the background", so it keeps running.

PocketScreen creates those displays, launches your apps on them, and gives you a **viewer** to look at and control an app whenever you want.

> **Status:** a personal project, built and tested mostly on one phone. Expect rough edges, and please open an issue with the details if something breaks.

## Highlights

| | |
| :-- | :-- |
| **Hidden displays** | One app per display, with the orientation, size, DPI and refresh rate you choose. |
| **Viewer** | Mirrors the display and sends your touches and keyboard to the app. Full screen mode with a floating exit button, and a lock so it never rotates. |
| **Macros** | Build a sequence of taps, holds, long presses and swipes and play it on the hidden display while you use your phone. |
| **Auto-stop** | Stop an app at a battery level, a temperature, after a set time, or at a clock time. |
| **Quick launch** | Save an app and start it again with one tap. |
| **Mute per app** | Silences an app without it pausing the music or video in another app. |
| **Pause with the screen off** | Optionally pauses an app while the screen is off and brings it back when it turns on. |
| **Stats** | Memory and CPU per running app. |

## Requirements

- Android 8.0 or newer (`minSdk` 26). Newer Android versions are more likely to behave.
- [Shizuku](https://shizuku.rikka.app/) installed and running. Wireless debugging is enough, no root.
- Permission for PocketScreen in Shizuku. The app has a button for it.

## Install

1. Download the latest `PocketScreen-<version>.apk` from the [Releases](../../releases) page.
2. Install it. Every build is signed with the same key, so new builds install over old ones.
3. Start Shizuku, open PocketScreen, tap **Grant Shizuku permission**, then **Connect service** if needed.

## Using it

1. Tap **Launch app**, pick an app, choose **Portrait** or **Landscape**, and confirm. A hidden display is created and the app starts on it.
2. The app appears under **Running now** with its display, size, how long it has been running and, if a time limit applies, how long is left.
3. Tap a running app to open the **viewer**. The keyboard icon opens the on-screen keyboard, the diagonal-arrows icon enters full screen, and the viewer's **⋮** menu holds mute, touch input on/off, and lock floating buttons.
4. Use the app's **⋮** menu on the main screen for the rest: mute, auto-stop, settings, stop the app.

## Features

- **One app per hidden display**, with orientation and size you choose.
- **Quick launch:** save an app with its orientation and size, then start it with one tap. Settings → Confirm before launching adds a "Launch?" question first, for Quick launch and the Relaunch buttons.
- **Per-app size:** a custom resolution and DPI for one app. Settings holds the default for everything else.
- **Refresh rate:** Auto (the phone's own rate), 30/60/90/120/144 Hz or any custom value, per app with a default in Settings. Needs Android 14+; Android rounds it to a rate the screen can show, so it can't exceed the phone's own maximum. Applies at launch.
- **Mute per app:** silences the app and also stops it asking for audio focus, so music or a video playing in another app isn't paused by it. The app is unmuted on every launch; mute it again from its menu.
- **Auto-stop** per app, with defaults in Settings: stop at a battery level (when not charging) and/or after running for a set time. Presets or any custom value. Stopping an app also removes its display.
- **Stats:** approximate memory (PSS) and CPU share per app. CPU is an average over the last few minutes, as a share of the whole CPU.
- **Cleanup:** displays with nothing on them are removed automatically after about 30 seconds.
- **Macros:** the macro button in the viewer (switch it off per app in App Settings) opens a panel for placing numbered pointers on the picture and playing them on the hidden display, so it keeps running while you use the phone.
  - Pointer types: **Tap**, **Hold** (for a set time, until the round ends, or forever), **Long press** and **Swipe**. A swipe is timed, or **Forever**: it stays down and swings back and forth between its two points at a speed you set, until you pause or stop.
  - Each pointer can have its own wait. A macro also has a default wait, a repeat setting (once, forever or a number of rounds), a stop-after time and a start countdown.
  - Pause, resume and stop. Each app can keep several saved macros: rename, duplicate or delete them. Leaving with unsaved changes asks first. While a macro plays, your own touches on the display are ignored.
- **Viewer options:** the back gesture can control the app or be ignored, and the keyboard can be kept from popping up unless you ask for it.
- **Full screen:** the diagonal-arrows icon in the viewer (or Open in full screen in an app's settings) hides the top bar so the display fills the screen, with black bars if the shapes differ. A draggable button leaves full screen.
- **Floating buttons:** Settings → Floating buttons sets their size (70–150%), the macro button's opacity, and whether the exit button fades when idle (and how visible it is then). They remember separate spots for portrait and landscape. **Lock floating buttons** in the viewer's ⋮ menu stops them being dragged by accident.
- **Touch input:** the viewer's ⋮ menu (or App Settings) can turn touch input off, making the viewer view-only. The keyboard still works.
- **Lock rotation in viewer:** Settings → Behavior. On by default: the viewer stays in the display's orientation and never rotates when you turn the phone.
- **Updates:** Settings → Updates checks GitHub for a newer release (also automatically, at most twice a day; can be turned off). It opens the release page, nothing installs by itself.
- **Look:** Material-style light and dark themes that follow the system.
- **Debug log:** off by default, writes to a file only, and can be shared from Settings.

### Recents

By default apps are launched with the "exclude from Recents" flag so hidden apps do not clutter Recents. Turn off **Hide apps from Recents** in Settings if you would rather see them there.

Changes up to 0.20 are in [CHANGELOG.md](docs/CHANGELOG.md). From 1.0.0 on, each release page lists what changed.

## How it works

PocketScreen has two halves:

- **The app** (`MainActivity`, `ViewerActivity`, `HostService`) draws the interface, keeps a foreground notification so Android does not kill it while displays exist, and checks the auto-stop limits every 30 seconds.
- **A service run through Shizuku** (`VdService`) runs as the shell user. It creates the virtual displays, reads their frames into the viewer, injects touch and key events, and runs `am`, `cmd` and `dumpsys` commands. The two talk over AIDL (`IVdService.aidl`).

## Building

The project is a standard Gradle Android project (Kotlin, no XML layouts).

```bash
gradle assembleDebug     # Gradle 8.10+, JDK 17
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Releases

GitHub Actions (`.github/workflows/build.yml`) builds on every push and pull request and uploads the APK as a workflow artifact. **A release is published only when you ask for one**: open the repo's **Actions** tab, pick **Build** and press **Run workflow**. Everything since the last release goes into one release, so a release page is a list of what changed over several updates instead of one line per small fix.

Versions follow `major.minor.patch` and are worked out from the commit messages since the last release (`.github/scripts/version.sh`):

| Commit message starts with | Raises |
| --- | --- |
| `feat!:` or has `BREAKING CHANGE` | major |
| `feat:` | minor |
| `fix:`, or anything else | patch |

The highest one since the last release wins, and it moves up by one step at a time. The release notes are built from the same messages ("New", "Fixed", "Other"), so write them as a short sentence of what changed. To write them by hand instead, put them in `.github/release-notes/<version>.md`: when a file for the version exists, it is used as the release notes. The first release uses `appVersion` in `gradle.properties`. The Android version code is the CI run number, so every build installs over the last one.

The debug build is signed with `app/hiderlab.jks`, a key that is committed to the repository on purpose so that builds keep the same signature. It is not a secret and not a release-grade key.

## Project layout

| File | What it does |
| --- | --- |
| `MainActivity.kt` | Main screen: launch, quick launch, running list, Settings |
| `ViewerActivity.kt`, `DirectInput.kt` | The viewer, touch and keyboard input |
| `Macro.kt`, `MacroUi.kt` | The macro player (runs in the app) and the macro editor drawn over the viewer |
| `Glyphs.kt` | Small icons drawn for the macro editor |
| `Vd.kt` | App-side logic: displays, launching, mute, auto-stop, presets, stats |
| `VdService.kt`, `IVdService.aidl` | The service that runs through Shizuku |
| `HostService.kt` | Foreground notification and the auto-stop checks |
| `AppSettings.kt`, `Debug.kt`, `Apps.kt` | Preferences, debug log, installed-app list and icons |
| `Updater.kt` | Update check against GitHub releases |
| `Ui.kt` | Small UI toolkit: theme, buttons, lists, sheets, icons |

## Limitations

- It depends on hidden Android behavior, so it may not work the same on every phone or Android version.
- Memory and CPU are read from `dumpsys`, whose output differs between devices. A value that cannot be read is simply left out.
- Auto-stop only knows about apps PocketScreen launched, and it needs Shizuku and the service to be connected.
- Checks run every 30 seconds while the screen is on. With the screen off they run every 2 to 10 minutes, depending on the limits and how fast the battery is draining, so a stop can be that late. To keep checking all night, PocketScreen asks Android (through Shizuku) to leave it out of Doze and background limits.

## License

PocketScreen is source-available under the [PolyForm Strict License 1.0.0](LICENSE). You may read the code and use the app for any noncommercial purpose, such as personal use, study or hobby projects. You may not copy, redistribute, modify or build new works from it, and you may not use it commercially. For anything else, ask first.
