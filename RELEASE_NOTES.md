# 0.0.0.1-alpha - release candidate
Independent experimental application for recording and review. Not a certified medical device; not for diagnosis or emergency monitoring.

QardioTemp waits up to four minutes after readiness. This provisional inactivity policy provides margin for a reported 1-3 minute device delay; it is not a proven device measurement duration. Immediate results are not deliberately delayed. Indications may be stored or repeated; freshness and the device clock are unverified. Identical notifications within two seconds on one connection are coalesced in History as a heuristic, not as protocol-verified deduplication. Raw indications remain in diagnostics; a distinct identical reading could be coalesced. Later and reconnected indications remain eligible for separate History entries.

Core thermal telemetry is separate from QardioTemp; its estimated temperature is experimental and not calibrated or clinically validated. Historical accepted-sample replay is complete with the qualifications in DATA_INTEGRITY_REPORT.md. A real-archive API 35 emulator check showed prompt first graphs and fast indexed late views, but immediate uncached late views remained slow and missed the preferred five-second target. Targeted host regression, APK signing checks and a synthetic API 35 upgrade check passed. Physical-device upgrade and BLE acceptance remain pending. See KNOWN_ISSUES.md and FEATURE_VERIFICATION_MATRIX.md.

Earlier device evidence includes a repeated indication after reconnect. It does not establish a new measurement or validate a timeout.
