---
title: External search
kind: feature
status: built 2026-12-20; device checks owed
area: search
updated: 2026-12-20
---

# External search

Another app (or an assistant) can ask Totum to run a search, and the search
then behaves exactly as if the words had been typed into the search screen and
submitted: same backends, same results, same history entry.

## The two ways in

- A deep link: `totum://search?q=<query>` (VIEW, BROWSABLE), so anything that
  can open a link can ask.
- An `ACTION_SEARCH` intent with the query in `SearchManager.QUERY`, the
  standard Android contract a search caller already speaks.

Both land in `SearchRequests` (`app/.../ui/search/`), which turns them into a
pending `Request` — an id plus the query — that the shell (`TabNavigation`)
carries to the search screen. The deep link arrives as a VIEW intent, so it
goes through MainActivity's share pipeline and its replay rules;
`ACTION_SEARCH` is answered directly, but held to the same arrival verdict.

## Behaviour

- **Normalised at the door.** A query is collapsed to a single line
  (`String.toSingleLineQuery`, `:core:data`) before it is kept, searched or
  recorded: history is stored newline-separated, so a multi-line query must
  never reach it raw. The history stores enforce the same rule on `record`.
- **Identity, not text.** A request is applied once, by its id. Asking again
  for the same words is a new request and runs the search again — the view
  model counts explicit submissions, so a repeat submit re-runs the backends
  (a retry of a failed search works) while retyping the same text does not.
  Applying a request also leaves any channel or series page the previous
  search had opened, and puts the new query in the search field.
- **No replays.** Both routes check MainActivity's arrival verdict: reopening
  the task from Recents with the original intent does not search again.
  `ACTION_SEARCH` is also consumed (its action cleared), like `AskRequests`.
  The shell keeps the request until the search screen reports it applied,
  and the shell's saved state carries it (id and query), so a recreation in
  between cannot lose it — nor run it twice.
- **Nothing raw is logged.** The request, the arrival and the counts are
  logged; the query text itself never is. The search pipeline logs a
  submitted query's length, not its text.
- **Scope and account.** The search runs in the Everything scope under the
  signed-in account, exactly like typing it — there is deliberately no way
  for the caller to pick a scope or account, and no results callback; the
  person sees the results in the app.

## Files

- `app/.../ui/search/SearchRequests.kt` (intake, pending request, applying it)
- `app/.../ui/search/SearchScreen.kt`, `SearchViewModel.kt` (submission counting)
- `app/.../ui/TabNavigation.kt` (carrying the request; saved state)
- `app/.../MainActivity.kt` (the two intent routes), `AndroidManifest.xml`
- `core/data/.../data/search/SearchHistoryStore.kt` (`toSingleLineQuery`)

## Tests

`SearchRequestsTest` (a request is pending until consumed; the same words
twice are two requests; queries are single-lined at intake);
`SearchViewModelTest` (a submitted multi-line query is recorded single-line;
submitting the same query again runs the backends again, retyping it does
not); `SearchHistoryStoreTest` (the stores single-line what they record);
`TabNavigationTest` (a pending request survives save/restore; an applied one
does not come back; opening Ask drops it).

Not covered: the intents themselves end to end on a device — owed: open
`totum://search?q=…` from a browser and fire `ACTION_SEARCH` from another
app, check the search runs once, and again for the same words.
