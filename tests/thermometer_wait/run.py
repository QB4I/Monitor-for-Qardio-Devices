#!/usr/bin/env python3
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory(prefix="thermometer-wait-") as tmp:
 subprocess.run(["javac","-d",tmp,str(root/"src/org/qardiocore/lab/PeripheralSessionPolicy.java"),str(Path(__file__).with_name("ThermometerWaitTest.java"))],check=True)
 subprocess.run(["java","-cp",tmp,"ThermometerWaitTest"],check=True)
