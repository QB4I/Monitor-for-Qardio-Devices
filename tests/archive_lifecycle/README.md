# Archive lifecycle host tests

From an isolated build workspace, run:

```sh
python3 tests/archive_lifecycle/run.py
```

The script regenerates Android resource stubs with the workspace's pinned Android tools, compiles application Java sources and archive regression harnesses, then runs synthetic tests with a 128 MiB Java heap. Test data is created in a temporary directory under `build/archive-lifecycle-run`.

Coverage includes:

- ZIP64 writer/reader compatibility, malformed ZIP structure and unsafe member paths.
- Manifest version, UTF-8, nesting, token and size validation.
- Core waveform and recovered timeline selection.
- Catalog-first per-file Move, source mutation rejection, cancellation, receipt path validation, process-death reconciliation and repeat-resume byte accounting.
- Arm/Aux/Base/typed source preservation, local dedupe, tombstone replay protection and concurrent Arm replay/prune.
- ResearchLog writer lease lifetime.
- ArchiveLinks duplicate/conflict detection, compiled separately against minimal test-scoped `Context` and `SharedPreferences` stubs so they never shadow the Android SDK jar.
- Archive-only selected import, cross-container dedupe, conflict rejection, cancellation cleanup, abandoned stage recovery and imported-catalog recovery.

The suite uses only synthetic files and minimal ZIP fixtures in `tests/archive_lifecycle/fixtures/lead-zip-crosscheck`. The runner creates a marked temporary root and tests refuse filesystem work outside it. It does not use phone storage or historical owner data.
