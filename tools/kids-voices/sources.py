"""Fetches the pinned voices, recognisers and recordings, and refuses a file whose hash is not the pinned one."""

import csv
import hashlib
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
WORDS = HERE.parents[1] / "lib/kids/src/main/resources/kids/words.tsv"
AUDIO_CMN = "https://github.com/hugolpz/audio-cmn"
AUDIO_CMN_COMMIT = "3b48e380c5eb5d23c1d3d815d52c182a812c81c8"


def words():
    with WORDS.open(encoding="utf-8") as table:
        return list(csv.DictReader(table, delimiter="\t"))


def digest(path, kind):
    data = path.read_bytes()
    if kind == "git":
        return hashlib.sha1(b"blob %d\0" % len(data) + data).hexdigest()
    return hashlib.new(kind, data).hexdigest()


def fetch(folder, into):
    with (HERE / "sources.tsv").open(encoding="utf-8") as table:
        rows = [row for row in csv.DictReader(table, delimiter="\t") if row["name"].startswith(folder + "/")]
    if not rows:
        raise SystemExit(f"nothing is pinned under {folder}")
    for row in rows:
        path = into / row["name"]
        path.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(
            ["curl", "-fsSL", "--retry", "4", "--retry-delay", "15", "-A", "kids-voices/1.0", "-o", path, row["url"]],
            check=True,
        )
        kind, wanted = row["hash"].split(":")
        if digest(path, kind) != wanted:
            raise SystemExit(f"{row['name']} is not the pinned file: {digest(path, kind)}")
        print("pinned", row["name"], path.stat().st_size, flush=True)
    return into / folder


def audio_cmn(into):
    repo = into / "audio-cmn"

    def git(*command):
        subprocess.run(["git", *command], check=True)

    git("clone", "-q", "--filter=blob:none", "--no-checkout", AUDIO_CMN, str(repo))
    git("-C", str(repo), "sparse-checkout", "set", "96k/hsk")
    git("-C", str(repo), "checkout", "-q", AUDIO_CMN_COMMIT)
    return repo / "96k/hsk"
