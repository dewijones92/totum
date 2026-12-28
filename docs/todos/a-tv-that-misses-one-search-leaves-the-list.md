---
title: A DLNA TV that misses one search leaves the list
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-28
---

# A DLNA TV that misses one search leaves the list

Seen in the real-app test (ADR 301), 28 December 2026. Kodi was put to sleep for a moment and did not answer one search. It went from the list of
devices at once, and with it the whole "Play on" line, because nothing else was there to play on. It was there again after the next search.

`AndroidNearbyScanner` asks for DLNA devices every 6 s, waits 2.5 s for the answers, and shows exactly those that answered. The question
goes out once, over UDP, which may lose it. A real TV that is busy, or a weak Wi-Fi, can do the same, and then a row goes from under a finger.

**The cure:** a device stays for a few searches that it missed, and goes at once when it says goodbye (`ssdp:byebye`). The first half is a small
rule in the scanner. The second needs a socket that listens for what devices say by themselves; Totum has none yet. Without it a TV that is
switched off stays in the list for some seconds more. A tap on it then says that it does not answer.
