# Changelog

## Unreleased

- Removed Saver's device-wide force-idle/unforce behavior; Doze is no longer modified by Saver.
- Retained session records until the keep-alive service completes display and package cleanup.
- Resource Saver now checks the current Game Mode and standby bucket against its recorded applied values before restoring, preserving external changes.
- Malformed Game AFK restoration records now fail explicitly instead of being treated as empty state.
- Parking authorization tokens are bound to the actual display and expire after one minute.
- Low-battery stop alerts now include both the observed level and configured threshold; the default threshold is unchanged.
- Allowed the dashboard to adapt to device orientation and changed the public app label to VScreen.

This file covers the versions up to 0.20, which were named `v<version>.<build>`. From 1.0.0 on, releases are named `v<major>.<minor>.<patch>` and each release page lists what changed.

## 0.20

- The notification now counts an app as soon as it is up: the notification service starts once the app is confirmed on its display, so it no longer says "No apps running" while an app is running.
- When the keyboard opens in the viewer, the viewer shrinks to the space above it and the whole display is scaled down to fit there, as in the early versions, so the app's bottom rows (for example Termux's key rows) and input line stay visible. Replaces the sliding display.
- The main screen refreshes by itself after any change to Settings, an app's settings, quick launch entries or sizes.
- New auto-stop limit "Stop at time": stops an app at a clock time (for example 7:00 AM). It means the next time the clock reaches it after the app is launched, once, and works with the screen off. Set a default in Settings or a time per app.
- Running apps now show the limits that apply to them ("Stops at 35% battery · 45°C · 7:00 AM"), so you don't have to open the app's menu to see them.
- Auto-stop limits now work while the screen is off. The checks used to wait on a timer that doesn't run while the phone is in deep sleep, so a battery, temperature or time limit only fired when you woke the phone. They now run from alarms that wake it briefly: every 30 s with the screen on; with it off, as late as the limits allow (battery limits from the recent drain rate, at most every 10 minutes), and a time limit exactly when it runs out.
- An app closed by an auto-stop limit now stays in Running now with the reason (temperature, battery or timer), the numbers behind it, how long it ran and the exact time it stopped. It stays until you dismiss it or relaunch the app.
- Less background work: the notification, crash check and limits now share one scan every 30 s (60 s while the screen is off) instead of scanning every 5 s. Battery and temperature changes reuse the last scan. Time limits are checked at the exact moment they run out, and an auto-stop skips an app that has already quit.
- Update checker: Settings → Updates checks GitHub for a newer release, and the app looks by itself at most twice a day (can be turned off).
- Relaunching an app that is already running now asks first, but only when its size, refresh rate or orientation changed since it started. Otherwise you get the "already running" message.
- The notification's app count is read from the live display list, so it no longer keeps showing an app you already stopped. With nothing running it says "No apps running".
- Apps are launched with a fresh task so "Hide apps from Recents" also works for apps that already had an entry in Recents.
- The viewer attaches the display again when you come back to it, and reconnects to the service if it was dropped.
- Each hidden display is kept awake with its own wake lock.
- Auto-stop fixes, notification and UI polish.
- Removed the development notes file and the old `build-N` pre-release naming.

## 0.19

- New interface: indigo theme, redesigned main screen, Settings and per-app settings sheets, new icons.
- Per-app refresh rate (Android 14+), with a default in Settings.
- Multi-touch in the viewer and a smoother viewer.
- Fixed a false "crashed" notice for apps that were started on the main screen.
- Fixed the mute icon state and stop button text.

## 0.18

- Per-app keyboard and back-gesture options (they follow Settings unless changed).
- Launching an app that is already running no longer starts a second copy.
- Display removal after stopping an app is faster.
- Apps that die on their own are noted, with a button to relaunch them.
- The viewer handles back swipes itself instead of letting the system show the status bar.
- Phones that report no support for apps on secondary displays get a clear message instead of an app opening on the main screen.

## 0.17

- First tracked releases: hidden displays through Shizuku, quick launch, per-app size, auto-stop (battery, time, temperature), memory and CPU stats, and the debug log.
- Fixed the app crashing on launch, the CPU figure (now a share of the whole CPU) and the duplicate "Off" / "Default (Off)" options.
- Shows the time left next to the elapsed time when an app has a time limit.
- Apps are launched with "exclude from Recents" (Settings can turn this off).
- Proper README, a working CI build and one release per build.
