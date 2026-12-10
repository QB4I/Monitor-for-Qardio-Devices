from pathlib import Path
import subprocess,tempfile
r=Path(__file__).resolve().parents[2];src=r/'src/org/qardiocore/lab';j=r/'tools/jdk-21.0.13+9/bin';cp=str(r/'tools/json.jar')+':'+str(r/'tools/platform/android-35/android.jar')
with tempfile.TemporaryDirectory(prefix='measurement-presentation-') as out:
 names=['MeasurementPresentation','MeasurementCards','ConsumerDeviceStyle','DesignTokens','SignalStrengthView']
 subprocess.run([str(j/'javac'),'--release','8','-cp',cp,'-d',out,*[str(src/(n+'.java')) for n in names],str(Path(__file__).with_name('MeasurementPresentationTest.java'))],check=True)
 subprocess.run([str(j/'java'),'-cp',out+':'+cp,'org.qardiocore.lab.MeasurementPresentationTest'],check=True)
