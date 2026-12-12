# Monitor for Qardio Devices

Record and review ECG from a QardioCore C100 on Android. Recordings stay on your phone, and you can export them without a Qardio account.

**[Download the Android APK](https://github.com/QB4I/Monitor-for-Qardio-Devices/releases/download/v0.0.0.1-alpha/Monitor-for-Qardio-Devices-0.0.0.1-alpha-code53.apk)** · [Alpha release and checksums](https://github.com/QB4I/Monitor-for-Qardio-Devices/releases/tag/v0.0.0.1-alpha) · [Installation](INSTALLATION.md)

[![Support via PayPal](https://img.shields.io/badge/Support_via_PayPal-00457C?style=for-the-badge&logo=paypal&logoColor=white)](https://paypal.me/stabblocks)

## Why this project exists

A working chest strap can outlast the software it came with. This independent project gives owners a way to keep using that hardware, see what it records and keep a copy they control.

## Your first Core recording

1. Download the signed APK above, check its SHA-256 against the release checksum and follow the [installation guide](INSTALLATION.md). Code53 requires Android 5.0 or later. Compatibility varies by phone.
2. Open the app, review the welcome information and enable Bluetooth. Allow nearby-device access when asked. Older Android versions may request Location for scanning.
3. Charge the Core, unplug it, and wear it with the electrodes against your skin. Keep your phone close. If an old pairing prevents setup, remove the strap anchor and press the recessed pairing button with a paper clip. Two green flashes confirm the pairing reset. Reattach the anchor before wearing it. See the [C100 manual, page 23](https://bloeddrukmeter.shop/handleiding/qardio_c100_handleiding.pdf#page=23).
4. Choose **Add Qardio device → QardioCore → Find nearby Core**. Select your Core and tap **Connect**. Accept the Android pairing prompt if it appears.
5. Tap **Start recording** when ready. Check the waveform and contact indicator. To finish, tap **Stop**, confirm, and wait for the save confirmation.
6. In **History → ECG recording library**, open a recording, drag or pinch to explore it, or export a copy. Keep independent backups. [Archive and import guide](docs/archives.md)

## Inside the app

Earlier alpha emulator captures, from left to right: device selection, History and optional support.

<img src="docs/images/add-device-api35-dark.png" width="30%" alt="Device selection in dark mode"> <img src="docs/images/history-api23-light.png" width="30%" alt="History and archive library"> <img src="docs/images/support-api23-light.png" width="30%" alt="Optional project support">

## What works in the alpha

| Feature | What to expect |
|---|---|
| Core ECG | Bluetooth connection, live waveform, saved recording review, bookmarks and export. A disconnect can leave visible gaps. Backfill is not guaranteed. |
| Core telemetry | Battery and contact information where available. Accelerometer data and experimental thermal estimates are available for research. Skin temperature and respiratory rate have no validated measurement here. |
| Other devices | Experimental workflows for Arm, Arm 2, Base2 and TD-1261. See the [device guides](docs/getting-started.md). |
| Long archives | The first graph appeared in about 1.4 seconds in two emulator tests. A late window could take over a minute before indexing finished. |

**Testing status.** Code53 upgraded successfully on one Ulefone and opened Home, Settings and History. The owner has yet to complete a live hardware recording test with this version. Historical ECG replay, emulator tests and synthetic tests cover different parts of the app. See the [verification matrix](FEATURE_VERIFICATION_MATRIX.md), [supported devices](SUPPORTED_DEVICES.md) and [known issues](KNOWN_ISSUES.md).

## Help test or contribute

Legacy device owners are welcome. Read the [alpha tester guide](ALPHA_TESTING.md) and [choose an issue template](https://github.com/QB4I/Monitor-for-Qardio-Devices/issues/new/choose). Include your device model, Android version and steps to reproduce. Keep medical information, identifiable ECGs, Bluetooth addresses and credentials out of public reports. Exports can contain sensitive data and are unencrypted. [Privacy](PRIVACY.md) · [Security reporting](SECURITY.md)

Developers can start with the [build instructions](BUILD.md) and [tests](TESTING.md). Describe the behavior a change addresses and include a reproducible check using synthetic data where possible.

## Support the project

Hi, I’m Mamed. I’m a jeweler by profession, and I’ve been making things with my hands since I was six. I started this project because a working device deserves a second life.

I develop the app using my own time and equipment. If it has helped you, you can [buy me a coffee via PayPal](https://paypal.me/stabblocks). It helps me acquire test hardware and investigate features that were never documented. Testing a device or filing a clear bug report helps, too. Thank you for being here.

## Safety, independence and license

This independent experimental app is not a certified medical device. It has not been clinically validated for diagnosis, treatment decisions or emergency monitoring. Qardio has not endorsed this project. Product names and trademarks belong to their respective owners. [Medical and safety information](MEDICAL_SAFETY.md)

The application is licensed under [AGPL-3.0-only](LICENSE). The [release](https://github.com/QB4I/Monitor-for-Qardio-Devices/releases/tag/v0.0.0.1-alpha) includes the source archive corresponding to its signed APK. [Third-party notices](THIRD_PARTY_NOTICES.md)
