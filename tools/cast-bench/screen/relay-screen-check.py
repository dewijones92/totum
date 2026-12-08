#!/usr/bin/env python3
"""Opens the PC screen page the way a PC browser does when the phone is on the home tunnel (ADR 221): through the
home server's tokenless relay route, in a headless Chromium. Prints one line per check and exits 1 if any fails.

  relay-screen-check.py <nginx base url> <16 hex session> <seconds>

Checks: the old address (/cast/screen) is refused by the guard; the session address serves the page; the page says
hello and keeps polling through the relay, so its calls carry their query string and land under the session path.
"""
import sys
import time
import urllib.error
import urllib.request

from playwright.sync_api import sync_playwright

base, session, seconds = sys.argv[1], sys.argv[2], int(sys.argv[3])
failures = []


def check(name, ok, detail=""):
    print(("ok   " if ok else "FAIL ") + name + (f" ({detail})" if detail else ""), flush=True)
    if not ok:
        failures.append(name)


def status_of(url):
    try:
        return urllib.request.urlopen(url, timeout=10).status
    except urllib.error.HTTPError as error:
        return error.code


check("the address a phone announced before ADR 221 is refused by the guard", status_of(base + "/cast/screen") == 401,
      f"status {status_of(base + '/cast/screen')}")
check("a session path that is not the phone's is answered by the phone, not the guard",
      status_of(f"{base}/cast/c/abcdefabcdefabcd/screen") == 404,
      f"status {status_of(f'{base}/cast/c/abcdefabcdefabcd/screen')}")

calls = []
with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)
    page = browser.new_page()
    page.on("request", lambda r: calls.append(r.url.split("?")[0].replace(base, "")))
    page.on("requestfailed", lambda r: print("request failed:", r.url.split("?")[0], r.failure, flush=True))
    page.goto(f"{base}/cast/c/{session}/screen#key=standin")
    try:
        page.wait_for_function("document.getElementById('who').textContent.includes('Connected')", timeout=20000)
        check("the page says hello through the relay and is told it is connected", True, page.text_content("#who"))
    except Exception as error:
        check("the page says hello through the relay and is told it is connected", False,
              f"{error}; who={page.text_content('#who')!r}")
    time.sleep(seconds)
    browser.close()

prefix = f"/cast/c/{session}/screen/"
for call in ("hello", "poll", "state"):
    check(f"the page called {call} under the session path", any(c == prefix + call for c in calls))
check("the page never called the origin's root /screen/ paths", not any(c.startswith("/screen/") for c in calls),
      str(sorted({c for c in calls if c.startswith("/screen/")})))
sys.exit(1 if failures else 0)
