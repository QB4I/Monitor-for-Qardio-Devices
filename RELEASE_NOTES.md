# 0.0.0.1-alpha - public alpha
Independent experimental application for recording and review. Not a certified medical device; not for diagnosis, treatment decisions or emergency monitoring.

QardioTemp waits up to four minutes after readiness. This provisional inactivity policy provides margin for a reported 1-3 minute device delay; it is not a proven device measurement duration. Immediate results are not deliberately delayed. Indications may be stored or repeated; freshness and the device clock are unverified. Identical notifications within two seconds on one connection are coalesced in History as a heuristic, not as protocol-verified deduplication. Raw indications remain in diagnostics; a distinct identical reading could be coalesced. Later and reconnected indications remain eligible for separate History entries.

Core thermal telemetry is separate from QardioTemp; its estimated temperature is experimental and not calibrated or clinically validated. Historical accepted-sample replay is complete with the qualifications in DATA_INTEGRITY_REPORT.md. A real-archive API 35 emulator check showed prompt first graphs and fast indexed late views, but immediate uncached late views remained slow and missed the preferred five-second target. Targeted host regression, APK signing checks and a synthetic API 35 upgrade check passed. A Code47-to-Code53 in-place upgrade was observed on one Ulefone, with Home, a History archive reference, Settings and saved devices accessible. Physical acceptance is partial; BLE, recording and further hardware acceptance remain unverified. See KNOWN_ISSUES.md and FEATURE_VERIFICATION_MATRIX.md.

Earlier device evidence includes a repeated indication after reconnect. It does not establish a new measurement or validate a timeout.

Voluntary alpha testers with legacy Qardio devices are invited to participate; see ALPHA_TESTING.md. Do not post private recordings, medical information or identifiable BLE captures.

The 1,020 extra CRC-valid contact-lift samples have not been proven to have exact continuity. In one synthetic archive test, an uncached late view took 66.965 s and warm views took 0.914–0.999 s, with maximum UI heartbeat lag of 13 ms. Background indexing is not visibly cancellable. Core thermal estimates and respiration candidates are not clinically validated.

The matching source archive preserves the original Code53 source snapshot, including its release-time documentation. The repository and this release provide later documentation updates; production source and the signed APK are unchanged.
