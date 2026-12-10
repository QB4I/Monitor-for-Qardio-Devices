import importlib.util
import tempfile
import unittest
from pathlib import Path

ROOT=Path(__file__).resolve().parents[2]
SPEC=importlib.util.spec_from_file_location("build_variants",ROOT/"build-variants.py")
MODULE=importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)
EXPECTED_HOST=next(line.split("=",1)[1] for line in MODULE.BUILD_MARKER_TEXT.splitlines() if line.startswith("host="))

class BuildGuardTest(unittest.TestCase):
 def temp_root(self,base):
  root=Path(base)/"scratch";root.mkdir()
  (root/MODULE.BUILD_MARKER).write_text(MODULE.BUILD_MARKER_TEXT,encoding="ascii")
  return root
 def test_requires_compute_host(self):
  with tempfile.TemporaryDirectory() as d:
   root=self.temp_root(d)
   with self.assertRaisesRegex(RuntimeError,"host"):
    MODULE.verify_compute_root(root,host=EXPECTED_HOST+"-wrong",expected=root)
 def test_requires_explicit_marker(self):
  with tempfile.TemporaryDirectory() as d:
   root=Path(d)
   with self.assertRaisesRegex(RuntimeError,"marker"):
    MODULE.verify_compute_root(root,host=EXPECTED_HOST,expected=root)
 def test_accepts_marked_compute_root(self):
  with tempfile.TemporaryDirectory() as d:
   root=self.temp_root(d)
   self.assertEqual(MODULE.verify_compute_root(root,host=EXPECTED_HOST,expected=root),root.resolve())
 def test_stage_must_be_direct_variant_child(self):
  with tempfile.TemporaryDirectory() as d:
   root=self.temp_root(d); parent=root/"build"/"variants"; parent.mkdir(parents=True)
   self.assertEqual(MODULE.verify_stage_parent(root,parent/"consumer-stage"),(parent/"consumer-stage").resolve())
   with self.assertRaisesRegex(RuntimeError,"direct child"):
    MODULE.verify_stage_parent(root,root/"build"/"consumer-stage")
 def test_variant_parent_symlink_escape_rejected(self):
  with tempfile.TemporaryDirectory() as d, tempfile.TemporaryDirectory() as outside:
   root=self.temp_root(d); (root/"build").symlink_to(outside,target_is_directory=True)
   with self.assertRaisesRegex(RuntimeError,"escapes"):
    MODULE.verify_stage_parent(root,root/"build"/"variants"/"stage")
 def test_consumer_alpha_profile(self):
  config=MODULE.PROFILES["consumer"]
  self.assertEqual((config["version"],config["code"],config["filename"],config["sdk"]),("0.0.0.1-alpha",53,"Monitor-for-Qardio-Devices-0.0.0.1-alpha-code53.apk",36))
 def test_shell_build_guard_is_present(self):
  script=(ROOT/"build.sh").read_text()
  self.assertIn('hostname -s',script)
  self.assertIn('.codex-compute-build-root',script)
  self.assertIn('tools/platform/android-36/android.jar',script)
  self.assertEqual(MODULE.PROFILES["fleet"]["sdk"],35)
  self.assertIn('SCRATCH_ROOT='+str(MODULE.SCRATCH_ROOT),script)
 def test_aab_validator_tracks_code53(self):
  script=(ROOT/"build-aab.py").read_text()
  self.assertIn("versionCode='53'",script)
  self.assertNotIn("versionCode='47'",script)

if __name__=="__main__":unittest.main()
