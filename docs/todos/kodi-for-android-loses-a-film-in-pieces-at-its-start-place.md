---
title: Kodi for Android loses a film in pieces at its start place
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-30
---

# Kodi for Android loses a film in pieces at its start place

Kodi 21.3 for Android loses any list of fMP4 pieces at a jump; the plain file and TS pieces work
([ADR 299](../adr/0299-every-casting-change-is-played-to-real-receivers.md)). **The start place is a jump too:** DLNA has no way to say
"start here", so Totum sends the film and then a jump to where the phone was.

**Seen**, in the real-app test on main (run [52725595054](https://github.com/dewijones92/totum/actions/runs/52725595054), "a boost is
heard in the same film"), with the first film after Kodi was started:

- The film went in pieces, because its sound is DTS and was made anew. The phone was at 2.4 s.
- Kodi began the jump to 2 s while it was still filling its buffer. The jump ended 11 s later.
- After that its log is full of errors about broken sound. It ran to the end of the film within 7 s and stopped, and the phone said "It
  stopped on …". The boost was never reached.
- Later in the same run a film sent as the original file got its start place, and nothing was wrong.

**It may be so every time.** The real-app test meets Kodi for Android only in its nightly run on main, and this was the first night with this
step (the night before, Kodi did not start at all). So the step was never green there.

**Not proven:** that this is the known gap and nothing else. It fits, no more.

**Two ways to look at:**

- **TS pieces** for a device whose player cannot jump in fMP4 pieces, known by what it says that it can do and never by its name. This
  also mends every later jump (number 3 of [what is left](anything-plays-anywhere-what-is-left.md)).
- **The start place told with the load** and not as a jump, for example in the list of pieces itself. This would also end
  [the beginning that shows first](a-film-shows-its-beginning-first-on-a-dlna-tv.md). Which players obey it is not checked.
