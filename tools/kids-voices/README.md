# The voices of the kids' corner

These scripts made the sound files in `app/src/main/assets/kids/voices` ([ADR 285](../../docs/adr/0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md)).
The build and CI never run them. They need several large models, so run them on a GitHub runner from a scratch branch, with Python 3.12:

1. `tools/ci/apt-install.sh ffmpeg`, then `tools/kids-voices/setup.sh`: the packages and the models, each pinned by its hash (`sources.tsv`).
2. `python tools/kids-voices/build.py <welsh|mandarin|english> <work folder> out`, one job for each language, with `HF_HUB_OFFLINE=1` and
   `TRANSFORMERS_OFFLINE=1`. It makes several takes of each word, has two speech recognisers listen, and writes `clips-*.tsv`: the best take first, and what
   was heard. A last argument (`bear,lion`) makes many more takes of only those words. For English that is in the second voice, cori;
   with `usual` after it, only those words are made, in the usual way. `quiet_ms` is the longest pause inside a clip.
   The voices know Mandarin in simplified characters only: `mandarin.tsv` has those, and the tones of a word that is said otherwise in Taiwan.
3. Put each run's `out` in `results/<zh|cy|en>/<round>/`, the rounds named so that the last one sorts last, and run
   `python3 -I tools/kids-voices/collect.py results`. It copies one take of each word into the app and writes `clips.tsv` and `credits.tsv`. A word
   that no round has keeps the clip it has.

`choices.tsv` overrules the best take for a word, with the reason. `-` as the take leaves the word out in that language.
