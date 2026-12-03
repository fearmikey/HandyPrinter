# Handy Printer

A free and open-source Android companion app for Bambu Lab 3D printers that works entirely over your local network. No account, no vendor cloud, no relay servers, no analytics: the app only talks to the printers you add.

> Independent project, not affiliated with or endorsed by Bambu Lab. Product names are used only to describe compatibility.

## Features

- **LAN-only**: status and control over MQTT/TLS (port 8883), storage over FTPS (990), camera over RTSPS (322) or the TLS JPEG stream (6000). Nothing leaves your network.
- **Guided setup**: a step-by-step walkthrough to enable LAN Only and Developer mode, find the printer (SSDP discovery, or by IP address), log in with the access code, and check that the printer accepts commands. The serial number is read from the printer's certificate.
- **Certificate pinning**: the printer's TLS certificate is pinned on the first successful login; you are asked before a changed certificate is trusted.
- **Live status**: progress, layer, remaining time and ETA, print stage, nozzle/bed/chamber temperatures, fan speeds, speed level, print errors and HMS alert codes. Commands the printer refuses are reported, with a hint when Developer mode is needed.
- **Controls**: pause, resume and stop (with confirmation), speed levels (silent/standard/sport/ludicrous), temperature targets with preheat presets (editable in Settings) and cool down, part/aux/chamber fans, chamber light, X/Y/Z jog and homing, extrude/retract, timelapse and recording toggles, calibration, and a raw G-code console.
- **Camera**: live view for X1/H2 (RTSP over TLS) and P1/A1 (JPEG stream) printers, full-screen mode, per-printer override; hide it to save bandwidth and screen space.
- **AMS**: units with humidity and temperature, tray material, color and remaining filament, active tray; load, unload and edit filament (material + color).
- **Files**: browse the printer's storage, upload `.3mf`/`.gcode` from your phone (optionally print right away), download (e.g. timelapses), delete. Start a print with plate selection, preview image (tap to pinch-zoom), time/weight estimate, filament-to-AMS mapping (auto-suggested by material and color), and bed leveling / flow / vibration calibration / timelapse options. Unsliced projects are flagged.
- **Share to printer**: open or share `.3mf`/`.gcode` files (one or several) from a browser or file manager to Handy Printer, pick the printer and folder, and upload, optionally starting the print.
- **Notifications**: an optional background monitor keeps the local connection open while a print runs and notifies you when it finishes, fails, pauses or raises an alert.
- **Multiple printers**, Material 3 design with system/light/dark theme, optional wallpaper colors (Android 12+) and pure black dark mode; tablet and landscape layouts with a navigation rail and side-by-side camera.

## Printer setup

1. On the printer: Settings → Network (WLAN) → turn on **LAN Only** mode, and note the IP address and access code.
2. On firmware with authorization control, also turn on **Developer mode** (at the bottom of the same menu) so third-party clients may send commands.
3. In the app: Add printer and follow the walkthrough. It finds the printer, logs in with the access code and finishes with a control check. For printers added earlier, Edit printer → Check control runs the same check.

On Android 17 and later the app asks for the **Nearby devices / local network** permission, which Android requires for any LAN access.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Sockets to printers on your LAN |
| `ACCESS_LOCAL_NETWORK` | Android 17+ runtime permission for LAN access |
| `CHANGE_WIFI_MULTICAST_STATE` | Receive printer discovery announcements |
| `POST_NOTIFICATIONS` | Print progress and event notifications |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keep monitoring a running print in the background |

## Architecture

Compose UI → `AndroidViewModel` (StateFlow) → `ConnectionManager` (one ref-counted `PrinterConnection` per printer) → small hand-written protocol clients in `net/` (MQTT 3.1.1, implicit FTPS, SSDP, camera streams). See `.agent_manifest.json` for the full code map.

## Building

```bash
./gradlew assembleDebug          # debug APK
./gradlew testDebugUnitTest      # unit tests
./gradlew assembleRelease        # unsigned release APK (app/build/outputs/apk/release/)
```

Requires JDK 17+ and the Android SDK (compileSdk 37.1).

### Reproducible builds

Release APKs are built with `scripts/build-release.sh <tag>` from a fresh clone of the tag and signed with v2+v3 signatures only, so F-Droid's own build of the same tag is byte-identical and can carry the developer's signature. The build contains no timestamps, absolute paths or machine-dependent inputs, and the ART baseline profile is disabled for that reason.

## License

Copyright (C) 2026 the Handy Printer contributors.

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See [LICENSE](LICENSE).

## Dependencies & licenses

| Dependency | License |
|---|---|
| AndroidX (Core, Activity, Lifecycle, Compose, Material 3) | Apache-2.0 |
| AndroidX Media3 ExoPlayer + RTSP | Apache-2.0 |
| Kotlin coroutines | Apache-2.0 |
| org.json (unit tests only) | Public domain |
