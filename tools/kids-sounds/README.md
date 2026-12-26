# The animals' own voices in the kids' corner

`lib/kids/src/main/resources/kids/calls.tsv` says which recording each animal's voice is cut from, its hash, which piece of it, who made it and
under which licence. The app reads the same file for its credits. `make.py <folder>` fetches the recordings, checks each hash, cuts the piece,
makes it 6 dB quieter than the words and saves it as Ogg Opus. The finished files are in `app/src/main/assets/kids/calls`.

The build and CI never run it. It needs `ffmpeg` and the packages of `tools/kids-voices/setup.sh`, so run it on a GitHub runner from a scratch branch.
The names on recordings are not always right (one "duck" was a turkey), so have a sound classifier say what it hears before a new one goes in.
