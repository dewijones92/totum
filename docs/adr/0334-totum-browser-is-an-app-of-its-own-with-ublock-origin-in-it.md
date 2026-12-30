---
title: Totum Browser is an app of its own, with uBlock Origin in it
kind: adr
status: accepted
updated: 2026-12-30
---

# 334. Totum Browser is an app of its own, with uBlock Origin in it

- Status: Accepted
- Date: 2026-12-29 (Dewi asked for a browser with the real uBlock Origin, on the tablet and on the TV; how it works is Claude's choice)

## Context

The wish is a web browser on the TV that is steered from the tablet, and a browser on the tablet itself. It must have the real uBlock Origin,
and what somebody hides on a page must stay hidden. Android's own WebView runs no extensions, and on Android 8 and 9 it no longer gets
updates. Firefox's engine, GeckoView, runs uBlock Origin. An experiment on GitHub's emulators (Android 8 and Android TV 16) showed that uBlock blocks,
hides, brings back and survives its own update inside an app of ours, and that the app can start uBlock's picker by itself.

## Decision

**One app, `:browser`, for tablet and TV, beside Totum and signed with the same key.** It comes in three parts: the browser on the tablet
(this is what is built), what somebody hid, with a list, undo and a backup, and the browser on the TV.

- **An app of its own because of the size.** The engine is about 100 MB for one kind of chip. Inside Totum it would make every one of Totum's
  releases three times as big. Android also keeps the data of two apps apart, so no page can reach what Totum keeps.
- **In Totum it is one of the parts** ([ADR 342](0342-one-list-of-totums-parts-each-one-like-its-own-app.md)), and a card, not a round icon, because it
  shows the size, the progress and what went wrong. Its icon and its link open it, or show that card. Only a tap on the card fetches it.
- **In the build only with `-Ptotum.browser`.** Totum's build and Totum's releases never wait for the engine's server. The price is that **Totum's
  own gate does not look at `browser/`**. The browser's workflow does, with the same detekt, copy, lint and coverage rules: on every pull request
  that touches something `:browser` is built from (preflight compares that list with the modules it depends on), and every night.
- **uBlock Origin is built in, from its own releases, with its hash checked**, and one file is added to it, the bridge, through which Totum Browser
  talks to it. The blocking code stays as it is. The filter lists still renew themselves. "About" says "uBlock Origin, with one file added
  by Totum".
- **No page before uBlock.** At a start the first page waits until uBlock says it is ready. When it does not start, the browser says so and the
  person chooses: try again, or go on without it, and then a sign stays above the page. Only a page that fills the screen has no sign: it would lie
  over a film. It is back when the full screen ends.
- **The same when uBlock stops later.** There is one gate for every way in. An address that is asked for (typed, from another app, a tab from
  last time, "Try again") waits there and opens when uBlock runs again. A step of the page that is shown (a link, 🔄, back, forward, a new
  window) opens nothing, and a sentence says so. The browser does not repeat such a step by itself, because it cannot tell a link from a form
  and would send the form empty. 🔄 asks for the page that was stopped. Two things the gate does not see, because the engine does not ask
  us about them: what a page that is open already fetches, and a step back in its own history that a page's script takes.
- **Compiled against Android 37.2, all modules**, because GeckoView asks for it.

### The walls

- **The home network.** A page that leads there by itself, by a link, a redirect or a script, is stopped, and the engine's own block of a page's
  requests to the local network is on. The engine lets a whole page through by default when a name turns into a home address later; that is switched
  off, and no page opens before it is. When that cannot be switched off, no page opens at all. The person may still type a home address. On Android 17 the system itself stops the browser there,
  because it does not ask for that permission.
- **A new tab first stands on a blank page that counts as the internet.** The engine compares each address it connects to with the page that the
  tab shows. It stops a step from the internet into the home after it knows the address and before it sends anything. A new tab shows nothing
  yet, so there it stopped nothing: a name handed over by another app that stands for a home address opened. Now every page that the person did not type
  is loaded from a blank page of the browser itself (`Doorstep`), on a port of this device that the engine is told to count as public. When the page opens, it
  takes the blank page's place in the tab's history. When it does not, the blank page stays there, so each has a number in its address and the tab
  remembers in memory which page it stood for. Going back or forward to it loads that page again in the same place, once, as from outside, never as typed.
  "Try again" uses the same place too, so ⬅️ always leads on.
  ➡️ can pass over such a place. In the test the engine did that by itself: with the failed page between two others, ➡️ from the first one opened the last
  one. With nothing behind the failed page, ➡️ went to it and tried it again.
  No page gets there: a link, a redirect, a frame or a window to the blank page is refused, also from a page inside the home, and a number that this tab did not
  give out shows the start page. No site hears the number. Without the blank page no page opens at all, and "Try again" tries it again too. The port counts as public for every page,
  not only for a new tab. It gives the same blank page to whatever is asked and repeats nothing of it, so a page or an app that finds it learns
  that this browser runs and no more. **It costs time**: the first page of a tab from a link, another app or last time opens later; a typed address does not.
  On emulators without a graphics chip the middle of seven tries was 2.1 s instead of 0.9 s (Android 8), 5.2 instead of 2.1 (Android 14) and 6.2 instead of 1.7 (Android 16)
  with uBlock, and 1.3 instead of 0.7, 2.8 instead of 1.5 and 2.5 instead of 1.2 without. No real tablet was measured. The log says after how many ms each blank page was
  passed; if that is more than about 300 on a tablet, an empty tab that stands ready on the blank page is the next step.
- **A tab that stays white asks once more.** Now and then the engine loses the page of a new tab: it begins to load, the engine says `about:blank`, and nothing more
  comes. When three tabs of one site were opened one after the other, 60 times on each of GitHub's emulators, that was 2 of 180 tabs on Android 14 and none of 180 on 8 and
  on 16. In 720 other new tabs it was none. The log shows no call of ours in between, so the engine does it; why is not known ([todo](../todos/the-engine-loses-the-page-of-a-new-tab.md)).
  So a tab that was sent on from the blank page, began to load and is empty asks for the page once more, the same way as the first time, as from outside and in the
  same place of its history. Never twice, and not when something was refused, failed or was asked for instead. The log counts it. Both lost pages came that way.
  - It looks 1.5 seconds after the load ended, or 5 seconds after `about:blank` when no end is told. That `about:blank` comes only once the site has answered, also with a site
    that took 6 seconds, and the page then followed within 0.6 seconds in more than 1,100 loads. So a slow site is left alone. One that answers and then
    needs more than 5 seconds for its first piece could still be asked a second time.
  - A page that goes to `about:blank` by itself is left alone: the engine then tells the start of an empty page. In no loss did it tell such a start.
- **A window that a page opens is looked up first.** The engine loads it by itself, so it cannot start from the blank page. The browser asks the engine what
  the name stands for, and opens nothing when one of the answers is in the home. No answer, or an empty one, opens nothing either and says that there is no such site: else a
  hostile name server had only to fail the first question. 🔄 then goes over the blank page, where the engine looks and compares by itself. What this
  leaves open: in a window that has no tie to the page that opened it, a name can give a public address when it is looked up and a home one a moment
  later. The page that opened it cannot read what comes, but the request is sent. In a window with a tie the engine's own block stands behind it.
- **A window that closes leads back to the tab that was in front when it opened**, and to the one beside it when that tab is gone.
- **Only what the person typed counts as the person.** The engine trusts an address that the app itself gives it, also when its name turns out to be in
  the home. So a page from another app, from a tab of last time or after 🔄 is loaded as if it came from outside, and the engine stops it there. When a
  typed site sends the person on to another site, that one is loaded anew as from outside too, as soon as the engine
  has ended the first load: its late end would stop the new one. The price: a site may not recognise the
  sign-in on the first page that is opened this way, if it only accepts it from its own pages (a cookie with `SameSite=Strict`).
- **What a page may ask for.** Camera, microphone, place, notifications and the devices beside this one: never, with a sentence that says so.
  Protected films and cookies inside another site's page: asked. The engine remembers a yes until "Clear everything", and the question says so; a no is
  asked again next time, and a question leaves with its page. A page opens no other app.
- **Private tabs** keep nothing on the device, and uBlock works in them. **"Clear everything"** closes the tabs and forgets every sign-in, cookie
  and permission; what somebody hid stays.
- **"Forgets" means on the disk too.** Left alone, the engine keeps a cleared cookie readable in its log for as long as the app runs and often longer,
  and the file of a page that was just closed for over a minute. So the cookie log is overwritten by the next write (two settings that the
  engine takes only at its start, from a file: `Engine.kt`), and after clearing the engine is told that memory is short, which makes it let
  go of closed pages. That is usually enough, and on one emulator it was not: a page that the engine had thrown away was still there ten seconds
  later. So the browser then deletes what lies in the engine's folder for thrown-away pages (`cache2/doomed`) itself, for two seconds, and logs how many files.
  Only when that folder is empty does it say "Everything is cleared". The engine's source takes a file that is already gone calmly. If the
  browser is killed in that moment, the engine deletes such files itself when it next starts.
- **uBlock Origin would write down the last address it checked**, also one from a private tab. It saves its filters as an image of its memory, and the
  front of that memory holds the address it looked at last. The file that Totum adds blanks that part in every image before it is saved. uBlock does not
  count that part in its own check of the image and overwrites it at the next address, so blocking and the quick start stay as they are. The
  build stops when a new uBlock keeps the address elsewhere. uBlock's makers were told: [uBlock-issues 4285](https://github.com/uBlockOrigin/uBlock-issues/issues/4285).
- **Nothing is kept of where somebody went.** There is no history and there are no saved passwords. The ordinary tabs that are open come back
  asleep after a restart, and load when they are opened.
- **The log has counts only**, never an address, a title or a typed word.

### The door and the kid lock

Totum Browser asks Totum "is the kid lock on?" each time it comes to the front, however it was opened: from Totum, its own icon, the share
menu, "open with" or the list of recent apps. While the lock is on it stays shut, and also when Totum is installed and does not answer. Only an app
signed with the same key can ask that question, and it hears yes or no. Another app can hand over the address of a page on the internet
and nothing else: it cannot read a tab, steer the browser or lead it into the home network.

**What this cannot stop:** another browser on the same device, a page inside another app, and somebody who removes Totum: without Totum there is no lock
to ask about. The lock also ends when Totum's own process ends, for Totum itself and so for the browser too, because Totum does not write it
down. For a device a child keeps, Android's own parental controls are the stronger way.

**A gap for now:** when the browser comes back to the front with a page already open, that page stays in view until Totum has answered. That is usually
a moment, and at most 10 seconds, when Totum has to start first. The second part covers the page when the answer takes longer than about half a second.

### Visits

A TV is "my TV" or "just visiting". On a visit the browser will be one private session that keeps nothing on the TV and ends with the browser, with the
visit, or after 30 minutes without use. This comes with the browser on the TV. Whoever controls a TV could still watch what is typed or shown on it,
and the browser will say so before a sign-in.

### Keeping the engine new

An engine that is behind has known holes, so there are three ways to notice it:

1. Every night a job goes red when a newer engine or uBlock Origin has been out for more than seven days, counted from the first one after ours (`tools/browser/engine.py age`).
2. The browser says so itself when its engine is more than 30 days old. It still opens.
3. Totum's updater offers a newer browser in the Library.

A new engine gets in like any other dependency: Renovate or a person raises the version in `gradle/libs.versions.toml`, `python3 tools/browser/engine.py pin`
writes the new hashes from the makers' own servers, the browser's tests run, and a person merges. Nothing merges by itself.

### Its release

A release called `browser`, which the workflow makes at the first merge, and whose two files are replaced at each later merge that changes the browser. It is a prerelease and never Latest, because the phone,
the Pi and the rule about merging read Latest; the workflow fails if Latest is ever not a release of the phone app. The version is in the
release's name. Totum fetches the file for the device's chip, checks its size, its app and its signature like an update of its own, and
hands it to Android to install. The first time the whole file comes; an update takes what did not change from the installed browser (ADR 348). How much
that saves is not measured, because there are no two releases yet.

Two files and a name cannot change in one moment. While they are being replaced a file can be missing, or already newer than the name says. Totum
then installs nothing, says "⏳ A newer browser is being put up just now. Try again in a few minutes." and logs which of the two it saw. It
never finishes half of an older browser, because the old file is gone from its address.

## Not chosen

- **uBlock's signed file, untouched.** It works too. But then nothing outside uBlock can start its picker, and uBlock's own small window is the only
  way in. It stays the way back if the bridge ever stops working.
- **Fetching the engine on first use.** Android wants a program's code to come with the app.
- **Stopping a home address that the person types.** A person who types the address of their own router means it.
- **Opening a stopped page by itself once uBlock is back.** It would be a second, empty send of a form.

## Consequences

- The browser is 99 MB for 64-bit ARM and 96 MB for 32-bit ARM, and takes about 290 MB and 250 MB once installed. The engine gets a new version about every two weeks.
- Two jobs in the repository now have the signing key instead of one. Preflight names both and holds them to the same rules
  ([ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md)).
- It cannot save or send files yet, and it says so.

## How it is tested

`:core:browser` on the JVM: addresses, walls, tabs, the door, the age of the engine. On Android 8, 14 and 16, against small made-up sites on the
device itself: the walls and the private tab, each once with uBlock Origin and once without, where the same advert must then be seen; that
no file of the browser holds anything a private tab's site was given or kept (cookies, storage, a typed word, the address), nor an ordinary one's after
"Clear everything", with uBlock's filters saved on purpose at each of these moments; what another app can do at the door; and that every way in stays shut when the kid lock is on. The build
that is shrunk for a release is opened once on Android 14, because shrinking can break what the other tests see working. The kid lock's answer is tested in Totum. Every one of these
devices is an emulator with the chip of a PC: they say nothing about ARM, real speed or protected films.

Totum's own count of the emulator tests leaves the browser's out, as it does the TV app's, because each runs in a workflow of its own; a test checks that
this workflow runs them. **Not covered:** `browser.yml` does not count its tests against a list of all there are. It runs them unsplit, in one Gradle
task, so none can fall between two halves, but nothing would go red if that task left one out.
