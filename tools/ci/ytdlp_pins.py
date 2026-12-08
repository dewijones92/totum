#!/usr/bin/env python3
import pathlib
import tomllib

CATALOG = pathlib.Path(__file__).resolve().parents[2] / "gradle" / "libs.versions.toml"


def pins():
    versions = tomllib.loads(CATALOG.read_text())["versions"]
    return {"yt-dlp": versions["ytdlp"], "yt-dlp-ejs": versions["ytdlpEjs"]}


if __name__ == "__main__":
    print(" ".join("{}=={}".format(name, version) for name, version in pins().items()))
