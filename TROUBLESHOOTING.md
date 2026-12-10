# Troubleshooting
- If discovery fails, check Bluetooth and Android Nearby devices permissions; older Android versions may require location permission for BLE scanning. Wake the device and retry.
- For QardioTemp, allow the reported 1-3 minute wait. The provisional waiting window starts after readiness. A received report can be stored or repeated; its device timestamp is unverified. Use End session to cancel.
- If an archive cannot open or export, check provider access and free space. Retain the source and verify any exported archive before relying on it.
- A signing conflict prevents in-place upgrade. Do not uninstall or clear app data as a workaround; investigate the signing identity.
- Use synthetic data when reporting problems. Do not post recordings or identifiers publicly. See SECURITY.md.
