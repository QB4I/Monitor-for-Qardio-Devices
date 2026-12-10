#!/usr/bin/env python3
"""Isolated engineering/beta/production-preview staging. No install, upload or global cache changes."""
from pathlib import Path
import argparse,hashlib,json,os,shutil,socket,subprocess,uuid,xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parent
ANDROID="{http://schemas.android.com/apk/res/android}"
BASE_VERSION=ET.parse(ROOT/"AndroidManifest.xml").getroot().get(ANDROID+"versionName")
SCRATCH_ROOT=Path("/tmp/qardio-private-build")
BUILD_MARKER=".codex-compute-build-root"
BUILD_MARKER_TEXT="qardiocore-compute-build-root-v1\nhost=PUBLIC_BUILD_HOST\npath=/tmp/qardio-private-build\n"
def verify_compute_root(root=ROOT,host=None,expected=SCRATCH_ROOT):
 root=Path(root).resolve();expected=Path(expected).resolve()
 host=(host or socket.gethostname()).split(".")[0]
 if host!="PUBLIC_BUILD_HOST":raise RuntimeError("Wrong build host; refusing build")
 if root!=expected:raise RuntimeError("Build root is not the approved compute scratch")
 marker=root/BUILD_MARKER
 if not marker.is_file() or marker.read_text(encoding="ascii")!=BUILD_MARKER_TEXT:raise RuntimeError("Compute scratch marker missing or invalid")
 return root
def verify_stage_parent(root,stage):
 root=Path(root).resolve();stage=Path(stage).resolve()
 expected_parent=(root/"build"/"variants").resolve()
 if expected_parent==root or root not in expected_parent.parents:raise RuntimeError("Variant staging parent escapes compute scratch")
 if stage.parent!=expected_parent:raise RuntimeError("Variant stage must be a direct child of compute scratch build/variants")
 return stage
PROFILES={
 "consumer":dict(package="org.qardiocore.lab",version="0.0.0.1-alpha",code=53,filename="Monitor-for-Qardio-Devices-0.0.0.1-alpha-code53.apk",channel="ENGINEERING",fleet=False,minify=False,sdk=36),
 "fleet":dict(package="org.qardiocore.qa",version="0.8.0",code=18,filename="Core-QA-Fleet-0.8.0.apk",channel="ENGINEERING",fleet=True,minify=False,sdk=35),
 "beta":dict(package="org.qardiocore.recorder.beta",version="0.9.0-beta",code=25,filename="Core-Recorder-0.9.0-beta.apk",channel="BETA",fleet=False,minify=True,sdk=36),
 "production":dict(package="org.qardiocore.recorder",version="0.9.0",code=25,filename="Core-Recorder-0.9.0-production-preview.apk",channel="PRODUCTION",fleet=False,minify=True,sdk=36),
}
def build(profile):
 root=verify_compute_root()
 config=PROFILES[profile]
 variants=root/"build"/"variants"
 verify_stage_parent(root,variants/"stage-check")
 variants.mkdir(parents=True,exist_ok=True)
 stage=verify_stage_parent(root,variants/(profile+"-"+uuid.uuid4().hex[:10]))
 stage.mkdir()
 for directory in ["src","res"]:shutil.copytree(ROOT/directory,stage/directory)
 (stage/"assets").mkdir()
 for f in (ROOT/"assets").iterdir():
  if not f.is_file():continue
  if config["fleet"] and f.name in ("fleet-seed.jsonl","fleet-incremental-seed.jsonl"):continue # Tester distribution: no historical inventory bundled.
  if not config["fleet"] and f.name.startswith("fleet"):continue
  if config["channel"]!="ENGINEERING" and f.name.startswith("synthetic"):continue
  shutil.copy2(f,stage/"assets"/f.name)
 for f in (stage/"src").rglob("*.java"):
  text=f.read_text().replace("org.qardiocore.lab",config["package"]).replace('"'+BASE_VERSION+'"','"'+config["version"]+'"').replace('"0.8.1"','"'+config["version"]+'"').replace('"0.8.2"','"'+config["version"]+'"').replace('"0.9.0"','"'+config["version"]+'"')
  if f.name=="BuildProfile.java":
   import re
   text=re.sub(r'VERSION="[^"]*"', 'VERSION="'+config["version"]+'"', text)
   text=re.sub(r'VERSION="[^\"]*"', 'VERSION="'+config["version"]+'"', text)
   text=text.replace("CHANNEL=Channel.ENGINEERING","CHANNEL=Channel."+config["channel"]).replace("FLEET=false","FLEET="+str(config["fleet"]).lower())
   if config["channel"]!="ENGINEERING":
    for field in ["FULL_DIAGNOSTICS","INCLUDE_RESEARCH_ASSETS"]:text=text.replace(field+"=true",field+"=false")
    if config["channel"]=="PRODUCTION":text=text.replace("INTERNAL_ENTITLEMENTS=true","INTERNAL_ENTITLEMENTS=false")
  if f.name=="RecordingService.java" and config["fleet"]:text=text.replace("MainActivity.class","QaActivity.class")
  f.write_text(text)
 ET.register_namespace("android",ANDROID[1:-1]);manifest=ET.fromstring((ROOT/"AndroidManifest.xml").read_text().replace("org.qardiocore.lab",config["package"]));manifest.set("package",config["package"]);manifest.set(ANDROID+"versionName",config["version"]);manifest.set(ANDROID+"versionCode",str(config["code"]));manifest.find("uses-sdk").set(ANDROID+"targetSdkVersion",str(config["sdk"]));app=manifest.find("application");app.set(ANDROID+"debuggable","false");app.set(ANDROID+"testOnly","false")
 if profile=="consumer":app.set(ANDROID+"label","Monitor for Qardio Devices")
 if profile=="consumer":
  for name in ["ConsumerArmActivity","BaseReadActivity","AuxDeviceActivity"]:ET.SubElement(app,"activity",{ANDROID+"name":"."+name,ANDROID+"exported":"false"})
  ET.SubElement(app,"service",{ANDROID+"name":".ArmRecordingService",ANDROID+"exported":"false",ANDROID+"foregroundServiceType":"connectedDevice",ANDROID+"stopWithTask":"false"})
 if profile=="consumer":ET.SubElement(app,"service",{ANDROID+"name":".AuxDeviceService",ANDROID+"exported":"false",ANDROID+"foregroundServiceType":"connectedDevice",ANDROID+"stopWithTask":"false"})
 if config["fleet"]:
  app.set(ANDROID+"label","Qardio QA Fleet")
  for activity in app.findall("activity"):
   if activity.get(ANDROID+"name")==".MainActivity":activity.set(ANDROID+"name",".FleetActivity")
  for name in ["QaActivity","ArmQaActivity","GuidedQaActivity"]:ET.SubElement(app,"activity",{ANDROID+"name":"."+name,ANDROID+"exported":"false",ANDROID+"screenOrientation":"portrait"})
  ET.SubElement(app,"service",{ANDROID+"name":".ArmRecordingService",ANDROID+"exported":"false",ANDROID+"foregroundServiceType":"connectedDevice",ANDROID+"stopWithTask":"false"})
 if config["channel"]!="ENGINEERING":
  app.set(ANDROID+"label","Core Recorder"+(" Beta" if profile=="beta" else ""))
  for activity in list(app.findall("activity")):
   if activity.get(ANDROID+"name")==".SensorMonitorActivity":app.remove(activity)
 (stage/"AndroidManifest.xml").write_text(ET.tostring(manifest,encoding="unicode"))
 shutil.copy2(ROOT/BUILD_MARKER,stage/BUILD_MARKER)
 for name in ["tools","signing"]:(stage/name).symlink_to(ROOT/name,target_is_directory=True)
 shutil.copy2(ROOT/"package_dex.py",stage/"package_dex.py");(stage/"tmp").mkdir();script=(ROOT/"build.sh").read_text().replace("QardioCore-Lab-"+BASE_VERSION,Path(config["filename"]).stem).replace(BASE_VERSION+"-signature",profile+"-signature").replace(BASE_VERSION+"-badging",profile+"-badging").replace(BASE_VERSION+"-SHA256SUMS",profile+"-SHA256SUMS").replace("QardioCore-Lab-0.8.1",Path(config["filename"]).stem).replace("QardioCore-Lab-0.8.2",Path(config["filename"]).stem).replace("QardioCore-Lab-0.9.0",Path(config["filename"]).stem).replace("0.8.1-signature",profile+"-signature").replace("0.8.2-signature",profile+"-signature").replace("0.9.0-signature",profile+"-signature").replace("0.8.1-badging",profile+"-badging").replace("0.8.2-badging",profile+"-badging").replace("0.9.0-badging",profile+"-badging").replace("0.8.1-SHA256SUMS",profile+"-SHA256SUMS").replace("0.8.2-SHA256SUMS",profile+"-SHA256SUMS").replace("0.9.0-SHA256SUMS",profile+"-SHA256SUMS")
 if config["fleet"]:script=script.replace("FLEET_SEED=exclude","FLEET_SEED=include")
 if config["minify"]:
  rules=stage/"release-rules.pro";rules.write_text((ROOT/"release-rules.pro").read_text());r8='java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 21 --lib "$ANDROID_JAR" --pg-conf "$ROOT/release-rules.pro" --pg-map-output "$ROOT/build/mapping.txt" --output "$ROOT/build/dex" "$ROOT/build/classes.jar"'
  script=script.replace('"$BT/d8" --release --min-api 21 --lib "$ANDROID_JAR" --output "$ROOT/build/dex" "$ROOT/build/classes.jar"',r8)
 (stage/"build.sh").write_text(script);subprocess.run(["sh",str(stage/"build.sh")],check=True,cwd=stage)
 artifacts=ROOT/"artifacts";source=stage/"artifacts"/config["filename"];destination=artifacts/config["filename"]
 if destination.exists() and destination.read_bytes()!=source.read_bytes():
  previous=artifacts/"preserved-candidates";previous.mkdir(exist_ok=True);saved=previous/(destination.stem+"-"+hashlib.sha256(destination.read_bytes()).hexdigest()[:16]+".apk")
  if not saved.exists():shutil.copy2(destination,saved)
 shutil.copy2(source,destination)
 for suffix in ["signature.txt","badging.txt","SHA256SUMS"]:shutil.copy2(stage/"artifacts"/(profile+"-"+suffix),artifacts/(profile+"-"+config["version"]+"-"+suffix))
 record=dict(config,profile=profile,stage=str(stage),path=str(destination),bytes=destination.stat().st_size,sha256=hashlib.sha256(destination.read_bytes()).hexdigest(),store_upload=False,installed=False,signing_scope="Existing independent development key; production preview is not a public release")
 if profile=="consumer":
  (artifacts/(profile+"-"+config["version"]+"-build-manifest.json")).write_text(json.dumps(record,indent=2))
 (artifacts/(profile+"-build-manifest.json")).write_text(json.dumps(record,indent=2));print(json.dumps(record,indent=2));return record
if __name__=="__main__":
 parser=argparse.ArgumentParser();parser.add_argument("profile",choices=list(PROFILES));args=parser.parse_args();build(args.profile)
