# Transparent Recents Scrim

An Xposed module that removes the overview scrim behind Android recents — not just at
rest, but during the whole transition. On Android 17 the launcher animates a gray
`overviewScrimColor` in as recents opens; this module forces every scrim color source
to `ScrimColors(0, 0)`, so there is no gray fade at all.

## Requirements

- Android 13+ (developed and tested on Android 17 / SDK 37, Nothing Phone (3a))
- An Xposed framework (LSPosed, Vector, etc.)
- Scope: `com.google.android.apps.nexuslauncher`

## Install

1. Install `TransparentRecentsScrim.apk`.
2. Enable the module and scope it to `com.google.android.apps.nexuslauncher`.
3. Reboot (or force-stop the launcher).

## What it hooks

- `RecentsState.getScrimColor(Context)`
- `FallbackActivityInterface.getOverviewScrimColorForState(...)`
- `LauncherActivityInterface.getOverviewScrimColorForState(...)`
- `FallbackWindowInterface.getOverviewScrimColorForState(...)`

all forced to a transparent `ScrimColors`. It also zeroes direct
`ScrimView.setScrimColor` / `setBackgroundColor` calls, clears any color that still
reaches the `ScrimView` draw pass, and removes the `RecentsActivity` window background.

## Build

```bash
./build.sh
```

Uses `$ANDROID_SDK_ROOT` (default `~/Android/Sdk`), build-tools 37.0.0, and the debug
keystore at `~/.android/debug.keystore`. The signed APK is written to
`TransparentRecentsScrim.apk`.
