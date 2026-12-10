#!/usr/bin/env python3
"""Synthetic-only host regression; run from source root with existing tool symlink."""
from pathlib import Path
import subprocess,os,tempfile
r=Path(__file__).resolve().parents[2];j=r/'tools/jdk-21.0.13+9/bin';classes=r/'build/archive-lifecycle-run/classes'; cp=os.pathsep.join(map(str,[classes,r/'tools/json.jar',r/'tools/platform/android-35/android.jar']))
subprocess.run(['python3',str(r/'tests/archive_lifecycle/run.py')],cwd=r,check=True)
files=list((r/'tests/lifecycle47').glob('*.java'))+[r/'tests/cache_lease/CacheLeaseTest.java',r/'tests/unified_stage/UnifiedExportFilesTest.java',r/'tests/share_cleanup/SharedBundleFilesTest.java']
subprocess.run([str(j/'javac'),'-cp',cp,'-d',str(classes),*map(str,files)],check=True)
for test in ['CanonicalLifecycleTest','CanonicalFaultTest','CanonicalPruneResumeTest','AnnotatedStageTest','RecoveryReuseTest','RecoveryCorruptIndexTest','CacheLeaseTest','UnifiedExportFilesTest','SharedBundleFilesTest']:
 print('RUN',test,flush=True);subprocess.run([str(j/'java'),'-Xmx128m','-cp',cp,test],check=True)
cleanup=r/'build/lifecycle47-cache-test';cleanup.mkdir(parents=True,exist_ok=True);data=Path(tempfile.mkdtemp(prefix='data-',dir=cleanup))
subprocess.run([str(j/'javac'),'-d',str(cleanup),str(r/'src/org/qardiocore/lab/CacheLease.java'),str(r/'src/org/qardiocore/lab/DisposableCache.java'),str(r/'tests/cache_cleanup/Session.java'),str(r/'tests/cache_cleanup/DisposableCacheTest.java')],check=True)
subprocess.run([str(j/'java'),'-cp',str(cleanup),'org.qardiocore.lab.DisposableCacheTest',str(data)],check=True)
print('LIFECYCLE47_HOST_PASS',flush=True)
