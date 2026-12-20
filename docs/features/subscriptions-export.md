---
title: Subscriptions export
kind: feature
status: built 2026-12-20; device checks owed
area: subscriptions
updated: 2026-12-20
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
already-loaded list would quietly hand over the previous list. Signed
out, the load settles at once and the channels are simply empty.
Building the document is tracked through the Operations seam, so the
wait shows in the progress strip with Cancel while it runs.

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
refresh it started rather than handing over the previous list; the intake
verdicts — a fresh request is offered once and consumed once, a replayed
one is taken but never offered, an unrelated intent is left alone).

Not covered: the intents end to end on a device — owed: open
`totum://subscriptions` from a browser and fire the export action from
another app, check the share sheet offers the JSON once.
