---
title: Google Drive backup through the system picker, merged on restore
kind: adr
status: accepted
updated: 2026-12-26
---

# 53. Google Drive backup through the system picker, merged on restore

- Status: Accepted
- Date: 2026-10-14 (decided), 2026-10-15 (built)

## Context

Dewi wanted his library backed up to his personal Google Drive automatically, everything except downloads and the
queue, with a prompt to set it up and a way to restore.

## Decision

- **Storage Access Framework, not the Drive API.** The user picks a Drive folder (or a single file) in Android's
  own picker and Totum keeps a persistable permission. No Google sign-in, no OAuth client, no Drive SDK. If Drive's
  provider will not let a folder be chosen, one file holds the latest and the daily copies stay on the phone.
- **One shared backup** for both phones. Restore **merges**: a restore that removed anything would be
  unforgivable with the wrong file.
- **Latest + 7 dailies**; **on every change**, settled 30 s, at most every 5 min while changes keep coming
  (30 min when only places changed, amended 2026-12-25).
- **Extras: groups, pins, Recently** (and history). **Not** stats, Exsurge or the YouTube token.
- **Prompt at every launch** with Not now and Don't ask again; **offer a restore** on a fresh phone; hidden under
  tests.

## Consequences

- A backup can be up to 5 minutes stale while something keeps changing; a reorder within a playlist waits for the
  next change.
- Drive's folder support varies by provider version. The single-file mode is the fallback, and the card and the
  reports say which mode is in use.

## Amendment 2026-11-06: the side quests and the recorder are backed up too

The sweep found the promise ("everything except downloads and the queue") broken by features added after it. The backup's
settings map now also carries (each through `withExtra`, one wrapper for the shape the pins and Not-for-me wrappers share):

- `bedtime.v1`, the bedtime settings (restore replaces the phone's, like the other settings);
- `workapps.v1`, the work-app quiet groups, merged: groups missing on the phone are added, a group still at its factory
  default is replaced by the backed-up one, anything the person already changed is kept, and the switch is on if either
  side had it on;
- `recorder.v1`, the recorder's three choices;
- `dailyalarms.v1`, the alarm definitions, merged by id (the phone's wins, except an alarm still at its factory
  default; one-off alarms whose day has passed are skipped) and re-scheduled by the controller's own `update`. On a phone that
  shows no use before the restore (nothing played, followed, starred or saved, no playlist, no alarm made, changed or deleted), a ready-made alarm
  the backup shows was deleted goes too (2026-12-26). A phone in use loses none.

Not backed up, because it is transient or belongs to the moment: a group's pause in progress, bedtime's "off for tonight",
each alarm's state for the day, the quiet groups' remembered states, the snoozed notification keys, "Show taps was switched
on by us", the recorder's last result. The backup scheduler is signalled by changes to bedtime, work-app and alarm
settings; a change to the recorder choices alone waits for the next change.

## Amendment 2026-12-17: every setting is a decision, and 12 that were lost now come back

A fresh-phone restore on a throwaway emulator (17 Dec) did not bring back a daily mobile-data limit of 1 GB.
`asBackupSettings` lists the backed-up settings by hand, so that each one is a deliberate in-or-out decision, but 15 of
the 40 `AppPreferences.Settings` fields had been added since without one: neither in the list nor recorded as left out.
Dewi decided (17 Dec) which go in.

- **Now in a backup**, as optional keys of the settings map (no version bump; an older backup simply lacks them and the
  phone keeps its values): `dataLimitMb`, `tidyQueue`, `tidyAfterDays`, `silenceMode`, `repeatMode`,
  `sendReportsToHome`, `reportGesture`, `copyHomeOnWifi`, `downloadChoice`, `downloadPlace`, `mediaFilter` and
  `homeServerBase`. Enums go by name and come back only by exact name; `downloadChoice` and `downloadPlace` go as their
  own `stored` strings, with `ask` for "always ask"; `dataLimitMb` must be 0 or more and `tidyAfterDays` 1 or more.
  Restore uses the existing setters, as for every other key.
- **Left out by decision**: `homeServerToken` and `prowlarrApiKey`, which are secrets and never go in a file on Drive
  (`BackupCodec` strips the retired `totumToken` from links for the same reason), and `sabrPlayback`, an experiment
  switch that belongs to one device.
- **The home server's address without its token.** A restored address brings no new state: a fresh install already has
  an address and no token, because the address falls back to the one built into the release. The restore keeps the
  restoring phone's own Prowlarr key, never writes a blank address, and does not rewrite an address equal to the phone's
  own (writing it would pin the built-in host so a later build could not change it). The person signs in to the home
  server again on the new phone; the restore logs that the token is not in a backup, with whether this phone is signed in.
- **Found, not changed:** whether "home" is offered or used for a download depends only on the address, not a sign-in.
  A restored "home" on a phone not yet signed in sends downloads home without asking, and the home server refuses them
  until the person signs in. The restore logs a warning when that happens.
- **Every restore decision is logged** under `backup`: an unreadable value is a warning naming the key, never thrown, and
  one line lists the settings restored, those not in the backup and those skipped.
- **A test pins the decision**: every `Settings` field must be in the backup or one of the three left out, so the next
  setting added without a decision fails `PreferenceBackupTest`.

## Amendment 2026-12-24: the row names the real place, and Android's own backup leaves the credentials out

The row and the logs said "Drive folder" for whatever folder was picked. Android's picker opens on the phone's own storage as
readily as on Drive, so a backup that would be lost with the phone could look safe.

- **The place comes from the address's provider** (`BackupPlace.of`), never from which button was pressed: Google Drive, this
  phone (its storage, Downloads or media), a memory card or USB drive, or another app, named by its provider.
- **On this phone, the row warns** ("⚠️ This backup is only on this phone") and offers "Use one Drive file". It still backs up
  there: a local copy is better than none, and the choice is the person's. A memory card is named, not warned about, because the
  provider does not say whether it is a card in the phone or a stick in a drawer.
- **Logs and reports name the provider, not the address.** An address holds folder names and Drive's own ids. Errors from
  Android quote it, so they pass through `BackupPlace.withoutAddresses`.
- **Android's own cloud backup and move to a new phone** (`data_extraction_rules.xml`) were on with the empty sample rules, so
  they could carry what this ADR keeps out of a backup. Every credential store is now left out of both: the files of
  `PreferenceFiles.CREDENTIALS` (the one list, which now has the AirPlay pairing too) and `totum_settings`, which holds the
  home server's token and the Prowlarr key beside the ordinary settings. The phone's identity and the picked backup address are
  left out as well, since both belong to one phone.
- **What that costs:** a phone set up from Android's own backup starts with default settings and signed out. The backup of
  this ADR carries the settings.
- **A test pins it:** `CredentialsStayOutOfAndroidsOwnBackupTest` fails when a listed store is not excluded, and when a class
  that opens a preferences file and speaks of tokens, credentials, secrets, passwords, API keys or visitor ids has no excluded
  file. A store that uses none of those words is not caught, so it must be added to `CREDENTIALS` by hand.

## Amendment 2026-12-24: the newest place wins

A restore wrote every place and every finished mark in the file over the phone's own, so restoring last week's backup moved
an episode played yesterday back to last week. The rule is now **newest wins** (decided by Claude under Dewi's go-ahead):

- Each progress entry carries `updatedAtEpochMs`, when the device saved it. It is optional, so there is no version bump; an
  entry without one is judged by the backup's own `createdAtEpochMs`.
- A place the phone saved after that time stays. Otherwise the file wins, so going back on purpose still works for anything
  not played since. Finished entries follow the same rule, both ways.
- A restored row keeps the file's time, never "now" (a time in the future is kept as now). Stamping "now" would make a second,
  newer backup lose to the first.
- The result says how many newer places were kept, and the log how many entries had no time of their own.
- **Limit:** marking an item unplayed deletes its row, so there is no time to compare, and a restore brings the file's place
  back.

Part of [ADR 262](0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md).

## Amendment 2026-12-24: a failed restore writes nothing

A place is set up only after its restore succeeds or it is known to be empty, and a backup this phone never restored or wrote is kept
before the first write there. See
[ADR 277](0277-a-place-that-already-holds-a-backup-is-never-written-over-by-a-phone-that-did-not-restore-it.md).

## Amendment 2026-12-25: listening alone waits up to 30 minutes

A place is saved every 5 s while something plays, so the 30 s settle never came and the 5 minute limit wrote the whole backup
12 times an hour, on mobile data too. Now, **while nothing but places changed, the longest wait is 30 minutes**, so an hour of
listening is 2 backups. (Decided under Dewi's go-ahead while Dewi is away.)

- **Unchanged:** the 30 s settle, so a pause or the end of listening still writes a backup at once; and at most 5 minutes after any
  other change, also one made while listening. Starting an item is such a change (it goes into the history).
- **The price:** a phone lost while it plays can lose up to 30 minutes of places, and of played marks made in that time, not 5.
- **Not changed, and worth a decision:** nothing here looks at the network. A backup is the whole file each time, handed to the
  provider the person picked; when it is sent, and whether over mobile data, is that app's own setting.
- `BackupSchedulerTest` counts it both ways.

## Amendment 2026-12-25: what a backup or a restore still lost

Found by reading; decided by Claude under Dewi's go-ahead while Dewi is away.

- **A file you pick is seen through.** "Full backup" (Back up and Restore) and the OPML export ran as long as their page was open,
  so leaving the page left half a restore or an empty file. They now go on, as a Drive restore does, through one helper for both
  pages (`WorkThatOutlivesThePage`): the page says how it ended, or a short message at the bottom of the screen once the page is
  left. An error in one is said with its reason and no longer closes the app, an import file that cannot be read says so, and a
  file written over a longer one keeps nothing of the old one.
- **A silenced group stays silent on a new phone.** The bell is kept by the group's id, and a restore gives the group a new one.
  Each group in the file now carries its id (`BackupGroup.id`, optional, so no version bump), and the setting follows it. A file
  from before this still works on the phone that wrote it; on another phone its bells ring, as they did.
- **A restored history goes under this phone's own.** Each item was recorded as played now, so last week's plays came above
  today's, and with a full list (50) they pushed today's out. They now go below, in the order they were in, and those that do not
  fit are left out and not counted.
- **The speed, skip silence and the volume boost are in the backup** (`player-choices.v1`, one optional key of the settings map). They
  are kept by the player's own stores, not with the other settings, so they were never in it, and a new phone played everything at
  the ordinary speed. **A phone that has chosen its own keeps it**, each of the three by itself, also when that is the ordinary
  speed or "off": a restore only adds, and a speed changes when Dewi changes it and never else. What is playing goes on as it is;
  the speed and the boost hold from the next item you start, and skip silence from the next start of the app. An item that follows by
  itself without a gap goes on as the one before it, as playback was not changed for this. Changing one is a change that a backup
  follows. The restore logs what the file had, what this phone had and what was added.
