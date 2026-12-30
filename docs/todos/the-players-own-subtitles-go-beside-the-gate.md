---
title: The player's own subtitles go beside the YouTube gate
kind: todo
status: open
area: playback
priority: medium
updated: 2026-12-25
---

# The player's own subtitles go beside the YouTube gate

When a video plays on the phone, Media3 loads its subtitles from YouTube (`/api/timedtext`) with the player's own loader.
`RefusedSubtitlesLoadEmpty` turns a refusal into empty subtitles. The request takes no place in the one gate, ignores a pause YouTube
has asked for, and a 429 is not told to the gate. Every YouTube call but the player's bytes belongs in it.

The subtitles the phone fetches for a TV go through it since 2026-12-25 (`PoliteSubtitles`,
[ADR 174](../adr/0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md), amended). The same rule can serve the player.

It is a change to playback, so it waits for a check on a real phone.
