import importlib.util
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("bundle", ROOT / "tools/bundle.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class BundleTests(unittest.TestCase):
    def test_main_bundle(self):
        """Fully offline, with the V6 storage key and schema. V6 itself is preserved at commit d219ed2."""
        bundled = module.bundle(ROOT / "web/index.html")
        self.assertEqual(len(re.findall(b'data:image/(gif|webp);base64,', bundled)), 32)
        self.assertIn(b"pocketlift-data-v1", bundled)
        self.assertIn(b"schema:'pocketlift-1'", bundled)
        self.assertNotIn(b'"assets/', bundled)
        self.assertIsNone(re.search(rb"https?://|fetch\(|XMLHttpRequest", bundled))

    def test_every_exercise_has_a_widget_icon(self):
        keys = re.findall(r"def\('(\w+)'", (ROOT / "web/index.html").read_text())
        self.assertEqual(len(keys), 16)
        self.assertFalse(list((ROOT / "web/assets").glob("*.gif")), "use animated WebP: it is far smaller")
        for key in keys:
            self.assertTrue((ROOT / f"android/app/src/main/res/drawable-nodpi/ex_{key}.webp").exists(), key)

    def test_hotel_bundle(self):
        bundled = module.bundle(ROOT / "web/hotel/index.html")
        self.assertEqual(bundled.count(b"data:image/gif;base64,"), 10)
        self.assertNotIn(b"Exeter", bundled)
        self.assertNotIn(b'"assets/', bundled)

    def test_native_identity(self):
        manifest = (ROOT / "android/app/src/main/AndroidManifest.xml").read_text()
        wrapper = (ROOT / "android/app/src/main/java/app/pocketlift/motion/MainActivity.java").read_text()
        self.assertIn('package="app.pocketlift"', manifest)
        self.assertIn('android:minSdkVersion="26"', manifest)
        self.assertIn("https://app.pocketlift.local/", wrapper)
        self.assertNotIn("android.permission.INTERNET", manifest)


if __name__ == "__main__":
    unittest.main()
