import gzip
import hashlib
import json
import os
import shutil
import sqlite3
import sys
import tempfile
import time
import unittest
import uuid
from pathlib import Path

os.environ.setdefault("CRASHLOG_DATA", tempfile.mkdtemp())
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "app"))

import parts

try:
    from fastapi.testclient import TestClient
    import main
    import states
except ImportError:  # the web framework and httpx are in the server image, not on every laptop
    main = None

KEY = "X-Totum-Report-Key"
REPORT_ID = "X-Totum-Report-Id"
PART = "X-Totum-Part"
SHA = "X-Totum-Part-Sha256"
REPLY = "X-Totum-Part-Reply"


def noise(size: int) -> str:
    return "".join(uuid.uuid4().hex for _ in range(size // 32 + 1))[:size]


def packed_report(note: str = "probe", pad: int = 4000) -> bytes:
    return gzip.compress(json.dumps({"kind": "diagnostics", "note": note, "pad": noise(pad)}).encode())


def packed_state(pad: int = 4000) -> bytes:
    body = {"format": 1, "kind": "totum-state-dump", "appVersion": "0.1.900", "installId": "abcd1234", "pad": noise(pad)}
    return gzip.compress(json.dumps(body).encode())


class PartRulesTest(unittest.TestCase):
    """The rules on their own, with no web framework."""

    def setUp(self):
        self.directory = Path(tempfile.mkdtemp()) / "parts"
        self.body = os.urandom(1000)
        self.sha = hashlib.sha256(self.body).hexdigest()

    def tearDown(self):
        shutil.rmtree(self.directory.parent, ignore_errors=True)

    def at(self, offset: int) -> parts.Part:
        return parts.Part(offset, len(self.body), self.sha)

    def test_slices_in_order_make_the_whole(self):
        self.assertEqual((400, True), parts.append(self.directory, "report", self.at(0), self.body[:400]))
        self.assertEqual((1000, True), parts.append(self.directory, "report", self.at(400), self.body[400:]))
        self.assertEqual(self.body, parts.whole(self.directory, "report", self.at(0)))

    def test_a_repeated_or_overlapping_slice_changes_nothing_it_already_has(self):
        parts.append(self.directory, "report", self.at(0), self.body[:400])
        self.assertEqual((400, True), parts.append(self.directory, "report", self.at(0), self.body[:400]))
        self.assertEqual((400, True), parts.append(self.directory, "report", self.at(100), self.body[100:200]))
        self.assertEqual((700, True), parts.append(self.directory, "report", self.at(200), self.body[200:700]))
        parts.append(self.directory, "report", self.at(700), self.body[700:])
        self.assertEqual(self.body, parts.whole(self.directory, "report", self.at(0)))

    def test_a_gap_or_a_slice_past_the_end_is_not_taken(self):
        parts.append(self.directory, "report", self.at(0), self.body[:400])
        self.assertEqual((400, False), parts.append(self.directory, "report", self.at(500), self.body[500:600]))
        self.assertEqual((400, False), parts.append(self.directory, "report", self.at(400), self.body))
        self.assertEqual(400, parts.held(self.directory, "report", self.at(0)))

    def test_a_body_that_is_not_what_its_hash_says_is_forgotten(self):
        parts.append(self.directory, "report", self.at(0), b"x" * 1000)
        self.assertIsNone(parts.whole(self.directory, "report", self.at(0)))
        self.assertEqual(0, parts.held(self.directory, "report", self.at(0)))

    def test_a_report_and_a_state_of_the_same_bytes_are_apart(self):
        parts.append(self.directory, "report", self.at(0), self.body[:400])
        self.assertEqual(0, parts.held(self.directory, "state", self.at(0)))

    def test_headers_that_are_not_exactly_a_part_are_none(self):
        good = "a" * 64
        self.assertEqual(parts.Part(5, 10, good), parts.read("5/10", good, 100))
        for place, sha in (
            (None, good), ("", good), ("5", good), ("5/", good), ("-1/10", good), ("5/10/15", good), (" 5/10", good),
            ("5/10\n", good), ("11/10", good), ("0/0", good), ("0/101", good), ("0/99999999999", good),
            ("\u0665/10", good), ("0/10", None), ("0/10", ""), ("0/10", "a" * 63), ("0/10", "a" * 65),
            ("0/10", "A" * 64), ("0/10", "../" + "a" * 61), ("0/10", "a" * 63 + "\n"), ("0/10", "g" * 64),
        ):
            self.assertIsNone(parts.read(place, sha, 100), (place, sha))

    def unfinished(self, count: int, size: int, kind: str = "report") -> list[parts.Part]:
        made = []
        for n in range(count):
            part = parts.Part(0, size + 1, f"{n:064x}")
            parts.append(self.directory, kind, part, b"x" * size)
            stamp = time.time() - 1000 + n
            os.utime(parts._path(self.directory, kind, part), (stamp, stamp))
            made.append(part)
        return made

    def test_only_so_many_unfinished_uploads_are_held_and_the_longest_untouched_goes(self):
        made = self.unfinished(parts.MAX_UNFINISHED, 10)
        gone = parts.make_room(self.directory, "report", self.at(0), 10)
        self.assertEqual(1, len(gone))
        self.assertEqual(0, parts.held(self.directory, "report", made[0]))
        self.assertEqual(10, parts.held(self.directory, "report", made[1]))

    def test_going_on_with_an_upload_never_forgets_that_upload(self):
        made = self.unfinished(parts.MAX_UNFINISHED, 10)
        self.assertEqual([], parts.make_room(self.directory, "report", made[0], 1))

    def test_unfinished_uploads_are_bounded_in_bytes_and_a_kind_cannot_push_out_the_other(self):
        self.unfinished(3, 100)
        states_held = self.unfinished(3, 100, kind="state")
        budget = parts.BUDGET_BYTES
        parts.BUDGET_BYTES = 250
        try:
            gone = parts.make_room(self.directory, "report", self.at(0), 100)
        finally:
            parts.BUDGET_BYTES = budget
        self.assertEqual(2, len(gone))
        self.assertTrue(all(name.startswith("report-") for name, _ in gone))
        self.assertTrue(all(parts.held(self.directory, "state", part) == 100 for part in states_held))

    def test_an_upload_nothing_came_for_is_pruned_by_age(self):
        made = self.unfinished(2, 10)
        old = time.time() - parts.MAX_AGE_SECONDS - 5
        os.utime(parts._path(self.directory, "report", made[0]), (old, old))
        self.assertEqual(1, len(parts.prune(self.directory, time.time())))
        self.assertEqual(10, parts.held(self.directory, "report", made[1]))

    def test_nothing_to_prune_before_the_first_upload(self):
        self.assertEqual([], parts.prune(self.directory, time.time()))


@unittest.skipIf(main is None, "needs fastapi and httpx")
class PartsOverHttpTest(unittest.TestCase):
    def setUp(self):
        for directory in (main.REPORTS_DIR, main.STATES_DIR, main.PARTS_DIR):
            shutil.rmtree(directory, ignore_errors=True)
        main.REPORTS_DIR.mkdir(parents=True, exist_ok=True)
        with sqlite3.connect(main.DB_PATH) as connection:
            connection.execute("DELETE FROM reports")
            connection.execute("DELETE FROM findings")
            connection.execute("DELETE FROM post_keys")
        self.client = TestClient(main.app)

    def send(self, path: str, body: bytes, start: int, end: int, **extra: str):
        headers = {PART: f"{start}/{len(body)}", SHA: hashlib.sha256(body).hexdigest()}
        headers.update({KEY: extra["key"]} if "key" in extra else {})
        headers.update({REPORT_ID: extra["report"]} if "report" in extra else {})
        return self.client.post(path, content=body[start:end], headers=headers)

    def send_all(self, path: str, body: bytes, step: int, **extra: str):
        reply = None
        for start in range(0, len(body), step):
            reply = self.send(path, body, start, start + step, **extra)
        return reply

    def stored(self) -> list[Path]:
        return list(Path(main.REPORTS_DIR).rglob("*.json"))

    def unfinished(self) -> list[Path]:
        return list(main.PARTS_DIR.glob("*")) if main.PARTS_DIR.is_dir() else []

    def test_a_report_in_parts_is_answered_and_stored_as_a_whole_one_is(self):
        body = packed_report()
        first = self.send("/ingest/gz", body, 0, 1000, key="r1.json")
        self.assertEqual(200, first.status_code)
        self.assertEqual("have=1000", first.headers[REPLY])
        self.assertEqual({"have": 1000, "total": len(body)}, first.json())
        self.assertEqual([], self.stored())

        last = self.send("/ingest/gz", body, 1000, len(body), key="r1.json")

        self.assertEqual(202, last.status_code)
        self.assertEqual("final", last.headers[REPLY])
        self.assertEqual(gzip.decompress(body), self.stored()[0].read_bytes())
        self.assertIn(last.json()["id"], self.stored()[0].name)
        self.assertEqual([], self.unfinished())

    def test_an_empty_part_asks_how_much_is_held(self):
        body = packed_report()
        self.assertEqual("have=0", self.send("/ingest/gz", body, 0, 0).headers[REPLY])
        self.send("/ingest/gz", body, 0, 700)
        asked = self.send("/ingest/gz", body, 0, 0)
        self.assertEqual((200, "have=700"), (asked.status_code, asked.headers[REPLY]))

    def test_a_gap_is_answered_with_what_is_held_and_a_repeat_is_harmless(self):
        body = packed_report()
        self.send("/ingest/gz", body, 0, 700)
        gap = self.send("/ingest/gz", body, 900, 1200)
        self.assertEqual((409, "have=700"), (gap.status_code, gap.headers[REPLY]))
        again = self.send("/ingest/gz", body, 0, 700)
        self.assertEqual((200, "have=700"), (again.status_code, again.headers[REPLY]))

    def test_when_the_last_reply_was_lost_asking_again_gets_the_same_id_and_stores_nothing_more(self):
        body = packed_report()
        first = self.send_all("/ingest/gz", body, 900, key="r2.json")
        again = self.send("/ingest/gz", body, 0, 0, key="r2.json")
        self.assertEqual("final", again.headers[REPLY])
        self.assertEqual(first.json()["id"], again.json()["id"])
        self.assertEqual(1, len(self.stored()))

    def test_parts_and_a_whole_post_share_one_key(self):
        body = packed_report()
        whole = self.client.post("/ingest/gz", content=body, headers={KEY: "r3.json"})
        in_parts = self.send_all("/ingest/gz", body, 900, key="r3.json")
        self.assertEqual(whole.json()["id"], in_parts.json()["id"])
        self.assertTrue(in_parts.json()["duplicate"])
        self.assertEqual(1, len(self.stored()))

    def test_a_key_still_being_stored_is_told_to_wait_and_the_bytes_are_kept(self):
        body = packed_report()
        now = main.datetime.now(main.timezone.utc).isoformat()
        with sqlite3.connect(main.DB_PATH) as connection:
            connection.execute("INSERT INTO post_keys VALUES ('report','busy.json','~x',?)", (now,))
        waiting = self.send_all("/ingest/gz", body, 900, key="busy.json")
        self.assertEqual((503, f"have={len(body)}"), (waiting.status_code, waiting.headers[REPLY]))
        self.assertEqual("5", waiting.headers["Retry-After"])
        with sqlite3.connect(main.DB_PATH) as connection:
            connection.execute("DELETE FROM post_keys")
        done = self.send("/ingest/gz", body, 0, 0, key="busy.json")
        self.assertEqual((202, "final"), (done.status_code, done.headers[REPLY]))

    def test_a_whole_body_with_the_wrong_hash_starts_again(self):
        body = packed_report()
        headers = {PART: f"0/{len(body)}", SHA: hashlib.sha256(b"something else").hexdigest()}
        reply = self.client.post("/ingest/gz", content=body, headers=headers)
        self.assertEqual((409, "have=0"), (reply.status_code, reply.headers[REPLY]))
        self.assertEqual([], self.stored())
        self.assertEqual([], self.unfinished())

    def test_a_finished_body_that_is_not_a_report_is_refused_as_a_whole_one_is(self):
        body = os.urandom(3000)
        reply = self.send_all("/ingest/gz", body, 1000)
        self.assertEqual((400, "final"), (reply.status_code, reply.headers[REPLY]))
        self.assertEqual([], self.unfinished())

    def test_headers_this_server_does_not_take_are_answered_as_an_older_one_would(self):
        body = packed_report()
        good = hashlib.sha256(body).hexdigest()
        for place, sha in (
            ("nonsense", good), ("0/0", good), (f"0/{main.MAX_BODY_BYTES + 1}", good), ("9/5", good),
            (f"0/{len(body)}", "../../etc/passwd"), (f"0/{len(body)}", ""), ("0/1; rm", good),
        ):
            reply = self.client.post("/ingest/gz", content=body[:500], headers={PART: place, SHA: sha})
            self.assertEqual(400, reply.status_code, place)
            self.assertNotIn(REPLY, reply.headers)
        self.assertEqual([], self.stored())
        self.assertEqual([], self.unfinished())

    def test_a_part_over_the_limit_is_refused_with_what_is_held(self):
        body = packed_report()
        self.send("/ingest/gz", body, 0, 700)
        limit = parts.MAX_PART_BYTES
        parts.MAX_PART_BYTES = 100
        try:
            reply = self.send("/ingest/gz", body, 700, 1400)
        finally:
            parts.MAX_PART_BYTES = limit
        self.assertEqual((413, "have=700"), (reply.status_code, reply.headers[REPLY]))

    def test_an_old_phones_whole_post_carries_no_part_reply(self):
        reply = self.client.post("/ingest/gz", content=packed_report())
        self.assertEqual(202, reply.status_code)
        self.assertNotIn(REPLY, reply.headers)

    def test_a_state_in_parts_is_linked_to_its_report(self):
        report = self.client.post("/ingest/gz", content=packed_report()).json()["id"]
        body = packed_state()
        reply = self.send_all("/ingest/state", body, 900, report=report, key="r.json.state")
        self.assertEqual((202, "final"), (reply.status_code, reply.headers[REPLY]))
        self.assertEqual(body, self.client.get(f"/api/report/{report}/state").content)

    def test_a_state_with_no_report_in_parts_is_kept_as_an_unlinked_one(self):
        body = packed_state()
        self.assertEqual("final", self.send_all("/ingest/state", body, 900).headers[REPLY])
        self.assertEqual(body, self.client.get("/state/latest").content)

    def test_a_state_nobody_needs_is_settled_before_its_bytes_are_sent(self):
        body = packed_state()
        missing = self.send("/ingest/state", body, 0, 0, report="20200101T000000-00000000")
        self.assertEqual((404, "final"), (missing.status_code, missing.headers[REPLY]))
        odd = self.send("/ingest/state", body, 0, 0, report="../../etc")
        self.assertEqual((400, "final"), (odd.status_code, odd.headers[REPLY]))
        report = self.client.post("/ingest/gz", content=packed_report()).json()["id"]
        self.client.post("/ingest/state", content=packed_state(), headers={REPORT_ID: report})
        held = self.send("/ingest/state", body, 0, 0, report=report)
        self.assertEqual((200, "final"), (held.status_code, held.headers[REPLY]))
        self.assertTrue(held.json()["duplicate"])

    def test_a_dump_another_report_already_brought_is_linked_without_sending_it_again(self):
        first = self.client.post("/ingest/gz", content=packed_report("one")).json()["id"]
        second = self.client.post("/ingest/gz", content=packed_report("two")).json()["id"]
        body = packed_state()
        self.send_all("/ingest/state", body, 900, report=first)

        asked = self.send("/ingest/state", body, 0, 0, report=second)

        self.assertEqual((202, "final"), (asked.status_code, asked.headers[REPLY]))
        self.assertEqual(body, states.linked_path(main.STATES_DIR, second).read_bytes())

    def test_a_storing_that_fails_keeps_the_bytes_for_the_next_try(self):
        body = packed_report()
        write = main._write_report

        def broken(*_):
            raise OSError("disk full")

        main._write_report = broken
        try:
            failed = TestClient(main.app, raise_server_exceptions=False)
            reply = failed.post(
                "/ingest/gz",
                content=body,
                headers={PART: f"0/{len(body)}", SHA: hashlib.sha256(body).hexdigest(), KEY: "r4.json"},
            )
        finally:
            main._write_report = write
        self.assertEqual(500, reply.status_code)
        self.assertNotIn(REPLY, reply.headers)
        done = self.send("/ingest/gz", body, 0, 0, key="r4.json")
        self.assertEqual((202, "final"), (done.status_code, done.headers[REPLY]))


if __name__ == "__main__":
    unittest.main()
