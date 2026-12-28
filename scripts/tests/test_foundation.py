"""The files shared with the owner's other apps are as Foundation has them: a change made here would be lost with
the next sync."""

import hashlib
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class FoundationTest(unittest.TestCase):
    def test_no_shared_file_was_edited_here(self):
        lock = json.loads((ROOT / "foundation.json").read_text(encoding="utf-8"))
        self.assertTrue(lock["files"])
        for path, expected in lock["files"].items():
            if path in lock["forks"]:
                continue
            with self.subTest(path):
                self.assertEqual(
                    hashlib.sha256((ROOT / path).read_bytes()).hexdigest(),
                    expected,
                    f"{path} is not as it was synced. Undo the edit, and change the file in iiloni/foundation instead.",
                )


if __name__ == "__main__":
    unittest.main()
