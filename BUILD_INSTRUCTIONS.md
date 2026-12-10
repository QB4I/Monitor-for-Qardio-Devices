# Build instructions
See BUILD.md for the consumer build command and tool layout. The release candidate uses package org.qardiocore.lab, versionName 0.0.0.1-alpha, versionCode 53, minimum API 21 and target API 36. Signing inputs remain external.

Optional AAB conversion requires bundletool-all-1.18.3.jar (SHA-256 a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29) and aapt2-9.5.3-16666295 (SHA-256 d0c30c343c61bfdc837abd02e195741dba7407bcb61ca34e037bcc1dc26ea06c), supplied separately. See build-aab.py for input checks and arguments. Building does not prove reproducibility, signing continuity or device acceptance.
