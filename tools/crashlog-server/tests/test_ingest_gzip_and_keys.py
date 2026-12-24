import gzip
import json
import os
import shutil
import sqlite3
import sys
import tempfile
import time
import unittest
from unittest import mock
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from pathlib import Path

os.environ.setdefault("CRASHLOG_DATA", tempfile.mkdtemp())
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "app"))

try:
    from fastapi.testclient import TestClient
    import main
except ImportError:  # the web framework and httpx are in the server image, not on every laptop
    main = None

KEY = "X-Totum-Report-Key"


def report(note: str = "probe") -> bytes:
    return json.dumps({"kind": "diagnostics", "note": note, "appVersion": "0.1.900"}).encode()


def state_dump() -> bytes:
    return gzip.compress(
        json.dumps({"format": 1, "kind": "totum-state-dump", "appVersion": "0.1.900", "installId": "abcd1234"}).encode()
    )


def stored_count() -> int:
    with sqlite3.connect(main.DB_PATH) as connection:
        return connection.execute("SELECT COUNT(*) FROM reports").fetchone()[0]


@unittest.skipIf(main is None, "needs fastapi and httpx")
class GzipIngestTest(unittest.TestCase):
    def setUp(self):
        shutil.rmtree(main.REPORTS_DIR, ignore_errors=True)
        main.REPORTS_DIR.mkdir(parents=True, exist_ok=True)
        with sqlite3.connect(main.DB_PATH) as connection:
            connection.execute("DELETE FROM reports")
            if connection.execute("SELECT 1 FROM sqlite_master WHERE name = 'post_keys'").fetchone():
                connection.execute("DELETE FROM post_keys")
        shutil.rmtree(main.STATES_DIR, ignore_errors=True)
        self.client = TestClient(main.app)

    def stored_bytes(self, report_id: str) -> bytes:
        return next(Path(main.REPORTS_DIR).rglob(f"{report_id}.json")).read_bytes()

    def test_a_gzipped_report_is_stored_as_the_plain_json_it_unpacks_to(self):
        body = report("zipped")

        posted = self.client.post("/ingest/gz", content=gzip.compress(body), headers={"Content-Type": "application/gzip"})

        self.assertEqual(202, posted.status_code)
        self.assertEqual(body, self.stored_bytes(posted.json()["id"]))
        listed = self.client.get("/api/reports").json()
        self.assertEqual(1, len(listed))

    def test_a_pc_screen_address_is_answered_in_the_words_the_phone_looks_for(self):
        def announce(url: str):
            address = json.dumps({"kind": "screen", "url": url}).encode()
            return self.client.post("/ingest/gz", content=gzip.compress(address))

        kept = announce("http://192.168.0.42:8765/screen#key=abc12345")
        refused = announce("https://evil.example/screen")

        self.assertEqual((202, {"screen": "kept"}), (kept.status_code, kept.json()))
        self.assertEqual((400, {"screen": "refused"}), (refused.status_code, refused.json()))
        self.assertEqual([], self.client.get("/api/reports").json())

    def test_a_plain_report_still_goes_to_ingest_and_is_stored_as_it_came(self):
        body = report("plain")

        posted = self.client.post("/ingest", content=body)

        self.assertEqual(202, posted.status_code)
        self.assertEqual(body, self.stored_bytes(posted.json()["id"]))

    def test_a_full_store_refuses_a_new_report_keeps_the_old_one_and_takes_the_new_one_later(self):
        first = self.client.post("/ingest", content=report("first"), headers={KEY: "one.json"}).json()["id"]
        with mock.patch.object(main, "_reports_limit", lambda: len(report("first"))):
            refused = self.client.post("/ingest", content=report("second"), headers={KEY: "two.json"})
            repeat = self.client.post("/ingest", content=report("first"), headers={KEY: "one.json"})

        self.assertEqual((507, "full"), (refused.status_code, refused.json()["refused"]))
        self.assertNotIn("id", refused.json())
        self.assertEqual((202, first), (repeat.status_code, repeat.json()["id"]))
        self.assertEqual(report("first"), self.stored_bytes(first))
        self.assertEqual(1, stored_count())
        self.assertEqual(
            202, self.client.post("/ingest", content=report("second"), headers={KEY: "two.json"}).status_code
        )

    def test_a_judged_report_makes_way_for_a_new_one(self):
        first = self.client.post("/ingest", content=report("first")).json()["id"]
        main.api_triage(first, state="noise", fixed_in=None, note=None)
        with mock.patch.object(main, "_reports_limit", lambda: len(report("second"))):
            second = self.client.post("/ingest", content=report("second"))

        self.assertEqual(202, second.status_code)
        self.assertEqual([], list(Path(main.REPORTS_DIR).rglob(f"{first}.json")))
        self.assertEqual(report("second"), self.stored_bytes(second.json()["id"]))

    def test_something_that_is_not_gzip_is_a_400_and_stores_nothing(self):
        refused = self.client.post("/ingest/gz", content=report())

        self.assertEqual(400, refused.status_code)
        self.assertEqual(0, stored_count())

    def test_a_gzip_stream_that_is_cut_short_is_a_400_and_stores_nothing(self):
        refused = self.client.post("/ingest/gz", content=gzip.compress(report("cut" * 5000))[:40])

        self.assertEqual(400, refused.status_code)
        self.assertEqual(0, stored_count())

    def test_a_gzip_that_unpacks_past_the_limit_is_stored_cut_at_the_limit(self):
        main_limit = main.MAX_BODY_BYTES
        huge = gzip.compress(b"x" * (main_limit + 4096))

        posted = self.client.post("/ingest/gz", content=huge)

        self.assertEqual(202, posted.status_code)
        self.assertEqual(main_limit, len(self.stored_bytes(posted.json()["id"])))

    def test_a_gzip_cut_at_the_limit_is_marked_partial_and_a_whole_one_is_not(self):
        cut = self.client.post("/ingest/gz", content=gzip.compress(b"x" * (main.MAX_BODY_BYTES + 4096))).json()["id"]
        whole = self.client.post("/ingest/gz", content=gzip.compress(report("whole"))).json()["id"]

        listed = {row["id"]: row for row in self.client.get("/api/reports").json()}

        self.assertEqual(1, listed[cut]["partial"])
        self.assertEqual(0, listed[whole]["partial"])

    def test_a_plain_report_cut_at_the_limit_is_marked_partial_too(self):
        cut = self.client.post("/ingest", content=b"y" * (main.MAX_BODY_BYTES + 10)).json()["id"]

        self.assertEqual(1, {row["id"]: row for row in self.client.get("/api/reports").json()}[cut]["partial"])

    def test_two_uploads_of_one_key_at_the_same_moment_are_stored_once(self):
        slow_window = main.attachments.of

        def slowly(parsed):
            time.sleep(0.4)
            return slow_window(parsed)

        main.attachments.of = slowly
        try:
            with ThreadPoolExecutor(max_workers=2) as pool:
                replies = list(
                    pool.map(lambda _: main._store_report(report("race"), "same-key"), range(2))
                )
        finally:
            main.attachments.of = slow_window

        self.assertEqual(1, stored_count())
        statuses = sorted(reply.status_code for reply in replies)
        self.assertIn(statuses, ([202, 202], [202, 503]))

    def test_a_key_left_reserved_by_a_dead_upload_is_taken_over_after_a_minute(self):
        stale = (datetime.now(timezone.utc) - timedelta(seconds=main.IN_FLIGHT_SECONDS + 5)).isoformat()
        with sqlite3.connect(main.DB_PATH) as connection:
            connection.execute("INSERT INTO post_keys VALUES ('report','orphan','~20200101T000000-00000000',?)", (stale,))

        posted = self.client.post("/ingest", content=report("after the crash"), headers={KEY: "orphan"})

        self.assertEqual(202, posted.status_code)
        self.assertNotIn("duplicate", posted.json())
        self.assertEqual(1, stored_count())

    def test_a_key_reserved_a_moment_ago_by_a_live_upload_is_answered_busy_not_stored_twice(self):
        now = datetime.now(timezone.utc).isoformat()
        with sqlite3.connect(main.DB_PATH) as connection:
            connection.execute("INSERT INTO post_keys VALUES ('report','busy','~20200101T000000-00000000',?)", (now,))

        posted = self.client.post("/ingest", content=report("too soon"), headers={KEY: "busy"})

        self.assertEqual(503, posted.status_code)
        self.assertEqual(0, stored_count())

    def test_a_repeat_with_the_same_key_gets_the_first_id_and_is_not_stored_again(self):
        body = report("twice")

        first = self.client.post("/ingest/gz", content=gzip.compress(body), headers={KEY: "1764-abc.json"})
        again = self.client.post("/ingest/gz", content=gzip.compress(body), headers={KEY: "1764-abc.json"})

        self.assertEqual(202, again.status_code)
        self.assertEqual(first.json()["id"], again.json()["id"])
        self.assertTrue(again.json()["duplicate"])
        self.assertEqual(1, stored_count())
        self.assertEqual(1, len(list(Path(main.REPORTS_DIR).rglob("*.json"))))

    def test_the_key_is_honoured_across_the_gz_and_plain_paths(self):
        first = self.client.post("/ingest/gz", content=gzip.compress(report()), headers={KEY: "k-1"})
        again = self.client.post("/ingest", content=report(), headers={KEY: "k-1"})

        self.assertEqual(first.json()["id"], again.json()["id"])
        self.assertEqual(1, stored_count())

    def test_different_keys_and_no_key_are_all_stored(self):
        self.client.post("/ingest", content=report("a"), headers={KEY: "k-a"})
        self.client.post("/ingest", content=report("b"), headers={KEY: "k-b"})
        self.client.post("/ingest", content=report("c"))
        self.client.post("/ingest", content=report("c"))

        self.assertEqual(4, stored_count())

    def test_a_key_that_is_not_plain_is_ignored_rather_than_trusted(self):
        for key in ("../../etc", "has space", "x" * 129, ""):
            self.client.post("/ingest", content=report(), headers={KEY: key})
            self.client.post("/ingest", content=report(), headers={KEY: key})

        self.assertEqual(8, stored_count())

    def test_a_key_is_forgotten_after_thirty_days_so_the_table_cannot_grow_for_ever(self):
        old = (datetime.now(timezone.utc) - timedelta(days=main.POST_KEY_KEEP_DAYS + 1)).isoformat()
        with sqlite3.connect(main.DB_PATH) as connection:
            connection.execute("INSERT INTO post_keys VALUES ('report','ancient','20200101T000000-00000000',?)", (old,))

        self.client.post("/ingest", content=report(), headers={KEY: "fresh"})

        with sqlite3.connect(main.DB_PATH) as connection:
            keys = {row[0] for row in connection.execute("SELECT key FROM post_keys")}
        self.assertEqual({"fresh"}, keys)

    def test_a_repeat_of_an_unlinked_state_with_the_same_key_is_kept_once(self):
        first = self.client.post("/ingest/state", content=state_dump(), headers={KEY: "9-abc.json.state"})
        again = self.client.post("/ingest/state", content=state_dump(), headers={KEY: "9-abc.json.state"})

        self.assertEqual(202, first.status_code)
        self.assertEqual(200, again.status_code)
        self.assertEqual(first.json()["state"], again.json()["state"])
        self.assertEqual(1, len(self.client.get("/api/states").json()))

    def test_a_state_with_no_key_still_works_as_before(self):
        self.assertEqual(202, self.client.post("/ingest/state", content=state_dump()).status_code)
        self.assertEqual(202, self.client.post("/ingest/state", content=state_dump()).status_code)
        self.assertEqual(2, len(self.client.get("/api/states").json()))

    def test_a_linked_state_sent_twice_is_kept_once_with_or_without_a_key(self):
        stored = self.client.post("/ingest", content=report("linked")).json()["id"]
        first = self.client.post("/ingest/state", content=state_dump(), headers={"X-Totum-Report-Id": stored, KEY: "s1"})
        again = self.client.post("/ingest/state", content=state_dump(), headers={"X-Totum-Report-Id": stored, KEY: "s1"})

        self.assertEqual(202, first.status_code)
        self.assertEqual(200, again.status_code)
        self.assertTrue(again.json()["duplicate"])

    def test_a_linked_state_says_how_old_it_was_and_the_report_page_shows_it(self):
        stored = self.client.post("/ingest", content=report("aged")).json()["id"]
        words = "state captured 2 h 14 min before it was sent"

        sent = self.client.post(
            "/ingest/state", content=state_dump(), headers={"X-Totum-Report-Id": stored, "X-Totum-State-Age": words}
        )

        self.assertEqual(202, sent.status_code)
        with sqlite3.connect(main.DB_PATH) as connection:
            held = connection.execute("SELECT state_age FROM reports WHERE id = ?", (stored,)).fetchone()[0]
        self.assertEqual(words, held)
        self.assertIn(words, self.client.get(f"/report/{stored}").text)

    def test_a_linked_state_with_no_age_leaves_the_report_without_one(self):
        stored = self.client.post("/ingest", content=report("unaged")).json()["id"]

        self.client.post("/ingest/state", content=state_dump(), headers={"X-Totum-Report-Id": stored})

        with sqlite3.connect(main.DB_PATH) as connection:
            held = connection.execute("SELECT state_age FROM reports WHERE id = ?", (stored,)).fetchone()[0]
        self.assertIsNone(held)


if __name__ == "__main__":
    unittest.main()
