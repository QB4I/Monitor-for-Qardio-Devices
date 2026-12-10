#!/usr/bin/env python3
"""Reproduce the consumer build using an isolated temporary staging directory.

Pass a tool directory with jdk-21.0.13+9, build-tools-35 and
platform/android-36, plus a private signing directory containing lab.p12
and password.txt (alias qardiocore-lab). Neither is copied to output.
"""
from pathlib import Path
import argparse, os, shutil, socket, subprocess, tempfile
p=argparse.ArgumentParser()
p.add_argument("--tools", required=True, type=Path)
p.add_argument("--signing", required=True, type=Path)
p.add_argument("--output", required=True, type=Path)
a=p.parse_args(); root=Path(__file__).resolve().parent
for path in [a.tools/"jdk-21.0.13+9/bin/javac",a.tools/"build-tools-35/aapt",a.tools/"platform/android-36/android.jar",a.signing/"lab.p12",a.signing/"password.txt"]:
 if not path.is_file(): p.error("Missing required input: "+str(path))
with tempfile.TemporaryDirectory(prefix="qardio-public-build-") as temp:
 stage=Path(temp); host=socket.gethostname().split(".")[0]
 for folder in ("src","res","assets"): shutil.copytree(root/folder,stage/folder)
 for name in ("AndroidManifest.xml","build.sh","build-variants.py","package_dex.py"):
  text=(root/name).read_text();text=text.replace("PUBLIC_BUILD_HOST",host).replace("/tmp/qardio-private-build",str(stage));(stage/name).write_text(text)
 (stage/"tools").symlink_to(a.tools.resolve(),target_is_directory=True)
 (stage/"signing").symlink_to(a.signing.resolve(),target_is_directory=True)
 for folder in ("tmp","build","artifacts"): (stage/folder).mkdir()
 (stage/".codex-compute-build-root").write_text("qardiocore-compute-build-root-v1\nhost="+host+"\npath="+str(stage)+"\n")
 subprocess.run(["python3",str(stage/"build-variants.py"),"consumer"],check=True,cwd=stage)
 result=stage/"artifacts/Monitor-for-Qardio-Devices-0.0.0.1-alpha-code53.apk"
 if a.output.exists(): p.error("Output already exists; refusing overwrite")
 shutil.copyfile(result,a.output)
 print("APK written:",a.output)
