# Changelog

All notable changes to this project will be documented in this file.

## [Unreleased]

### Added

- Zoom the camera stream: pinch to zoom up to 6x, drag to look around, double tap to zoom in on a spot or back out (also in full screen).

## [1.0.1] - 2026-12-02

### Added
- Open or share `.3mf` / `.gcode` files (up to 20 at once) from a browser or file manager to Handy Printer: choose printer and folder, upload, and optionally start the print.
- Preheat presets (PLA, PETG, ABS, TPU by default, editable in Settings) and a Cool down action.
- Appearance settings: system / light / dark theme, wallpaper colors (Android 12+) and pure black dark mode.
- Option to hide the camera on the printer screen.
- "Find models" links to popular model sites (opened in your browser).
- Launch screen.

### Improved
- Redesigned printer, files, filament, setup and settings screens; swipe between Print / Control / Filament.
- Tablet and landscape layouts with a navigation rail and the camera beside the controls.
- Print options as a bottom sheet with a larger plate preview; unsliced projects are flagged and can't be started.
- Confirmation messages and haptic feedback for printer commands.
- Clearer connection error messages and setup form validation.
- Progress notification shows the status in the title so it stays visible when collapsed.
- All UI text moved to string resources, ready for translation.

### Fixed
- AMS mapping in the print dialog now updates when AMS data arrives late.
- Large `.3mf` files no longer risk running out of memory when reading plate previews.

## [1.0.0] - 2026-12-02

### Added
- LAN-only connection to Bambu Lab printers (MQTT over TLS), no account or cloud relay.
- Printer discovery on the local network and manual setup with IP address and access code.
- Certificate pinning on first connection, with a prompt when the printer's certificate changes.
- Live print status: progress, layers, remaining time, stage, temperatures, fans, speed, alerts.
- Controls: pause, resume, stop, speed levels, temperatures, fans, chamber light, axis jog, home, extrude, calibration, G-code console.
- Live camera for RTSP-over-TLS (X1/H2) and JPEG-stream (P1/A1) printers, with full-screen view.
- AMS view with humidity, tray colors and remaining filament; load, unload and edit filament.
- Printer storage browser: upload, download, delete, and start prints with plate selection and filament-to-AMS mapping.
- Background print monitor with progress, finished, failed, paused and alert notifications.
- Multiple printers.
