from pathlib import Path
import os, subprocess, tempfile
r=Path(__file__).resolve().parents[2]
j=Path(os.environ.get("JAVA_HOME", str(r/"tools/jdk-21.0.13+9")))
s=r/"src/org/qardiocore/lab"
with tempfile.TemporaryDirectory(prefix="freshness-ui-") as tmp:
 subprocess.run([str(j/"bin/javac"),"--release","8","-encoding","UTF-8","-d",tmp,*[str(s/(n+".java")) for n in ("CoreFreshness","CoreFreshnessUi","ConsumerCopy")],str(Path(__file__).with_name("CoreFreshnessUiTest.java"))],check=True)
 subprocess.run([str(j/"bin/java"),"-cp",tmp,"CoreFreshnessUiTest"],check=True)
