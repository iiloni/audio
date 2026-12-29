"""The launcher and notification icons are what branding/make_drawables.py makes from the brand package."""

import importlib.util
import struct
import sys
import unittest
import zlib
from pathlib import Path

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("make_drawables", ROOT / "branding/make_drawables.py")
drawables = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(drawables)


class BrandingTest(unittest.TestCase):
    def test_the_drawables_are_as_the_brand_package_has_them(self):
        for path, text in drawables.drawables().items():
            with self.subTest(path):
                committed = (drawables.SOURCES / path).read_text(encoding="utf-8")
                self.assertEqual(committed, text, f"{path} differs. Run python3 -I branding/make_drawables.py.")

    # By its pixels: another version of zlib packs the same ones differently.
    def test_the_shadow_is_the_marks(self):
        data = (drawables.SOURCES / drawables.SHADOW).read_bytes()
        length = struct.unpack(">I", data[33:37])[0]
        self.assertEqual(data[37:41], b"IDAT")
        size = drawables.SHADOW_SIZE
        rows = zlib.decompress(data[41 : 41 + length])
        for y, expected in enumerate(drawables.shadow()):
            alpha = rows[y * (2 * size + 1) + 2 : (y + 1) * (2 * size + 1) : 2]
            self.assertTrue(all(abs(a - b) <= 1 for a, b in zip(alpha, expected, strict=True)), f"Row {y} differs")


if __name__ == "__main__":
    unittest.main()
