---
title: Google Drive backup
kind: feature
status: built 2026-10-15 — verified on the emulator against a local folder, the fresh-phone restore included (2026-12-17); not yet seen with Google Drive on the phone
area: backup
updated: 2026-12-29
---

# Google Drive backup

Dewi, 2026-10-14: *"a backup to Google Drive option that backs up everything except files and my queue … prompt
me … be able to restore from it as well."* Decisions in [ADR 53](../adr/0053-google-drive-backup.md).

- **What:** the existing backup (`BackupService`): podcast subscriptions, playlists, positions and played marks,
  settings, pins and Recently (both carried in the settings map, `pins.v1` and `recent.v1`), plus groups and play
  history, new in this change. Not downloads, not the queue (`create(includeQueue = false)`), not stats, Exsurge or
  the YouTube token. YouTube subscriptions live in the account.
- **Also (2026-11-06):** the bedtime settings, the work-app quiet groups, the recorder's choices and the daily alarms
  (definitions only), as keys of the settings map (`bedtime.v1`, `workapps.v1`, `recorder.v1`, `dailyalarms.v1`). Restore
  puts bedtime and recorder choices back as saved; work-app groups and alarms are merged (see
  [ADR 53](../adr/0053-google-drive-backup.md)) and the alarms re-scheduled.
- **Also (2026-12-08, ADR 226):** the cancel memory (ADR 218): the ids of downloads you cancelled, as
  `cancelledDownloads` (optional, so older files read as none and no version bump). A restore adds them to this phone's
  own (nothing is removed), so a restored queue does not fetch again what you stopped. A change to the memory triggers a
  backup like any other signal (`"cancelledDownloads"` in `changes()`). A restored cancel is forgotten the same way as
  any other: when its item leaves the queue the sweep saw it in, or when you ask for it again.
- **Also (2026-12-17, [ADR 53](../adr/0053-google-drive-backup.md) amendment):** twelve settings that had been added
  since without a decision, found when a fresh-phone restore did not bring back a 1 GB daily mobile-data limit:
  the daily mobile-data limit (`dataLimitMb`), the weekly queue tidy and its age (`tidyQueue`, `tidyAfterDays`), the
  silence mode, the repeat mode, sending reports home and the report gesture, copying home downloads on Wi-Fi
  (`copyHomeOnWifi`), the remembered download choice (`downloadChoice`: ask, sound, best video or a capped video) and
  place (`downloadPlace`: ask, phone or home), the feed filter (`mediaFilter`) and the home server's address
  (`homeServerBase`). They are optional keys, so an older backup restores and leaves these at the phone's own values.
  **The home server's token is not carried:** sign in to the home server again on the new phone. A restored address
  keeps the new phone's own Prowlarr key and drops a sign-in at another address, a blank address is never restored,
  and an address equal to the phone's own is not rewritten (that would pin the release's built-in host). Until you sign
  in, a restored "home" download place sends downloads home without asking and the home server refuses them; the restore logs a warning when that is the case.
- **Also (2026-12-25):** the playback speed, skip silence and the volume boost, as `player-choices.v1`. A phone that has chosen its own
  keeps it; the restore only fills in what was never chosen there ([ADR 53](../adr/0053-google-drive-backup.md), last amendment).
- **Also (2026-12-29, [ADR 343](../adr/0343-a-label-says-who-talks-and-what-is-a-clip-and-who-says-so.md)):** the labels you set by hand,
  on an item or for a whole channel or show, as `labels` (optional, no version bump), with a change signal of the same name. A restore adds
  them; an answer this phone was given by hand stays. Labels read from a feed or a video are not in it: they are read again.
- **Not in a backup, by decision (2026-12-17, Dewi):** the home server's token (`homeServerToken`) and the Prowlarr API
  key (`prowlarrApiKey`), because they are secrets and never go in a file on Drive (the same reason `BackupCodec`
  strips the old `totumToken` from links, below), and the SABR playback switch (`sabrPlayback`), an experiment that
  belongs to one device. `PreferenceBackupTest` pins that every other setting is in the backup, so a new setting fails
  it until someone decides.
- **Not in a backup (transient):** a work-app group's pause in progress, bedtime's "off for tonight", an alarm's state
  for today, the recorded "Show taps was switched on by us" value and the snoozed notification keys.
- **Not in a backup, by decision (2026-11-07, my call, found by the end-of-batch review):** trip mode's settings
  (`totum_trip_mode`: an armed departure moment and its per-group choice) and the colour each home target was given
  (`totum_target_colours`). A trip's departure is a single moment, so a restore onto another phone would arm a trip it
  is not on; a target's colour was then only the one this phone picked on first sight of the target (the targets
  themselves come from the Pi), so losing it just picked again. Putting either in needs a `withX` settings wrapper
  beside the others and a change flow in `Extras.others`, both call-site only; it was not done because neither has a
  reason a restore should bring it back. **Colours changed 2026-12-11 (ADR 170, wave E pack K1):** a device's default
  colour now comes from its name, so there is nothing to lose, but the colours Dewi *chose* are deliberate, so they are
  in the backup as `target-colours.v1` (a JSON map of device id to colour) with a change flow `target-colours`; a restore
  adds choices for devices this phone has not recoloured and never replaces one it has. Trip mode is still not in a backup.
- **Where:** a location chosen through Android's picker. A **folder** holds `totum-backup-latest.json` plus one
  `totum-backup-YYYY-MM-DD.json` a day, the newest 7 kept. **One file** (for when Drive will not let a folder be
  chosen) holds the latest, and the 7 daily copies are kept on the phone. Both phones can share one location.
- **When:** `BackupScheduler` backs up 30 s after changes settle, and at most 5 min after the first unsaved change
  while things keep changing. When **only places** change (listening saves one every 5 s, so it never settles) the longest wait is
  **30 min** (2026-12-25); a pause or the end still writes 30 s later. An hour of listening is 2 whole backups, not 12. The
  code does not look at the network: on mobile data a backup is handed to Drive all the same. Signals: subscriptions, playlists (a playlist edit that leaves
  its item count unchanged, such as a reorder, waits for the next change), positions, groups, history, pins,
  Recently and settings. It runs on IO.
- **The newest place wins (2026-12-24, [ADR 262](../adr/0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md)):** a place or finished mark the phone saved after the file's
  stays, and the result says "kept N newer places". Marking an item unplayed leaves no time to compare, so the file's place
  comes back.
- **Restore** merges: nothing on a phone in use is removed (on a phone that shows no use at all, a ready-made alarm the backup shows was
  deleted is left out, see [daily alarms](daily-alarms.md)), groups gain missing members, history gains missing items,
  and pins and Recently gain missing entries.
- **Prompt** at every launch until set up or "Don't ask again" (hidden under instrumentation). On a phone with no
  history and no playlists it offers a **restore** instead: choose the folder (or the file) the other phone backs
  up to; Totum restores the latest and keeps backing up there.
- **A restore that fails (2026-12-24, [ADR 277](../adr/0277-a-place-that-already-holds-a-backup-is-never-written-over-by-a-phone-that-did-not-restore-it.md)):**
  the prompt says why and offers 🔄 Try again, another folder or file, or 🌱 Start fresh. Until one of them works the place is not
  set up and nothing is written there. A folder that could not be listed is never taken for an empty one.
- **A first backup that fails (2026-12-24):** choosing a place at launch, or 🌱 Start fresh, now says "❌ The first backup
  failed" with the reason. The strip and Settings' own Back up now give the reason too; they used to repeat why it was started.
- **A backup already there is kept (2026-12-24, ADR 277):** before this phone's first write to a folder it never restored from or
  wrote to, the latest and daily copies there become `totum-backup-kept-….json`, which the seven-day tidy leaves alone and Restore…
  lists last. One file that already holds a backup is refused ("⛔ Not used: …") and another place is asked for; the operation's reason
  says "… already holds a backup". 🌱 Start fresh keeps what is there even in a folder this phone used before, and restoring the latest
  copy from Settings makes the place this phone's own.
- **The real place (2026-12-24):** the row names where the backup is from the picked address's provider: Google Drive, this
  phone, a memory card or USB drive, or another app. On this phone it adds "⚠️ This backup is only on this phone" and offers
  "Use one Drive file". Before, every folder was called a Drive folder.
- **Android's own backup (2026-12-24):** its cloud backup and its move to a new phone leave out every credential store, and
  with them `totum_settings`; see [ADR 53](../adr/0053-google-drive-backup.md).
- **Settings → Backup:** status (when it last ran and where, or why it failed), Back up now, Restore… (lists the
  copies), Turn off.
- **Weekly check:** the newest copy is read and decoded without restoring it, and the row says "✅ Backup checked 2 days ago"
  or "❌ Backup could not be read: …" (a failure notifies); see [backup-checked](backup-checked.md).
- **Reports:** `backup.location` (folder or single file, and the provider; never the address), `backup.status`, `backup.neverAsk`; every backup and restore is logged under
  `backup`. A restore logs one line listing the settings restored, those not in this backup and those skipped as
  unreadable (each skipped one also gets a warning naming its key), and each extra says whether the backup carries it
  ("this backup does not carry the last Play on… device").

Verified on `totum-api35` with a local folder through the same picker: the launch prompt appears, the first backup
writes the latest and daily files (45 KB), pausing playback triggers a backup 32 s later ("history, progress"),
Back up now updates the card, and Restore… lists both copies and merges. **The fresh-phone restore prompt was verified
2026-12-17** on a throwaway emulator (not `totum-api35`, whose YouTube sign-in a fresh install would wipe), with a local
folder through the same picker: the prompt offered a restore, the backup was chosen, the group came back, and backing
up continued to that folder. That run is what found the lost settings above. The earlier line here said it was not
verified, which was true until then. **Not verified:** Google Drive itself, which has still not been seen on a device.

Tests: `AFailedRestoreKeepsTheGoodBackupTest` (every way a first restore fails, start fresh, Settings, a phone set up before the rule),
`SafListingTest`, `ABackupAlreadyInAPickedFolderIsKeptTest` (instrumented, a stand-in provider: rename, copy, still loading, an error),
`ARestoreThatFailedSaysWhatToDoTest` (instrumented, the dialogs and their pictures), `BackupPlaceTest` (each provider's words, nothing logged holds the address), `ABackupOnlyOnThisPhoneSaysSoTest`
(instrumented, the warning and its picture), `CredentialsStayOutOfAndroidsOwnBackupTest`, `DriveBackupTest`, `BackupSchedulerTest`, `BackupServiceTest` (groups and history, queue left out),
`PreferenceBackupTest` (every setting round-trips, older backups and unreadable values leave the phone's own, the
secrets and SABR are never exported, every setting is decided), `BackupExtraTest` (`withExtra`: exported, restored and
logged, an unreadable value logged not thrown, the log lines read whatever the extra is called).

`AlarmsAndQuietHoursMergeOnARestoreTest` (2026-12-24): what `mergedWorkApps` and `mergedAlarms` take from a backup and what they
leave alone. Not tested: the recorder's three switches, and the alarm service re-scheduling after a restore.

## The backup file and the OPML file (Settings → Import / export)

Back up, Restore and Export go on when the page is left, and then say how they ended in a short message (2026-12-25,
[ADR 53](../adr/0053-google-drive-backup.md)). An error is said with its reason. Tests: `APickedFileIsSeenThroughTest`
(instrumented), `ARestoreOutlivesThePageTest` (the same for Drive).

## Links carry no token

`BackupCodec` strips the retired shared home-server `totumToken` parameter from every link when it writes a backup and
when it reads one, so an old backup restores clean and a new one never carries it (found in a real Full backup,
2026-11-06; todo `scrub-old-token-from-links`).
