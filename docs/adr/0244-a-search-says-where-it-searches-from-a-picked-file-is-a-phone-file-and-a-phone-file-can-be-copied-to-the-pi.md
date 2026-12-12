---
title: A video search says where it searches from, a picked or shared file is a phone file, playlists take any of them and a phone file can be copied to the Pi
kind: adr
status: accepted
updated: 2026-12-12
---

# 244. A video search says where it searches from, a picked or shared file is a phone file, playlists take any of them and a phone file can be copied to the Pi

- Status: Accepted
- Date: 2026-12-12 (wave F, pack F10; the number is the pack's working number and the orchestrator renumbers if it clashes)
- Extends: [ADR 176](0176-on-this-phone-is-a-source-behind-the-one-player.md) (a phone file is an item behind the one
  player), [ADR 215](0215-phone-files-and-photos-go-to-the-pis-targets-over-the-home-wi-fi-from-a-keyed-address-on-the-phone.md)
  (what "no uploads" covered), [ADR 110](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md) (the Pi's downloads and the one upload path)
- Source: Dewi, 2026-12-12: *"When I search for 'five hungry ants' within our app, I get different search results to when I do it in
  Chrome on YouTube"*, and, on phone files: *"Sometimes there are offline audio files on my phone. I'd love to be able to create
  playlists from any file on my phone or anything in Totum ... which act like a group within the current queue ... Also, maybe if I add
  audio files to Totum I have an option to move them to the Raspberry Pi so I can play them on other devices with our app."*

## 1. A video search sends hl and gl and presents a current website client

### What was measured

`SearchRequestBodyTest` reads the JSON that leaves the client (a MockWebServer, no live YouTube). Against the code before this
change, the anonymous (WEB) body and the signed-in (TVHTML5) body both carried a `clientVersion` of `2.20240726.00.00` and **no `hl`
and no `gl`**; six of the seven first assertions failed. A browser on YouTube always sends both, plus a current version.

### Decision

- `YouTubeLocale.of(Locale)` makes the two fields from the device locale. **`gl` always follows the device country** (two capital
  letters, else left out). **`hl` follows the language only when it is English** (`en`, or `en-GB` when the country is known): the
  result parsers read English relative dates and counts (`PublishedAge`, `looksLikePublished`), so asking for German would make every
  published date unreadable. This narrows "send hl from the device locale"; it changes nothing for an en-GB phone, and it is the line to
  move if a non-English UI is ever added.
- Both search shapes (anonymous WEB, signed-in TV) and every page of them send the same two fields.
- A search presents `InnerTubeClient.WEB_SITE_CLIENT_VERSION` (`2.20260708.00.00`, the newest website version seen live in this
  repo; `VisitorId` already sent it, so the two now share one constant). `WEB_CLIENT_VERSION` (`2.20240726.00.00`) stays: `SabrClientInfo.WEB` attests
  as that exact string and the player requests use it, so moving it would change playback.
- The order is unchanged: the signed-in TV search first, then the anonymous WEB search, then (in `FallbackSearchSource`) yt-dlp. All
  still run behind the one politeness gate.
- Each search logs one line: which client answered, `signed_in=`, `hl=`/`gl=`, the result count, whether more pages follow, and why the
  signed-in search was not used. A fall back to yt-dlp logs why (failed with the reason, or found nothing) and what the fallback gave.

### What this can and cannot make match (honest)

It can make the **request** look like the website's: the right language and region, a current version. That removes the most likely
reason for a different ranking of an unpersonalised query.

It cannot make the results **identical** to Chrome's, and nothing here should be read as a promise that it will:

- Personalised ranking comes from the signed-in **WEB** session (its cookies and watch history). Totum signs in with the TV device-code
  OAuth, which is the only identity a bearer token is accepted for, and the TV client's search is a different ranking from the website's.
  The anonymous WEB search has no history at all.
- Results also vary with the IP-derived location, YouTube's experiments and the time of day.
- The parser keeps only video renderers: shelves, channels, playlists and "people also watched" blocks in the website's results are
  dropped, so a list can be shorter or ordered differently by design.
- The website's real request could not be captured here (no live YouTube in tests, and no use of Dewi's account), so the body is pinned to
  the known shape rather than copied from a capture. The search `params` filter the website sends for an unfiltered search is **not**
  sent, because it could not be verified. `2.20260708.00.00` could not be confirmed against live YouTube.

Verify on the phone: search "five hungry ants" and read the `video search answered by` line in a report (client, `signed_in=`, hl, gl,
count).

## 2. A picked or shared audio or video file is a phone file (the one seam of ADR 176)

- **Add files** on the 📱 On this phone page opens the system document picker (audio and video, several at once); **Open with** and
  **Share** of audio or video to Totum arrive through manifest filters (`VIEW`, `SEND`, `SEND_MULTIPLE`) and `MainActivity.handleSharedFiles`,
  which runs before the link handling and respects `ShareArrival` (a replay is ignored and logged).
- `PickedFiles` (`:core:data`) turns each into the **same `PhoneMediaEntry`** the list builds, so the id, the `File`-path play handle and
  everything keyed on them (queue, groups, skip silence, casting, "Copy to the Pi") work unchanged. It finds the file's real path through
  the media library (its media id, else its storage document path, else a single name-and-size match) and asks to keep read access.
- **No copy is made on the phone.** A file that cannot be reached as a path (a cloud provider's file, an app-only folder), that Totum is not
  allowed to read, or that is not audio or video, is **refused with the reason**, shown in the sheet and logged (authority only, never
  the whole address).
- The work shows on the one progress strip (a `TASK`), and the result sheet offers **Play** (the Now, After this one, End chooser) and
  **Add to playlist** through the existing picker.

## 3. Playlists

A local playlist already stores any `PlayableItem`, and `rememberPlaylistPicker` already maps a `MediaItem` through
`toPlayableOrNull`, which handles phone ids; so a playlist takes a phone file or any Totum item with no new storage. **Add files** on a
playlist page puts the picked files straight into that playlist. A playlist plays as a `QueueGroup` (its id and name) through
`placeAll`; `LocalPlaylistWithPhoneFilesTest` pins that with a phone song, a phone film and a web video in one list.

## 4. Copy a phone file to the Pi

- Reuses the one upload seam: `PhoneUploads.send` → `HomeJobsApi.upload` → `PUT /files` → `UploadReceiver` → `adopt`, with the Pi's room
  limit (`uploadLimitBytes`, the Pi's free space less its floor), the one progress strip (`HOME_UPLOAD`), the notification, and a ✅ or ❌ at the end.
  The sizes and the time the copy took are logged.
- **Copy, not move**: the phone keeps its file, always. This is Dewi's "an option to move"; copy was chosen because a move deletes a file
  nobody else holds, and `HomeDownloads.sendFromPhone(move = true)` already shows how it would be added if he asks for it.
- The Pi gets a **Pi-safe item**, not the phone's: id `home-file:<audio|video>:<16 hex of a SHA-256 of the phone path>`, the title, maker, length and kind,
  and no path, no thumbnail address. The `phone:` id means "on this phone" on every device, so it must not be what the Pi stores. The same
  file copied twice is the same id, and a file the Pi already has is reported ✅ without sending again.
- The row menu offers the action as **📤 Copy to 🏠 Pi (keep it on 📱 Phone too)**, the same words as for a download.

### What it does not do (open)

- The file is stored by the Pi's downloads like any adopted file, with the extension the Pi names it by, not in Jellyfin's music library
  (Dewi's 3 Dec decision that copies also go there is still open: no folder shape, scan or tags are written).
- The phone's own row does not yet show that the Pi has a copy (the Pi item has another id), and a queue that contains the phone id still
  stays on the phone for the Pi's targets (ADR 215 serves it from the phone).
- Two files with the same bytes at different paths are two Pi items.

## Amendment to ADR 215

"No uploads: the phone serves, the Pi fetches" is true of **playing a phone file on a target** and stays true there. It is not a rule
against **Copy to the Pi**, which Dewi asked for on 12 Dec 2026 (words above) and which uses the existing upload path.

## Tests

`SearchRequestBodyTest`, `YouTubeLocaleTest`, `FallbackSearchSourceTest` (the request bodies and the logs); `PickedFilesTest`,
`SharedFilesTest`, `AddedFilesTest` (picking, sharing, refusals, the strip); `LocalPlaylistWithPhoneFilesTest`; `HomeFileTest` and
`SendPhoneFileTest` (the Pi-safe id, no path leaves the phone, the room limit, "already there", the logs). Not run on a device: the system
picker, the Open with and Share filters, a real Pi upload.
