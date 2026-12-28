"""AGENTS.md stays short and leads to the rest: every agent session loads it whole."""

import glob
import os
import re
import unittest
from pathlib import Path

MAX_LINES = 200
MAX_BYTES = 16 * 1024

ROOT = Path(__file__).resolve().parents[2]
GUIDE = ROOT / "AGENTS.md"
RULES = ROOT / "docs" / "rules"


class AgentsGuideTest(unittest.TestCase):
    def test_the_guide_stays_short(self):
        content = GUIDE.read_bytes()
        lines = len(content.decode().splitlines())
        self.assertTrue(
            lines <= MAX_LINES and len(content) <= MAX_BYTES,
            f"AGENTS.md has {lines} lines and {len(content)} bytes; the limit is {MAX_LINES} lines and {MAX_BYTES} bytes. "
            "It holds only rules for every task: move a rule for one area to docs/rules/<area>.md.",
        )

    def test_claude_loads_the_guide(self):
        self.assertEqual((ROOT / "CLAUDE.md").read_text(encoding="utf-8").strip(), "@AGENTS.md")

    # Every agent finds the rules through the guide's table.
    def test_the_guide_lists_every_rules_file(self):
        section = GUIDE.read_text(encoding="utf-8").split("## Rules for one area")[1].split("\n## ")[0]
        listed = re.findall(r"\| `(\w[\w-]*\.md)` \|$", section, re.MULTILINE)
        self.assertEqual(sorted(listed), sorted(path.name for path in RULES.iterdir()))

    # Claude loads the rules by itself through this link. A copy in its place would drift.
    def test_claude_rules_is_a_link_to_the_rules(self):
        self.assertTrue((ROOT / ".claude" / "rules").is_symlink(), ".claude/rules must link to ../docs/rules.")
        self.assertEqual(os.readlink(ROOT / ".claude" / "rules"), "../docs/rules")

    # A path that matches nothing never loads its file, and nothing else would say so.
    def test_every_rules_file_has_paths_that_match(self):
        for file in RULES.iterdir():
            front_matter = re.match(r'---\npaths:\n((?: {2}- "[^"\n]+"\n)+)---\n', file.read_text(encoding="utf-8"))
            self.assertIsNotNone(front_matter, f'docs/rules/{file.name} must open with paths, each as `  - "glob"`.')
            for pattern in re.findall(r'"(.+)"', front_matter[1]):
                with self.subTest(file=file.name, pattern=pattern):
                    matches = glob.iglob(pattern, root_dir=ROOT, recursive=True, include_hidden=True)
                    self.assertTrue(any((ROOT / match).is_file() for match in matches), f"{pattern} matches no file.")


if __name__ == "__main__":
    unittest.main()
