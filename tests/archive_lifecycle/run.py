#!/usr/bin/env python3
"""Compile and run the bounded host-side archive lifecycle regression suite."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / "tools"
BUILD = ROOT / "build" / "archive-lifecycle-run"
RESGEN = BUILD / "resgen"
CLASSES = BUILD / "classes"
ANDROID_JAR = TOOLS / "platform" / "android-35" / "android.jar"
JSON_JAR = TOOLS / "json.jar"
JAVAC = TOOLS / "jdk-21.0.13+9" / "bin" / "javac"
JAVA = TOOLS / "jdk-21.0.13+9" / "bin" / "java"
AAPT = TOOLS / "build-tools-35" / "aapt"
TESTS = ROOT / "tests" / "archive_lifecycle"
LINKS_TEST = TESTS / "ArchiveLinksConflictTest.java"
LINKS_STUBS = TESTS / "links_stubs" / "android" / "content"
LINKS_CLASSES = BUILD / "archive-links-isolated-classes"


def run(command):
    print("+", " ".join(str(part) for part in command), flush=True)
    subprocess.run([str(part) for part in command], cwd=ROOT, check=True)


def main():
    RESGEN.mkdir(parents=True, exist_ok=True)
    CLASSES.mkdir(parents=True, exist_ok=True)
    run([AAPT, "package", "-f", "-m", "-J", RESGEN, "-M", ROOT / "AndroidManifest.xml",
         "-I", ANDROID_JAR, "-S", ROOT / "res"])

    sources = sorted((ROOT / "src").rglob("*.java"))
    sources += sorted(RESGEN.rglob("*.java"))
    for path in sorted(TESTS.rglob("*.java")):
        relative = path.relative_to(TESTS)
        if path == LINKS_TEST or "links_stubs" in relative.parts:
            continue
        sources.append(path)
    source_list = BUILD / "sources.txt"
    source_list.write_text("\n".join(str(path) for path in sources) + "\n", encoding="utf-8")
    run([JAVAC, "-Xlint:none", "-cp", f"{JSON_JAR}:{ANDROID_JAR}", "-d", CLASSES,
         f"@{source_list}"])

    # ArchiveLinksConflictTest needs only this exact SharedPreferences/Context surface.
    # Compile it separately so its intentionally narrow stubs never shadow android.jar.
    LINKS_CLASSES.mkdir(parents=True, exist_ok=True)
    run([JAVAC, "-Xlint:none", "-cp", JSON_JAR, "-d", LINKS_CLASSES,
         LINKS_STUBS / "Context.java", LINKS_STUBS / "SharedPreferences.java",
         ROOT / "src" / "org" / "qardiocore" / "lab" / "ArchiveLinks.java", LINKS_TEST])
    run([JAVA, "-Xmx128m", "-cp", f"{LINKS_CLASSES}:{JSON_JAR}",
         "org.qardiocore.lab.ArchiveLinksConflictTest"])

    classpath = f"{CLASSES}:{JSON_JAR}:{ANDROID_JAR}"
    fixture_root = TESTS / "fixtures" / "lead-zip-crosscheck"
    with tempfile.TemporaryDirectory(prefix="archive-lifecycle-", dir=BUILD) as temp:
        test_root = Path(temp).resolve()
        (test_root / ".archive-lifecycle-test-root").write_text("synthetic-only-v1\n", encoding="utf-8")
        commands = [
            ["org.qardiocore.lab.ArchivePrunerRecoveryTest", test_root],
            ["org.qardiocore.lab.BaseArchiveLifecycleTest", test_root],
            ["org.qardiocore.lab.ArchiveImportStageRecoveryTest", test_root],
            ["org.qardiocore.lab.PeripheralArchiveLifecycleTest", test_root],
            ["org.qardiocore.lab.ResearchLogLeaseTest", test_root],
            ["org.qardiocore.lab.ManifestSafetyTest", test_root],
            ["ArchiveWaveformTest"],
            ["org.qardiocore.lab.ArchiveCounterEvidenceCacheTest"],
            ["org.qardiocore.lab.ArchiveCounterContinuityTest"],
            ["org.qardiocore.lab.LiveFrameContinuityTest"],
            ["org.qardiocore.lab.VerifiedArchiveIndexTest"],
            ["org.qardiocore.lab.SavedViewportTest"],
            ["ReaderSeekableRegression", fixture_root / "tiny.zip"],
            ["ReaderStreamRegression", fixture_root],
            ["ArchiveImportRegression", fixture_root / "tiny.zip", test_root],
            ["org.qardiocore.lab.ImportedArchiveRecoveryTest", test_root],
        ]
        for test in commands:
            run([JAVA, "-Xmx128m", "-cp", classpath, test[0], *test[1:]])


if __name__ == "__main__":
    main()
