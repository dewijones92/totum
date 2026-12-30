#!/usr/bin/env python3
"""Drives the REAL bundled screen.html in a headless Chromium against phone-screen-standin.py in "queue" mode
(ADR 254): the queue panel, the play controls, the seek bar while the phone plays, and a row tap. Prints one line per
check, then how many there were, and exits 1 if any fails.

  queue-screen-check.py <base url> <plain base url> <shots dir> <phone or tablet>

<base url> is a stand-in in queue mode (with or without a relay session prefix); <plain base url> is one that offers no
queue (as the Pi's page does), where the panel and the controls must stay hidden. The last word is what the page must
call the device that serves it, everywhere it names it.
"""
import json
import sys
import time
from urllib.parse import parse_qs, urlparse
from urllib.request import urlopen

from playwright.sync_api import TimeoutError as PlaywrightTimeout
from playwright.sync_api import sync_playwright

base, plain, shots, device = sys.argv[1:5]
other_device = {"phone": "tablet", "tablet": "phone"}[device]
failures = []
made = []


def check(name, ok, detail=""):
    made.append(name)
    print(("ok   " if ok else "FAIL ") + name + (f" ({detail})" if detail else ""), flush=True)
    if not ok:
        failures.append(name)


WINDOW = 300
FIRST_ROW = "parseInt(document.querySelector('#rows li .title').textContent.replace(/^▶️ /, ''), 10)"
APP_BLUR_RADIUS_DP = 28
APP_THUMBNAIL_WIDTH_DP = 128
SHIELDED_PICTURE = """(() => {
  const img = document.querySelector('#rows img.blur');
  if (!img) return { filter: 'no blurred picture', width: 0, sigma: 0, title: '' };
  const filter = getComputedStyle(img).filter, width = img.parentElement.getBoundingClientRect().width;
  const sigma = parseFloat((filter.match(/blur\\(([\\d.]+)px\\)/) || [])[1] || '0');
  return { filter, width, sigma, title: img.closest('li').querySelector('.title').textContent };
})()"""
TOP_ROW = """(() => {
  const rows = document.getElementById('rows'), top = rows.getBoundingClientRect().top;
  const li = [...rows.children].find((row) => row.getBoundingClientRect().bottom > top);
  return { item: li.dataset.key, offset: li.getBoundingClientRect().top - top };
})()"""

WAITING_PANEL = """(() => {
  const wait = document.getElementById('wait'), link = document.getElementById('switch');
  const said = document.getElementById('status').getBoundingClientRect();
  wait.scrollTop = 0;
  const heading = wait.querySelector('h1').getBoundingClientRect(), text = wait.firstElementChild.getBoundingClientRect();
  const below = parseFloat(getComputedStyle(document.getElementById('stage')).bottom) || 0;
  const offCentre = Math.round((text.top + text.bottom - (innerHeight - below)) / 2);
  link.scrollIntoView();
  const r = link.getBoundingClientRect();
  const hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
  const reached = link.contains(hit), scrolled = Math.round(wait.scrollTop);
  wait.scrollTop = 0;
  return { reached, hit: hit && (hit.id || hit.tagName), scrolled, offCentre, said: Math.round(said.height),
           headingClear: heading.top >= 0 && (said.bottom <= heading.top || said.top >= heading.bottom) };
})()"""

QUEUE_BUTTON = """(() => {
  const button = document.getElementById('qshow'), r = button.getBoundingClientRect();
  const hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
  return { opacity: getComputedStyle(button).opacity, bar: getComputedStyle(document.getElementById('bar')).opacity,
           clickable: button.contains(hit), here: document.getElementById('stage').classList.contains('on') };
})()"""


def queue_button_becomes(page, opacity, clickable, here):
    wanted = {"opacity": opacity, "bar": opacity, "clickable": clickable, "here": here}
    waited(page, f"(() => {{ const now = {QUEUE_BUTTON}, wanted = {json.dumps(wanted)};"
                 " return Object.keys(wanted).every((k) => now[k] === wanted[k]); })()", timeout=6000)
    now = page.evaluate(QUEUE_BUTTON)
    return now == wanted, str(now)


def hook(name, at=base):
    root = urlparse(at)
    return urlopen(f"{root.scheme}://{root.netloc}/standin/{name}", timeout=5).read()


def standin_counts():
    return json.loads(hook("starts"))


def errors_told(page, since, wanted, seconds=20):
    deadline = time.time() + seconds
    told = []
    while time.time() < deadline and not any(error.startswith(wanted) for error in told):
        page.wait_for_timeout(250)
        told = json.loads(hook("errors", plain))[since:]
    return told


def asked_of(calls, path):
    return len([c for c in calls if urlparse(c).path.endswith(path)])


def wait_for_call(page, calls, path, before, seconds=8):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if asked_of(calls, path) > before:
            return True
        page.wait_for_timeout(100)
    return False


def row_count(page):
    return page.eval_on_selector_all("#rows li", "els => els.length")


def waited(page, condition, timeout=8000):
    try:
        page.wait_for_function(condition, timeout=timeout)
        return True
    except PlaywrightTimeout:
        return False


def current_in_view(page):
    return page.evaluate(
        "(() => { const b = document.getElementById('rows').getBoundingClientRect(),"
        " r = document.querySelector('#rows li.current')"
        ".getBoundingClientRect(); return r.top >= b.top && r.bottom <= b.bottom; })()")


def last_do(calls):
    asked = [parse_qs(urlparse(c).query) for c in calls if urlparse(c).path.endswith("/screen/do")]
    return {k: v[0] for k, v in asked[-1].items()} if asked else {}


with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)
    page = browser.new_page(viewport={"width": 1366, "height": 768})
    calls = []
    page.on("request", lambda r: calls.append(r.url))
    page.on("pageerror", lambda e: check("the page runs without a script error", False, str(e)))
    page.goto(base + "/screen#key=standin")
    page.wait_for_function("document.querySelectorAll('#rows li').length > 0", timeout=20000)

    check("the queue panel shows beside the page", page.evaluate("document.body.classList.contains('queue')"))
    title = page.text_content("#qtitle")
    check("its header counts the whole queue", "6,869" in title, title)
    rows = page.eval_on_selector_all("#rows li", "els => els.length")
    check("it shows one page of rows, not the whole queue", rows == 40, f"{rows} rows")
    current = page.text_content("#rows li.current .title")
    check("the row that plays is marked", current.startswith("▶️ 4001. Row 4001"), current)
    check("the row that plays is scrolled into view", current_in_view(page))
    check("earlier rows can be loaded", page.is_visible("#earlier"))
    page.wait_for_timeout(1200)
    check("the play controls show", page.is_visible("#keys"))
    check("the seek bar shows what the phone plays", page.is_visible("#bar") and page.text_content("#clock") != "0:00 / 0:00",
          page.text_content("#clock"))
    page.screenshot(path=f"{shots}/queue-pc.png")
    says = page.text_content("#now") + " / " + page.text_content("#hint")
    check(f"the page says what the {device} plays and where the menu is, and calls it a {device}",
          f"On your {device}: " in says and f"menu on the {device}." in says and other_device not in says, says)
    shielded = page.evaluate(SHIELDED_PICTURE)
    app_sigma = APP_BLUR_RADIUS_DP / 3 ** 0.5 + 0.5
    wanted = app_sigma / APP_THUMBNAIL_WIDTH_DP * shielded["width"]
    check(f"a shielded picture is blurred as strongly as the app's (σ {wanted:.1f}px at {shielded['width']:.0f}px wide)",
          shielded["width"] > 0 and abs(shielded["sigma"] - wanted) < 0.5,
          f"{shielded['filter']} on “{shielded['title']}”")

    page.click("#later")
    page.wait_for_function("document.querySelectorAll('#rows li').length === 80", timeout=5000)
    check("later rows are added below", True)
    page.click("#earlier")
    page.wait_for_function("document.querySelectorAll('#rows li').length === 120", timeout=5000)
    first = page.text_content("#rows li:first-child .title")
    check("earlier rows are added above", first.startswith("3956."), first)

    page.click("#keys button[data-action=next]")
    page.wait_for_timeout(300)
    check("⏭️ asks the phone for the next item", last_do(calls).get("action") == "next", str(last_do(calls)))
    page.wait_for_function("document.querySelector('#rows li.current .title').textContent.startsWith('▶️ 4002.')",
                           timeout=5000)
    check("the panel follows the phone to the next row", True)
    for action in ("previous", "back", "playpause", "forward"):
        page.click(f"#keys button[data-action={action}]")
        page.wait_for_timeout(200)
        check(f"the {action} key asks the phone", last_do(calls).get("action") == action, str(last_do(calls)))

    page.evaluate("(() => { const s = document.getElementById('seek'); s.value = 120000;"
                  " s.dispatchEvent(new Event('change')); })()")
    page.wait_for_timeout(300)
    asked = last_do(calls)
    check("the seek bar asks the phone to seek what it plays",
          asked.get("action") == "seek" and asked.get("pos") == "120000" and asked.get("here") == "0", str(asked))

    page.click("#rows li:has-text('4011. Row 4011')")
    page.wait_for_timeout(300)
    asked = last_do(calls)
    check("a row tap names its position and item", asked.get("action") == "row" and asked.get("row") == "4010"
          and asked.get("item") == "item4010", str(asked))
    page.wait_for_function("document.querySelector('#rows li.current .title').textContent.startsWith('▶️ 4011.')",
                           timeout=5000)
    check("the tapped row becomes the one that plays", True)

    page.click("#rows li:has-text('4006. Row 4006')")
    page.wait_for_timeout(600)
    status = page.text_content("#status")
    check("a row that left the queue says so", "no longer in the queue" in status, status)

    for _ in range(4):
        before = row_count(page)
        page.click("#later")
        waited(page, f"document.querySelectorAll('#rows li').length > {before}")
        if row_count(page) > 150:
            break
    loaded = row_count(page)
    check("⬇️ Later loads past 100 rows", loaded > 100, f"{loaded} rows")
    page.evaluate("document.getElementById('rows').scrollTop = document.getElementById('rows').scrollHeight")
    page.wait_for_timeout(200)
    scrolled = page.evaluate("document.getElementById('rows').scrollTop")
    reads = asked_of(calls, "/screen/queue")
    hook("bump")
    check("a queue change elsewhere makes the page read its rows again",
          wait_for_call(page, calls, "/screen/queue", reads), f"{reads} reads before")
    page.wait_for_timeout(800)
    kept = row_count(page)
    check(f"a queue change elsewhere keeps all {loaded} rows loaded with ⬇️ Later", kept == loaded, f"{kept} rows")
    stayed = page.evaluate("document.getElementById('rows').scrollTop")
    check("and keeps the list where the person scrolled it", abs(stayed - scrolled) < 2, f"{scrolled} -> {stayed}")

    hellos = asked_of(calls, "/screen/hello")
    hook("blip")
    check("a failed poll makes the page say hello again", wait_for_call(page, calls, "/screen/hello", hellos),
          f"{hellos} hellos before")
    page.wait_for_timeout(1500)
    after_hello = page.evaluate("document.getElementById('rows').scrollTop")
    rows_after = row_count(page)
    check("a hello again after a blip leaves the list where it was",
          abs(after_hello - scrolled) < 2 and rows_after == loaded, f"{scrolled} -> {after_hello}, {rows_after} rows")
    page.click("#qnow")
    page.wait_for_timeout(800)
    check("🎯 Now still brings the row that plays into view", current_in_view(page))

    first_before = page.evaluate(FIRST_ROW)
    for _ in range(9):
        reads = asked_of(calls, "/screen/queue")
        page.click("#later")
        wait_for_call(page, calls, "/screen/queue", reads, seconds=3)
        page.wait_for_timeout(250)
    held = row_count(page)
    first_after = page.evaluate(FIRST_ROW)
    check(f"⬇️ Later many times holds at most {WINDOW} rows, letting go of the earliest",
          held <= WINDOW and first_after > first_before,
          f"{held} rows, first #{first_before} -> #{first_after}")
    check("and ⬆️ Earlier offers the rows let go", page.is_visible("#earlier"))
    page.evaluate("document.getElementById('rows').scrollTop = document.getElementById('rows').scrollHeight / 2")
    page.wait_for_timeout(200)
    middle = page.evaluate("document.getElementById('rows').scrollTop")
    reads = asked_of(calls, "/screen/queue")
    hook("bump")
    wait_for_call(page, calls, "/screen/queue", reads)
    page.wait_for_timeout(1500)
    cost = asked_of(calls, "/screen/queue") - reads
    check(f"a queue change with {held} rows held costs at most {-(-WINDOW // 100)} reads", 0 < cost <= -(-WINDOW // 100),
          f"{cost} reads")
    stayed = page.evaluate("document.getElementById('rows').scrollTop")
    check("and keeps the list where it was, though the row that plays is not among the rows held",
          abs(stayed - middle) < 2 and row_count(page) == held and not page.query_selector("#rows li.current"),
          f"{middle} -> {stayed}, {row_count(page)} rows")
    top_before = page.evaluate(TOP_ROW)
    hook("drop")
    waited(page, "document.getElementById('qtitle').textContent.includes('6,868')")
    top_after = page.evaluate(TOP_ROW)
    check("an item leaving the queue above keeps the same item at the top of the list",
          "6,868" in page.text_content("#qtitle") and top_after["item"] == top_before["item"]
          and abs(top_after["offset"] - top_before["offset"]) < 2, f"{top_before} -> {top_after}")
    tapped = first_after + 150
    page.click(f"#rows li[data-pos='{tapped}']")
    page.wait_for_timeout(300)
    asked = last_do(calls)
    check("a row tap in the bounded window names its position and item",
          asked.get("action") == "row" and asked.get("row") == str(tapped) and asked.get("item") == f"item{tapped + 1}",
          str(asked))
    check("and that row becomes the one that plays",
          waited(page, f"(document.querySelector('#rows li.current') || {{dataset: {{}}}}).dataset.pos === '{tapped}'"))
    page.click("#earlier")
    waited(page, f"{FIRST_ROW} < {first_after}", timeout=5000)
    earliest = page.evaluate(FIRST_ROW)
    check("⬆️ Earlier brings back earlier rows and the window stays bounded",
          earliest < first_after and row_count(page) <= WINDOW, f"first #{earliest}, {row_count(page)} rows")
    page.click("#qnow")
    page.wait_for_timeout(800)
    page.evaluate("(() => { const later = document.getElementById('later'); later.click(); later.click(); })()")
    waited(page, "document.querySelectorAll('#rows li').length === 120", timeout=5000)
    check("a second ⬇️ Later while the first is being read is not lost", row_count(page) == 120,
          f"{row_count(page)} rows")
    page.evaluate("document.getElementById('rows').scrollTop = document.getElementById('rows').scrollHeight")
    page.evaluate("(() => { document.getElementById('later').click(); document.getElementById('qnow').click(); })()")
    waited(page, "document.querySelectorAll('#rows li').length === 40", timeout=5000)
    check("nor is 🎯 Now", row_count(page) == 40 and current_in_view(page), f"{row_count(page)} rows")

    hook("idle")
    page.wait_for_timeout(2000)
    check("with nothing playing on the phone the play controls still show",
          page.is_visible("#keys") and page.is_visible("#bar"), page.text_content("#clock"))
    page.screenshot(path=f"{shots}/queue-idle.png")
    hook("empty")
    page.click("#keys button[data-action=playpause]")
    page.wait_for_timeout(500)
    refused, clock = page.text_content("#status"), page.text_content("#clock")
    check("a start the phone refuses says why, and the bar stops saying it starts",
          "is empty" in refused and "Nothing loaded" in clock, f"{refused} / {clock}")
    idle = page.text_content("#now")
    check(f"with nothing loaded it names the {device} too",
          f"Nothing playing on the {device}." in idle and f"queue on the {device} is" in refused, f"{idle} / {refused}")
    page.click("#keys button[data-action=playpause]")
    page.wait_for_timeout(300)
    check("▶️ asks the phone to play", last_do(calls).get("action") == "playpause", str(last_do(calls)))
    check("while it starts, the bar says so", "Starting" in (page.text_content("#clock") or ""),
          page.text_content("#clock"))
    page.click("#keys button[data-action=playpause]")
    page.wait_for_timeout(300)
    check("which starts the queue's current item, and the bar follows it",
          waited(page, "/\\d+:\\d\\d \\/ 12:34/.test(document.getElementById('clock').textContent)"),
          page.text_content("#clock"))
    counts = standin_counts()
    check("a second ▶️ while it starts reaches the phone, which starts nothing more",
          counts.get("starts") == 1 and counts.get("repeats_ignored") == 1, str(counts))

    page.click("#qhide")
    check("the panel can be hidden", not page.evaluate("document.body.classList.contains('queue')")
          and page.is_visible("#qshow"))
    hook("play-here")
    waited(page, "document.getElementById('stage').classList.contains('on')")
    page.mouse.move(600, 300)
    ok, button = queue_button_becomes(page, "1", clickable=True, here=True)
    check("while a video plays here, moving the mouse shows the 📜 Queue button with the bar", ok, button)
    ok, button = queue_button_becomes(page, "0", clickable=False, here=True)
    check("and it fades with the bar, leaving nothing over the picture", ok, button)
    page.keyboard.press("Tab")
    ok, button = queue_button_becomes(page, "1", clickable=True, here=True)
    check("a key press brings both back", ok, button)
    page.screenshot(path=f"{shots}/queue-playing-here.png")
    page.click("#leave")
    waited(page, "!document.getElementById('stage').classList.contains('on')"
                 " && !document.getElementById('bar').classList.contains('shown')")
    ok, button = queue_button_becomes(page, "1", clickable=True, here=False)
    check("with no video here the button stays, however long the mouse is still", ok, button)
    check("⏏️ Disconnect ends the video here, goes away with it, and ▶️ Watch here is back",
          not page.is_visible("#leave") and page.is_visible("#watch"))
    page.click("#qshow")
    check("and shown again", page.evaluate("document.body.classList.contains('queue')"))

    roomy = page.evaluate(WAITING_PANEL)
    check("with room to spare the waiting panel sits in the middle and does not scroll",
          abs(roomy["offCentre"]) <= 1 and roomy["scrolled"] == 0 and roomy["reached"], str(roomy))
    page.set_viewport_size({"width": 1366, "height": 360})
    page.wait_for_timeout(300)
    short = page.evaluate(WAITING_PANEL)
    check("in a short window 🔀 Switch phone can be scrolled to, and nothing covers it or the heading",
          short["reached"] and short["headingClear"] and short["scrolled"] > 0 and short["said"] > 0, str(short))

    page.set_viewport_size({"width": 390, "height": 844})
    page.click("#qnow")
    page.wait_for_timeout(800)
    wide = page.evaluate("document.scrollingElement.scrollWidth")
    check("at phone width nothing scrolls sideways", wide <= 390, f"scrollWidth {wide}")
    panel = page.evaluate("document.getElementById('side').getBoundingClientRect().top")
    check("at phone width the queue sits below, with the row that plays in view", panel > 400 and current_in_view(page),
          f"the panel starts {panel:.0f}px down")
    page.screenshot(path=f"{shots}/queue-narrow.png")
    narrow = page.evaluate(WAITING_PANEL)
    check("at phone width 🔀 Switch phone can be scrolled to, and nothing covers it or the heading",
          narrow["reached"] and narrow["headingClear"] and narrow["said"] > 0, str(narrow))
    api_calls = [c for c in calls if "/screen/" in urlparse(c).path]
    unkeyed = [urlparse(c).path for c in api_calls if parse_qs(urlparse(c).query).get("key") != ["standin"]]
    check("every call to the phone carries the key", api_calls and not unkeyed,
          f"{len(api_calls)} calls, unkeyed: {sorted(set(unkeyed))}")

    told_before = len(json.loads(hook("errors", plain)))
    other = browser.new_page(viewport={"width": 1366, "height": 768})
    other.add_init_script("HTMLMediaElement.prototype.play = () => "
                          "Promise.reject(new DOMException('not touched yet', 'NotAllowedError'))")
    other.goto(plain + "/screen#key=standin")
    other.wait_for_function("document.getElementById('who').textContent.includes('Connected')", timeout=20000)
    other.wait_for_timeout(1200)
    check("a host offering no queue shows no panel", not other.evaluate("document.body.classList.contains('queue')")
          and not other.is_visible("#qshow"))
    check("a host offering no controls shows no keys", not other.is_visible("#keys"))
    told = errors_told(other, told_before, "cannot-play:")
    check("an item the page cannot fetch is told as not playable, once",
          len([error for error in told if error.startswith("cannot-play:FETCH:")]) == 1, str(told))
    told_before += len(told)
    hook("press-play", plain)
    told = errors_told(other, told_before, "play needs a click")
    check("a page that waits for a tap says so, and not that it cannot play",
          any(error.startswith("play needs a click") for error in told)
          and not any(error.startswith("cannot-play:") for error in told), str(told))
    check("and asks for the tap", other.evaluate("document.getElementById('tap').classList.contains('on')"))
    browser.close()

print(f"{len(made)} checks, {len(failures)} failed" + "".join(f"\n  FAIL {name}" for name in failures), flush=True)
sys.exit(1 if failures else 0)
