"""Contract test: golden generator output must land where the Android parity test reads.

Run with: python -m unittest discover -s tools -p 'test_*.py'
"""
import importlib.util
import re
import unittest
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
ROOT = TOOLS_DIR.parent
KOTLIN_TEST = ROOT / "app/src/androidTest/kotlin/com/badmintonclips/nativebridge/NcnnClassifierParityTest.kt"
ASSET_ROOT = ROOT / "app/src/main/assets"


def _load_generator():
    spec = importlib.util.spec_from_file_location("generate_golden", TOOLS_DIR / "generate_golden.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class GoldenOutputPathTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.generator = _load_generator()
        cls.kotlin = KOTLIN_TEST.read_text(encoding="utf-8")

    def test_golden_json_path_matches_android_test(self):
        match = re.search(r'context\.assets\.open\("([^"]+golden\.json)"\)', self.kotlin)
        self.assertIsNotNone(match, "parity test must open a golden.json from assets")
        self.assertEqual(self.generator.OUT, ASSET_ROOT / match.group(1))

    def test_image_directory_path_matches_android_test(self):
        match = re.search(r'copyAsset\("([^"]+)/images/\$\{', self.kotlin)
        self.assertIsNotNone(match, "parity test must load golden images from assets")
        self.assertEqual(self.generator.IMG_DIR, ASSET_ROOT / match.group(1) / "images")


if __name__ == "__main__":
    unittest.main()
