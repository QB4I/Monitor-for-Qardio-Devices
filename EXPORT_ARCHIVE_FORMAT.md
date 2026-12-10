# Portable export archive format

The portable archive is a standard ZIP with ZIP64 support. Its final `manifest.json` identifies `format` as `QARDIOCORE_PORTABLE_ARCHIVE` and `format_version` as `1`, and records `created_wall_ms`. Recording members are stored under `recordings/<recording_id>/`. Each recording describes its ID, device type and identity, start and end times, and members. Each member has a path, uncompressed byte count, modification time and SHA-256 digest. The manifest and device identity can themselves be sensitive.

The reader checks ZIP structure, CRC, member sizes, SHA-256 digests and manifest membership. A ZIP without the portable manifest may be treated as a legacy read-only archive rather than a portable import. Import requires full portable verification, creates a local portable ZIP containing the selected recording, verifies it again, and records source and destination manifest hashes. Stable identity and content checks prevent repeated imports and reject conflicts. These checks do not authenticate the sender or encrypt data.

The writer supports ZIP64 for large entries and archive structures. Historical host evidence includes a ZIP64 test; an actual 87 GiB Android export and cloud/NAS provider behavior remain unverified. Storage, provider, archive and safety limits apply. See [DEVICE_AND_ARCHIVE_LIMITATIONS.md](DEVICE_AND_ARCHIVE_LIMITATIONS.md). The implementation in `PortableArchiveManifest`, `PortableArchiveWriter`, `PortableArchiveReader` and `ArchiveImport` is authoritative for constraints and validation.

## Code 47 canonical journal references

New finalized sessions may retain journal bytes only inside the verified private session ZIP. Portable archives stream logical members from that ZIP; their member timestamps come from the stored ZIP entries, not physiological clocks. Fleet `sensor_streams.path` for new compacted observations is an explicit `zip:file:<file-URI>!/<member>` reference, with SHA-256 and size of the uncompressed member bytes. Re-ingestion may update the locator on an existing row only when stream ID, SHA-256 and byte size match; other fields remain unchanged.
