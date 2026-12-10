# QardioCore

This experimental workflow records ECG and associated sensors for review. It is not a diagnostic or emergency monitor; physical amplitude and experimental temperature are not validated calibrations. See [medical safety](../MEDICAL_SAFETY.md) and [limitations](../DEVICE_AND_ARCHIVE_LIMITATIONS.md).

1. Choose **Add Qardio device**, then QardioCore. Wear and prepare Core according to its instructions, keep the phone nearby, enable Bluetooth and allow discovery permissions.
2. On Devices choose **Find nearby Core** and **Connect** on the intended candidate. The app checks its identity. A saved Core can also be connected from Home or its device details.
3. When ready, choose **Start recording**. The live screen shows status, contact, signal and a waveform when available. **Bookmark**, notes and activity context are optional. A screen-off session has only narrow physical evidence; uninterrupted recording is not guaranteed.
4. Use **Stop** in the recording bar and confirm; wait while it saves. Open **History** → **ECG recording library**, then **Open** to review. Drag or pinch the graph to navigate; breaks are not joined. Use **Export** to save a copy.

A disconnect can leave gaps. Open **Settings → Data and storage → Troubleshooting / recovery**, or open a saved recording's menu and choose **Troubleshooting / recovery**. Select the recording, choose **Recover from charging Core**, and confirm only when the same Core is on its powered charger near the phone. Recovery is not guaranteed: the retained physical attempt produced no safely placed backfill. See [troubleshooting](troubleshooting.md) and [archives](archives.md).

Candidate instructions are subject to final device and UI acceptance; see [verification matrix](../FEATURE_VERIFICATION_MATRIX.md).
