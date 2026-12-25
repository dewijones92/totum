#!/usr/bin/env python3
"""Tests for release-signature.py: only an APK signed with Totum's own key is published (ADR 202).

Run: python3 tools/ci/release_signature_test.py
"""
import importlib.util
import os
import pathlib
import tempfile
import unittest
from unittest import mock

_spec = importlib.util.spec_from_file_location(
    "release_signature", pathlib.Path(__file__).with_name("release-signature.py"),
)
signature = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(signature)

OURS = signature.OUR_CERTIFICATE
ANOTHER = "ab" * 32


def certificate(digest, signer="V2 Signer:"):
    """In the words of the runner's apksigner, as it named v0.1.1620's (run 51758540448)."""
    return (
        f"{signer} certificate DN: CN=Somebody\n"
        f"{signer} certificate SHA-256 digest: {digest}\n"
        f"{signer} certificate SHA-1 digest: {'12' * 20}\n"
    )


class ReleaseSignatureTest(unittest.TestCase):

    def ask(self, output, code=0, **changes):
        """Runs the check against a stand-in apksigner that says [output] and ends with [code]."""
        with tempfile.TemporaryDirectory() as folder:
            tool = pathlib.Path(folder) / "build-tools/37.0.0/apksigner"
            tool.parent.mkdir(parents=True)
            said = pathlib.Path(folder) / "said.txt"
            said.write_text(output)
            tool.write_text(f'#!/bin/sh\n[ "$*" = "verify --print-certs totum.apk" ] || exit 9\ncat "{said}"\nexit {code}\n')
            tool.chmod(0o755)
            with mock.patch.dict(os.environ, {"ANDROID_HOME": folder, **changes}), mock.patch("builtins.print") as printed:
                result = signature.main(["totum.apk"])
        return result, "\n".join(str(call.args[0]) for call in printed.call_args_list)

    def assert_refused(self, answer, reason):
        code, printed = answer
        self.assertEqual(1, code)
        self.assertIn("must not be published", printed)
        self.assertIn(reason, printed)

    def test_our_own_key_is_accepted_however_its_letters_are_written(self):
        for digest in (OURS, OURS.upper()):
            code, printed = self.ask(certificate(digest))
            self.assertEqual(0, code, printed)
            self.assertIn("is signed with Totum's key", printed)

    def test_another_key_is_refused_and_named(self):
        self.assert_refused(self.ask(certificate(ANOTHER)), ANOTHER)

    def test_a_second_signer_beside_ours_is_refused(self):
        self.assert_refused(self.ask(certificate(OURS) + certificate(ANOTHER, "Signer #2")), ANOTHER)

    def test_a_signature_that_is_not_valid_is_refused_even_with_our_certificate(self):
        self.assert_refused(self.ask(certificate(OURS), code=1), "does not accept its signature (exit 1)")

    def test_an_answer_without_a_certificate_is_refused(self):
        self.assert_refused(self.ask("Verifies\n"), "named no certificate")

    def test_a_digest_that_is_cut_off_is_not_ours(self):
        self.assert_refused(self.ask(certificate(OURS[:40])), "another certificate")

    def test_without_an_apksigner_nothing_is_published(self):
        self.assert_refused(self.ask(certificate(OURS), ANDROID_HOME="/nowhere"), "could not be asked")

    def test_the_newest_apksigner_is_asked_by_number_not_by_name(self):
        with tempfile.TemporaryDirectory() as folder:
            for version in ("9.0.0", "37.0.0", "36.1.0"):
                tool = pathlib.Path(folder) / "build-tools" / version / "apksigner"
                tool.parent.mkdir(parents=True)
                tool.touch()
            self.assertEqual(f"{folder}/build-tools/37.0.0/apksigner", signature.newest_apksigner(folder))


if __name__ == "__main__":
    unittest.main()
