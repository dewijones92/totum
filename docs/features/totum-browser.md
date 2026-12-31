---
title: Totum Browser
kind: feature
area: browser
status: in progress 2026-12-29 (ADR 334); the tablet part is written, hidden things and the TV come next
updated: 2026-12-31
---

# Totum Browser

A web browser with the real uBlock Origin in it, as an app of its own beside Totum. Decision and walls:
[ADR 334](../adr/0334-totum-browser-is-an-app-of-its-own-with-ublock-origin-in-it.md).

## What a person sees

- **In Totum**: 🌐 Browser in the Library. The first tap fetches it (with the size, the progress and what went wrong), the next installs it, and from then
  on it opens. When a newer one is out, the card says so. It is one of [the parts of Totum](parts.md), so a visible pin button or a long press puts it on the home
  screen, the settings search finds it, and the kid lock shuts it.
- **Startup companion prompt**: when Totum opens (with kid lock off and no main Totum update/What's New dialog active), Totum checks its separate companion assets through the existing `BrowserApp.look()` seam and shows a friendly dialog when Totum Browser is missing or has a newer release, so it is ready offline. Primary action starts the existing `BrowserApp.get()` download/install flow; **Later** remembers dismissal per asset and release version and automatically prompts again when a newer release arrives. Logged under `update` with `dewidebug`, and reported under `companionPrompt.*`. Tests: `CompanionAssetPromptTest` (JVM), `CompanionAssetDialogTest` (instrumented, screenshot `companion-asset-prompt.png`).
- **The bar**: back, forward, load again, one field for an address or some words, how much uBlock blocked on this page, the tabs, and a menu.
  A page that is not encrypted has 🔓 and the words "Not encrypted".
- **Tabs**: ordinary and 🕶️ private ones, 60 at most. Ordinary tabs come back after a restart, and load when they are opened.
- **On a tablet** it asks sites for their page for a computer, on a phone for the one for a phone.
- **Menu**: uBlock Origin on this page, uBlock Origin's settings, 🧹 Clear everything, and About, with both versions and the age of the engine.
- **When something is stopped**, a line says what and why: home network, another app, camera, microphone, place, notifications, a file, or uBlock
  Origin that stopped. While it is stopped, nothing that you do opens a page past it, not even
  ⬅️ from a page that failed. A page that is open already can go on fetching, and its script can step back in its own history.
- **When a page could not be opened**, back returns to the page before it.

## Where it lives

| What | Where |
|---|---|
| Addresses, walls, tabs, the door, the age of the engine, the log | `:core:browser` |
| The engine, uBlock, the screens | `:browser`, in the build only with `-Ptotum.browser` |
| uBlock Origin with its hash, and the file added to it | `tools/browser/get-ublock.py`, `tools/browser/totum-bridge.js` |
| Is the engine behind, and new hashes | `tools/browser/engine.py` |
| The tile and the download in Totum | `ui/browser/BrowserTile.kt`, `browser/BrowserApp.kt`, `ReleasedApp.browserFor` in the shared updater |
| Startup companion-asset prompt | `update/CompanionAssetPrompt.kt` (`CompanionAsset`, `BrowserCompanionAsset`, `CompanionAssetPrompts`), `ui/common/CompanionAssetDialog.kt` |
| "Is the kid lock on?" | `KidLockProvider` in `:app`, `KidLockQuestion` in `:core:android` |
| Checks, tests on devices, the release | `.github/workflows/browser.yml` |

## Not there yet

Hiding things with a list and undo; the TV; saving and sending files; its own play, pause and seek; "Play in Totum".
