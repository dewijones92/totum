---
title: 👯 Two Pi records that already name one library file are not repaired
kind: todo
status: open
priority: low
area: downloads/home
updated: 2026-12-25
---

# 👯 Two Pi records that already name one library file are not repaired

Since 25 December 2026 a filing forgets an older record at the same path
([ADR 111](../adr/0111-finished-torrents-at-home-are-filed-into-jellyfin.md)). A pair made before that stays as it is: deleting the older
one, or its old copy on the phone, still deletes the newer film. Nobody has looked whether the real Pi has any.

`totum library tidy-shows` can still make such a pair, when it moves an episode to a path whose own file went earlier: its moves are
replayed from a journal at the next start (`CatchUp.replayJournal`), which does not forget older records. It cannot simply call the same
function: with two tidy-ups in one journal, a record at that path may itself be waiting to be moved on, and would be forgotten wrongly.

**How to look, changing nothing:**

- In a report from the phone, find the `home dedupe` line that ends "one file each: …". A group with two ids that do not start with
  `jellyfin:` is such a pair. A torrent beside a `jellyfin:` id is normal.
- Or on the Pi, with Dewi's yes, count them in `downloads.json` in Totum's data folder. This prints a number and no titles:

```bash
jq '[.[] | select(.state == "downloaded" and (.item.itemId | startswith("jellyfin:") | not))]
    | group_by(.path) | map(select(length > 1)) | length' downloads.json
```

**If there is one:** the record that finished first is the stale one. Do not delete it in the app, because that takes the film. Only its row
should go. Show Dewi before changing anything.
