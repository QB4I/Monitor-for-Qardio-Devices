#!/usr/bin/env python3
# Create a reviewable source package; this is not a security or license clearance.
from pathlib import Path
import argparse, gzip, hashlib, io, os, re, tarfile
ROOT=Path(__file__).resolve().parent
ROOT_FILES=['.gitignore','AndroidManifest.xml','LICENSE','README.md','ALPHA_TESTING.md','RELEASE_NOTES.md','CHANGELOG.md','KNOWN_ISSUES.md','FEATURE_VERIFICATION_MATRIX.md','DEVELOPMENT_STATUS.md','BUILD.md','INSTALLATION.md','PRIVACY.md','SECURITY.md','THIRD_PARTY_NOTICES.md','SUPPORTED_DEVICES.md','TROUBLESHOOTING.md','GITHUB_PRE_RELEASE_BODY.md','TERMS_OF_USE.md','MEDICAL_SAFETY.md','PRIVACY_POLICY.md','EXPORT_ARCHIVE_FORMAT.md','EXPORT_ARCHIVE_COMPATIBILITY.md','RECORDING_FORMAT_SPECIFICATION.md','DATA_INTEGRITY_REPORT.md','BUILD_INSTRUCTIONS.md','TESTING.md','LICENSE_SCOPE.md','DEVICE_AND_ARCHIVE_LIMITATIONS.md','LONG_RECORDING_PERFORMANCE.md','REGRESSION_REPORT.md','build.sh','build-variants.py','build-aab.py','public-build.py','package_dex.py','release-rules.pro','package-source.py']
TEST_SUFFIXES={'.java','.py','.sh','.md','.zip'}
BLOCKED=[b'/srv/'+b'projects/',b'/mnt/'+b'kubachi',b'10.'+b'241.',b'C:'+bytes([92])+b'Users'+bytes([92])]
def selected():
 files=[ROOT/name for name in ROOT_FILES]
 for name in ('src','res','assets','tests','docs'):
  base=ROOT/name
  for f in base.rglob('*'):
   if f.is_symlink(): raise ValueError('Symlink inside selected directory: '+str(f.relative_to(ROOT)))
   if not f.is_file(): continue
   if name=='tests' and f.suffix not in TEST_SUFFIXES: continue
   files.append(f)
 for f in files:
  if not f.is_file() or f.is_symlink(): raise ValueError('Required file absent or linked: '+str(f.relative_to(ROOT)))
  data=f.read_bytes()
  if any(pattern in data for pattern in BLOCKED): raise ValueError('Private path/network marker: '+str(f.relative_to(ROOT)))
 return sorted(files,key=lambda f:f.relative_to(ROOT).as_posix())
def main():
 parser=argparse.ArgumentParser()
 parser.add_argument('--output',type=Path,required=True)
 args=parser.parse_args()
 files=selected(); entries=[]
 for f in files:
  data=f.read_bytes();entries.append((f.relative_to(ROOT).as_posix(),data,0o755 if os.access(f,os.X_OK) and f.suffix in ('.sh','.py') else 0o644))
 manifest=''.join(hashlib.sha256(data).hexdigest()+'  '+name+'\n' for name,data,_ in entries).encode()
 with args.output.open('xb') as output:
  with gzip.GzipFile(filename='',mode='wb',fileobj=output,mtime=0) as zipped:
   with tarfile.open(fileobj=zipped,mode='w') as archive:
    for name,data,mode in entries+[('SOURCE_MANIFEST.sha256',manifest,0o644)]:
     info=tarfile.TarInfo('monitor-qardio/'+name);info.size=len(data);info.mode=mode;info.mtime=0;info.uid=info.gid=0;info.uname=info.gname=''
     archive.addfile(info,io.BytesIO(data))
 print('Packaged',len(entries),'files; manifest included:',args.output)
if __name__=='__main__':main()
