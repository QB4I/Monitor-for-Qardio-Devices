# Build
Consumer builds use Linux, Python 3, JDK 21.0.13+9, Android build-tools 35 and Android platform 36. Supply your own external signing directory containing lab.p12 and password.txt, with alias qardiocore-lab. Signing material and tool binaries are not included. An independently signed APK cannot update an existing installation signed by another key.

```sh
python3 public-build.py --tools /path/to/tools --signing /path/to/signing --output /path/to/output.apk
```

The tools directory must contain jdk-21.0.13+9, build-tools-35 and platform/android-36/android.jar. The build uses disposable staging. The consumer profile supplies org.qardiocore.lab, versionName 0.0.0.1-alpha, versionCode 53 and target SDK 36. AAB conversion requires the separately obtained pinned bundletool and AAPT2 artifacts described in build-aab.py. A successful build alone does not establish signing continuity, reproducibility or physical acceptance.

Prepare a source package with python3 package-source.py --output /path/to/new-source.tar.gz. The command refuses to overwrite output and includes a SHA-256 manifest. Inspect the complete package before publication.
