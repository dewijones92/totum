---
title: Gradle asks Google's copy of Maven Central first, and goes on when it fails
kind: adr
status: accepted
updated: 2026-12-29
---

# 328. Gradle asks Google's copy of Maven Central first, and goes on when it fails

- Status: Accepted
- Date: 2026-12-29 (Claude's choice while Dewi is away)

## Context

In one night Maven Central failed CI three times: a 429 ("too many requests") in a TV build, and in main's gate first "not found" for
`checker-qual` 4.5.0, a file it has, and on the second attempt a 429 for the same file. The last two held up main's release.

What Gradle 9.9.4 does, from [its guide](https://docs.gradle.org/9.9.4/userguide/graph_resolution.html#sec:repository-disabling) and its source:

- "Not found" sends it on to the next repository.
- After a 429, a 5xx or no connection it tries again, three times in all, with 1 and 2 seconds between. Then it **stops the search and
  fails the build**, unless that repository has `allowInsecureContinueWhenDisabled` (public since Gradle 9.3).
- A file comes only from the repository its description (the POM) came from. No setting changes that.

## Decision

Both lists in `settings.gradle.kts`, for plugins and for libraries, ask
[Google's copy of Maven Central](https://storage-download.googleapis.com/maven-central/index.html) first and Maven Central after it.

- **The copy may be passed over when it fails**, and then Central is asked.
- **The copy is first, not last.** Behind Central it would not be asked after a 429 at all. With Central told to go on, it would, but every
  file whose POM had already come from Central would still fail.
- **For plugins Central goes on too.** One of ours, foojay's, is only on the Gradle Plugin Portal, which is asked after it, so a 429 from
  Central would end the search before the portal. For libraries Central stays the last word: nothing is behind it.
- **"Insecure" in the setting's name** is about a build that quietly takes another file while a repository is away. Here the next one has
  the same files under the same names. We have no dependency verification or locking, so neither got looser; Google is one more
  party we trust for these files, as we already do for AndroidX.

## Not chosen

- **A fetch step with retries.** Gradle fetches while it runs, in every job, so it needs a step that knows every file beforehand, and a 429 for
  a shared CI address can outlast any wait worth having.
- **More tries inside Gradle** (`org.gradle.internal.repository.max.tentatives`): an internal setting, and more waiting at the same closed door.
- **Not saving the Gradle cache of a failed job.** Main's red attempt did save an entry without `checker-qual`, and the second attempt
  started from it. But the entry before it lacked the file too, so it was not the cause: a missing file is only fetched again. A red job's entry
  also holds all the work that was green, and `setup-gradle` has no switch for it.

## Consequences

- A cache from before this change still counts: Gradle looks at what it has from every repository before it asks any.
- The copy is some hours behind Central. A newer version is "not found" there and comes from Central, and Renovate waits 3 days.
- **What still fails a build:** the copy giving out halfway, for files whose POM it had just given; and Central failing for what only
  Central has. Running the job again is still the answer.
- **With the copy away a build is slow.** Gradle does not remember that such a repository is down: it tries three times again for every file
  it has not got, about 3 seconds each. That is little for the few new files of a normal CI job. From an empty cache it did not end in 45
  minutes, where 6 to 8 are normal. Google calls the copy "not an officially supported product", so if it goes away for good, take it out.

## How it is tested

By building on GitHub from an empty Gradle cache, once for each case, on 29 Dec 2026
([run 52422446339](https://github.com/dewijones92/totum/actions/runs/52422446339)). What failed was a small server on the same machine.

| `settings.gradle.kts` | What fails | Result |
|---|---|---|
| before | nothing | green; 772 files from Maven Central |
| now | nothing | green; the same 772 from the copy, none from Central |
| now | Central says 429 | green; Central was asked for 2 paths, both of a plugin that only the portal has |
| now | Central says 404 | green, the same way |
| before | Central says 429 | red after 21 seconds: three tries for the first file, and no other repository asked |
| now | the copy says 429 | stopped by the 45-minute limit |

All 1515 files of the four green builds have the same names and the same SHA-256. No test guards the order: whoever changes the two lists reads this first.
