# Recording format specification — `samples.qchunk`

Status: current implementation format documented from `SampleChunkWriter.java` and `RecordingSampleReader.java`. This is a byte-exact compressed JSONL container, not numeric repacking of ECG samples. The decoder output and every existing JSON field remain recoverable without narrowing, filtering or fabricating timestamps.

## Storage characteristics

The format compresses the complete JSONL sample records in independent bounded blocks. Compression varies with input and is not a claim about whole-app storage, energy use or a particular recording. The native sample components and provenance remain in the encoded records.

## On-disk layout

All integer fields below are big-endian as emitted by `DataOutputStream`.

1. Header: 8-byte magic `QCOREQCH`, then 32-bit version `1`.
2. Zero or more data blocks:
   - 32-bit marker `QBLK`.
   - 32-bit uncompressed byte count (1–65,536).
   - 32-bit raw-DEFLATE payload byte count (1–66,560).
   - 32-bit CRC32 of the uncompressed block.
   - One raw-DEFLATE block (`nowrap=true`) containing a contiguous slice of the original UTF-8 sample JSONL bytes. Blocks may split between any bytes; concatenating decoded blocks reproduces the original JSONL stream exactly.
3. Footer:
   - 32-bit marker `QEND`.
   - 64-bit completed block count.
   - 64-bit total uncompressed sample-journal bytes.
   - 32-bit CRC32 over those two 64-bit footer values.
   - No trailing bytes are permitted.

The writer emits a complete block on `flush()` and writes the footer on `finish()`/`close()`. The reader validates magic/version, every length, raw-DEFLATE completion, per-block CRC, footer counts/CRC, trailing bytes, and a caller-supplied maximum expanded size in `verify()`. `readLine()` is capped at 1 MiB. A legacy `samples.jsonl` file/member is read as-is; a source with both names is rejected as ambiguous.

## Recording, checkpoints and recovery

New sessions write `samples.qchunk`; old recordings and archives with `samples.jsonl` remain readable by the new reader. `JournalLedger` includes both names and hashes physical bytes written to the selected file. Session checkpoints flush the sample writer, sync the file descriptor, then commit the ledger range. Normal finalization calls `finish()` before the final checkpoint and archive creation.

The session ZIP contains the `samples.qchunk` member. `ArchiveIntegrity` rejects archives with neither sample member or with both; it streams and validates qchunk under the archive expanded-byte limit. `SafeImport`, `ArchiveWaveform`, `ArchiveUiBridge`, `RecordingStore`, and `ReportIndexProof` select the physical member. Recovery preserves the original qchunk as `.interrupted-original`, validates recovered complete blocks and rows, and emits the recovered prefix in legacy JSONL form. A missing footer is allowed only on the recovery path; damaged blocks are not silently accepted.

## Fidelity and compatibility

The container compresses original JSON bytes, preserving `word0_raw`, `word1_raw`, widened `difference_raw` (including ±65,535), sample order, sample identity, event/envelope links, unit, assembly, nominal offset, timing basis and host-arrival timestamp exactly. It does not modify `events.jsonl`, `envelopes.jsonl`, gap ledgers, ACC/SLOW observations, unknown telemetry or recovery sidecars. No existing historical recording is rewritten by this format change.

The byte-exact choice avoids a new sample-field schema. It also means the payload remains JSON after block inflation; compression does not remove per-row keys before DEFLATE. The new reader can consume old JSONL, but compatibility of new qchunk archives with pre-change application releases has not been claimed.

## Memory, seeking and validation

The codec holds at most one 64 KiB raw block and a bounded compressed buffer, plus the 8 KiB streaming reader buffer and one sample row capped at 1 MiB. The existing viewer index is 16 bytes per sample (10.99 MiB per nominal ECG hour); it can provide local window navigation without holding the full ECG in RAM. Qchunk has no internal offset index, so a reader that builds a view from an archive may still scan blocks sequentially; archive-window latency needs measurement.

Required acceptance evidence: byte-for-byte JSONL round trip; exact row/sample count, order and metadata; CRC/footer/trailing-byte corruption; truncated header, block and footer; checkpoint-prefix recovery; 1 MiB row and total-expansion limits; legacy archive compatibility; archive dual-member rejection; ledger hash verification; exact 32,640-sample golden replay; and the same-data long-recording benchmark with old/new raw byte counts, CPU time, peak memory and temporary peak storage. Do not translate the 18.07× sample-member result into total app savings without those measurements.

The same-input codec test used 10,062,205 original reference JSONL bytes and produced 556,961 qchunk bytes; independent decoded SHA-256 matched a705434b6f20f01bf544262d7bbc63c58ba81f73ead490a71ff328d555201354. This continuous write did not simulate the application checkpoint flush cadence, which can affect size. The historical 3,003,900-row inventory is a different recording.
