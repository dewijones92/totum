---
title: Totum on the command line
kind: feature
status: shipped
area: cli
updated: 2026-12-12
---

# `totum "jazz live stream"`

Dewi, 2026-08-09: *"I want to on the command line in Linux stream audio … put in jazz live stream
as a string parameter … I think the YouTube extraction capabilities in our code base is good and
can be reused elsewhere"*.

```
totum "jazz live stream"        # search, play the first hit, audio only
totum https://youtu.be/xyz      # straight to a link
totum play <thing> --watch      # keep the picture
totum resolve <thing> --json    # print the stream, do not play it
totum search <words> --limit=5  # list what a phrase finds
```

## Install

```
curl -fsSL https://github.com/dewijones92/totum/releases/latest/download/install.sh | sh
```

No sudo, nothing outside `$HOME`. It verifies the published sha256, unpacks into
`~/.local/share/totum-cli`, links `~/.local/bin/totum`, warns if that is not on your PATH, and then
runs `totum doctor` — which names anything missing **with the command to fix it**, rather than
letting you find out at first use.

Uninstalling is deleting those two paths. The raw archive is still published as
`totum-cli.tar.gz` for anyone who would rather do it themselves.

Same release as the APK, same version number, same commit — so the CLI and the phone are
provably the same code. The one-liner installs from the repo's Latest, the stable channel
([ADR 202](../adr/0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md)):
a build that has not yet passed the emulator tests is a prerelease and is not offered. Needs Java 17+, `python3` with `yt-dlp`, and `mpv`, `vlc` or `ffplay`.

### Two details in the installer that matter

- **The whole script lives in a `main()` called on the last line.** Piping a download into a shell
  runs whatever arrived, so a connection dropped halfway would otherwise execute *half* an
  installer. This way a truncated file defines an incomplete function and runs nothing.
- **A missing checksum is reported, not skipped silently.** A silent skip is indistinguishable from
  a check that passed.

Found by running it: `curl -fsSL … | sh` **exits 0 even when curl fails**, because the exit status
is the shell's and the shell got no input. That is why the release notes fetch then run, rather
than piping — and why the `main()` wrapper is there regardless.

### `totum serve`

Runs the home server's ✨ Ask service on port 8770 (`--port=N`): `POST /ask`, `POST /vet`, `GET /job/{id}`,
`GET /health`, and downloads at home (`/jobs`, `/files/{id}`, `/account`, ADR 110). It asks Claude Code headlessly (`TOTUM_CLAUDE`, default `claude`; `TOTUM_ASK_MODEL`, default
`haiku`) and logs every call's time, turns and cost to stderr. On the Pi it runs in `server/totum-fetch`. ADR 109.

With `TOTUM_LIBRARY_MOVIES` and `TOTUM_LIBRARY_SERIES` set it files each finished torrent into that library, and with
`TOTUM_JELLYFIN_URL`/`TOTUM_JELLYFIN_KEY` it tells Jellyfin (ADR 111).

### `totum ai-serve`

The home server's AI service on port 8780 (`--port=N`): `POST /complete`, `GET /health`, `GET /usage?days=N`, Claude
Code with `TOTUM_AI_MODEL` (Haiku). `totum serve` uses it when `TOTUM_AI_URL` is set. ADR 113.

It holds the one table of which tools each caller may use (`ask`, `vet`, `file`, `ask-state`, `for-you`, `digest`,
`transcript`, `spoiler`): a call may ask for fewer tools, never more, and a tool or caller outside the table is
refused with 403 and a 🚫 message, logged and counted as a failure on `/usage`. A new AI job adds its row to
`CallerTools` in the same change. ADR 121.

### `totum sidecars <file…>`

Extracts each file's English text subtitles to `<name>.eng.srt` beside it (ADR 111), as filing does by itself.

### `totum file-check <listing> [--samples=N] [--seed=S] [--rules] [--out=report.md]`

A dry run of that filing against a real library listing (`find movies series -printf "%y\t%u:%g\t%m\t%s\t%p\n"`
run in the folder holding both): each sampled video is hidden (a film's own folder with it) and Haiku, or the rules
with `--rules`, says where it goes; the report scores the library, the show or film folder and the exact folder.
Nothing on disk is touched.

### `totum library tidy-shows [--apply]`

A one-off repair for a show that ended up in more than one top-level folder of the series library (the shape of the
12 Dec 2026 "series 2 is a different show" report, [ADR 242](../adr/0242-a-show-is-its-cleaned-title-not-a-folder-name-and-a-later-season-never-makes-a-second-show.md)).
It reads `TOTUM_LIBRARY_SERIES`, groups the folders by show identity and prints every move it would make into one
`Title (Year)/Season NN` tree, every file it leaves (extras, samples, no season, a name already taken) and every move
**BLOCKED** because a folder is not writable (with its owner). **Dry run unless `--apply`**; it never runs by itself, never
overwrites and never deletes (emptied folders stay). `--apply` also tells Jellyfin and writes `library-moves.tsv` in
`TOTUM_DATA`, which `totum serve` reads at its next start to point the download records at the moved files, so restart
`totum-fetch` afterwards. On the Pi: `docker exec totum-fetch /opt/totum/bin/totum library tidy-shows`.

### `totum doctor`

```
ok    python3
ok    yt-dlp
ok    a media player

Ready. Try: totum "jazz live stream"
```

Exits non-zero when something is missing, so `totum doctor && totum "…"` works in a script and the
installer can check its own work. Its logic is a pure function over "what is present", so all
eleven combinations are unit tests rather than something only visible on a broken machine.

**Output is ASCII only.** An em dash and a `·` both render as `?` on a terminal without a UTF-8
locale — seen while testing under `env -i`, which is exactly the stripped environment a container
or a cron job runs in.

## Why it is in this repo

Because the alternative is a second copy of the hardest part.

The extraction stack was written pure-JVM-first, so most of it has no Android in it at all:
`:lib:common`, `:lib:ytdlp`, `:lib:innertube`, `:lib:sabr`, `:core:domain` and `:core:data` all
run on a laptop unchanged. What is Android-only is the *engine* — `:lib:ytdlp-chaquopy` embeds
CPython — and the UI.

So the CLI is a **second front end, not a second app**:

| | Android | Command line |
|---|---|---|
| Engine | `:lib:ytdlp-chaquopy` (embedded CPython) | `:lib:ytdlp-process` (system `python3`) |
| Bridge script | `totum_ytdlp.py` | **the same file** |
| Stream picking | `bestAudioFormat` / `bestPlayableFormat` | **the same functions** |
| Playback | Media3 | `mpv` / `vlc` / `ffplay` |

### One Python script, two engines, one contract

`ProcessYtDlpEngine` keeps warm workers (`totum_ytdlp.py serve`: one JSON request per line, one `{"id","output"}` line back) instead
of a Python per call, and `warmUp()` starts them ([ADR 189](../adr/0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md)).
What warm means is decided in the bridge, and `YtDlpEngineContract` (`:lib:ytdlp` test fixtures) is run against this engine,
the bridge (`totum_engine_policy_test.py`) and `ChaquopyYtDlpEngine`. Downloads still stream from their own process.

### One Python script, two engines

`totum_ytdlp.py` imports only `json`, `platform` and `yt_dlp` — nothing Chaquopy, nothing
Android — so it runs on a desktop untouched. It gained a `if __name__ == "__main__":` block and
nothing else; Chaquopy imports it as a module and never runs it, so the block is inert there.

It stays in the Chaquopy module (where Android needs it on a specific path) and is **copied into
the CLI's resources by a Gradle task**. Copied, not duplicated: there is one file on disk, and a
test asserts the packaged copy still contains the android-player-client fallback, so the copy
cannot silently stop happening.

### One parser

`BridgeJson` moved from `:lib:ytdlp-chaquopy` to `:lib:ytdlp` when the second engine appeared. It
parses the bridge's JSON contract, and both engines speak that contract, so it belongs to neither
of them.

### One set of rules about which stream to play

This is the part worth having. `bestAudioFormat(wanted)` is the app's own picker, so the
auto-dub avoidance shipped in 0.1.374 applies on the command line for free, and a change to
either is a change to both. That is also why `--watch` picks a different format rather than a
different code path.

## Decisions

- **Playback is delegated.** Decoding audio would be weeks of work for a worse result than mpv
  already gives, and would put this in the business of codecs rather than of finding the right
  stream. `$TOTUM_PLAYER` overrides the whole command line.
- **Audio means audio, even when only a video stream exists.** A 24/7 live stream publishes no
  audio-only format at all, so the picture is suppressed at the *player* whenever `--watch` was
  not asked for. Found by running it: the first version happily decoded video nobody was
  looking at.
- **A single argument that parses as a URL is a URL; anything else is a search.** Nobody types
  `--url`, and pasting a link is the commonest thing anyone will do.
- **Silent by default.** `TOTUM_VERBOSE=1` routes the same `Diag` trail the phone records to
  stderr — the app's own diagnostics, on a terminal.

## What it does NOT do

- **No sign-in.** Age-restricted and members-only content needs the InnerTube account path, and
  the app's `TokenStore` is SharedPreferences; a file-backed one plus its own device-code flow is
  real work and deliberately not in v1.
- **No downloads.** `ProcessYtDlpEngine.download` refuses loudly rather than half-working.
- **No SponsorBlock.** The data source is right there in `:core:data`; acting on it needs player
  control this does not have yet.

## Tests

| Level | Where | What |
|---|---|---|
| unit | `cli/…/CommandParsingTest` | every command, flag and shorthand, exhaustively |
| unit | `cli/…/CliBehaviourTest` | which stream, which player arguments, what is printed, what it exits with |
| unit | `cli/…/PlayerCommandTest` | the exact words handed to mpv / vlc / ffplay |
| unit | `lib/ytdlp-process/…/ProcessYtDlpEngineTest` | arguments, failures, and that the script is packaged |
| contract | `lib/ytdlp-process/…/ProcessYtDlpEngineContractTest`, `lib/ytdlp-chaquopy/src/test/python/totum_engine_policy_test.py` | warm-up, no re-fetch or re-parse of a warmed player, the preprocessed cache on (needs python with yt-dlp and node; required under `CI`) |
| live | `lib/ytdlp-process/…/LiveExtractionTest` | real python, real yt-dlp, real YouTube — `RUN_LIVE_EXTRACTION=1` |

The live one is skipped by default: YouTube refuses datacentre addresses, which is the same
reason the app's live tests go through the home tunnel. It was run on this machine and passes.

Verified end to end from the release tarball itself (3.9MB): `totum version` reports the injected
version, `totum "jazz live stream"` found a live stream and played it, and a 19-second video
played to its end and exited 0.

**One environment note**: on WSL the default `mpv` blocks waiting for an audio device. That is
the machine, not the tool — `TOTUM_PLAYER="mpv --ao=pulse"` or running it on a real desktop is
the answer, and it is why the verification above pins `--ao=null` in places.
