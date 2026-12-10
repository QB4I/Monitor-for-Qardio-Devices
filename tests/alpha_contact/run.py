from pathlib import Path
import os,subprocess,tempfile
r=Path(__file__).resolve().parents[2]
j=Path(os.environ.get("JAVA_HOME",str(r/"tools/jdk-21.0.13+9")))
with tempfile.TemporaryDirectory(prefix="alpha-contact-") as tmp:
 subprocess.run([str(j/"bin/javac"),"--release","8","-d",tmp,str(r/"src/org/qardiocore/lab/ProjectLinks.java"),str(r/"src/org/qardiocore/lab/LegalAcceptance.java"),str(Path(__file__).with_name("ContactLegalTest.java"))],check=True)
 subprocess.run([str(j/"bin/java"),"-cp",tmp,"ContactLegalTest"],check=True)
