#!/usr/bin/env python3
"""Say no to a release that is not signed with Totum's own key (ADR 202, amended 2026-12-25).

Android installs an update only over an app signed with the same key. An APK signed with any other key, the debug key
included, would be offered to Dewi's phones and refused by them, and could only be installed after removing the app and
everything in it. So the job that signs the release asks the finished APK who signed it, and nothing is published unless
the answer is the certificate of every release so far.

Usage: release-signature.py <apk> [--apksigner <path>]
Exit code: 0 when the signature is valid and the certificate is ours, 1 for anything else, a check that cannot be made
included.
"""
import argparse
import os
import pathlib
import re
import subprocess
import sys

# The SHA-256 of the certificate, read from nine published releases, v0.1.152 (the oldest there is) to v0.1.1620. It is
# in every APK we publish, so it is no secret. A different value here means that no phone can update: never change it to
# make a red check green.
OUR_CERTIFICATE = "0be4124f3c4aec7746b0b5268c003d64933e4b07ec2ce7346a457cd90c6e1ca6"

DIGEST = re.compile(r"certificate SHA-256 digest:\s*([0-9a-fA-F]+)")
SECONDS = 120


def newest_apksigner(sdk: str) -> str:
    def version(folder: pathlib.Path) -> tuple[int, ...]:
        return tuple(int(number) for number in re.findall(r"\d+", folder.name))

    found = [path.parent for path in pathlib.Path(sdk).glob("build-tools/*/apksigner")]
    if not found:
        raise FileNotFoundError(f"no apksigner under {sdk}/build-tools")
    return str(max(found, key=version) / "apksigner")


def refusal(exit_code: int, output: str) -> str | None:
    """Why this APK is not to be published, or None when it is signed with our key and nothing else."""
    if exit_code != 0:
        return f"apksigner does not accept its signature (exit {exit_code})"
    seen = {digest.lower() for digest in DIGEST.findall(output)}
    if not seen:
        return "apksigner named no certificate"
    strangers = sorted(seen - {OUR_CERTIFICATE})
    if strangers:
        return f"it is signed with another certificate: {', '.join(strangers)}; ours is {OUR_CERTIFICATE}"
    return None


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("apk")
    parser.add_argument("--apksigner", help="default: the newest one in $ANDROID_HOME/build-tools")
    args = parser.parse_args(argv)
    try:
        apksigner = args.apksigner or newest_apksigner(os.environ["ANDROID_HOME"])
        asked = subprocess.run(
            [apksigner, "verify", "--print-certs", args.apk],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=SECONDS,
        )
    except (OSError, KeyError, subprocess.SubprocessError) as trouble:
        why = f"apksigner could not be asked: {type(trouble).__name__} {trouble}"
    else:
        print(asked.stdout.rstrip())
        why = refusal(asked.returncode, asked.stdout)
    if why:
        print(f"::error::dewidebug release-signature: {args.apk} must not be published: {why}")
        return 1
    print(f"dewidebug release-signature: {args.apk} is signed with Totum's key, {OUR_CERTIFICATE}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
