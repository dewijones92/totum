# pyatv patches the Pi image carries

The `fetch` image pins `pyatv==0.18.0` (`../requirements.txt`) and applies the two upstream pull requests below on top of it
at build time. No fork and no install from a branch: the files here are the pull requests' own `pyatv/` hunks.

| File | Upstream | Head commit | What it does |
|---|---|---|---|
| `pyatv-pr2941-90c0f9d6.patch` | [postlund/pyatv#2941](https://github.com/postlund/pyatv/pull/2941) "airplay: support play_url on receivers with video v2 only" | `90c0f9d6373c48ab98e2608544b69c10b729c643` | A receiver that announces `SupportsAirPlayVideoV2` (bit 49) but not v1 (bit 0) has no `/play`, `/playback-info` or `PUT /setProperty`. pyatv then SETUPs a remote-control stream (type 130, `controlType: 1`) and queues the URL with `POST /command` (`insertPlayQueueItem`, `setProperty actionAtItemEnd`, `setRate`), and ends the item from the event channel (`itemPlayedToEnd`, `itemFailedToPlayToEnd`, `stopped`). |
| `pyatv-pr2942-41bb1ee3.patch` | [postlund/pyatv#2942](https://github.com/postlund/pyatv/pull/2942) "airplay: zero-pad lower word when parsing features" | `41bb1ee3cc1b80ddd9b88843dd24fca74268c6f8` | `parse_features` joined the two words as text, so a lower word that is not zero-padded (LG's `0x7F8AD0,0xB8BCF46`) shifted the upper word's bits. |

Both are by kdpkke, open and unmerged on 2026-11-28, and the author tested #2941 on an LG OLED42C24LA (the same C2 family as
Dewi's OLED65C24LA). The cause they fix is [pyatv#2393](https://github.com/postlund/pyatv/issues/2393).

## Why we carry them

LG webOS TVs implement AirPlay video v2 only. Unpatched pyatv 0.18.0 answers `play_url` on the LG with
`HttpError: RTSP/1.0 method PUT failed with code 501: Not Implemented` (the TV answers 404 to `/play` and 501 to
`PUT /setProperty`), so no video could be played on it after pairing started working ([ADR 174](../../../docs/adr/0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md)).

## How they are applied

`apply.sh <python>` finds the pyatv installed for that interpreter and runs `patch -p1` from its `site-packages`. The
Dockerfile runs it straight after `pip install -r requirements.txt` (so `patch` is an apt package of the image), and CI runs it
after installing the same file, so `airplay_helper_test.py` is judged against the patched pyatv in both places.

- It **fails the build** (exit 1) if a patch does not apply cleanly; a rejected hunk stops the `RUN`.
- A patch that is already in the installed pyatv (the reverse patch applies exactly) is reported and skipped, so a pyatv release
  that includes a pull request does not break the build; a release with only part of one does, loudly.
- Each patch has only the `pyatv/` hunks. The pull requests' own `docs/` and `tests/` hunks (`protocols.md`,
  `supported_features.md`, `test_airplay_video_v2.py`, `test_utils.py`) are left out: they do not exist in the installed wheel.
  Our own coverage is `../airplay_helper_test.py` (`VideoV2OnlyReceiverTest`).
- **Adapted: nothing.** Both patches apply to the 0.18.0 wheel exactly, with no offset, fuzz or edit (checked 2026-11-28 on
  Python 3.12 and 3.14). They do not touch srptools or anything near the pairing code, and the pairing smoke test stays green
  with `srptools==1.0.1`.

## Taking it out

**Remove when a pyatv release includes #2941 and #2942; the smoke tests say whether it is safe.** Bump the `pyatv` pin, delete
the two `.patch` files, `apply.sh`, this README, the `COPY patches` and `apply.sh` lines in the Dockerfile (and `patch` from its
apt list) and the CI step; `VideoV2OnlyReceiverTest` and the pairing test must stay green. If a release carries only one of them,
delete just that file.
