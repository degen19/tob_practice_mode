#!/usr/bin/env python3
"""Fails if any fix in fixes.tsv has gone missing (or a bug it names has come back). Run from the repo root."""
import re
import sys
from pathlib import Path

root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(".")
bad = []
for n, line in enumerate((Path(__file__).parent / "fixes.tsv").read_text().splitlines(), 1):
    if not line.strip() or line.startswith("#"):
        continue
    kind, file, pattern, what = line.split("\t")
    path = root / file
    text = path.read_text(encoding="utf-8", errors="replace") if path.exists() else None
    found = text is not None and re.search(pattern, text) is not None
    if kind == "must" and not found:
        bad.append(f"MISSING  {what}  ({file}: /{pattern}/)")
    elif kind == "never" and found:
        bad.append(f"BACK     {what}  ({file}: /{pattern}/)")
for b in bad:
    print(b)
print(f"fixguard: {len(bad)} problem(s)" if bad else "fixguard: every fix is in place")
sys.exit(1 if bad else 0)
