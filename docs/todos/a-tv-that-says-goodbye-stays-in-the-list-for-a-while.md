---
title: A DLNA TV that says goodbye stays in the list for a while
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-28
---

# A DLNA TV that says goodbye stays in the list for a while

Since 28 December 2026 a DLNA device stays in the list through two missed searches (`KeptThroughMisses`,
[ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md)). Before that, one lost answer took it out, and the whole "Play on"
line with it when nothing else was there. Seen in the real-app test (ADR 301), where Kodi slept through one search.

The price: a TV that is switched off stays for about 12 to 18 s longer. A tap on it then ends with "could not reach".

**To do:** drop it at once when it says goodbye. A DLNA device tells everybody (`NOTIFY` with `ssdp:byebye`) before it goes. Totum only asks and
does not listen, so this needs a socket on the multicast group that is open while the list is. A TV that loses its power says nothing, so the count
of missed searches stays either way.
