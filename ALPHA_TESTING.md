# Voluntary alpha testing

Owners of legacy Qardio devices are invited to help test this independent experimental Android application. It is not a certified medical device and must not be relied on for diagnosis, treatment decisions or emergency monitoring. Participation is voluntary; use only devices and data you are comfortable testing.

## Before testing

1. Read [installation instructions](INSTALLATION.md), [known issues](KNOWN_ISSUES.md), [privacy information](PRIVACY.md) and the [verification matrix](FEATURE_VERIFICATION_MATRIX.md). Preserve independent backups. Exports can contain sensitive health data and are not encrypted by the app.
2. Download the signed APK and matching source from the release, then check their SHA-256 values against the release's `SHA256SUMS.txt`. The release is version `0.0.0.1-alpha`, versionCode `53`; minimum Android API 21, target API 36.
3. Test only functions you choose. Device behavior, physical BLE, screen-off recording and most hardware workflows have not been accepted on this candidate. Temperature measurements may require 1–3 minutes; the waiting policy was tested with a controlled clock through 240 seconds, not validated on physical hardware.

## Reporting

Use the matching issue template from the repository’s Issues tab. Include device model and firmware if available, phone model, Android and app versions, reproduction steps, expected and actual behavior, and relevant sanitized diagnostic information. Avoid posting private ECG recordings, medical information, device identifiers or identifiable BLE captures. Diagnostics may be shared only voluntarily, with explicit authorization and after removing sensitive information. The app does not automatically upload health data. See [SECURITY.md](SECURITY.md) for private vulnerability reporting.

Physical acceptance is partial: an in-place Code47-to-Code53 upgrade was observed on one Ulefone, along with Home, a History archive reference, Settings and saved devices. This does not establish recording, BLE or other hardware acceptance. See the verification matrix for real-sample replay, synthetic checks, experimental features and known limitations.
