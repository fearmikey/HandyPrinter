<h1 align="center"><img src="docs/readme/header.svg" width="100%" alt="Handy Printer"></h1>

<p align="center">
  <a href="https://github.com/fearmikey/HandyPrinter/releases/latest"><img src="https://img.shields.io/github/v/release/fearmikey/HandyPrinter?style=flat-square&color=1F9A60&labelColor=053B22&label=release" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-1F9A60?style=flat-square&labelColor=053B22" alt="Android 8.0+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-1F9A60?style=flat-square&labelColor=053B22" alt="license GPL-3.0-or-later"></a>
  <img src="https://img.shields.io/badge/cloud-none-1F9A60?style=flat-square&labelColor=053B22" alt="cloud none">
</p>

<p align="center">
  <a href="#on-the-wire">On the wire</a> ·
  <a href="#features">Features</a> ·
  <a href="#printer-setup">Printer setup</a> ·
  <a href="#permissions">Permissions</a> ·
  <a href="#building">Building</a>
</p>

A free and open-source Android companion app for Bambu Lab 3D printers that works entirely over your local network. No account, no vendor cloud, no relay servers, no analytics: the app only talks to the printers you add.

> Independent project, not affiliated with or endorsed by Bambu Lab. Product names are used only to describe compatibility.

<table align="center">
  <tr>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="160" alt="Print"><br><sub>Print</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="160" alt="Start a print"><br><sub>Start a print</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="160" alt="Filament"><br><sub>Filament</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="160" alt="Control"><br><sub>Control</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="160" alt="Files"><br><sub>Files</sub></td>
  </tr>
</table>

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## On the wire

Everything the app sends goes from your phone to your printer, over these connections:

| Layer | Connection | Port |
|---|---|:---:|
| Status and control | MQTT over TLS | `8883` |
| Files and timelapses | FTPS | `990` |
| Camera, X1 / H2 | RTSP over TLS | `322` |
| Camera, P1 / A1 | JPEG stream over TLS | `6000` |

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## Features

- **LAN-only**: status and control over MQTT/TLS (port 8883), storage over FTPS (990), camera over RTSPS (322) or the TLS JPEG stream (6000). Nothing leaves your network.
- **Guided setup**: a step-by-step walkthrough to enable LAN Only and Developer mode, find the printer (SSDP discovery, or by IP address), log in with the access code, and check that the printer accepts commands. The serial number is read from the printer's certificate.
- **Certificate pinning**: the printer's TLS certificate is pinned on the first successful login; you are asked before a changed certificate is trusted.
- **Live status**: progress, layer, remaining time and ETA, a plate preview of the current job (from its `.3mf` on the printer), print stage, nozzle/bed/chamber temperatures, fan speeds, speed level, print errors and HMS alert codes, with a plain-language explanation for the most common ones. Commands the printer refuses are reported, with a hint when Developer mode is needed.
- **Controls**: pause, resume and stop (with confirmation), speed levels (silent/standard/sport/ludicrous), temperature targets limited to the printer model, with preheat presets (editable in Settings) and cool down, part/aux/chamber fans, chamber light, X/Y/Z jog and homing, extrude/retract (also while paused, for a filament swap), timelapse and recording toggles, calibration, and a raw G-code console.
- **Camera**: live view for X1/H2 (RTSP over TLS) and P1/A1 (JPEG stream) printers, full-screen mode, pinch and double-tap zoom, snapshots to Pictures/HandyPrinter (Android 10+), per-printer override; hide it to save bandwidth and screen space.
- **AMS**: units with humidity and temperature, tray material, color and remaining filament, active tray; load, unload and edit filament (material + color).
- **Files**: browse the printer's storage, upload `.3mf`/`.gcode` from your phone (optionally print right away), download (e.g. timelapses), delete; transfers can be canceled. Start a print with plate selection, preview image (tap to pinch-zoom), time/weight estimate, filament-to-AMS mapping (auto-suggested by material and color), and bed leveling / flow / vibration calibration / timelapse options. Unsliced projects are flagged and can't be started. "Find models" lists popular model sites and opens them in your browser; the app itself never fetches them.
- **Print history**: every job your printers run while the app is connected is kept on the phone (result, start, duration, weight, plate preview), with "Print again" for files still on the printer.
- **Share to printer**: open or share `.3mf`/`.gcode` files (up to 20 at once) from a browser or file manager to Handy Printer, pick the printer and folder, and upload, optionally starting the print.
- **Notifications**: when the app is open while a print runs, an optional background monitor starts; it keeps the local connection open after you leave the app and notifies you when the print finishes, fails, pauses or raises an alert, and when the bed has cooled enough to take the part off (part-ready alert, threshold in Settings). The print notification has Pause / Resume, Light and Stop buttons; Stop asks for confirmation first. The monitor stops a minute after all printers are idle.
- **Multiple printers**, Material 3 design with system/light/dark theme, optional wallpaper colors (Android 12+) and pure black dark mode; tablet and landscape layouts with a navigation rail and side-by-side camera.

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## Printer setup

1. On the printer: Settings → Network (WLAN) → turn on **LAN Only** mode, and note the IP address and access code.
2. On firmware with authorization control, also turn on **Developer mode** (at the bottom of the same menu) so third-party clients may send commands.
3. In the app: Add printer and follow the walkthrough. It finds the printer, logs in with the access code and finishes with a control check. For printers added earlier, Edit printer → Check control runs the same check.

On Android 17 and later the app asks for the **Nearby devices / local network** permission, which Android requires for any LAN access. If you deny it, the app can't reach your printers at all; grant it later in Android's app settings.

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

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

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## Building

```bash
./gradlew assembleDebug          # debug APK
./gradlew testDebugUnitTest      # unit tests
./gradlew assembleRelease        # unsigned release APK (app/build/outputs/apk/release/)
```

Requires JDK 17+ and the Android SDK (compileSdk 37.1).

### Reproducible builds

Release APKs are built with `scripts/build-release.sh <tag>` from a fresh clone of the tag and signed with v2+v3 signatures only, so F-Droid's own build of the same tag is byte-identical and can carry the developer's signature. The build contains no timestamps, absolute paths or machine-dependent inputs, and the ART baseline profile is disabled for that reason.

## Testing

### Unit tests

```bash
./gradlew testDebugUnitTest
```

JVM unit tests live in `app/src/test/java/com/fearmikey/handyprinter/`:

- `ProtocolTest`: FTP `LIST` parsing, the camera auth packet, fan percentages, HMS code formatting, incremental report merging, and the shared-file name/type check.
- `UiLogicTest`: preheat preset JSON round trip and clamping, IP/host validation, connection error mapping.
- `CameraZoomTest`: the camera zoom math (pinch limits, pan clamping, double tap in/out).
- `UiRulesTest`: value dialog range check, "Done at" visibility, certificate pin check, upload name filter, camera stale timing.
- `HmsTextTest`: HMS / print error code keys and the plain-language lookup (AMS unit/slot folding, unknown codes).
- `PausedControlsSnapshotTest`: which Control tab buttons work while printing / paused / idle, and snapshot file names.
- `FilamentPresetsTest`: filament types that aren't in the preset list.
- `ConnectionRobustnessTest`: MQTT packet limits and malformed packets, rejected subscriptions, report parsing after a reconnect, the no-report watchdog, connection error mapping, discovery source address.
- `MonitorLogicTest`: background monitor notifications (no duplicates, stop vs. failure, update throttling).
- `FtpsTest`: path control-character rejection, cancelling a blocked upload, and TLS session resumption on the data connection against a local test server.
- `QaFollowupsTest`: "Last update" age, a user stop shown as "Stopped", the status label for a rejected serial, storage error texts.

Reports: `app/build/reports/tests/testDebugUnitTest/index.html`. Lint: `./gradlew lintDebug` (`app/build/reports/lint-results-debug.html`). There are no instrumented (`androidTest`) tests yet.

### Simulated printer (debug builds only)

Debug builds contain an in-process fake P1S so you can try every screen without a printer. In Settings, tap **Add simulated P1S (debug)**, or add a printer by hand with the host `simulator.invalid` and any non-empty access code (`.invalid` is a reserved domain that never resolves, so no network traffic happens). The simulator sends P1-style status reports through the real parser, accepts the real command JSON, runs short simulated print jobs, has an AMS and an in-memory storage with sample `.3mf` projects, a `.gcode` file and a timelapse, and draws camera frames. Settings also shows test events per simulated printer (filament runout, HMS alert, fail, finish now, clear errors, 10x speed). Its state is kept in memory and resets when the app process restarts.

The simulator code is in `app/src/debug/java/com/fearmikey/handyprinter/printer/`. Release builds use a no-op stub from `app/src/release/`, so none of it ships.

The simulator bypasses the network clients in `net/` (MQTT, FTPS, camera), so it doesn't test them; that still needs a real printer.

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## License

Copyright (C) 2026 the Handy Printer contributors.

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See [LICENSE](LICENSE).

## Dependencies & licenses

| Dependency | License |
|---|---|
| AndroidX (Core, Core SplashScreen, Activity, Lifecycle, Compose, Material 3, Material Icons Extended) | Apache-2.0 |
| AndroidX Media3 ExoPlayer + RTSP | Apache-2.0 |
| Kotlin coroutines | Apache-2.0 |
| JUnit 4 (unit tests only) | EPL-1.0 |
| org.json (unit tests only) | Public domain |
