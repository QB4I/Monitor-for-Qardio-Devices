from pathlib import Path
import subprocess,tempfile
r=Path(__file__).resolve().parents[2]; src=r/'src/org/qardiocore/lab'; tools=r/'tools'; j=tools/'jdk-21.0.13+9/bin'; classes=r/'build/archive-lifecycle-run/classes'; cp=str(classes)+':'+str(tools/'json.jar')+':'+str(tools/'platform/android-35/android.jar')
with tempfile.TemporaryDirectory(prefix='thermometer-identity-') as out:
 sources=[src/(n+'.java') for n in ('ThermometerPacket','ThermometerMeasurement','ThermometerBurstFilter','ConsumerMeasurementStore')]
 subprocess.run([str(j/'javac'),'-cp',cp,'-d',out,*map(str,sources),str(Path(__file__).with_name('ThermometerIdentityTest.java'))],check=True)
 subprocess.run([str(j/'java'),'-cp',out+':'+cp,'ThermometerIdentityTest'],check=True)
