# Development status

Version `0.0.0.1-alpha`, consumer versionCode 53, is an independent experimental alpha. Physical acceptance is **partial**: an in-place Code47-to-Code53 upgrade on one Ulefone and access to Home, a History archive reference, Settings and saved devices were observed. Further physical hardware testing is deferred to voluntary alpha testers. These observations do not establish physical BLE, recording, full export or other device acceptance.

Historical ECG replay covered 41 verified streams: 40 matched the ordered sample hashes and counts of their references; a contact-lift stream accepted 1,020 additional CRC-valid samples, with exact continuity not established. Some terminal metadata is qualified. See DATA_INTEGRITY_REPORT.md.

Host tests include controlled-clock thermometer waiting through 240 seconds. A synthetic archive performance check observed 66.965 seconds for an uncached late view, 0.914–0.999 seconds for warm views and a maximum UI heartbeat lag of 13 ms in that run. The background index builder is not visibly cancellable. These are test observations, not guarantees of physical-device performance. See FEATURE_VERIFICATION_MATRIX.md and KNOWN_ISSUES.md.
