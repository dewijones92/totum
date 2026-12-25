---
title: Subscriptions export
kind: feature
status: built 2026-12-20; device checks owed
area: subscriptions
updated: 2026-12-25
---

# Subscriptions export

"What am I subscribed to?", asked from outside the app — by an assistant or
another tool — and answered as JSON through the share sheet.

## The two ways in

- A deep link: `totum://subscriptions` (VIEW, BROWSABLE).
- An intent with the action `com.dewijones92.totum.EXPORT_SUBSCRIPTIONS`.

Both are answered by `SubscriptionsExport` (`app/.../subscriptions/`) from
MainActivity's not-a-link chain, under the same arrival verdict as the
search link: a replayed delivery (the task reopened from Recents with the
original intent) is consumed without exporting again.

## The document

`SubscriptionsJsonExporter` (`:core:data` `data/importexport/`, beside the
OPML exporter) builds a versioned JSON document (`SubscriptionsJson`,
`CURRENT_VERSION` 1): one entry per subscription, ordered by type then
title. A podcast entry carries its title, feed URL (its identity), website
URL and when it was subscribed; a YouTube channel entry carries its title,
its stable `UC…` channel id when the channel URL has one, and the channel
URL. Podcasts come from the local store; channels from the signed-in
account. The account's channels load live in the background, so building
the document first asks for a load and waits — bounded at 30s — for the
load that request started or joined to land
(`SubscriptionsExport.awaitChannels`); an export taken earlier would
silently miss channels, and one taken during a refresh over an
already-loaded list would quietly hand over the previous list. The
same wait covers a subscription write still in flight: the list holds
its membership optimistically from the moment the user toggles, and an
export taken before YouTube answers would hand over a change that may
yet be refused — so the export waits, on the same 30s bound, for the
writes to settle, and a write that is never answered fails it. Signed
out, the load settles at once and the channels are simply empty.

The wait's outcome is part of the contract, because the document leaves
the device with whoever it is shared with: a load that fails, one still
running when the bound runs out, a list that has never landed, one that
only partly loaded, or one that belongs to a different sign-in session
than the account now holding the slot **fails the export** with the
reason, rather than completing it around a missing or doubtful list — a
retry once the list has landed succeeds. (A channel fetch that fails
partway keeps the pages it read and serves them to the UI marked
partial — `SubscriptionsResult.Success.complete` — because a short list
beats none on screen; the export is the one consumer that may not
present a short list as the whole, so `AccountSubscriptions` carries
the mark with the list as `channelsComplete` and the export refuses on
it, whether the partial list came from the load it joined or was
already sitting there.) The list is bound to its session at the source,
too: `AccountSubscriptions` only publishes a load for the session that
asked for it (a load that finishes after an account change is dropped,
the spent load is replaced by one for the session now holding the
account, and the list carries its session's stamp for the export to
compare), and
`YouTubeAccount.accessToken` only persists a refresh outcome while the
slot still holds the session it was fetched for, so a late answer can
neither resurrect a replaced account nor clear its successor.

The edit-batch machinery was hardened in the PR #83 review round
(2026-12-22) against the ways an edit's resolution could disagree with
the list or strand a change: a write whose coroutine is cancelled
settles its batch like any other ending, so no optimistic membership
is left unresolved; the completed-edit overlay and the batch resolution
keep the same truth — the newest edit by start order, not the last
answer to arrive; an edit batch belongs to the session that opened it,
so a replacement account's edit of the same channel opens its own
batch rather than being resolved by its predecessor's; a load that
publishes while a batch is open rebases the batch onto the published
list, so a later failed edit is still reverted instead of deferring
wholesale to the publication; a local-only edit (a channel with no
`UC…` id to write to) marks the list no longer known-complete, so the
export refuses it until a load makes it whole again; and the export
re-asks its settled-writes question at the snapshot itself, because a
write can begin while the export's session read is parked in token
storage, after the wait for writes has already passed.

Building the document is tracked through the Operations seam, so the
wait shows in the progress strip with Cancel while it runs. It runs as
its own operation kind (`SUBSCRIPTIONS_EXPORT`), whose end the result
toast reports — a failed or cancelled build is never silent, which a
plain TASK (no result toast) would have left it. There is no
notification path in the Operations seam — ADR 0082 records "a result
toast only shows while the app is open; the log always has it" as the
seam's accepted consequence — and the build is bounded (the 30s wait
plus a short in-memory build), so none was invented for this one
operation. A user who backgrounds the app mid-build and returns gets
the share sheet if the build succeeded; if it failed while they were
away, the failure toast is not waiting for them — `Operations.ended`
has no replay, so a result that ended before a collector returned is
not delivered on return, and only the log says the build failed.

An external request is also refused while kid mode is on: the share
chooser must not be put over a handset kid mode is confining to video.
MainActivity checks the lock before starting the build and again before
offering the chooser, since the lock can engage during the wait.

The OPML export is for other podcast apps; this one is for tools that want
to query the list, so entries carry stable identities rather than display
strings.

## Privacy

The list is assembled on-device, in memory, and goes nowhere until the
person picks a destination in the share sheet. Nothing is written to
disk. The diagnostics log records only the counts (podcasts, channels) —
never titles or URLs.

## Files

- `app/.../subscriptions/SubscriptionsExport.kt` (intake, building, sharing)
- `app/.../MainActivity.kt` (the not-a-link route), `AndroidManifest.xml`
- `core/data/.../data/importexport/SubscriptionsJson.kt`

## Tests

`SubscriptionsJsonTest` (a podcast entry's fields, a channel entry with its
UC id, ordering by type then title, the empty document) and
`SubscriptionsExportTest` (the export waits for a delayed account load;
signed out it goes ahead with no channels; a re-export waits for the
refresh it started rather than handing over the previous list; a failed
load, and one that never lands, fail the export rather than completing
it; a partial load, and a partial list already sitting there, fail it
too; an account switch during the load keeps the old account's channels
out of the export; the export waits for a subscription write still in
flight rather than handing over its unconfirmed membership, and fails
if the write is never answered; a write that begins while the export
is reading the session still fails it; a channel the account cannot
mirror (no `UC…` id) makes the list unexportable until a load makes
it whole; a failed subscribe write does not
clobber a list a refresh published while the write was in flight; the
intake verdicts — a fresh request is offered once and consumed once, a
replayed one is taken but never offered, an unrelated intent is left
alone).
`SubscriptionsFetchedOnceTest` covers the spent-load replacements and
the write resolution: a signed-out answer or a landed list belonging to
a replaced session is discarded and the current session's list is
fetched instead, and a channel's overlapping edits resolve as one
batch — the newest successful write is the truth, a subscribe and an
unsubscribe that both fail leave the channel as it was before them, and
a failed edit does not undo an earlier one that succeeded. It also
covers the review-round hardening: a cancelled write still settles its
batch; out-of-order answers to opposite edits leave a landing load
publishing the newest edit's membership; an edit made after an account
change is resolved by its own session's batch, not its predecessor's;
and a failed edit made after a refresh published is still reverted.
`YouTubeAccountTest` covers the session stamp and the refresh slot
guard: an outcome that lands after the session changed is neither
persisted nor cleared over its successor.

Not covered: the intents end to end on a device — owed: open
`totum://subscriptions` from a browser and fire the export action from
another app, check the share sheet offers the JSON once.

## The OPML file waits for the channels too (2026-12-25, [ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md))

Settings → Export asks for the channel list the way the JSON export does. When it cannot be read whole, nothing is written and the
page says "❌ Not exported: …" with the reason. A file you chose to replace keeps its content; a new one stays empty, because the file
picker makes it first. Tests: `SubscriptionImporterTest`.

A channel list whose reading was cut short joins the one held, so channels on its later pages no longer look unfollowed. It stays marked as
partly read, and both exports refuse it. Tests: `SubscriptionsFetchedOnceTest` (3 new).
