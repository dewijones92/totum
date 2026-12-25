#!/bin/sh
# Installs the voices' libraries as they were on one day, so a later run uses the same ones.
set -eu
python -m pip install --quiet uv==0.14.0
uv pip install --system --quiet --index-url https://download.pytorch.org/whl/cpu torch==2.7.1
uv pip install --system --quiet --exclude-newer 2025-08-01 \
    piper-tts==1.3.0 kokoro==0.9.4 "misaki[zh]==0.9.4" faster-whisper==1.1.1 transformers==4.54.1 \
    pyloudnorm==0.1.1 praat-parselmouth==0.4.6 soundfile==0.13.1 pypinyin==0.54.0
uv pip list --system
