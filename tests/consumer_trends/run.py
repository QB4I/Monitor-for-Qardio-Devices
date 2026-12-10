from pathlib import Path
import subprocess, tempfile, sys
r=Path(__file__).resolve().parents[2]
src=r/"src/org/qardiocore/lab"
jdk=r/"tools/jdk-21.0.13+9/bin"
jar=r/"tools/json.jar"
android=r/"tools/platform/android-35/android.jar"
files=[src/(n+".java") for n in ["UnifiedTrendModel","UnifiedTrendChartView","ConsumerMeasurementTrends","ThermometerPacket","ThermometerMeasurement"]]
files.append(Path(__file__).with_name("ConsumerMeasurementTrendsTest.java"))
with tempfile.TemporaryDirectory(prefix="consumer-trends-") as out:
 subprocess.run([str(jdk/"javac"),"--release","8","-cp",str(android)+":"+str(jar),"-d",out,*map(str,files)],check=True)
 subprocess.run([str(jdk/"java"),"-cp",out+":"+str(jar),"ConsumerMeasurementTrendsTest",*sys.argv[1:]],check=True)
