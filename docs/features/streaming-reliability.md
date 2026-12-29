---
title: Streaming reliability — chunked fetch, codec choice, expired-URL recovery
kind: feature
status: shipped
area: playback
updated: 2026-12-28
---

# Making video actually play

Three separate faults, all of which looked like "buffering" to the person holding the
phone. Diagnosed 2026-07-27/28 from real crash reports plus emulator reproduction.

## 1. YouTube throttles an open-ended GET to roughly playback rate

The headline one. Measured against a real stream:

| Request shape | Sustained |
|---|---|
| Open-ended GET (what the player did) | 122–178 KB/s |
| Ranged GET, same bytes | 414 KB/s – 1.1 MB/s |

The 1080p H.264 stream the app had chosen needs **166 KB/s** — inside the throttled band,
so it was being fed at almost exactly real time with no headroom. It covered about seven
seconds on the opening burst, then stalled for twenty-odd, repeatedly, at the same position
on a Pixel 7 and on the emulator.

None of it was bandwidth. The connection carried ten times what the stream needed the
moment a request was bounded.

`ChunkedDataSource` (`:core:playback`) wraps the HTTP source and fetches **2MB ranges**
instead of one open-ended GET. Transparent: ExoPlayer opens once and reads to the end, and
each exhausted chunk opens the next range underneath. Every serious YouTube client does
this; it is why they do not stall.

## 2. Codec preference was picking the biggest stream

Preference was AVC-first unconditionally, reasoning that AVC is most likely to be
hardware-accelerated. But on the test video AVC is **1328 kbps against AV1's 853** — 36%
more bytes for the same picture, and those bytes were the difference between playing and
stalling.

Now hardware-aware: the efficient codec wins **when the device decodes it in hardware**
(`MediaCodecInfo.isHardwareAccelerated`), and the old order stands when it does not,
because software AV1 is worse than hardware AVC in every way. The emulator correctly picks
VP9 (hardware VP9, software-only AV1); a Pixel 7 picks AV1.

## 3. A signed URL is a lease, and nothing renewed it

A streaming URL expires in hours. Pause overnight, press play in the morning, and every
request is 403 — which the player reported as a generic source error and retried forever.
Real report (0.1.170): paused 23:50 at 35 minutes in, resumed 06:07, then **seventeen
identical 403s** and two manual seeks trying to shake it loose.

The queue has always held the stable watch URL rather than the signed one, so a fresh URL
was one re-resolve away. Nothing asked for it.

`Media3PlaybackController` now publishes a `StreamFailure`, and `StreamRecovery`
(`:app`) replays the current item from where it stopped, through `PlaybackQueue`'s normal
routing — which is what re-resolves. One seam, both pillars: podcast enclosures move and
expire too.

**Detection matches the cause chain, not the error code.** The report carried
`ERROR_CODE_IO_UNSPECIFIED` with the 403 buried two levels down, so matching the top-level
code would have found nothing. 403 (expired signature) and 410 (retired URL) qualify; 404
and 5xx do not, because the content is gone or a fresh URL fails identically.

**The retry budget is per stuck point, not per item.** Three attempts, but real progress
since the last failure earns a fresh budget — a long listen legitimately crosses more than
one lease. Without that, three expiries in one sitting would disable recovery for good.

### A stuck point also ends when a human picks the item (0.1.383, 2026-08-13)

Dewi: *"[wharffronts] video not playing????? skipping to another '[rest is potatoes]' video for
some reason?????"*. The report answers it exactly, and the answer is three separate
defects compounding around one genuinely bad URL.

The video's signed **video track** 403'd from the first byte while its audio track was
fine, across four independent fresh extractions. That much is YouTube's, not the app's —
and recovery is built for it, and *worked*: attempt 2's fresh URL played the video
normally at 21:03:28. What followed is all ours.

1. **A waiting retry tore down the stream that had already recovered.** Attempt 3 armed a
   4-second backoff at 21:03:28.467, 370ms before attempt 2's replay reached
   `playing at 1ms`. It fired anyway at 21:03:32, forgot the good URL, re-resolved, and
   restarted a healthy stream 8 seconds in — straight into a 403. Both guards now live
   after the `delay`: if a fresh start has happened, or the item is playing again, the
   attempt is dropped and (for the latter) the budget is handed back.
2. **The budget was never reset when he chose the item himself.** After the give-up,
   `attempts` stayed at 3 and `lastPositionMs` at 6063 — so both hand-taps that followed
   hit `attempts >= maxAttempts` on their **first** error and skipped instantly. Two taps,
   two `ERROR` lines, zero `re-resolving` lines between them, straight back to the next
   video in the queue. That *is* the complaint. `PlaybackQueue` now publishes
   `freshStarts` — every play that is somebody's intent, which is all of them except
   recovery's own replay — and recovery starts over on each.
3. **The dead URL stayed cached, so the tap was doomed before it began.** `forget()` was
   only reached from `replayCurrent`, so `21:03:48.706 cache hit for ytZiDr1NLQc (play),
   skipped extraction` handed back the address that had failed four times seconds earlier.
   Recovery now forgets on *every* failure, before it decides whether to retry at all.

Each fix carries a guard test proven to fail against the old code, plus
`TappingAFailedItemAgainTest`, which wires the real queue to the real recovery — because
all three parts were individually defensible and the answer was still wrong.

### The audio was on the disk the whole time (2026-08-14)

A fourth thing the same report showed, raised with Dewi and settled by him: the WharfFronts video was
**already downloaded audio-only** (`copy=audio-only`, all 29 queue items ready), and the app skipped
past it three times without reaching for the file.

That was `routeNow` behaving as designed — an audio-only copy does not silently take the picture
away while you are watching. The rule assumes a working stream to prefer, though, and once every
retry has failed the comparison is no longer "audio or video" but **"audio or nothing"**, where
skipping is the worse answer. So `routeNow` gained `streamRefused`, which is the fourth reason an
audio-only copy is worth playing, alongside offline / Listen mode / it being a podcast — one seam,
both pillars, and the watching rule untouched while the stream is fine.

Recovery asks for it *after* its budget is spent and *before* it moves on. Reaching that state with
nothing on the disk is a new `Refusal.StreamWillNotPlay`, which is when moving on is right.

Since 28 December 2026 a copy at home that was passed over as too tall for this device is a rung too
([ADR 313](../adr/0313-what-stays-on-this-device-is-capped-at-what-it-decodes-and-the-pi-keeps-the-best.md)). The whole order:

1. the copy on the disk
2. the item's stream, when a copy at home was the first choice and does not answer
3. one height lower, on a weak link
4. SABR, near the start
5. the whole file
6. the taller copy at home
7. the stream's sound without its picture
8. the next item, unless auto-play is off, the sleep timer ends with this one, or it was paused. The person is told
   ([ADR 327](../adr/0327-a-picture-that-fails-here-never-stops-the-queue.md))

A retry that does not resolve any more goes down the same list at once. Until 28 December 2026 it only wrote a line in the log, and the
queue stood still. With no network the list stops after 1: the place is held, and the item is tried again when the network is back.

When this device decodes that height nowhere, software included, 6 and 7 change places. The copy at home is tried with its
picture either way, and replayed once after a fault. When it fails, the stream is looked up again for its sound, once. After two
rescues only the ways that were not tried yet are left, each once.

A video that is gone from its site when it is started never reaches recovery, because it does not resolve and the player never starts,
so `PlaybackQueue.route` takes that copy itself.

All this is about a stream that fails. When it is the **decoder** that fails there is no `StreamFailure`, but a `CouldNotPlay` (it
stopped) or a `PictureLeftOut` (no decoder takes it), and `PlaybackQueue.goOnWithWhatIsLeft` decides, for every item
([ADR 327](../adr/0327-a-picture-that-fails-here-never-stops-the-queue.md)): another picture of the same stream, its stream after a copy at
home, its sound with a message, the next item. See [failure handling](failure-handling.md).

### Only the newest play wins (2026-08-14)

An extraction is 5–11 seconds on a phone and taps arrive during it. The resolver already
de-duplicates the *extraction* — a second caller joins the first — but every joined caller then went
on to play: three taps four seconds apart produced the same video handed to the player **three times
in 81ms**, with three `beginSession` calls to YouTube. `VideoPlaybackLauncher` now stamps each
request and only the newest may start playback.

A superseded request returns `true`, not `false`. False would make an auto-advance treat the item as
unplayable and skip to the *next* one, so it would fight whatever the user had just chosen — worse
than the duplicate it replaced.

### A 403 is not always an expiry, and calling it one cost 40 seconds a go (0.1.390, 2026-08-17)

Dewi, on three reports in one evening: *"buffering???? weird stuff??"*, *"more buffering"*. The
numbers agreed with him — `bufferingMs = 60290`, `abandonedBufferingMs = 44574`, 31 stalls in 44
minutes — and **all** of the abandoned time was recovery spinning on a diagnosis that was wrong.

The URL that failed at 19:31:02 BST:

```
…/videoplayback?expire=1787013060&ei=ZFODaqi5D82KoccP9pC4sA8&itag=140&c=ANDROID_VR&…
```

`expire=1787013060` is **00:31:00Z the next morning — nearly six hours away**. The lease was fine.
`isExpiredStatus` maps every 403 to `Expired`, so recovery believed a fresh URL would fix it and
spent its full budget finding out otherwise: `expire=…066`, then `…073`, then `…081`, each newly
signed, each refused within 150ms, each costing 12–18 seconds of Python extraction. Then it gave up
and reached for the disk — where the audio had been the whole time.

So the split is now on the timestamp the URL carries, not on the status code:

| | Meaning | Budget |
|---|---|---|
| `Expired` | 403/410 and the lease has run out (or there is no lease to read) | 3 attempts |
| `Rejected` | 403/410 and the lease is still in the future — the stream is being refused | 1 attempt |

One attempt is kept for `Rejected` because a single bad CDN node is real and a fresh URL can land
elsewhere. What is gone is arguing with a client YouTube is turning away. 0.1.170's overnight pause
is a genuine expiry and keeps its three.

The trail said the wrong thing too, which is how this survived: every retry line read
`"re-resolving expired stream"` regardless, so the report asserted the false diagnosis fourteen
times. It now names the reason, the budget, and — at the point of judgement — the **inputs**: the
status, the seconds of lease remaining, and the client that signed the address.

**The root cause is still unidentified, and now instrumented rather than guessed at.** Every refused
URL in 0.1.390 was `c=ANDROID_VR` (one of yt-dlp's own default clients, not one we ask for), and
every refusal was on a range request deep into the item — 1689219ms of 2260648ms on a resume, then
1800024ms. That pairing is a plausible cause and no more than that, so rather than reaching for
`player_client=-android_vr` on a hunch, `playback.refusedBy.<CLIENT>` counts refusals per client and
the next report decides. See also the `youtube-android-client-first-megabyte` note.

### A stale resolve took playback off the disk and back onto a 403 (0.1.390)

The single worst thing in the same report, and the direct answer to "more buffering":

```
20:56:17.066 queue play-at-4 "Discoveries That Confirmed Ancient Recipes"   (watching)
20:56:17.075 route -> streaming the video                                     resolve begins
20:56:19.351 settings playbackMode -> AUDIO
20:56:19.359 route -> the downloaded audio at /data/…/3138547848.media
20:56:19.868 ready after 464ms — playing                                      ✅ from disk
20:56:29.286 engine extract … in 12210ms                                      the OLD resolve lands
20:56:29.548 listening — audio track preferred
20:56:29.548 play … from https://…googlevideo.com/videoplayback?…             ❌ file dropped
20:56:32.857 gave up buffering after 3308ms — it never recovered
```

"Only the newest play wins" was already in place and *held* — but it counted only the launcher's own
plays. A route to a file goes straight to `PlaybackController.play`, so it never claimed the token,
and a twelve-second extraction that was twelve seconds stale on arrival still believed it was the
newest thing anybody wanted.

`beginPlay()` is now public and `PlaybackQueue.route` claims it for **every** route before choosing
one, passing the token into `launcher.play`. Every other hand-off to the player claims it too
(`playLocal`, `listen`, `playVideoQuality`), so switching to Listen by hand or changing quality also
supersedes a resolve in flight — and `selectAudioTrack`, which re-extracts and so waits just as
long, checks the token after its re-pick.

### "The tail is not coming" was crying wolf 33 times a report (0.1.390)

8% of a bounded 400-event buffer, and not one of them a fault:

```
20:18:24 stopped loading at 1830782ms with only 27484ms buffered ahead and 402334ms never fetched
20:18:30 stopped loading at 1836696ms with only 23370ms buffered ahead and 400534ms never fetched
```

Twenty-five seconds buffered, playback healthy, recurring every few seconds as the buffer drained
and refilled. The test compared `ahead` against `BufferBudget.MIN_BUFFER_MS` — which is the level
*below which loading resumes*, not a level that means anything is wrong — and `PLAYBACK_BYTES` puts
30 seconds out of reach for a 1080p AV1 stream anyway, so the buffer settles just under the target
and every ordinary pause looked like a lost tail. `loadsStoppedShort = 92` was therefore a number
measuring nothing.

`loadStopIsAFault` now asks the question that distinguishes 0.1.359's real case (70ms buffered,
stalled, 35 seconds unfetched): did the stop leave playback **unable to carry on** — stalled, or
under a second ahead? What the 33 lines were worth saying is kept as one gauge,
`playback.leastAheadAtLoadStop`, which is what would have shown the byte ceiling binding at ~25s
against a 30s target without anyone reading the code.

## Measured outcome

Emulator, the video that previously stalled every seven seconds:

```
before   stall at 7.3s, 23157ms to recover, repeatedly
after    one stall at 39.6s, 65ms to recover
```

Pixel 7, from a real diagnostics report on 0.1.170 (chunked + AV1, before recovery shipped):

```
6GaYPinp4No   ready 542ms → 316ms    ~100,462 kbps
gUarhwho0f8   ready 531ms → 1043ms   ~103,705 kbps
JLNsvr-EoEU   ready 527ms → 1774ms   ~134,217 kbps
```

Against ~2,400 kbps before. Sub-second buffering, AV1 selected.

## Known gap

A fourth video in that same report 403'd at **position 0ms**, seconds after a successful
resolve — not expiry. That video is public, un-gated, and serves bytes fine from a laptop,
both ranged and unbounded, so the chunked probe is not the cause. Unreproduced; plausibly
rate-limiting after 24 resolves against a 58-item queue, but that is speculation. Recovery
bounds it at three attempts instead of an infinite loop.

**Still open, and it recurred on 0.1.383** — same shape, on `ytZiDr1NLQc`: the video track
403'd at 0ms across four fresh extractions while the audio track loaded, and then a fifth
resolve played it. So the URL is not permanently bad, which rules out the video itself and
points at something per-request. What we now know that we did not before: it is
**track-specific** (video 403s, audio does not) and **survives re-extraction**, so a
retry ladder is the right shape of answer even though the cause is unidentified. The
0.1.383 work was all about surviving it gracefully rather than diagnosing it.

Separately: the app used to sit on an unplayable video rather than advancing. Raised with
Dewi 2026-07-28, who said "maybe ok for now" — then fixed later the same day once it paired
naturally with the download retry loop, since both were a permanent failure treated as
retryable. See [failure-handling.md](failure-handling.md).

## Files

- `core/playback/…/ChunkedDataSource.kt` — the range-fetching wrapper
- `core/playback/…/Media3PlaybackController.kt` — `deadAddressReason()`, `leaseVerdict()`,
  `leaseSecondsLeft()`, `streamClient()`, `isExpiredStatus()`, `StreamFailure` emission
- `core/playback/…/PlaybackDiagnostics.kt` — `loadStopIsAFault()` and the
  `playback.leastAheadAtLoadStop` gauge
- `app/…/video/VideoPlaybackLauncher.kt` — `beginPlay()`, and the token check after every resolve
- `core/playback/…/StreamFailure.kt`
- `app/…/playback/StreamRecovery.kt` — the retry budget, the fresh-start reset, the
  post-backoff guards (named `ExpiredStreamRecovery` when this doc was written; it grew the
  unreachable case and was renamed, and the doc had not kept up)
- `app/…/queue/PlaybackQueue.kt` — `freshStarts`, and `forgetResolved` shared by the
  failure path and the replay
- `app/…/video/VideoCodecSupport.kt`, `VideoQuality.kt` — hardware-aware preference

## Tests

- `StreamRecoveryTest` — position, budget exhaustion, per-item budgets, progress resetting
  the budget, a replay that cannot start, and (0.1.383) a tap earning a whole new budget, a
  waiting retry dropped once the item plays again or once something else starts, and every
  failure forgetting its stream
- `TappingAFailedItemAgainTest` — the queue and the recovery wired as `AppContainer` wires
  them: the tap reaches recovery, a replay does not masquerade as one, and the dead address
  is dropped on the failure rather than on the way into a retry
- `ExpiredStatusTest` — which HTTP statuses earn a re-resolve
- `StreamLeaseVerdictTest` — expiry vs refusal read off the URL's own `expire`, on the real
  parameters from 0.1.390, plus the signing client
- `ARefusedStreamStopsRetryingTest` — a refusal gets one attempt and then the disk; an expiry keeps
  its three; progress since the last refusal earns a fresh one
- `LoadStopIsAFaultTest` — the 33 false lines from 0.1.390 and the one real case from 0.1.359
- `AStaleResolveDoesNotClobberPlaybackTest` — the queue, launcher, resolver and controller wired
  together: a file that has started playing survives a resolve landing ten seconds late

**Not covered:** the cause-chain walk in `deadAddressReason()`. Building a Media3
`InvalidResponseCodeException` needs an `android.net.Uri`, which a JVM test cannot make, so
the status codes, the lease judgement and the client parse are tested and the walk is not.

---

# Appendix: the AppShell overlay category

Not streaming, but the same shape of bug and found the same way, so recorded next to it.

`AppShell` renders three things as overlays in its `Box`, **outside** the `Scaffold`: the
full player, the shorts reel, and the channel screen. Tab content is inset by the Scaffold's
`innerPadding`; an overlay gets nothing. The player and the reel inset themselves
deliberately (they are full-bleed video). The channel screen did not, so its title and
Subscribe button drew under the clock and battery icons.

What hid it: the *same* screen opened from inside the Videos or Search tab is correctly
padded, so it looks right by every route except "go to channel" from a row — the most common
one. Fixed at the call site rather than inside `ChannelScreen`, since the other two call
sites already receive padding and doing it internally would double it there.

An audit of the rest came back clean: every screen that takes a `modifier` applies it, and
the overlay list is the only category that bypasses the Scaffold. Dewi said "some screens",
plural, so **one is proven and fixed and the rest is an argument** — if another turns up,
the overlay list is the first place to look, but the audit is not the same as having seen it.

## The ranged fetch had a tail bug of its own (2026-08-06)

The fix above is right and stays. Two defects in how it was *implemented* were found from reports
`20260806T1843/1844`, both at the very end of a stream:

1. **"Bytes remaining" was read from `clen`, the length of the whole resource**, while the caller
   could be starting partway through it — so a read resumed at byte P over-declared itself by exactly
   P and then asked for a range past the end. ExoPlayer restarts its loader at a non-zero offset on
   every seek and every load-control pause, so this was nearly every read.
2. **A range that produced nothing was re-requested, recursively, without bound.** Asked for a range
   at or past the end, googlevideo can answer with no bytes rather than a refusal — and a refusal
   would at least have been a load error. So a single `read()` could spin forever: no bytes, no
   completion, no cancellation, no error, and everything it held retained.

The arithmetic and the stopping rule now live in `ChunkedRead`, a pure state machine, because they
are the part worth testing and the data source could not be tested at all without a device. Both were found while investigating stalls at the end of an item, and neither turns out to cause
them — reverting each and re-running the flow against a real YouTube stream still plays to the end.
They are fixed on their own merits. See `../todos/stalls-near-the-end-of-an-item.md` for the evidence
and for where the cause is now being looked for.

## The rescue ladder, and why SABR sits in it (2026-08-18)

When a stream fails every retry, the app degrades rather than skipping. The ORDER is the substance:

| Rung | Why here | Cost |
|---|---|---|
| a copy on the disk | no data, cannot stall | none — full quality |
| **SABR** | a picture over the protocol YouTube is actually serving | capped at 1080p30, start-of-item only |
| the sound without the picture | keeps the item playing when even SABR will not | the picture |
| move on | nothing left to try | the item |

SABR was **switched off** until today, behind an experimental setting defaulting to false, while the
failure it exists to solve happened for real on the emulator:

```
SABR-only streaming experiment ... formats missing a URL
HTTP 403 from client ANDROID_VR on a stream with 21593s of its lease left -> Rejected
stream still failing after 1 recoveries; giving up on the stream
route -> refused ... keeping the sound without the picture from 0ms
```

A complete, tested route sitting behind a gate the real failure never opens — the fourth instance of
that shape in one day, and the most expensive, because here the gate was simply an off switch.

The setting stays off for the PRIMARY route on purpose: SABR caps the picture at 1080p30 and cannot
seek, which is a poor default for every video. As a rescue it costs nothing when the ordinary route
works, and a capped picture beats no picture — the only comparison that matters this far down.

Offered only within `SABR_START_WINDOW_MS` (10s) of the item's start, because SABR asks for a media
TIME and cannot yet begin at an arbitrary offset. Hour-deep it would either fail slowly or, far worse,
"succeed" from the top and throw away someone's place. The guard is at the decision site rather than in
the wiring, so the rule is visible and unit-testable instead of resting on a lambda's good manners.

Proven on device, 2026-08-18: the 19-second clip went from `picture=rescued` (sound only) to
`picture=yes`, with SABR fetching the whole stream —
`itag 133 ended at 433081 — 433081B of 433081B (100%) over 3 fetches`.

## The UMP part table was wrong in 10 of 16 entries (2026-08-18)

`UmpPart`'s ids were written by hand and checked against nothing. Regenerated from `UMPPartId` in
`LuanRT/googlevideo`'s `protos/video_streaming/ump_part_id.proto`, ten of the sixteen were wrong.

The six that were right happened to be the ones that drive behaviour — `MEDIA_HEADER`, `MEDIA`,
`MEDIA_END`, the onesie pair, `LIVE_METADATA` — which is exactly why nothing ever played wrongly, and why
it survived. Everything it broke was diagnostic, in both directions at once:

* `NEXT_REQUEST_POLICY` (35) was labelled `STREAM_PROTECTION_STATUS` and is present on essentially every
  response, so `fetch #N was refused` was logged at WARN on healthy fetches — directly under the line
  saying how many bytes had just been kept. This repo's own evidence shows it: `301126B response, 256607B
  kept` immediately followed by `was refused`.
* The REAL `STREAM_PROTECTION_STATUS` is **58**, which the old table called `LAWNMOWER_POLICY` and left out
  of `REFUSAL_PARTS` entirely — so a genuine attestation refusal produced no refusal line at all.
* It also explains a false conclusion recorded in `ResponseSummary`: field 1 "reads 9000 then 8000, so that
  assumption was simply wrong". The assumption was right and the id was wrong — it was decoding
  `NextRequestPolicy`'s backoff milliseconds. At id 58, field 1 IS the status enum, and `status=3` (the one
  datum that proves the attestation wall) now reaches a report for the first time.

⚠️ **Reading older reports:** part names from before 2026-08-18 use the old, wrong labels. A report saying
`STREAM_PROTECTION_STATUS` almost certainly means `NEXT_REQUEST_POLICY`, and `SABR_ERROR` means
`FORMAT_INITIALIZATION_METADATA`. `ARefusalIsNotEveryResponseTest` pins both directions so this cannot
regress: a healthy media response is not a refusal, and attestation-required is.

## Four ways SABR faked the end of a video (fixed 2026-08-20)

All four were in the byte machinery that bridges SABR's media-time addressing to Media3's byte
addressing, and three of the four ended the same way: the person watching saw the video stop early
and **nothing anywhere said so**. Each now lands with a guard that was seen to fail against the old
code, and each is worth reading as a shape.

### 1. A stuck read reported the end of the video

`SabrStream.read` has two exits. The server going quiet sets `exhausted`, so `endedPrematurely`
(`exhausted && served < contentLength`) becomes true and `SabrDataSource` raises a fault the recovery
ladder can act on — that door was already guarded by `APrematureEndIsAFailureTest`. The **other** door
is the fetch budget running out with the network answering every time but never with the bytes at the
offset the reader is waiting at. That exit logged `STUCK` and returned empty **without recording
anything**, so `SabrDataSource` returned `C.RESULT_END_OF_INPUT`: ExoPlayer believed the video had
finished, the queue advanced, the ladder never ran, and no line in the next report said a video was cut
short.

A stall is now `lastReadStalled` — a fact about **one read**, deliberately not `exhausted`. Marking the
stream spent instead broke two things at once, both worse than the silence: `sabrStreamFor` hands one
stream to the player *and* to the queue's auto-downloader (which reads from byte 0 on the item that is
playing), so one unsatisfiable download read killed a track that was streaming fine; and a spent stream
is dropped by the cache, throwing away megabytes already fetched, every held segment and the whole
header map — making the next open the cold mid-stream one YouTube answers with no media.
`SabrDataSource.theEndOrAFault` now raises on either door, and a live stream — which states no length
and so can never be "premature" — reports a stall rather than a silent ending.

Guards: `AStuckStreamIsNotTheEndOfTheVideoTest` (5), `APrematureSabrEndIsNotTheEndTest`.

### 2. A warm stream could never rewind to byte 0

`aimAtByte` opened `if (from <= 0) return`, so a read at the very start was never aimed and
`playerTimeMs` kept whatever the last fetch left it at. On a **cold** stream that is right by accident;
on a warm one it is the units bug at the one offset the existing test could not reach — and warm is the
normal case, because `SabrDataSourceFactory` caches a stream per `videoId:itag`. Replaying a video just
watched, or downloading one that had played, therefore asked the server about where playback had reached
while the reader sat at byte 0: every returned byte was past the offset being read → stuck → a silent
end (bug 1) → 0 bytes.

Re-aiming the claim alone fixed only the *first* request of a rewind. The buffered ranges still
advertised the prefix this reader had already consumed, so the server did as it was asked and answered
with the segment *after* them. Both halves of the conversation have to be lowered together:
`furthestHeld` is lowered to the reader and `HeldSegments.forgetFrom` drops every segment reaching past
it.

Guard: `AWarmStreamCanRewindToTheStartTest` (5), including that a cold stream still opens at the
beginning and that a sequential continuation is still not re-aimed.

### 3. Discarded bytes inflated the claimed position

`storeMedia` set `writeAt[id] = offset + bytes.size` **before** the `if (offset < served) return 0`
that discards already-served bytes, and `advanceClaimedTime` derived the claim from
`writeAt.values.maxOrNull()`. So a resend extending past what we hold pushed the claim ahead of the
data — and a resend is not rare: 52% of every byte fetched, before buffered ranges were sent at all.
`remember` widened it further by recording `writeAt` for **every** header including the other track's
itag (unlike `HeldSegments.record`, which filters), so an audio conversation could claim the time of a
video byte, in a byte space that format does not even use.

Once the claim is ahead of the data the server correctly answers "you already have enough for that
time", `handleEmpty` reads that as an empty response and punishes it with a thirty-second skip: the
runaway fixed on 2026-08-18 through a second door. The claim now follows `furthestHeld` — the furthest
byte of *this* format actually **kept** — while `writeAt` stays a per-run write cursor, which has to
advance across discarded bytes or an interleaved continuation lands at the wrong offset. Two counters
because they answer two different questions.

Guards: `DiscardedBytesDoNotMoveTheClaimTest` (3), alongside `ClaimedTimeFollowsTheBytesTest`.

### 4. A network error was reported as "the server had nothing"

`SabrPostTransport` caught `IOException` and returned `ByteArray(0)` — byte for byte what a genuine
"you already have enough for that time" answer looks like. It never read `responseCode` and never read
`errorStream`, which is the only place a SABR refusal explains itself. The two call for **opposite**
responses: an empty answer means the server has nothing for this media time, so skipping the claim
forward is right; a failed request means we never asked, so only the request needs repeating. Conflated,
a Wi-Fi handoff cost a permanent thirty-second hole in the media, and four in a row ended the stream and
blacklisted SABR for that item for the rest of the session.

A failed request now throws, carrying the status, the error body's size and a printable summary of it;
`SabrStream.noteRequestFailed` counts it without spending the empty-response budget and logs **once per
read** rather than once per round trip (a refused connection fails in under a millisecond, so six
attempts arrived as six near-identical warnings). A 3xx is a failure too, deliberately:
`HttpURLConnection` does not follow a 307 on a POST, so the old code read the redirect's own body as a
SABR answer and skipped the claim.

⚠️ **This does not make an outage survivable, and the KDoc says so.** There is no backoff, so all six
attempts are gone before a tunnel ends; what the split fixes is the *claim*, which is no longer
corrupted by a failure. Waiting for the network is the recovery ladder's job — and there,
`recoveryReasonFrom` records a deliberate trade: a SABR stall outranks an unreachable network, so
walking into a tunnel ends a SABR item on the spot where an ordinary HTTP stream would have waited.

Guards: `ANetworkErrorIsNotAnEmptyAnswerTest` (6, against a loopback socket rather than a fake — the
defect is in what `HttpURLConnection` does on a 4xx), `AFailedRoundTripCostsNoMediaTest` (3),
`SabrStallOutranksTheNetworkTest` (4).

### What these fixes do NOT do

They make SABR usable within the first megabyte. They do not make SABR a route that carries a video to
its end, and the same-day measurement says nothing here could: every audio stream in an eighteen-stream
run stopped between 968840B and 990078B, after which the server answers with the initialization segment
and nothing else. See [../todos/sabr-stops-at-one-megabyte.md](../todos/sabr-stops-at-one-megabyte.md)
— the blocker is attestation — and
[../todos/sabr-as-a-chunk-source.md](../todos/sabr-as-a-chunk-source.md), which deletes this byte
machinery outright. They were landed first on purpose: step 5 of that plan must not be the thing that
fixes them, or no test ever saw them fail.

## Network health: a weak link is told apart from a good one (8 Dec 2026, [ADR 227](../adr/0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md))

`NetworkHealth` (`:core:data`) is the one answer to "how good is the connection right now": `GOOD`, `WEAK` or `NONE`, plus
metered. `NONE` is the raw "no validated connection". `WEAK` is judged by `LinkJudge` from the link's own bandwidth estimate
(under 1500 kbps) or two troubles in 120 s (a lost connection, an unreachable stream, a playback stall, a download that
failed on the network), and released only above 2500 kbps once no trouble has been seen for 60 s (11 Dec 2026: the code
let one trouble noted during the calm pass unnoticed, so a link could leave `WEAK` 30 s after a trouble; any trouble now
restarts the minute), so it does not flap. An estimate
the system does not report counts for nothing. Each change is logged as `dewidebug network health GOOD -> WEAK: [online=
metered= linkKbps= troubles= held= at=]`, and the diagnostics report carries `network.health`. Everybody who listens shares one
look every 15 s and at each change, and `network.looks` in a report says how many looks there were an hour (25 Dec 2026). The rescue, the downloader and
the stream message below read it; nothing else decides "weak".

**The rescue steps one height down on a weak link.** The ladder after the retries is now: the copy on the disk, **one height
lower (WEAK link, video, a lower height on offer; once per stuck point)**, SABR, the sound without the picture, move on.
It replays from the failed position at the next lower height (`PlaybackQueue.playCurrentOneHeightLower` ->
`VideoPlaybackLauncher.stepOneHeightDown`, the same ladder and per-video ceiling as the picture-stall step of ADR 204, minus its
frame-rate rung). `StreamRecovery` reports an unreachable stream, and `StallWatchdog` a stall it rescues, to the health as
evidence; a 403 is not reported, it says nothing about the link. Log: `dewidebug link is WEAK: stepped <id> down one height and
kept the place at <ms> [reason= spent= rescues=]`.

**A buffering freeze with plenty loaded is the decoder, and the device remembers it.** Media3 goes BUFFERING when the
decoder cannot keep up even with the bytes already in hand, and the sound freezes with it. When 10 s or more is loaded ahead
(`BufferingCause`: under 1 s ahead is the network, in between is unclear) the picture judge counts the pause as stall evidence
and steps down at once instead of pausing its window; the buffering line in the report now says
`[cause=the decoder, not the network (46 s loaded ahead)]` or the network's. The step is the same one a network cause takes
(`VideoPlaybackLauncher.stepDown`); a decoder-caused step also records a `DecodeLimits` entry for the codec family, rung and
speed band, kept 30 days in `SharedPrefsDecodeLimits`. The next video's starting rung is the per-video ceiling tightened by
those limits (`dewidebug device decode limit learned ...`, and `deviceLimits=` on every `whyThisQuality` line), so a 2160p60
AV1 that starved at 2x is not started at 2x again, while 1x is unaffected: playing faster halves the decoder's headroom, so a
failure at 1x also refuses 2x and a failure at 2x says nothing about 1x. A height picked by hand bypasses the limits. A
decoder cause is never reported to `NetworkHealth`.

**A picture nobody can see is not judged (11 December 2026, [ADR 204](../adr/0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md)).** With the player page closed or the app in the background the video has no surface, the decoder keeps decoding and drops or skips every frame, and the judge used to read that as a stalled picture: three step-downs in 24 s, each an audible rebuild, each teaching the phone a false `DecodeLimits` entry that then kept later videos at 144p. The judge now answers `NOT_WATCHING` while `PictureSurface` says the player has no surface (size 0x0), resets its window, and counts from nothing when the picture returns; the Pi deck is unaffected. Limits saved before the check are dropped once. Every picture-judge line shows `surface=`, and `arm` logs the picture it chose for the next item and why (`dewidebug <id> armed as ...`).

**A stream that lost its connection says so (9 December 2026, [ADR 227](../adr/0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md)).**
The place was already kept (`StreamRecovery` waits for the network and resumes at the failed position); now the wait shows
on the progress strip as "⏸️ Lost the connection: holding your place at 12:34, resuming when it's back", with Cancel, and a
toast "▶️ The connection is back: resuming at 12:34" when it ends. Cancel stops the wait and leaves playback stopped where it
was. It appears only when there is no connection (a failure with one already there has no wait to show), after the strip's
one-second grace. Phone video and sound share this path; the Pi's targets have none of their own to report. Log lines:
`dewidebug stream unreachable at …ms — waiting for a network [connected= shown=]` and `dewidebug the wait … was stopped from
the strip`. Tested by `AStreamThatLostItsConnectionSaysSoTest` and `HoldingThePlaceShowsOnTheStripTest`.

## A stream the server holds back: the next rescue uses another route, and the link is not blamed (11 December 2026, [ADR 231](../adr/0231-a-stream-the-server-holds-back-is-a-fact-about-its-route.md))

Report 20261211T190737: the signed-in TV client's URLs dripped at 29-102 KB/s on a 67 Mbit/s link, both stall rescues
re-resolved through the same client, and two stalls turned the network health WEAK. What happens now:

- **Noticing.** A range that still drips after both ADR 33 re-asks (`DripWatch.throttled()`) is reported by `ChunkedDataSource`
  to the shared `ThrottleLedger` (`:lib:common`), once per range, as `dewidebug range still dripping after 2 re-asks, so the
  server is holding this stream back, not the network`. The ledger keys a stream on its file id, expiry and `c=` client and
  counts it once: `playback.throttledStreams` and `playback.throttledStreams.<client>` in the report's counters.
- **Remembering, per item.** `ThrottledRoutes` (`:core:video`) knows which route served each item (`SIGNED_IN`, `EXTRACTION`,
  `SABR`) and which URLs it handed out. A ledger report on those URLs marks that route throttled for that item for 15 minutes,
  but only when the link estimate is at least 2500 kbps (`LinkJudge.linkIsFast`); a drip on a slow or unknown link blames
  no route (`dewidebug ... is not blamed on its route: the link estimate is ...`).
- **Choosing.** `VideoResolver.extractAndCache` skips a throttled route and never serves its cached or stored answer. After
  the signed-in TV client comes yt-dlp extraction, then SABR (`resolveAsRescue`: capped at 1080p30, and not where SABR has
  stalled), then it gives up on the item with the reasons. Each choice logs `route chosen after a throttle: <route>, because
  <client> was held to ~N KB/s Ms ago` and counts `resolve.afterThrottle.signed_in|extraction|sabr|gaveup`. The memory is per
  item: the next item still starts on the TV client.
- **Health.** `JudgedNetworkHealth` does not note a `PLAYBACK_STALL` when the ledger blamed the server in the last 120 s and
  the link estimate is fast; every stall logs `dewidebug network trouble PLAYBACK_STALL [NOT ]counted against the link
  [serverBlamed= linkKbps= fastFrom=]`, and `network.stallsBlamedOnTheServer` counts the excused ones. A lost connection or an
  unreachable stream still counts.
- **Report.** The state block now carries `playback.decodeLimits` (the learned limits and which apply at the current speed).
- Tests: `AThrottledRouteIsNotAskedAgainTest` (6), `AThrottledStreamIsNotAWeakLinkTest` (4),
  `ADrippingStreamTheServerKeepsHoldingBackIsReportedTest` (4), `ThrottleLedgerTest` (4), and the `decodeLimitsExplained`
  test in `AStalledPictureStepsDownTest`.
- Not proven: that yt-dlp's URLs for the same video are served freely on that phone (the next report's
  `route chosen after a throttle` lines will say), and the `ChunkedDataSource` to ledger hand-off is covered only through
  `DripWatch.throttled()` and the ledger, not through a socket.

## No picture on screen: the video track goes off (11 December 2026, [ADR 204](../adr/0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md))

With the player page closed or the app in the background the service no longer decodes (or, with separate video and audio
streams, fetches) a picture nobody sees.

- **When.** No video surface for 3 s (`HiddenPictureGate.GRACE_MS`), the local player in use, an item with a picture, a stream
  with a video track. A new item restarts the 3 s. A surface returning, a hand-over to a cast, Pi or TV target, or an
  audio-only item puts the track back at once.
- **How.** The one switch Listen mode already used (`TRACK_TYPE_VIDEO` disabled in `TrackSelectionParameters`), now behind
  `VideoTrackSwitch` for both reasons. `HiddenPicture` in the service reacts to the player's surface-size, track and parameter
  callbacks and one timer; nothing runs per frame.
- **What the app sees.** `hasVideo` stays true while the picture is parked (`picture_parked` in the session extras), so the
  screens that attach the surface still appear; the report carries `playing.pictureParkedOff`.
- **The picture judge** does not count the off time (it reads `NOT_WATCHING`, and its window resets at each switch).
- **In a report.** `video track off: no surface for Nms [item= casting=false pip=... positionMs= ...]`, `video track on: <why>`,
  `video track on: the first picture frame came Nms after the switch`, `picture parked=true|false for the app`.
- **Not proven on a device:** the battery and heat saved, the join when the page reopens, picture-in-picture, and whether the
  switch makes the player report a brief buffering.
- 🐛 **With the track off, Play went back to 0:00 — fixed 17 December 2026 ([ADR
  245](../adr/0245-a-resume-rewind-lands-on-a-keyframe-only-while-a-video-track-plays.md)).** Dewi: *"it randomly goes back to
  the start of the item"* (reports 0.1.1076 and 0.1.1079, seven times). The resume rewind's keyframe seek took its sync
  points from the side-loaded subtitle part of the merged source, the first part still enabled once the video was off, and
  that part's only sync point is at 0. The rewind now lands exactly while the track is off (`rewindSeekFor`), and the
  unasked rewind guard puts back a seek the player adjusted to the start of a seekable item, once, with an exact seek. In a
  report: `resume rewind to Nms, landing exactly: the video track is switched off ... [videoSelected=false
  videoSwitchedOff=true]`, and, if the guard ever acts, `the player sent <id> back to 0ms by itself ... (a seek adjusted to
  the start: ...) -> putting it back with an exact seek` with `playback.unaskedRewinds.seekAdjustment`.

## A look-ahead never keeps a SABR answer (24 December 2026)

`VideoResolver` keeps no SABR result, because a kept one is read back before the `sabrPlayback` setting and the resume check
are asked. `prefetch` kept whatever `resolve` returned, so a look-ahead that fell back to SABR broke that rule. Every ordinary
route (extraction, the player response, the stored lookup) already keeps its own answer, so `prefetch` no longer keeps
anything itself. The cost: a video only SABR can serve is looked up again when it is played. Test: `ARescueIsNotCachedTest`.

## The picture fits the link (2026-12-28, [ADR 314](../adr/0314-the-picture-follows-what-the-link-carries.md))

A phone that YouTube had slowed down was given YouTube's HLS list with 1080p60 pinned, on a link that carried a fraction of it.
Now the picture steps down, with a message, on the first stall with nothing in hand when it needs more than three quarters of the
measured speed, and else on the second. The next videos open lower too, but only for 10 minutes after a stall and only when they
do not fit. A low speed alone lowers nothing. The next start goes back up once the link carries it, but a play that was lowered
stays low to its end ([todo](../todos/the-phones-picture-does-not-climb-back-mid-play.md)). A quality picked by hand is left
alone. `LinkCeilings` decides at the start, `LinkStallStepper` after stalls, and both ask `LinkCarries`; `PictureCeilings` keeps
the link's ceilings apart from the picture judge's. Logs: `… starts at …p or lower, not …: the link measured …kbps`, `the link's
ceiling …p is dropped`, `linkCeiling=` in the line that says why a quality was chosen, and `stays as it is though …: …p was
picked by hand`.
