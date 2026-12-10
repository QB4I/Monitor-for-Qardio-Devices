# Troubleshooting

- **Device not found:** Enable Bluetooth, allow requested Android permissions, wake the intended device and keep it near the phone. Retry the relevant **Find nearby** action after the scan ends. Older Android versions may need Location permission for discovery. Compatibility is not established for every device.
- **Connection or measurement interrupted:** Keep the device nearby and inspect the app status. An Arm measurement does not restart automatically. Partial cuff values are not a final result. For Core, a recording may contain gaps; do not assume missing data can be recovered.
- **Core recovery:** Finish other recording or file operations first. Open **Settings → Data and storage → Troubleshooting / recovery**, or open a saved recording's menu and choose **Troubleshooting / recovery**. Select the recording, tap **Recover from charging Core**, and confirm only when the same Core is on its powered charger near the phone. Recovery may return no safely placed samples. The original recording is preserved; keep an independent copy.
- **Archive unavailable or export fails:** Check the destination's access and free space, and keep the original. A failed destination may contain a partial file. Reopen or locate the archive using the document picker; a link alone is not a backup. See [archives](archives.md).
- **Update rejected:** Confirm the APK checksum and signing certificate. A differently signed APK cannot update the existing installation. Do not clear storage or uninstall as a workaround; see [installation](../INSTALLATION.md).
- **Need help:** Settings → **Report a problem** previews a minimal technical report. Review what you choose to share; recordings and exports can contain sensitive information. Contact kubachilab@gmail.com. Security issues can be reported privately as described in [SECURITY.md](../SECURITY.md).

This alpha is for recording and review, not diagnosis or emergency monitoring. See [medical safety](../MEDICAL_SAFETY.md) and [release notes](../RELEASE_NOTES.md).

Candidate instructions are subject to final device and UI acceptance; see [verification matrix](../FEATURE_VERIFICATION_MATRIX.md).
