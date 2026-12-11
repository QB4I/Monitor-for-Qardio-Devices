# Feature verification matrix
Physical acceptance is partial: one Ulefone in-place Code47-to-Code53 upgrade and access to Home, a History archive reference, Settings and saved devices were observed. Other physical hardware acceptance is deferred. Host and replay tests do not establish physical-device behavior.

| Capability | Status | Evidence or limitation |
| --- | --- | --- |
| QardioCore ECG decoding | VERIFIED BY HISTORICAL REPLAY | All 40 catalog-comparable streams match ordered accepted A/B-pair hashes (89,469,300 samples). A separate contact-lift stream adds 1,020 CRC-valid samples versus its older reference; exact continuity of these additional samples is unproven. Envelope classification has qualified differences; physical acceptance remains pending. |
| QardioCore archive and export | VERIFIED BY TARGETED TEST | Archive lifecycle, import deduplication, continuity and real-archive viewing were tested. Full physical export/offload remains unverified. |
| Thermometer post-ready timeout and cancellation policy | VERIFIED BY SYNTHETIC TEST | Fake clock covers immediate and delayed results through 180 s and the 240 s boundary; no physical timing claim. |
| Thermometer arrival identity and typed History | VERIFIED BY SYNTHETIC TEST | Synthetic tests cover stale clock, repeated packets, reconnect filter reset and typed History; full BLE and ZIP export pending. |
| Thermometer cross-reconnect freshness | UNKNOWN | Identical indications do not prove a new measurement; the device clock is unverified. |
| QardioArm A100 / Arm 2 A200 | EXPERIMENTAL | Implementation present; candidate physical acceptance and complete protocol validation pending. |
| QardioBase B100 / Base 2 B200 | EXPERIMENTAL | Implementation present; candidate physical acceptance and interpretation validation pending. |
| QardioTemp TD-1261 | EXPERIMENTAL | Implementation present; physical candidate timing, connection and measurement acceptance pending. |
| Core temperature proxy | EXPERIMENTAL | Raw telemetry and exploratory estimate; not calibrated or clinically validated. |
| Android compatibility | VERIFIED BY SYNTHETIC TEST | API 35 emulator archive replay and synthetic upgrade, plus API 36 navigation smoke. A Code47-to-Code53 in-place upgrade was observed on one Ulefone; API 21-34 coverage, physical BLE and other upgrade paths remain unverified. |
| Long archive opening performance | VERIFIED BY REAL SAMPLE REPLAY | API 35 emulator first graph took 1.325 s and 1.411 s for two real archives; indexed late views took about 0.8–1.6 s. Immediate uncached late views took 20.841 s and 62.374 s, missing the preferred five-second target. Physical-device performance remains unverified. |

Untested operations must not be inferred from a device-family name.

A synthetic archive check observed 66.965 s uncached and 0.914–0.999 s warm late views, with maximum UI heartbeat lag of 13 ms in that run. The background index builder is not visibly cancellable.
