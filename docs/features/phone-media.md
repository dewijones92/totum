---
title: 📱 On this phone, and Google Photos picked into it
kind: feature
area: library/playback
status: built (ADR 176); video, audio and photos checked on totum-api35; Show on a screen (a browser on the TV or PC opened on the phone's screen page) finished 2026-11-20; files and photos sent to the Pi's targets over the home Wi-Fi built 2026-12-04 (ADR 215) and covered by JVM tests only, not yet tried on a real Chromecast, TV, speaker or browser; Google Photos tested only against a mock Google, with the Google side in production since 2026-12-04; the sign-in listener's IPv6-loopback bug fixed the same day (a real sign-in on the Pixel not yet proven)
updated: 2026-12-29
---

# 📱 On this phone

Decision and reasoning: [ADR 176](../adr/0176-on-this-phone-is-a-source-behind-the-one-player.md), and
[ADR 215](../adr/0215-phone-files-and-photos-go-to-the-pis-targets-over-the-home-wi-fi-from-a-keyed-address-on-the-phone.md)
for sending them to the Pi's targets. An icon
in Library (**📱 On this phone**, [ADR 342](../adr/0342-one-list-of-totums-parts-each-one-like-its-own-app.md)) opens a page with four tabs.

## What it does

- **🎞️ Videos and 🎵 Audio** on the phone (Movies, Music, Recordings, Downloads, DCIM videos, anything in MediaStore) are
  listed a hundred at a time, newest first, with search (by name; a song's artist and album too), sort (Newest, Oldest,
  A to Z, Longest, Largest) and a chip per folder. Tapping a row plays it through the one player: the queue, groups, skip
  silence, boost, speed, resume, stats, Listen and Watch, sleep fade and the phone's own casting all apply, because the
  item is a file handle exactly like a download. Songs the phone tags as music are music; audiobooks are audiobooks; a voice
  recording is talk and keeps skip silence and speed.
- **🖼️ Photos**: a grid and a viewer (swipe, pinch, double-tap, a ▶️ slideshow every 3, 5 or 10 s that keeps the screen on).
  **🖥️ Show on a screen** lists the browsers that have opened the phone's screen page (a TV's or a PC's) and mirrors the
  photo on view to the one you pick, slideshow included, until **⏹️ Stop showing** or the screen goes; with no screen open
  the viewer says how to get one. The same menu lists the Pi's TVs, Chromecasts and browsers (not speakers) while the phone is
  on the home Wi-Fi, and picking one shows the photo there as a still. The nearby device the phone is connected to is in it too (not a Chromecast,
  not a speaker, ADR 323). What played there waits, paused at its place, and comes back when the photo is put away.
- **☁️ Google Photos**: **➕ Pick from Google Photos** opens Google's own picking page in the browser; what you choose is
  copied onto the phone (⬇️ on the progress strip, Cancel, a result) and shows in the same grid and, for videos, plays like
  any file. Until the build has a Google client it says "⚙️ Google Photos needs one-off setup" and does nothing.
- **Permissions** are asked for on the page, by a button, never at launch: allowed, **partial** ("only the photos and videos
  you chose": ➕ Choose more, which since 25 Dec 2026 shows the new ones and their folders at once), or refused (then ⚙️ Open Settings). Each tab is judged on its own kind.
- **Consistent with the rest of the app:** a phone row shows no follow mark, no Download and no Add to group; a song tagged
  as music looks like music everywhere.
- **Sent to the Pi's targets, home Wi-Fi only (ADR 215).** Play on…, Send to… and a selected device take a phone video or
  song like any other item: the phone serves the file at a private keyed address (`/p/<token>/media.<ext>`, good for 6 hours
  after its last use) and the Pi fetches it, so the phone must stay on the home Wi-Fi and awake enough to answer; it holds its
  wake and Wi-Fi locks while a target is fetching and lets go after 10 quiet minutes. Away from home the play is refused with
  one line, "📱 Only while this phone is on your home Wi-Fi", and plays on the phone instead. A video to a TV keeps its picture.
  Only sound, video and pictures of a known type are shared, and only from shared storage or the app's own media folders
  ([ADR 276](../adr/0276-each-media-controller-gets-the-commands-it-has-a-button-for-and-a-phone-file-is-shared-by-its-folder-and-its-type.md)).
- **Photos on the Pi's screens.** A photo can be shown on a Chromecast or TV (as an image) and on a browser target (from the
  phone's address); a speaker refuses it with a shown reason ("a photo needs a screen, and this is a speaker") and plays the
  rest of a mixed queue. DLNA, Kodi and AirPlay refuse it ("this kind of screen cannot show a photo from Totum yet"). A photo
  queued with another item stays up 10 seconds (it can be 10 to 15, the deck checks every 5) and the last one stays until Stop.

## Google Photos: what Dewi has to do once

Totum's other Google sign-ins cannot carry the Photos Picker scope (the TV device-code flow only allows email, openid,
profile, drive.file, drive.appdata and the two YouTube scopes; the Drive backup signs in to nothing), so it needs its own
OAuth client:

1. https://console.cloud.google.com, choose or create a project (say "Totum").
2. **APIs & Services → Library**, search **Google Photos Picker API** (not "Google Picker API") and **Enable**.
3. **OAuth consent screen / Google Auth Platform**: app name Totum, your email, audience **External**, add your own account as a
   **Test user**.
4. **Data access → Add or remove scopes**: `https://www.googleapis.com/auth/photospicker.mediaitems.readonly`.
5. **Credentials → Create credentials → OAuth client ID → Desktop app**. Copy the Client ID and Client secret.
6. In `~/.gradle/gradle.properties`: `totum.photosClientId=…` and `totum.photosClientSecret=…`; rebuild. For the released
   APK add the GitHub Actions secrets `TOTUM_PHOTOS_CLIENT_ID` and `TOTUM_PHOTOS_CLIENT_SECRET` (the release step already
   passes them). Never commit them: the repo is public.
7. Done 2026-12-04: the consent screen is **In production**, with a home page and a privacy page at
   https://dewijones92.github.io/totum/ (the `gh-pages` branch). The app is unverified, so Google shows its warning screen
   once when someone signs in; refresh tokens no longer expire weekly.

The first real run (tap ➕ Pick, sign in in the browser, choose two photos and a video, come back) is the check nobody has done.

### The sign-in and the browser trip (4 Dec 2026)

Dewi's first real run on his Pixel ended with Chrome on `ERR_CONNECTION_REFUSED` at `127.0.0.1:<port>/?state=…&code=…`
([ADR 176](../adr/0176-on-this-phone-is-a-source-behind-the-one-player.md), the sign-in section):

- **The listener now sits on `127.0.0.1`, the address Google is told to redirect to.** It used to bind whatever loopback
  Android prefers, which is `::1` on a phone with IPv6, so Chrome's `127.0.0.1` was refused (seen on the emulator).
- **While you pick, Totum holds the process.** From the tap until the pick ends a notification says "🔐 Signing in to Google
  Photos…", then "🌐 Waiting for your choice in Google Photos…", then "⏳ Working with Google Photos…", with **Cancel**; Android cannot
  freeze the listener that is waiting for Google's redirect while Chrome is in front.
- **The wait is 10 minutes**, and the listener keeps accepting connections until it gets the real redirect, so a browser that
  opens an empty speculative connection (or asks for the icon) no longer uses it up.
- **If the app is killed anyway**, the tab opens next time on "❌ Sign-in didn't finish; tap to try again" (naming the step
  that was running) with a **Try again** button, once; it is never silent. A failure card shows ONE emoji: "❌ " is added only to
  a reason that carries none ("🚫 Google sign-in came back with the wrong state; try again" was drawn as "❌ 🚫 …";
  `reasonWithOneEmoji`, ADR 43).
- **The log answers "why did it refuse?"**: port opened, browser opened, app to the background and back, each connection (path
  and query keys only), the redirect's arrival or why none came, and the listener closing with how long it was open and why.
  Search a report for `sign-in listener` and `google-photos`.

## Add files, Open with, Share and Copy to the Pi (12 Dec 2026, ADR 244)

- **➕ Add files** at the top of the page opens the system picker (audio and video, several at once); **Open with** and **Share** of an
  audio or video file to Totum do the same through `MainActivity.handleSharedFiles`. `PickedFiles` makes the same item the list makes
  (found in place by media id, storage document path, or a single name-and-size match), never a copy; a file Totum cannot reach or read,
  or that is not audio or video, is refused with the reason. A result sheet offers Play (Now, After this one, End) and Add to playlist.
- **📤 Copy to 🏠 Pi** on a phone audio or video row uploads the file through the existing upload path under a Pi-safe id (no phone path),
  within the Pi's room limit, on the progress strip and in a notification, and leaves the phone's file where it is. See
  [local playlists](local-playlists.md).
- Status: JVM tests only; the picker, the manifest filters and a real upload have not been tried on a device.

## Files

| Piece | Where |
|---|---|
| Picked and shared files, the sheet | `core/data/…/data/phone/` (`PickedFiles.kt`, `SharedFiles.kt`), `app/…/phonemedia/` (`AddedFiles.kt`, `AndroidPickedFileLocator.kt`, `AndroidPickedFileDescriber.kt`), `app/…/ui/library/AddedFilesAsk.kt`, `AndroidManifest.xml` filters |
| Copy to the Pi | `core/domain/…/HomeFile.kt` (`HomeFileIds`, `phoneFileForThePi`), `HomeDownloads.sendPhoneFile`, `PhoneUploads`, `ui/common/HomeActions.kt` |
| Ids, entries, the playable mapping, the picture rule | `core/domain/…/PhoneMedia.kt`, `Picture.kt`, `Playable.kt` (`toPlayableOrNull`), `Following.kt` |
| MediaStore query plan, row mapping, access state machine, paging browser, in-memory source | `core/data/…/data/phone/` (`MediaStorePlan.kt`, `PhoneMediaAccess.kt`, `PhoneMediaBrowser.kt`, `InMemoryPhoneMedia.kt`) |
| Google Photos copies | `core/data/…/data/phone/ImportedPhoneMedia.kt` |
| Google sign-in (PKCE + loopback), Picker API, the pick state machine, the pick marker | `core/data/…/data/phone/google/` (`GoogleOAuth.kt`, `PhotosPickerApi.kt`, `GooglePhotosPicker.kt`, `PickMarker.kt`) |
| ContentResolver adapter, permission state, thumbnails, Android sign-in and browser | `app/…/phonemedia/` |
| The foreground hold while a pick runs, its notification, the marker in preferences | `app/…/phonemedia/` (`PickKeepAlive.kt`, `GooglePhotosKeepAliveService.kt`, `SharedPrefsPickMarker.kt`, `GooglePhotosPicks.kt`); `app/…/downloads/HoldBook.kt` |
| Screens | `app/…/ui/library/` (`PhoneMediaScreen`, `PhoneMediaList`, `PhoneBrowse`, `PhotoGrid`, `PhotoViewer`, `PhotoScreens`, `GooglePhotosTab`, `PhoneMediaTile`) |
| Photo on a screen | `core/cast/…/SharedFiles.kt` (was `SharedPictures.kt`), `CastStreamServer.sharePicture`, `screen.html` (`show`, with a `direct` flag), `PlaybackController.showPictureOnScreen` / `clearScreen`, `PcScreens`, `app/…/phonemedia/ScreenPictures.kt` |
| Phone files to the Pi | `core/data/…/data/targets/PhoneFiles.kt` (`PhoneFiles.share`, `StillPictures`), `CastStreamServer.shareMedia` and the `/p/<token>/media.<ext>` route, `PlaybackController.sharePhoneFile` (the service's `ACTION_SHARE_FILE`), `app/…/targets/PhoneFileSharing.kt` (the home Wi-Fi test), `TargetsRepository.queue` (the one rewrite), `PhotoScreens` (the viewer's Pi targets) |
| Photos on the Pi | `PhoneMediaEntry.toStillOrNull`, `PlayRequest.still`, `TargetDeck` (`dwellLocked`, the photo refusal), `ChromecastPlayer` (`playStill`, `showsStills`), `BrowserControl.load` (an image becomes a `show`), `PyCastControl.showsStills` |

## Tests

See [the coverage map](../tests/_index.md): `:core:domain` `PhoneMediaTest`; `:core:data` `MediaStorePlanTest`,
`PhoneMediaAccessTest`, `PhoneMediaBrowserTest`, `ImportedPhoneMediaTest`, `GoogleOAuthTest`, `GooglePhotosPickerTest`,
`LoopbackRedirectTest`, `PickMarkerTest`; `:app` `GooglePhotosPicksTest` (the hold), `WhereTheAppIsDuringAPickTest`, `HoldBookTest`; `:app`
`TargetsRepositoryTest` (at home a phone file is sent at its keyed address, away it is refused with the one line and plays here, an unknown verdict is allowed, a failed share refuses, Play on… never falls back), `PhoneItemsAreShownTest`, `ScreenPicturesTest`; `:core:data` `PhoneFilesTest`; `:core:domain` `PhoneMediaTest` (stills); `:core:cast` `SharedPicturesTest`, `SharedMediaTest`, `SharedPortTest` (the bound-port bug, seen red first), `ScreenLinkTest` (a show command, the direct flag); `:cli` `TargetDeckStillTest`, `ChromecastPlayerTest`, `BrowserControlTest`, `SoundFilesTest`; instrumented `PhoneMediaPlaybackTest` (a pushed
video, a song, speed and place, 330 photos paged) and `PhoneMediaScreenTest` (the tabs, search, permissions in each state,
the viewer and slideshow, Google needing setup).

## Owed

- Trying phone files and photos on a real Chromecast, TV, speaker and browser, and photos on DLNA, Kodi and AirPlay:
  [todo](../todos/phone-media-follow-ups.md).
- Phone items in search results; removing a Google Photos copy from the viewer.
