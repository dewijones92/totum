---
title: New-content notifications
kind: feature
area: notifications
status: shipped
updated: 2026-12-30
---

# 🔔 New-content notifications

Two kinds, each with its own switch ([ADR 118](../adr/0118-every-new-content-notification-can-be-switched-off.md)):

- **Subscriptions** (`NewContentCheck` → `NewContentNotifier`, every 6 h and Settings → Check for new content): one
  "YouTube subscriptions · N new" notification and one per podcast with new episodes, under a summary. Settings →
  Subscriptions has **New-upload notifications** (YouTube) and **New-episode notifications** (podcasts), both on by
  default. A switched-off kind is still marked seen, so switching it back on does not post the backlog.
- **Groups** (`GroupNews`, hourly; [ADR 95](../adr/0095-groups-say-whats-new-and-live-in-the-library.md)): one
  notification per new video in a group. Each group's page has a 🔔 in its header; off means no notifications from
  that group, while its "🆕 N new" count, markers and the Library badge carry on. Videos that arrive while it is off
  are never announced later.

Both settings are in the Drive backup (`quietGroups`, `youTubeUploadAlerts`, `podcastEpisodeAlerts`).

Logs: `[content] N source(s) not notified: alerts off (youTube=… podcasts=…)` and `[group] "<name>": new "<title>" …
not notified: this group's notifications are off`.

Tests: `NewContentAlertsTest`, `GroupNewsTest` (a quiet group), `PreferenceBackupTest`, `NewContentCheckTest`.

## 2026-11-27: a group's new video is announced even if the group was opened first

Report 20261124T060317: a video went public at 06:00:27, the group was opened at 06:01:14, and the 07:00 check never
announced it. `GroupNews` now judges by video id: announced once, published after the member joined the group, within 48 h
(`[group] … announce check: read N item(s): A announced, B not announced (already announced …, no date …, published before
the group or member was first looked at …, older than 48 h …, group's notifications off …, notification could not be
posted …)`). Opening still clears "🆕 N". `group` is a kept log tag. See
[ADR 95](../adr/0095-groups-say-whats-new-and-live-in-the-library.md) and
[ADR 192](../adr/0192-one-watch-page-parse-fills-views-everywhere.md). Tests: `GroupNewsTest`.

**A source that could not be read (2026-12-24, [ADR 262](../adr/0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md))** is counted in the job's outcome, and Settings → Check for new
content says "⚠️ 1 source could not be checked, so there may be more". It used to say "nothing new". Tests:
`YouTubeSubscriptionItemsSourceTest`, `NewContentCheckTest`.

**A notice belongs to its show (2026-12-24, [ADR 274](../adr/0274-a-found-thing-is-said-in-full-and-text-is-read-as-the-characters-it-was-sent-as.md)).** Each show's notice has its own identity (`NoticeKey` with the source's
id), so the next check no longer replaces another show's unread notice. A second notice for a show whose first is still
showing covers both lots, newest first, and the summary counts everything showing. Log:
`[content] notice for <source>: N found, M still unread from before, so it says K`. Tests: `NewContentNoticeTest`,
`ANewEpisodeNoticeKeepsTheOnesBeforeItTest`.

**Check now goes on when Settings is left (2026-12-24).** The check belonged to the page, so leaving it stopped the check
and counted a failure. It now belongs to the app, shows in the progress strip with Cancel, and cannot be started twice.
A stopped check (`NewContentCheck`) is no longer counted in `content.checkFailures` and marks nothing seen. The morning
job's Run now button also carries on. A check that ends after the page is left says its result in a toast, and one that failed or
could not notify is recorded as failed, no longer as done. Tests: `NewContentCheckTest` (2 new), `SettingsWorkOutlivesThePageTest`.

**Reading far down New uploads does not make the newest ones new again (2026-12-25, [ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md)).** The phone remembers up to 500 seen uploads
per source, and past that it keeps only the ones it was just given. Loading an older page gave it that page alone, so the newest
uploads were forgotten and counted as new at the next look. It is now given the whole list on the screen. Test:
`NotificationsInboxTest`.

**A check says what it told you, not what it found (2026-12-25).** With a kind switched off, "Check for new content now" still said
"🔔 Notified you about 3 new items" and nothing was shown. It now counts only what it notified about and says of the rest
"🔕 3 new items found, with no notification: they are switched off for them". Those are still marked seen, as ADR 118 has it. The job
and the button build the check in one place (`newContentCheckOf`). Tests: `NewContentCheckTest`.

**When Android refuses them** (30 Dec 2026): under the two switches the page says 🔕 that Android lets Totum show no
notifications, or that this kind is switched off in Android's own settings, with one button that goes there
(`NoticeRefusal`). It looks again each time the page comes back, and says nothing while both switches are off. A group's
own 🔔 does not say it yet.
