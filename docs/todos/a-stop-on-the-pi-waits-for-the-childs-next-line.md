---
title: A stop on the Pi waits for the child's next line
kind: todo
status: done 2026-12-25 (ADR 189 amended; not seen on the Pi)
area: downloads/home
priority: low
updated: 2026-12-25
---

# A stop on the Pi waits for the child's next line

> **Built 2026-12-25, [ADR 189](../adr/0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md) amended.** What the child had
> started, such as ffmpeg, is ended too. Tested with a silent child in `SystemCommandRunnerTest`; not seen on the Pi.

On the Pi and the command line a yt-dlp download runs as a child process. `SystemCommandRunner.lines` (`CommandRunner.kt`,
`:lib:ytdlp-process`) reads its output line by line and kills it when the reading ends. A cancel is noticed only when the next line
comes, and the child prints one only when bytes come. During a wait between retries, or a read with no bytes, the stop is late
([ADR 189](../adr/0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md)).

**To do:** kill the child when the download is cancelled, not at its next line. It goes into the next change on the Pi's side.

**Its test:** a child that prints nothing, a cancel, and then no child left behind.
