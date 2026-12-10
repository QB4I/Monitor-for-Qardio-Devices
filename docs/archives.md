# Managing Your Recordings and Archives

Open **History** → **Archives**. Archives are standard ZIP files containing sensitive health and device data; the app does not encrypt them. Choose a trusted destination and sharing permissions, and retain independent backups.

- **Export Copy** writes a portable copy and retains local originals. Choose a destination in Android's document picker and wait for completion.
- **Export & Free Space** writes the archive, reopens it and verifies its manifest and member hashes. Removal of eligible source data requires a separate confirmation; active recordings are excluded. Keep the external archive accessible: a History link is not a backup. Verify your independent copy before removing local data.
- **Open Archive** opens a read-only preview without automatically importing. **Import from ZIP** previews recordings and offers **Import all** or **Import selected**. Imports retain a local portable ZIP per selected recording and use identity and hashes to prevent repeated imports.

Archives require free space at the destination, and Export & Free Space also needs temporary room for verification. Selected imports create local recording archives, so the phone needs room for those copies as well. Large ZIPs and some document providers may need more temporary space or seek support than the archive size alone suggests. A provider may revoke access or lack space; failed verification retains originals. A partial destination file may remain after a failed export. Verification of a provider document does not establish cloud synchronization. Cloud/NAS document providers and an actual 87 GiB Android export have not been verified. See [archive format](../EXPORT_ARCHIVE_FORMAT.md) and [limitations](../DEVICE_AND_ARCHIVE_LIMITATIONS.md).

Candidate instructions are subject to final device and UI acceptance; see [verification matrix](../FEATURE_VERIFICATION_MATRIX.md).
