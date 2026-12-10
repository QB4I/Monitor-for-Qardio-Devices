from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = root / "src/org/qardiocore/lab"
jdk = root / "tools/jdk-21.0.13+9/bin"
json_jar = root / "tools/json.jar"
test = Path(__file__).with_name("CommonTimelineRangePaginationTest.java")

with tempfile.TemporaryDirectory(prefix="timeline-pagination-classes-") as classes:
    with tempfile.TemporaryDirectory(prefix="timeline-pagination-data-") as data:
        files = [source / name for name in (
            "BaseWire.java",
            "BaseMeasurementCandidate.java",
            "ConsumerMeasurementStore.java",
            "CommonTimeline.java",
        )]
        subprocess.run([
            str(jdk / "javac"), "--release", "8", "-cp", str(json_jar),
            "-sourcepath", str(root / "src"), "-d", classes,
            *map(str, files), str(test), str(root / "tests/archive_ownership/Session.java"),
        ], check=True)
        subprocess.run([
            str(jdk / "java"), "-Xmx64m",
            "-cp", str(Path(classes) / ".") + ":" + str(json_jar),
            "org.qardiocore.lab.CommonTimelineRangePaginationTest", data,
        ], check=True)

