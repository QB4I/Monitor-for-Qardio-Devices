# QardioTemp / TD-1261

This thermometer workflow is experimental; physical acceptance of this candidate is pending. Follow the thermometer manufacturer's instructions and [medical safety](../MEDICAL_SAFETY.md).

1. Choose **Add Qardio device** and the QardioTemp entry. Wake the thermometer, enable Bluetooth and grant discovery permissions.
2. Choose **Find nearby device** and select the intended device. Take readings following the device instructions while connected.
3. The screen shows the latest saved temperature and trends. **This session** groups readings under a logical device session; the session ends after four minutes after readiness without session activity, or when you choose **End session and disconnect**. This provisional inactivity timeout provides margin for the owner-reported 1-3 minute wait; it is not a verified measurement or averaging period. **View session readings** lists the reports when available. Reports can include stored or repeated readings, and times can be phone receipt times; do not assume each report is a new physical measurement. The device clock is unverified even when a timestamp is present. Identical notifications within two seconds on one connection are coalesced in History as a heuristic; a distinct identical reading could be coalesced. Raw notifications remain in diagnostics.
4. If the device sleeps or the connection is lost, keep it near the phone; follow the reconnect status, or wake it and scan again if the session has ended. Choose **End session and disconnect** when finished. Review saved measurements in **History**. **Device details and diagnostics** offers log export for completed sessions.

See [troubleshooting](troubleshooting.md) and [device limitations](../DEVICE_AND_ARCHIVE_LIMITATIONS.md).

Candidate instructions are subject to final device and UI acceptance; see [verification matrix](../FEATURE_VERIFICATION_MATRIX.md).
