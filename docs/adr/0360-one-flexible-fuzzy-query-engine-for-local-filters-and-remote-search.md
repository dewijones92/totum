---
title: One flexible fuzzy query engine for local filters and remote search
kind: adr
status: accepted
updated: 2026-12-30
---

# 360. One flexible fuzzy query engine for local filters and remote search

- Status: Accepted (Dewi, 30 Dec 2026: asked for `OR` and flexible operators after typing `<title> 2024 Hevc OR 265` in Torrents returned nothing)
- Date: 2026-12-30

## Context

Typing `"amber flux 2024 Hevc OR 265"` into Totum's search bar returned `📭 No torrents for "… Hevc OR 265"` for two reasons:

1. Remote catalogues (Prowlarr, Torrentio, Apibay, YouTube, podcasts, Jellyfin) received the literal string including `OR`, which indexers treat as a required word.
2. `FuzzyMatch` in `:core:domain` only split on spaces and ANDed every token, with no support for `OR`, exclusions, quoted phrases, grouping, codec/resolution synonyms, or size filters.

## Decision

Build **one** pure-Kotlin query engine in `:core:domain` (`FuzzyMatch`, `FuzzyQuery`, `QueryLexer`, `QueryParser`, `FuzzyEvaluator`, `MediaSynonyms`, `SearchQueryPlan`) and wire every local list filter and remote search catalogue through it:

- **Backwards-compatible plain queries:** plain words keep implicit AND and all existing fuzzy matching rules (accents, `ß -> ss`, abbreviations, typos, digit starts, CJK/unspaced scripts). Plain queries plan to `SearchQueryPlan.PassThrough` — sent verbatim to remote catalogues with zero extra requests and no local filtering.
- **Phone-friendly `OR` / `|` precedence:** uppercase `OR` (whole word, leaving lowercase `or` as an ordinary word) and `|` bind tighter than implicit space-AND at top level, so `amber flux 2024 hevc OR 265` parses as `amber AND flux AND 2024 AND (hevc OR 265)`. Inside explicit parentheses `(…)`, `OR` splits multi-word branches (`(red boat OR blue train) -cam`), while `|` still binds tightly.
- **Exclusions (`-term`, `-"exact phrase"`, `-(a OR b)`):** exclude matches; hyphens inside words (`sci-fi`) and bare `-` are never treated as exclusions.
- **Quoted phrases (`"amber flux"`):** require consecutive normalised words inside a single field. Unclosed quotes, unmatched parentheses, and dangling `OR` degrade gracefully without throwing.
- **Shared media synonyms (`MediaSynonyms`):** unambiguous codec/resolution equivalents shared with `ReleaseQuality` (`hevc` ↔ `x265` ↔ `h265` ↔ `265`, `avc` ↔ `x264` ↔ `h264` ↔ `264`, `4k` ↔ `2160p` ↔ `uhd`, `1080p` ↔ `1080i` ↔ `fhd`; searching `hd` also finds `720p`, while `720p` stays narrow). `H.265`/`H-265` and `H.264`/`H-264` fold cleanly; synonym targets require exact token boundaries so `265` never matches `2650`.
- **Size filters (`<5gb`, `<=2.5gb`, `>500mb`, `>=1gb`):** decimal byte units matching `formatBytes` (`BYTES_PER_MB`, `BYTES_PER_GB`); evaluated on torrents, phone downloads, and Pi home jobs, and transparent when an item has no size.
- **Remote query planning (`SearchQueryPlan`):**
  - Shared distinctive base + operators (`amber flux 2024 hevc OR 265 -cam <5gb`): sends one clean base query (`amber flux 2024`) and filters locally with the full `FuzzyQuery`.
  - Pure top-level `OR` or non-distinctive base (`"amber flux" OR "slow otters"`, `("amber flux" OR "slow otters") 2024`): expands up to 3 remote branches, merges and deduplicates results, and applies exclusions/size filters locally.
  - `TorrentSearchSource` plans and filters *before* `limit` (keeping `withSharedPosters` ahead of filtering and `onePerTorrent` across branches), `PlannedSearchSource` wraps the other remote `SearchSource`s in `SearchViewModel`, and `YoursSearchSource` plans Jellyfin queries and passes home job sizes.
  - When remote hits arrive but local operators exclude all of them, an emoji-prefixed note (`🔍 N result(s) arrived, but none matched your extra filter`) explains why on the empty tab.
- **Privacy-safe diagnostics:** `QueryShape.describe()` logs only operator and term counts (`dewidebug query plan …`), never the user's raw search words.
- **Discoverable UI (`💡 Search tips`):** a compact `?` button (`SearchTipsButton`) in Search and in empty list filters opens a vertically scrollable `SearchTipsSheet` that wraps cleanly on small screens and large fonts.

## Alternatives not taken

- **Pushing operator parsing into each remote backend or only into Torrents:** would duplicate query syntax rules across indexers and leave local filters and other search tabs inconsistent.
- **Always locally filtering plain remote queries:** would drop legitimate remote hits matched by YouTube tags, descriptions, or iTunes aliases whose titles do not repeat every search word.
