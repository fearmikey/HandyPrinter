# Changelog

All notable changes to this project will be documented in this file.

## [1.0.0] - Unreleased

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
