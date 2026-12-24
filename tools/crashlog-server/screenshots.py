#!/usr/bin/env python3
"""Write a report's attached screenshots to files: screenshots.py <report.json> [out-dir].

With no out-dir they go to ${TOTUM_SHOTS_DIR:-$HOME/report-shots}/<report file's name>, outside any repo.
"""
import json
import os
import sys
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "app"))
import attachments  # noqa: E402


def private_folder(report_path):
    root = Path(os.environ.get("TOTUM_SHOTS_DIR") or Path.home() / "report-shots")
    root.mkdir(parents=True, exist_ok=True)
    root.chmod(0o700)
    return root / Path(report_path).stem


def main(report_path, out_dir=None):
    os.umask(0o077)
    report = json.loads(Path(report_path).read_text(encoding="utf-8", errors="replace"))
    shots = attachments.of(report)
    out = Path(out_dir) if out_dir else private_folder(report_path)
    out.mkdir(parents=True, exist_ok=True)
    for shot in shots:
        path = out / shot["name"]
        path.write_bytes(shot["data"])
        print(f"{path} {shot['width']}x{shot['height']} {len(shot['data'])}B")
    print(f"{len(shots)} screenshot(s); note: {attachments.note_of(report)[:120]}")


if __name__ == "__main__":
    main(*sys.argv[1:3])
