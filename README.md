**English** | [日本語](README.ja.md)

# Filament Tag Manager

Android app for reading multi-standard 3D printer filament NFC tags (and QR/barcode caches) into a lossless intermediate profile (`FilamentProfile` v2) and writing compatible tags (currently Anycubic ACE format on NTAG213/215/216, with extensible `WriteReadiness` buttons for future TigerTag / OpenPrintTag writers).

## Current Status
- NFC reader (`enableReaderMode`): TigerTag / OpenSpool / Anycubic ACE
- Writer: Anycubic ACE (NTAG213/215/216, 2-tag continuous write + verify, lock bytes untouched)
- Lossless `FilamentProfile` v2 + `WriteReadiness` (Red / Yellow auto-fill preview / Green)
- 2-sigma primary material chips (`PLA`, `PETG`, `ABS`, `TPU`, `PA`, `ASA`, `PC`) + categorized `その他` picker
- Bundled seed data in `app/src/main/assets/db/` (`exact_cache.json`, `domain_rules.json`)
- Remembered QR scan mode preference (`SINGLE` default) and writer visibility toggles
- Back button navigation unified with double-tap to exit on Home screen
- **Pending hardware check:** Color byte order (`ABGR` / `ARGB`) on Page 20 can be toggled in Settings for physical ACE 2 Pro verification.
- **M6 (planned):** CameraX + ML Kit Barcode Scanning integration.

## Build (Android Studio)
- Tested with **Gradle 9.5** / AGP 8.7.2 / Java 25 (`minSdk 29`, `compileSdk 35`).
- Run unit codec checks offline with:
  ```bash
  python3 verify_codecs.py
  ```

## Disclaimer & Non-Goals
- Unofficial compatibility tool. Not affiliated with Anycubic, Bambu Lab, Prusa Research, or TigerTag Project.
- Signed proprietary tags (e.g. Bambu Lab RSA-2048 MIFARE Classic) are **read-only**; tag cloning/signature bypass is intentionally not implemented.
- TigerTag specification referenced under CC-BY-4.0 / CC0-1.0 reference tables.
