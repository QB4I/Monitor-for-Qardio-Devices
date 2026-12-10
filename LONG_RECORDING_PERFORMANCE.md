# Long-recording performance

API 35 emulator runs used two real legacy recordings. The default first graph took 1.325 s and 1.411 s. An immediate uncached late-window request took 20.841 s and 62.374 s respectively. Subsequent indexed late-window views took about 0.8–1.6 s. The source identities, detailed timings and private evidence remain in the engineering receipts.

These are single-run accessibility-visible timings on an emulator under shared host load, not a physical-device, cold-storage or complete corpus claim. First-access late navigation remains slow and does not meet the preferred five-second target. A user can cancel an archive operation; synthetic cancellation checks exist, but this run did not independently verify UI cancellation.

The index is optional, disposable, source-hash-bound and limited to one archive and 64 MiB per index; up to 128 MiB may be used transiently when replacing an index. Eligible local files are limited by the application to a 128 MiB source ZIP. Unsupported providers, oversized sources and unavailable or invalid caches use the original sequential path. The current trust model does not cover an actively malicious content provider. Raw recordings remain unchanged. The full private evidence receipt records the exact source identity; no private recording is included in the public package.
