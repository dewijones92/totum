---
title: A spoiler shield hides results in titles, pictures and lengths, through one title seam
in_short: What hides a result in a title, a picture or a length: the spoiler shield, through one title seam
kind: adr
status: accepted
updated: 2026-12-29
---

# 141. A spoiler shield hides results in titles, pictures and lengths, through one title seam

- Status: Accepted
- Date: 2026-11-07

## Context

Dewi, 2026-11-05: for chosen channels (ATP, WTA, Tennis Tub) Haiku rewrites titles without the result, thumbnails blur
and lengths hide until watched; a per-source switch; the real title stays a tap away; dry runs on real titles. The
2026-11-06 whole-batch review added that the shield owns the **title display policy** the rest of Batch A uses, so that
every surface shows what the shield decides.

The dry runs showed something the brief did not say: **plain titles leak the winner by the order of the names.** The
ATP's own highlights are titled "Rinko Hajimoto vs Nolan Drobkovic Highlights | Paris 2026 Round 2" with no result word
in them, while Tennis Tub's title for the same match says "Qualifier Rinko Hajimoto Takes Down Nolan Drobkovic": the
winner is named first. Hiding only words such as "beats" would have left every ATP title telling the result.

## Decision

### The seam

- **`ItemShield` and `ItemFace` in `:core:domain`.** `face(item)` answers what to show for an item: its title, its
  thumbnail, its length, whether the picture is blurred and whether it is shielded. `NoShield` shows the item as it is;
  `titleOf(item)` is the one-liner everything non-visual uses. `ItemFace.artworkUrl` is null for a shielded item, for
  places that cannot blur (a notification's large icon, the lock screen).
- **`SpoilerShield` in `:core:data` implements it**, and is created once in `AiFeatures` (the app's AI features hold the
  shield, the transcript digests and the morning job). Composables read it through `LocalItemShield`, provided with the
  other row capabilities in `ProvidePlayStates`; because the provided value changes identity whenever the shield's state
  does, every row recomposes when a safe title arrives.
- **The policy (the coordinator's call; Dewi delegated it, 2026-11-06/07).** The shield applies to every surface that
  **shows** a title or **sends** one to a model or a screen. **Logs and the stats and history records keep the real
  title** (they are Dewi's own private record), and the screens that show those records show them through the shield.
  So the stats log stores the real title (the session carries it beside the face as `PlaybackState.realTitle`; before
  this the stats stored the placeholder for ever), and the stats drill-down shows each listen through the shield.
- **Surfaces read the seam, two ways.** A composable reads `LocalItemShield` (so it recomposes when a safe title
  arrives); code with no composition (notifications, toasts, app-icon shortcuts, the queue's notices) reads
  `ItemShields`, one process-wide shield set at launch from `TotumApplication` (my call: the alternative was an
  `ItemShield` constructor parameter on about twenty classes and their wiring in `AppContainer`). Both are the same
  `SpoilerShield`.
- **Covered:** every `MediaItemRow` (title, picture, length), the action sheet's title and the Details lines (the length
  and the description are hidden while shielded), Carry on, the playback session's metadata
  (`Media3PlaybackController.metadataFor`: the mini player, the full player, the notification and the lock screen say
  the safe title, carry no description and no artwork), the "starting" bar and the refused-tap toast, the Next line,
  Share, Copy link and Share list, the not-for-me toast, the group-news, new-upload and morning notifications; and, added
  after the review: the player's Up next rows (title and a blurred picture), the Back and Forward tiles, the remote
  queue's now-playing line, All subscriptions' latest-upload line, the star toast, the picture offer, the episode
  picker, the download question, the delete-with-undo message, pinned cards, pin toasts and app-icon shortcut labels,
  the Kid TV page and tile (the title text only), Shorts, the clean-up dialog, the 🏠 At home rows and their notices, the
  upload-to-Pi strip and notices, the download notifications (the summary, each download's own, done and failed), the
  "already queued" toasts, the Downloads cards, Ask's skipped-copies line, the stats drill-down, and the Ask pack
  (below).
- **The Ask pack, the taste and the "already have" list** send the safe title (`AppStateInputs.titleFor`; the taste and
  `ownedTitles` are one `appTaste`/`ownedTitles` in `ai/AppTaste.kt`, with a title that is only the neutral placeholder
  left out). Free text in the pack (the event log, other stats' detail) is searched for the real title of every shielded
  item the pack holds and the safe one is written in its place; an event line that names a title the pack does not hold
  is not caught. A pack built for a question therefore also asks the shield about every item it holds, which queues a
  safe-title check for unknown items of shielded channels.
- **The transcript tab, the TL;DR, chapters and "ask about this" would state the result**, so for an item the shield is
  hiding and that was not revealed by hand the tab says "🙈 Hidden until watched" with a button, "👁️ Show them anyway",
  which reveals the title too, in place of the transcript and the digest (`PlaybackState.shielded`, set from the session).
- **Not covered, said plainly:** the player's seek bar (the length is the player's own), the cast TV's title (the session
  metadata carries the safe one, but a Cast receiver may still show the stream's own name), the watch-page description the
  Details tab can fetch itself, and the digest/Ask-about-this-video text when the title was revealed by hand (by design).
  **Skipped, with the reason:** podcast show hits in search (`PodcastHitRow`) and torrent results (the torrent menu and
  shelf), because the shield is per YouTube channel and a feed or a torrent release is never an item of one; the
  Pi-side logs, which keep real titles on purpose.
- **A new surface asks the seam, never the item.** The log lines and the stats records keep the real title on purpose.

### The switch and "until watched"

- A per-channel switch: the 🙈 icon in a channel page's header, and "Hide spoilers from this channel" in any video's
  action sheet. A channel is matched by its YouTube channel id, or by its name when an item names no link. Nothing is
  shielded until Dewi chooses a channel; no channel is preselected.
- A shielded item shows the real title again when it has been **played** (the same play state every list uses) or when
  **revealed by hand** ("Show the real title" in its sheet, "Hide the title again" undoes it).

### The model, and what is enforced in code

- A `spoiler` AI job (caller `spoiler`, no tools, [ADR 121](0121-the-ai-service-decides-each-callers-tools.md)): the
  phone sends batches of up to 25 `(id, title, channel)`; Haiku answers `(id, spoils, safeTitle)`. The prompt keeps
  the players, tournament, year, round and kind of video; removes every hint (winner, score, set count, comeback, upset,
  retirement, who is through, and hype such as "epic" or "blockbuster", which tell how close it was); and **puts two
  players in alphabetical order of surname joined by " v ", always**, because order is a leak.
- **Fail closed.** Until a safe title is known the item shows "🙈 Title hidden". A failed check leaves it hidden and is
  tried again after 10 minutes (the next time it is seen); a missing verdict is the same. Nothing falls back to the real
  title.
- **`SpoilerRules.decide`** runs on the Pi after the call and again on the phone: a regex of result words, hype words,
  scores and "d."/"def." beats a model that says "fine"; a rewrite that still names a result, shares no word with the
  title (invented) or is much longer than the title is replaced by the neutral title.
- The AI-job plumbing is new and shared: `POST /ai/<task>` starts a job and `GET /ai/job/<id>` reports it
  (`AiTaskRoutes`, `HttpAiJobs`), for this feature, the transcript digest and the morning job
  ([ADR 142](0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md),
  [ADR 143](0143-for-you-and-the-morning-digest-are-one-morning-job.md)). On the Pi that job store (`JobBoard`, one class,
  also behind `/ask` and `/vet`: a map, a 30-minute prune, two permits) and the retry-and-decode loop (`AiTaskRunner`, also
  the one `PromptBrain` uses) were each written twice in the first version and are now single.

## Dry runs (2026-11-07, Haiku through a local `totum serve` built from this branch)

Inputs: **104 real, public video titles** from seven channels (ATP Tour 18, Tennis Tub 24, Wimbledon 24, WTA 8,
Roland-Garros 12, US Open 6, Premier League 8) plus 4 Kurzgebell titles as a non-sport control, read with yt-dlp the
same day. Sent in batches of 25; 20 to 46 s a batch.

- **Run 1** (first prompt): spoiling titles were mostly rewritten well, but **31 of the 48 titles naming two players
  came back unchanged** (every plain "A vs B" ATP title among them), so the order leaked. "BLOCKBUSTER", "ICONIC battle", "UNFORGETTABLE Final" were left.
  Rule gaps seen in the same run: "five-set", "retaining his Championship", "saves THREE championship points" (all
  added). "Winners That Are Out of This Pantry!" (a shot compilation) and "CHAMPIONS IN THE BAKING" were falsely hidden
  by the plural "winners" and "champions" (plural winners removed; "champions" stays, see below).
- **Prompt change:** always put two named players in alphabetical order, answer spoils true whenever anything changed
  (even only the order), and add the hype words to the list.
- **Run 2:** 65 rewritten (4 of them hidden by the neutral title), 39 kept as written; **of the 48 titles naming two
  players, 3 came back unchanged and they were already in alphabetical order** ("Alcobar v Sollner: In the Shadows of
  Giants"); no missing verdicts. Right by eye: "Qualifier Rinko Hajimoto Takes Down Nolan Drobkovic" became
  "Nolan Drobkovic v Qualifier Rinko Hajimoto | Paris 2026 Highlights"; "Camilo Alcobar GOD MODE COMEBACK vs Frotz" became
  "Camilo Alcobar v Frotz | Paris 2026 Highlights"; "Alexander Zorelev shares a laugh after Gentlemen's Singles Final
  defeat" lost "defeat"; the ATP's "Rinko Hajimoto vs Nolan Drobkovic" and "Tobin Frotz vs Armand Fols" now read the same
  on the ATP and Tennis Tub channels. The 39 kept as written were draws, "Road To Turin" features, WTA day summaries and the football and
  Kurzgebell controls (one Kurzgebell title is below).
- **Wrong or soft spots, kept honest:** "Lucho Van Asten" sorted under V (a multi-word surname; the order is still a
  function of the names only, so it still hides the result); "Jonnik Sollner's tie-break" (after dropping "MASTERCLASS")
  still says Sollner owned the tie-break; "Portrait of a Cribbage Champion … Final Revisited" lost the word champion but
  still names a final; a champions' dinner video exists only after the tournament, which no title edit can hide;
  "CHAMPIONS IN THE BAKING" (a Roland-Garros documentary series) and Kurzgebell's "How I Survived Late-Night Karaoke" are
  hidden by the rules (false positives: the cost of a rule that wins over the model is a title shown as "🙈 Title hidden",
  one tap from the real one, on a channel the person chose to shield).
- Model cost 0.7 to 1.4 cents of API-equivalent per 25-title batch; one batch per screenful, once per video, kept.

## Consequences

- A shielded channel's list shows "🙈 Title hidden" for the second or two a first look takes, then the safe title; a
  phone with no home server shows it for ever (a reveal still works), and says why: turning a channel on while no home
  server is signed in shows "⚠️ Titles from this channel stay hidden until a home server is signed in to write safe
  ones", as well as the log line.
- The shield file (`spoiler-shield.json`: the channels, up to 3,000 safe titles, the revealed ids) is not in the Drive
  backup yet.
- `face()` has a deliberate side effect: seeing an unknown shielded item queues its title for a check. It is
  thread-safe and idempotent, and the only way to cover every list without a view model each.
- The playback session's metadata is built when an item loads: a safe title that arrives after play started is not
  pushed in, and revealing while it plays shows the real title at the next play.

## Amended 2026-12-29: a stage stays only where both sides are named

The dry runs of [ADR 113](0113-an-ai-service-on-the-pi-and-health-the-pi-judges.md) at medium and low effort found a leak at both: "X survives … to reach the
final" became "X, final", which still says that X got there. The prompt asks the model to keep the round, so this is a check in code, `WhoGotThere`:

- In a rewritten title a stage (final, semi-final, last 16, second round …) is cut out unless both sides are named ("A v B, final"). It goes there too when the
  real title names it only as what somebody reached. A harmless stage goes as well, as in "Harrow Bay Open final": in doubt it is hidden.
- "Reaches the semi-final", "books a place in the final" and "X's speech after the final" count as a result even when the model says that the title is fine.
- "The final chapter", "Final Fantasy" and "ATP Finals" are no matches and stay.
- **Titles stored before are judged again, once**, when the app starts with these rules (`ShieldState.rules`), and not each time a title is shown: the rows ask for
  a title at every redraw. The real title is not stored, so a stored one is judged by its own words.
- In the 120 answers of those runs the model never left a word for winning, losing or going out, so nothing was added for that.
- The Pi runs the same rules once it has this release. The phone runs them too, so it does not wait for that.
