#!/usr/bin/env python3
"""A REAL page that is closed, fetched again or only put behind something (ADR 336), in a headless Chromium against
phone-screen-standin.py. The phone pauses the item when a page says goodbye and is not back in time, so this checks that
a closed page says it, that a page that is still there does not, and how long a page takes to be back.

  page-goodbye-check.py <base url> <milliseconds the phone waits for a page to be back>

Prints one line per check and exits 1 if any fails.
"""
import json
import sys
import time
from urllib.parse import urlparse
from urllib.request import urlopen

from playwright.sync_api import sync_playwright

base, waits_ms = sys.argv[1], int(sys.argv[2])
origin = "{0.scheme}://{0.netloc}".format(urlparse(base))
failures = []

# The laptop on another network, the phone behind the home server on a poor link: far worse than either usually is.
SLOW_RELAY = {"offline": False, "latency": 400, "downloadThroughput": 60_000, "uploadThroughput": 30_000}
STILL_THERE = """(() => {
  for (const [name, value] of [['visibilityState', 'hidden'], ['hidden', true]]) {
    Object.defineProperty(document, name, { get: () => value, configurable: true });
  }
  document.dispatchEvent(new Event('visibilitychange'));
  window.dispatchEvent(new Event('blur'));
  document.dispatchEvent(new Event('freeze'));
})()"""


def check(name, ok, detail=""):
    print(("ok   " if ok else "FAIL ") + name + (f" ({detail})" if detail else ""), flush=True)
    if not ok:
        failures.append(name)


def visits():
    return json.loads(urlopen(origin + "/standin/visits", timeout=10).read())


def visits_after(count, wanted, seconds=30):
    """What was said after the first [count] visits, once there are [wanted] of them or the time is up."""
    until = time.time() + seconds
    while time.time() < until and len(visits()) < count + wanted:
        time.sleep(0.1)
    return visits()[count:]


def fetched_again(page, how):
    before = len(visits())
    page.reload()
    said = visits_after(before, 2)
    away = said[1]["at"] - said[0]["at"] if len(said) > 1 else None
    check(f"a page that is fetched again {how} says goodbye, and is back before the phone gives it up",
          [visit["call"] for visit in said] == ["bye", "hello"] and away < waits_ms, f"{away} ms of {waits_ms}, {said}")


with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)
    page = browser.new_context().new_page()
    page.goto(base + "/screen#key=standin")
    page.wait_for_function("document.getElementById('who').textContent.includes('Connected')", timeout=20000)

    before = len(visits())
    page.evaluate(STILL_THERE)
    said = visits_after(before, 1, seconds=3)
    check("a page behind another tab or on a locked screen says no goodbye", said == [], str(said))

    fetched_again(page, "on the same network")
    network = page.context.new_cdp_session(page)
    network.send("Network.enable")
    network.send("Network.emulateNetworkConditions", SLOW_RELAY)
    fetched_again(page, "over a slow link")
    network.send("Network.setCacheDisabled", {"cacheDisabled": True})
    before = len(visits())
    page.reload()
    said = visits_after(before, 2, seconds=60)
    away = said[1]["at"] - said[0]["at"] if len(said) > 1 else None
    print(f"note over that link with nothing kept, the player included, it is away for {away} ms", flush=True)
    network.detach()

    before = len(visits())
    page.close(run_before_unload=True)
    said = visits_after(before, 1, seconds=10)
    check("a page that is closed says goodbye", [visit["call"] for visit in said] == ["bye"], str(said))
    browser.close()

print(f"{len(failures)} failed" + "".join(f"\n  FAIL {name}" for name in failures), flush=True)
sys.exit(1 if failures else 0)
