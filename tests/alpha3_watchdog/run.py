from pathlib import Path
import subprocess,tempfile
r=Path(__file__).resolve().parents[2];jdk=r/'tools/jdk-21.0.13+9/bin'
with tempfile.TemporaryDirectory(prefix='alpha3-watchdog-') as out:
 sources=[r/'src/org/qardiocore/lab'/(n+'.java') for n in ('CoreFreshness','CoreEnvelopeWatchdog','RecordingPolicy')]+[Path(__file__).with_name('CoreEnvelopeWatchdogTest.java')]
 subprocess.run([str(jdk/'javac'),'--release','8','-d',out]+[str(p) for p in sources],check=True)
 subprocess.run([str(jdk/'java'),'-cp',out,'org.qardiocore.lab.CoreEnvelopeWatchdogTest'],check=True)
