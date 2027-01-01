# Changelog

All notable changes to this project will be documented in this file.

## [Unreleased]

## [1.1.2] - 2026-12-31

### Improved
- More AMS alerts are explained in plain words, with the slot when the code names one: overloaded slot (tangled or stuck spool), slipping feed motor, stuck filament buffer, loose tube, unreadable RFID tag, lost AMS connection, feed and unload failures, and automatic switch to another slot after a runout.
- Add printer, step 1: the "LAN Only mode and Developer mode are on" checkbox now sits right above Continue, so it is visible without scrolling.
- AMS slots have the same name everywhere, for example "AMS A, slot 1" (Filament tab, filament mapping and alerts).

### Fixed
- A wrong access code looked as if Connect did nothing, because the error was hidden behind the keyboard. The keyboard now closes and the error is scrolled into view.
- Refresh on the Printer tab now reconnects when there is no connection, for example after "Certificate changed" once the right printer is back. It never trusts a new certificate by itself.
- The Upload button on the Files tab has a name for screen readers.
- "Pause print?" and "Stop print?" close when the printer has already paused or ended the job by itself.

## [1.1.1] - 2026-12-29

### Added
- A "What's new in version N" popup the first time the app opens after an update, listing the release's highlights (bundled in the app, nothing is downloaded). It shows once; it waits when the app was opened to send a shared file, and never appears on a fresh install. Open it again any time from Settings > About > What's new.

## [1.1.0] - 2026-12-18

### Added
- Guided setup for new printers: turn on LAN Only and Developer mode, find the printer, connect, then a control check that confirms the printer accepts commands.
- "Check control" on the edit printer screen for printers added earlier.
- Pause / Resume, Light on / off and Stop buttons on the print notification. Stop asks first ("Stop this print? It can't be resumed." with Confirm stop / Keep printing; no answer within 10 seconds keeps printing), and the buttons are hidden while the printer is unreachable.
- "Part ready" notification: after a print finishes, the app keeps watching until the bed has cooled to a temperature you choose (35 °C by default, 25-60 °C in Settings > Notifications), then alerts once. Gives up after 45 minutes or when a new print starts; no alert when the bed was already that cool.
- Print history: every job your printers run while the app is connected is recorded on the phone (name, result, start, duration, weight). Open it from the History button on the Files tab; "Print again" opens the print sheet for the same file and plate if it's still on the printer. Delete single entries or clear the history (also in Settings).
- The Print tab shows a preview of the plate being printed next to the job name, read from the job's .3mf on the printer's storage (cached, fetched once per job).
- Tap a plate preview (print options, share screen, the job on the Print tab, print history) to open it full screen with pinch-zoom, drag to pan and double-tap to zoom.
- Printer alerts explain the most common HMS and print error codes in plain words (filament runout, AMS feed problems, clogs, spaghetti / first-layer detection, heater and fan faults, cancelled jobs, commands refused by the firmware...), naming the AMS slot when the code points at one. Unknown codes still show just the code.
- Zoom the camera stream: pinch to zoom up to 6x, drag to look around, double tap to zoom in on a spot or back out (also in full screen).
- Camera snapshot button (inline and full screen, Android 10 and newer): saves the current full camera frame to Pictures/HandyPrinter, with an Open action.
- While a print is paused, the Control tab allows extrude / retract and setting the nozzle and bed temperatures (for a filament swap); moving and homing stay locked, and a hint says why.
- Cancel button for uploads and downloads on the Files tab. Cancel stops the transfer at once, even when the connection has stalled, and a canceled upload is removed from the printer (also when you leave the share screen during an upload).
- While the printer is unreachable, the printer pages say how long ago the last update arrived ("Last update 40 s ago").
- The camera shows "No new picture for N seconds" over a frozen frame when the stream stalls.
- Undo after deleting a preheat preset.

### Improved
- Commands the printer refuses are reported instead of being shown as sent, with a hint to turn on Developer mode when the firmware blocks third-party apps. The authorization alert (HMS 0500_0500_0001_0007) is explained on the alert card and no longer raises a notification.
- Plate previews get a light or dark background picked from the model's filament color, so dark prints stay visible in dark mode (and white ones in light mode).
- The background monitor notification says "connection lost, reconnecting" instead of showing frozen progress, alerts once when the printer needs attention (access code, certificate or serial changed), notices added or removed printers, updates at most every 5 seconds unless the percentage changes, and stops after 10 minutes without a reachable printing printer.
- The local network permission is explained in a dismissible hint instead of a dialog on every launch; permissions are no longer requested again on rotation, and the notification prompt waits until the first printer is added.
- Renaming a printer (or changing its camera / model) no longer needs a live connection test.
- "Edit presets" on the Print tab opens Settings at the presets section.
- The launch screen follows the app's own light / dark setting.
- Jog and extrude buttons confirm what was sent.

### Fixed
- Nozzle and bed targets are limited to what the printer model supports (e.g. P1S bed 100 °C, A1 mini bed 80 °C), including preheat presets. The temperature and fan dialogs show the allowed range and refuse out-of-range values instead of silently sending the maximum (999 °C became 300 °C).
- "Add printer" closed immediately and showed the previous printer's values after the first save; "Edit" did the same on a printer saved once. Both now open with a fresh form every time.
- A malformed or oversized message from the printer (or any host answering during setup) could crash the app; it now drops the connection with an error.
- Editing a filament whose type isn't in the preset list (PLA-CF, PETG-HF, Support...) crashed the app on Save. The tray's own type, temperatures and profile are now kept when only the color changes.
- A wrong serial number showed "Connected" with an idle printer. The printer now shows "Serial rejected" with the reason and an Edit printer button, and stops retrying.
- Stopping a print (from the app or on the printer) is shown as "Stopped" in neutral colors and notified as "print stopped", not as a failure; pausing from the app no longer notifies you about your own pause.
- While the printer is unreachable, the printer pages show the last known state as such, the print and machine controls are disabled, and "Done at" no longer drifts (also hidden while paused). After a reconnect the status no longer flashes "Idle · 0°" mid-print.
- A connection that stops delivering status while printing is detected (refresh request, then reconnect) instead of staying "Connected".
- After a reconnect the app no longer re-posts "print paused" / "print failed" alerts.
- Clearer messages for a wrong access code (also mentions LAN Only / Developer mode), refused or closed connections and certificate changes, on the Printer and Files tabs and the share screen, instead of raw system text.
- The "different certificate" warning is shown (and must be confirmed) before an edited printer is saved, instead of flashing away as the screen closed.
- Storage transfers now resume the control connection's TLS session on the data connection, which printers that require session reuse need.
- Files tab uploads accept only sliced .3mf / .gcode files, ask before replacing a file of the same name and sanitize the file name; file names with line breaks can't inject storage commands any more.
- Dismissing the print options while a project was still loading no longer reopens them a moment later.
- Dragging the zoomed camera turned it black until the zoom was reset.
- Full-screen zoom works on the picture, not the black bars: double tap on a bar zooms in at the picture's edge, and panning can't push the picture off-screen.
- Print tab on narrow phones: "Done at" was cut off, "Remaining" wrapped mid-word and the layer count was clipped; Cool down was hidden behind the preset chips.
- Absurd temperatures and progress values from the printer are no longer displayed as-is.
- System Back goes up one folder on the Files tab, and returns to the Printer tab from Files or Settings before leaving the app.
- With notifications blocked, Settings says so and links to the app's notification settings instead of showing alert switches that look on.
- Reopening the app from Recents after a share no longer brings back the old share with an expired file grant.
- Discovery uses the address the announcement came from instead of trusting its Location text.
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
