import hashlib
import importlib.util
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("bundle", ROOT / "tools/bundle.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class BundleTests(unittest.TestCase):
    def test_v6_exact_recovery(self):
        """The original APK's web asset is reproduced byte-for-byte."""
        bundled = module.bundle(ROOT / "web/index.html")
        self.assertEqual(hashlib.sha256(bundled).hexdigest(),
                         "c45be7e873e8c1f19d8d9dcfa69db8e7ea7d73925e56c2cf18bc5fcf2d9e881e")
        self.assertEqual(len(re.findall(b'data:image/(gif|webp);base64,', bundled)), 32)
        self.assertIn(b"pocketlift-data-v1", bundled)

    def test_hotel_bundle(self):
        bundled = module.bundle(ROOT / "web/hotel/index.html")
        self.assertEqual(bundled.count(b"data:image/gif;base64,"), 10)
        self.assertNotIn(b"Exeter", bundled)
        self.assertNotIn(b'"assets/', bundled)

    def test_native_identity(self):
        manifest = (ROOT / "android/app/src/main/AndroidManifest.xml").read_text()
        wrapper = (ROOT / "android/app/src/main/java/app/pocketlift/motion/MainActivity.java").read_text()
        self.assertIn('package="app.pocketlift.legacy"', manifest)
        self.assertIn('android:minSdkVersion="26"', manifest)
        self.assertIn("https://app.pocketlift.local/", wrapper)
        self.assertNotIn("android.permission.INTERNET", manifest)


if __name__ == "__main__":
    unittest.main()
