from pathlib import Path
import hashlib, posixpath, re, subprocess, sys, tarfile, tempfile, unittest
ROOT=Path(__file__).resolve().parents[2]
class PackageTest(unittest.TestCase):
 def test_package_is_deterministic_and_manifest_matches(self):
  with tempfile.TemporaryDirectory() as temp:
   a=Path(temp)/'a.tar.gz'; b=Path(temp)/'b.tar.gz'
   for output in (a,b): subprocess.run([sys.executable,str(ROOT/'package-source.py'),'--output',str(output)],check=True)
   self.assertEqual(a.read_bytes(),b.read_bytes())
   with tarfile.open(a,'r:gz') as archive:
    members=archive.getmembers(); names=[m.name for m in members]
    self.assertEqual(len(names),len(set(names)))
    self.assertTrue(all(m.isfile() and m.name.startswith('monitor-qardio/') for m in members))
    self.assertFalse(any(m.name.endswith(('.class','.pyc')) or '/build/' in m.name or '/__pycache__/' in m.name for m in members))
    self.assertNotIn('monitor-qardio/tools',names)
    for name in names:
     if not name.endswith('.md'): continue
     text=archive.extractfile(name).read().decode('utf-8')
     for link in re.findall(r'(?<!!)\[[^]]+\]\(([^)]+)\)',text):
      target=link.split('#',1)[0].split('?',1)[0]
      if not target or '://' in target or target.startswith('mailto:'): continue
      self.assertIn(posixpath.normpath(posixpath.join(posixpath.dirname(name),target)),names,'broken link in '+name+': '+link)
    manifest=archive.extractfile('monitor-qardio/SOURCE_MANIFEST.sha256').read().decode()
    expected={line[66:]:line[:64] for line in manifest.splitlines()}
    self.assertEqual(set(expected),{n[len('monitor-qardio/'):] for n in names if not n.endswith('/SOURCE_MANIFEST.sha256')})
    for name,digest in expected.items(): self.assertEqual(hashlib.sha256(archive.extractfile('monitor-qardio/'+name).read()).hexdigest(),digest)
   self.assertNotEqual(subprocess.run([sys.executable,str(ROOT/'package-source.py'),'--output',str(a)],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode,0)
if __name__=='__main__':unittest.main()
