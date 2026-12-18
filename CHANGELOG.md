# Changelog

All notable changes to this project will be documented in this file.

## [Unreleased]

### Added

- Zoom the camera stream: pinch to zoom up to 6x, drag to look around, double tap to zoom in on a spot or back out (also in full screen).
- Cancel button for uploads and downloads on the Files tab; a canceled upload is removed from the printer.
- Undo after deleting a preheat preset.
- The camera shows "No new picture for N seconds" over a frozen frame when the stream stalls.

### Fixed

- "Add printer" closed immediately and showed the previous printer's values after the first save; "Edit" did the same on a printer saved once. Both now open with a fresh form every time.
- The "different certificate" warning is shown (and must be confirmed) before an edited printer is saved, instead of flashing away as the screen closed.
- Dragging the zoomed camera turned it black until the zoom was reset.
- Full-screen zoom works on the picture, not the black bars: double tap on a bar zooms in at the picture's edge, and panning can't push the picture off-screen.
- Editing a filament whose type isn't in the preset list (PLA-CF, PETG-HF, Support...) crashed the app on Save. The tray's own type, temperatures and profile are now kept when only the color changes.
- Print tab on narrow phones: "Done at" was cut off, "Remaining" wrapped mid-word and the layer count was clipped; Cool down was hidden behind the preset chips.
- The temperature and fan dialogs show the allowed range and refuse out-of-range values instead of silently sending the maximum (999 °C became 300 °C).
- While the printer is unreachable the Print tab shows the last known state as such, the print and machine controls are disabled, and "Done at" no longer drifts (also hidden while paused).
- System Back goes up one folder on the Files tab, and returns to the Printer tab from Files or Settings before leaving the app.
- Files tab uploads accept only sliced .3mf / .gcode files, ask before replacing a file of the same name and sanitize the file name.
- Dismissing the print options while a project was still loading no longer reopens them a moment later.
- With notifications blocked, Settings says so and links to the app's notification settings instead of showing alert switches that look on.
- The local network permission is explained in a dismissible hint instead of a dialog on every launch; permissions are no longer requested again on rotation, and the notification prompt waits until the first printer is added.
- Reopening the app from Recents after a share no longer brings back the old share with an expired file grant.
- Renaming a printer (or changing its camera / model) no longer needs a live connection test.
- "Edit presets" on the Print tab opens Settings at the presets section.
- The launch screen follows the app's own light / dark setting.
- Jog and extrude buttons confirm what was sent.

### Fixed

- A malformed or oversized message from the printer (or any host answering during setup) could crash the app; it now drops the connection with an error.
- After a reconnect the app no longer re-posts "print paused" / "print failed" alerts, and the status no longer flashes "Idle · 0°" mid-print.
- The background monitor notification now says "connection lost, reconnecting" instead of showing frozen progress, alerts once when the printer needs attention (access code, certificate or serial changed), notices added or removed printers, and stops after 10 minutes without a reachable printing printer. It also updates at most every 5 seconds unless the percentage changes.
- A wrong serial number now shows an error instead of "Connected" with an idle printer.
- A connection that stops delivering status while printing is detected (refresh request, then reconnect) instead of staying "Connected".
- Stopping a print from the app (or the printer's cancel) is reported as "print stopped", not "print failed"; pausing from the app no longer notifies you about your own pause.
- Clearer messages for wrong access code (also mentions LAN Only / Developer mode), refused connections, closed connections and certificate changes, instead of raw system text.
- Storage transfers now resume the control connection's TLS session on the data connection, which printers that require session reuse need.
- File names with line breaks can't inject storage commands any more.
- Discovery uses the address the announcement came from instead of trusting its Location text.
- Absurd temperatures and progress values from the printer are no longer displayed as-is.
- Reconnect backoff is only reset after the printer actually sent status, so a printer that drops every session isn't hammered.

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
