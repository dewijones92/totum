---
title: The PC screen page fetches straight from the phone over the home Wi-Fi
kind: todo
status: open
priority: low
updated: 2026-12-28
---

# 🏠 The PC screen page fetches straight from the phone over the home Wi-Fi

On the home tunnel every byte of a film goes through the home server's relay, even when the phone and the PC are on one Wi-Fi.
[ADR 314](../adr/0314-the-picture-follows-what-the-link-carries.md) made the page live with a slow link. This would remove it.

- The page is https and the phone answers over http, so the browser blocks it as mixed content.
- Chrome and Edge from 142 may allow a private address after a local network prompt
  ([Chrome's page](https://developer.chrome.com/blog/local-network-access)). Not tried. Whether Firefox has the same is not known.
- The phone would announce its Wi-Fi address beside the relay's. The page would try it, with a short limit, and stay on the
  relay when it fails.
- Not an option: the page over http from the home server, or one certificate shared by every phone.
