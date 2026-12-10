# Testing
Candidate verification is incomplete. Fake-clock tests cover thermometer waits, cancellation, disconnect, reconnect and the provisional timeout boundary. Synthetic tests cover thermometer identity and typed History, and archive lifecycle host tests exercise integrity and recovery. These do not establish physical BLE behavior or full end-to-end export. See FEATURE_VERIFICATION_MATRIX.md and KNOWN_ISSUES.md.

Host runners use the separately supplied JDK and Android SDK test tools. The source packaging test checks deterministic output and its file manifest. Candidate corpus replay, Android performance, complete Android compatibility, signed build and physical upgrade acceptance require separate evidence.
