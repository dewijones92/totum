#!/usr/bin/env python3
"""The copyright-free format corpus: what it holds, how each file is made, and how each is checked.

Every file is made from synthetic sources only: ffmpeg's `testsrc2` picture (it prints a running clock, so a
frame can be told apart from any other) and a voice-free sound. The sound is a steady tone that is replaced, every
second, by a higher tone for 200 ms (a beep), so a test can hear both that sound is present and where each second
starts. Left and right use different pitches and a second language is a fifth higher, so a test can tell which
channel or which track it is hearing.

  make-corpus.sh [OUT]             make everything (default OUT: ~/claude-tasks/format-corpus)
  make-corpus.sh --only a-ac3      make only the ids containing this text
  make-corpus.sh --list            the ids, one per line
  make-corpus.sh --manifest-only   rewrite tools/formats/corpus-manifest.json from the table below, no ffmpeg
  make-corpus.sh --verify-only     probe the files already in OUT against the manifest

Every file is probed after it is made and compared with what the table says it should be, so a recipe that
silently produced something else (an encoder that fell back to another profile, a layout that did not take) fails
the run. Nothing here is committed except this recipe and the manifest it writes.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

import ebml
import make_pgs
import mkv_relayout
import photos

HERE = Path(__file__).resolve().parent
MANIFEST = HERE / "corpus-manifest.json"
DEFAULT_OUT = Path.home() / "claude-tasks" / "format-corpus"
SECONDS = 20
RATE = 48_000
RAW_STREAM_TOLERANCE = 2.0

BEEP_LEFT = "0.3*sin(2*PI*{f}*t)*(1-lt(mod(t,1),0.2))+0.3*sin(2*PI*{g}*t)*lt(mod(t,1),0.2)"
LANGUAGES = {"eng": ("English", 1.0), "cym": ("Cymraeg", 1.5), "fra": ("Francais", 2.0)}

SRT = {
    "eng": [("00:00:02,000", "00:00:06,000", "Cue one (English)"), ("00:00:08,000", "00:00:12,000", "Cue two (English)"),
            ("00:00:14,000", "00:00:18,000", "Cue three (English)")],
    "cym": [("00:00:02,000", "00:00:06,000", "Ciw un (Cymraeg)"), ("00:00:08,000", "00:00:12,000", "Ciw dau (Cymraeg)"),
            ("00:00:14,000", "00:00:18,000", "Ciw tri (Cymraeg)")],
}

CHANNEL_LAYOUTS = {
    2: None,
    6: "pan=5.1|FL=c0|FR=c1|FC=0.5*c0+0.5*c1|LFE=0.3*c0|BL=c0|BR=c1",
}


VIDEOS = {
    "h264-high": dict(
        args=["-c:v", "libx264", "-preset", "veryfast", "-crf", "30", "-g", "60", "-profile:v", "high", "-pix_fmt", "yuv420p"],
        codec="h264", profile="High", pix_fmt="yuv420p"),
    "h264-hi10p": dict(
        args=["-c:v", "libx264", "-preset", "veryfast", "-crf", "30", "-g", "60", "-profile:v", "high10", "-pix_fmt", "yuv420p10le"],
        codec="h264", profile="High 10", pix_fmt="yuv420p10le"),
    "hevc-main": dict(
        args=["-c:v", "libx265", "-preset", "ultrafast", "-crf", "30", "-pix_fmt", "yuv420p",
              "-x265-params", "log-level=error:keyint=60:min-keyint=60"],
        codec="hevc", profile="Main", pix_fmt="yuv420p"),
    "hevc-main10": dict(
        args=["-c:v", "libx265", "-preset", "ultrafast", "-crf", "30", "-pix_fmt", "yuv420p10le",
              "-x265-params", "log-level=error:keyint=60:min-keyint=60"],
        codec="hevc", profile="Main 10", pix_fmt="yuv420p10le"),
    "hevc-main10-hdr10": dict(
        args=["-c:v", "libx265", "-preset", "ultrafast", "-crf", "30", "-pix_fmt", "yuv420p10le",
              "-x265-params", "log-level=error:keyint=60:min-keyint=60:hdr10=1:repeat-headers=1:colorprim=bt2020:"
              "transfer=smpte2084:colormatrix=bt2020nc:master-display=G(13250,34500)B(7500,3000)R(34000,16000)"
              "WP(15635,16450)L(10000000,1):max-cll=1000,400"],
        codec="hevc", profile="Main 10", pix_fmt="yuv420p10le", transfer="smpte2084", primaries="bt2020"),
    "av1": dict(
        args=["-c:v", "libsvtav1", "-preset", "10", "-crf", "40", "-g", "60", "-pix_fmt", "yuv420p"],
        codec="av1", profile="Main", pix_fmt="yuv420p"),
    "av1-10bit": dict(
        args=["-c:v", "libsvtav1", "-preset", "10", "-crf", "40", "-g", "60", "-pix_fmt", "yuv420p10le"],
        codec="av1", profile="Main", pix_fmt="yuv420p10le"),
    "vp9-p0": dict(
        args=["-c:v", "libvpx-vp9", "-b:v", "0", "-crf", "40", "-deadline", "realtime", "-cpu-used", "8", "-row-mt", "1",
              "-g", "60", "-pix_fmt", "yuv420p"],
        codec="vp9", profile="Profile 0", pix_fmt="yuv420p"),
    "vp9-p2": dict(
        args=["-c:v", "libvpx-vp9", "-b:v", "0", "-crf", "40", "-deadline", "realtime", "-cpu-used", "8", "-row-mt", "1",
              "-g", "60", "-profile:v", "2", "-pix_fmt", "yuv420p10le"],
        codec="vp9", profile="Profile 2", pix_fmt="yuv420p10le"),
    "vp8": dict(
        args=["-c:v", "libvpx", "-b:v", "1M", "-deadline", "realtime", "-cpu-used", "8", "-auto-alt-ref", "0", "-g", "60",
              "-pix_fmt", "yuv420p"],
        codec="vp8", pix_fmt="yuv420p"),
    "xvid": dict(
        args=["-c:v", "libxvid", "-qscale:v", "10", "-g", "60", "-bf", "2", "-vtag", "XVID", "-pix_fmt", "yuv420p"],
        codec="mpeg4", profile="Advanced Simple Profile", pix_fmt="yuv420p"),
    "mpeg2": dict(
        args=["-c:v", "mpeg2video", "-b:v", "3M", "-maxrate", "4M", "-bufsize", "1835008", "-g", "15", "-pix_fmt", "yuv420p"],
        codec="mpeg2video", profile="Main", pix_fmt="yuv420p"),
    "wmv2": dict(args=["-c:v", "wmv2", "-b:v", "1500k", "-pix_fmt", "yuv420p"], codec="wmv2", pix_fmt="yuv420p"),
}


AUDIOS = {
    "aac-2": dict(args=["-c:a", "aac", "-b:a", "128k"], codec="aac", profile="LC", channels=2),
    "aac-51": dict(args=["-c:a", "aac", "-b:a", "384k"], codec="aac", profile="LC", channels=6),
    "ac3-2": dict(args=["-c:a", "ac3", "-b:a", "192k"], codec="ac3", channels=2),
    "ac3-51": dict(args=["-c:a", "ac3", "-b:a", "448k"], codec="ac3", channels=6),
    "eac3-51": dict(args=["-c:a", "eac3", "-b:a", "640k"], codec="eac3", channels=6),
    "dts-51": dict(args=["-c:a", "dca", "-strict", "-2", "-b:a", "768k"], codec="dts", profile="DTS", channels=6),
    "truehd-51": dict(args=["-c:a", "truehd", "-strict", "-2"], codec="truehd", channels=6),
    "opus-2": dict(args=["-c:a", "libopus", "-b:a", "128k"], codec="opus", channels=2),
    "opus-51": dict(args=["-c:a", "libopus", "-b:a", "384k", "-mapping_family", "1"], codec="opus", channels=6),
    "vorbis-2": dict(args=["-c:a", "libvorbis", "-q:a", "4"], codec="vorbis", channels=2),
    "mp3-2": dict(args=["-c:a", "libmp3lame", "-b:a", "128k"], codec="mp3", channels=2),
    "mp2-2": dict(args=["-c:a", "mp2", "-b:a", "192k"], codec="mp2", channels=2),
    "flac-2": dict(args=["-c:a", "flac"], codec="flac", channels=2),
    "pcm-2": dict(args=["-c:a", "pcm_s16le"], codec="pcm_s16le", channels=2),
    "wmav2-2": dict(args=["-c:a", "wmav2", "-b:a", "128k"], codec="wmav2", channels=2),
}


SUBTITLES = {
    "srt": dict(codec_for={"mkv": "srt", "mp4": "mov_text"}, probe="subrip"),
    "ass": dict(codec_for={"mkv": "ass"}, probe="ass"),
    "webvtt": dict(codec_for={"mkv": "webvtt"}, probe="webvtt"),
    "mov_text": dict(codec_for={"mp4": "mov_text"}, probe="mov_text"),
    "pgs": dict(codec_for={"mkv": "copy"}, probe="hdmv_pgs_subtitle"),
}


CONTAINERS = {
    "mkv": dict(ext="mkv", args=["-f", "matroska"], format="matroska", kind="mkv"),
    "mp4": dict(ext="mp4", args=["-movflags", "+faststart"], format="mov,mp4", kind="mp4", moov="first"),
    "mp4-moov-end": dict(ext="mp4", args=[], format="mov,mp4", kind="mp4", moov="last"),
    "mp4-fragmented": dict(ext="mp4", args=["-movflags", "+frag_keyframe+empty_moov+default_base_moof"],
                           format="mov,mp4", kind="mp4", moov="first", fragmented=True),
    "mov": dict(ext="mov", args=["-f", "mov"], format="mov,mp4", kind="mp4", moov="last"),
    "webm": dict(ext="webm", args=["-f", "webm"], format="matroska,webm", kind="mkv"),
    "avi": dict(ext="avi", args=["-f", "avi"], format="avi", kind="avi"),
    "ts": dict(ext="ts", args=["-f", "mpegts"], format="mpegts", kind="ts"),
    "ts-cbr": dict(ext="ts", args=["-f", "mpegts", "-mpegts_flags", "+resend_headers+pat_pmt_at_frames", "-pcr_period", "20",
                                   "-muxrate", "6M"], format="mpegts", kind="ts"),
    "m2ts": dict(ext="m2ts", args=["-f", "mpegts", "-mpegts_m2ts_mode", "1"], format="mpegts", kind="ts"),
    "flv": dict(ext="flv", args=["-f", "flv"], format="flv", kind="flv"),
    "3gp": dict(ext="3gp", args=["-f", "3gp"], format="mov,mp4", kind="mp4", moov="last"),
    "asf": dict(ext="wmv", args=["-f", "asf"], format="asf", kind="asf"),
    "mpeg": dict(ext="mpg", args=["-f", "mpeg"], format="mpeg", kind="ps"),
    "mp3": dict(ext="mp3", args=["-f", "mp3"], format="mp3", kind="audio"),
    "m4a": dict(ext="m4a", args=["-f", "ipod"], format="mov,mp4", kind="audio"),
    "aac": dict(ext="aac", args=["-f", "adts"], format="aac", kind="audio"),
    "ogg": dict(ext="ogg", args=["-f", "ogg"], format="ogg", kind="audio"),
    "opus": dict(ext="opus", args=["-f", "opus"], format="ogg", kind="audio"),
    "flac": dict(ext="flac", args=["-f", "flac"], format="flac", kind="audio"),
    "wav": dict(ext="wav", args=["-f", "wav"], format="wav", kind="audio"),
    "ac3": dict(ext="ac3", args=["-f", "ac3"], format="ac3", kind="audio"),
    "eac3": dict(ext="eac3", args=["-f", "eac3"], format="eac3", kind="audio"),
    "dts": dict(ext="dts", args=["-f", "dts"], format="dts", kind="audio"),
}


class Spec:
    def __init__(self, id, container, video=None, audio=(), subs=(), group="", why="", tags=(), size=(1280, 720),
                 fps="30", seconds=SECONDS, post=None, sidecars=(), vf=None, extra=(), tag_v=None, layout=None,
                 variable_fps=False, rotation=None):
        self.id = id
        self.container = container
        self.video = video
        self.audio = list(audio)
        self.subs = list(subs)
        self.group = group
        self.why = why
        self.tags = tuple(tags)
        self.size = size
        self.fps = fps
        self.seconds = seconds
        self.post = post
        self.sidecars = list(sidecars)
        self.vf = vf
        self.extra = list(extra)
        self.tag_v = tag_v
        self.layout = layout or {}
        self.variable_fps = variable_fps
        self.rotation = rotation

    @property
    def file(self):
        return "%s.%s" % (self.id, CONTAINERS[self.container]["ext"])

    @property
    def fps_value(self):
        top, _, bottom = self.fps.partition("/")
        return float(top) / float(bottom or 1)


def A(key, lang=None, default=None):
    return dict(key=key, lang=lang, default=default)


def S(kind, lang="eng", default=False):
    return dict(kind=kind, lang=lang, default=default)


FULL_HD = (1920, 1080)
SMALL = (640, 360)
UHD = (3840, 2160)

CORE = ("core",)


def specs():
    out = []
    add = out.append

    add(Spec("c-mp4-faststart", "mp4", "h264-high", [A("aac-2")], group="container", tags=CORE,
             why="An ordinary MP4: moov first, H.264 and AAC. Every phone, TV and browser plays it.",
             layout=dict(moov="first")))
    add(Spec("c-mkv", "mkv", "h264-high", [A("aac-2")], group="container", tags=CORE,
             why="The same in Matroska, the container of most torrents.", layout=dict(has_cues=True)))
    add(Spec("c-mov", "mov", "h264-high", [A("aac-2")], group="container",
             why="QuickTime, as an iPhone or a screen recorder writes it."))
    add(Spec("c-ts", "ts", "h264-high", [A("aac-2")], group="container",
             why="MPEG transport stream with ADTS AAC: HLS segments, set-top box recordings."))
    add(Spec("c-ts-cbr", "ts-cbr", "h264-high", [A("aac-2")], group="container",
             why="The same transport stream written the way a broadcast recorder does: constant bitrate with stuffing, "
                 "PCR every 20 ms, PAT and PMT repeated. Tells a bad ffmpeg mux from a player that cannot read TS."))
    add(Spec("c-ts-ac3", "ts", "h264-high", [A("ac3-2")], group="container",
             why="Broadcast recording: transport stream with Dolby Digital sound."))
    add(Spec("c-m2ts", "m2ts", "h264-high", [A("ac3-51")], group="container",
             why="A Blu-ray stream file: 192-byte transport packets, Dolby Digital 5.1."))
    add(Spec("c-flv", "flv", "h264-high", [A("aac-2")], group="container",
             why="Flash video, still found in old collections."))
    add(Spec("c-3gp", "3gp", "h264-high", [A("aac-2")], group="container", size=SMALL,
             why="3GP, in the app's own list of video extensions."))
    add(Spec("c-avi-xvid-mp3", "avi", "xvid", [A("mp3-2")], group="container", tags=CORE,
             why="The classic XviD + MP3 AVI (ADR 87 repaired MP3 cut across frames, but not this clean one)."))
    add(Spec("c-avi-xvid-ac3", "avi", "xvid", [A("ac3-51")], group="container",
             why="XviD with Dolby Digital 5.1 in AVI, a common early-2000s rip."))
    add(Spec("c-wmv", "asf", "wmv2", [A("wmav2-2")], group="container",
             why="Windows Media (ASF): no Media3 extractor, not in the app's video extension list."))
    add(Spec("c-mpg", "mpeg", "mpeg2", [A("mp2-2")], group="container",
             why="MPEG-2 program stream, a DVD rip or a camcorder."))
    add(Spec("c-webm-vp9-opus", "webm", "vp9-p0", [A("opus-2")], group="container", tags=CORE,
             why="What YouTube serves as WebM, and what a yt-dlp download is."))
    add(Spec("c-webm-vp8-vorbis", "webm", "vp8", [A("vorbis-2")], group="container",
             why="Old YouTube and WebRTC recordings."))

    add(Spec("v-h264-high-1080-mkv", "mkv", "h264-high", [A("aac-2")], group="video", size=FULL_HD, tags=CORE,
             why="H.264 High 8-bit 1080p, the most common torrent and YouTube video."))
    add(Spec("v-h264-high-1080-mp4", "mp4", "h264-high", [A("aac-2")], group="video", size=FULL_HD,
             why="The same in MP4."))
    add(Spec("v-h264-hi10p-1080", "mkv", "h264-hi10p", [A("aac-2")], group="video", size=FULL_HD,
             why="H.264 High 10 (Hi10P), the 10-bit H.264 of anime releases; most phone decoders refuse it."))
    add(Spec("v-hevc-main-1080-mkv", "mkv", "hevc-main", [A("aac-2")], group="video", size=FULL_HD, tags=CORE,
             why="HEVC Main 8-bit 1080p: x265 releases."))
    add(Spec("v-hevc-main-1080-mp4", "mp4", "hevc-main", [A("aac-2")], group="video", size=FULL_HD, tag_v="hvc1",
             why="HEVC 8-bit in MP4 tagged hvc1, as phones and Apple tools write it."))
    add(Spec("v-hevc-main10-1080-mkv", "mkv", "hevc-main10", [A("aac-2")], group="video", size=FULL_HD, tags=CORE,
             why="HEVC Main10 1080p: the x265 10-bit release that fills Dewi's library."))
    add(Spec("v-hevc-main10-1080-mp4", "mp4", "hevc-main10", [A("aac-2")], group="video", size=FULL_HD, tag_v="hvc1",
             why="HEVC Main10 in MP4."))
    add(Spec("v-hevc-main10-hdr10-1080", "mkv", "hevc-main10-hdr10", [A("aac-2")], group="video", size=FULL_HD,
             why="HEVC Main10 with HDR10 signalling (BT.2020, PQ, mastering display, MaxCLL); not a Dolby Vision file."))
    add(Spec("v-hevc-main10-4k-mkv", "mkv", "hevc-main10", [A("aac-2")], group="video", size=UHD, fps="24", seconds=10,
             why="HEVC Main10 3840x2160: a 4K release (10 s, to keep the file small)."))
    add(Spec("v-av1-1080-mp4", "mp4", "av1", [A("aac-2")], group="video", size=FULL_HD, tags=CORE,
             why="AV1 8-bit in MP4: what YouTube serves a phone with an AV1 decoder."))
    add(Spec("v-av1-1080-mkv", "mkv", "av1", [A("aac-2")], group="video", size=FULL_HD,
             why="AV1 8-bit in Matroska."))
    add(Spec("v-av1-10bit-1080-mkv", "mkv", "av1-10bit", [A("aac-2")], group="video", size=FULL_HD,
             why="AV1 10-bit: recent releases and HDR on YouTube."))
    add(Spec("v-vp9-p0-1080-webm", "webm", "vp9-p0", [A("opus-2")], group="video", size=FULL_HD, tags=CORE,
             why="VP9 profile 0, 1080p: YouTube's default for most videos."))
    add(Spec("v-vp9-p2-1080-webm", "webm", "vp9-p2", [A("opus-2")], group="video", size=FULL_HD,
             why="VP9 profile 2 (10-bit): YouTube HDR."))
    add(Spec("v-vp9-p0-720-mp4", "mp4", "vp9-p0", [A("aac-2")], group="video",
             why="VP9 in MP4 (vp09), which some tools and DASH muxers write."))
    add(Spec("v-vp8-720-webm", "webm", "vp8", [A("vorbis-2")], group="video",
             why="VP8, which the cast screen model does not list at all."))
    add(Spec("v-mpeg4asp-720-mkv", "mkv", "xvid", [A("aac-2")], group="video",
             why="MPEG-4 ASP (XviD) in Matroska."))

    small = dict(size=SMALL, group="audio")
    add(Spec("a-aac-lc-stereo-mp4", "mp4", "h264-high", [A("aac-2")], tags=CORE, why="AAC-LC stereo.", **small))
    add(Spec("a-aac-51-mp4", "mp4", "h264-high", [A("aac-51")], tags=CORE,
             why="AAC 5.1 (The Apprentice, ADR 68's surround fix).", **small))
    add(Spec("a-ac3-20-mkv", "mkv", "h264-high", [A("ac3-2")], why="Dolby Digital stereo.", **small))
    add(Spec("a-ac3-51-mkv", "mkv", "h264-high", [A("ac3-51")], tags=CORE, why="Dolby Digital 5.1 (DD5.1).", **small))
    add(Spec("a-ac3-51-mp4", "mp4", "h264-high", [A("ac3-51")], why="Dolby Digital 5.1 in MP4.", **small))
    add(Spec("a-eac3-51-mkv", "mkv", "h264-high", [A("eac3-51")], tags=CORE,
             why="Dolby Digital Plus 5.1 (DDP5.1, E-AC-3): streaming-service rips; report 217.", **small))
    add(Spec("a-eac3-51-mp4", "mp4", "h264-high", [A("eac3-51")], why="E-AC-3 5.1 in MP4.", **small))
    add(Spec("a-dts-51-mkv", "mkv", "h264-high", [A("dts-51")], tags=CORE, why="DTS core 5.1.", **small))
    add(Spec("a-truehd-51-mkv", "mkv", "h264-high", [A("truehd-51")], tags=CORE,
             why="Dolby TrueHD 5.1 (a plain TrueHD stream, not Atmos).", **small))
    add(Spec("a-opus-2-mkv", "mkv", "h264-high", [A("opus-2")], why="Opus stereo.", **small))
    add(Spec("a-opus-51-mkv", "mkv", "h264-high", [A("opus-51")], why="Opus 5.1 (channel mapping family 1).", **small))
    add(Spec("a-vorbis-mkv", "mkv", "h264-high", [A("vorbis-2")], why="Vorbis.", **small))
    add(Spec("a-mp3-mkv", "mkv", "h264-high", [A("mp3-2")], why="MP3 in Matroska.", **small))
    add(Spec("a-flac-mkv", "mkv", "h264-high", [A("flac-2")], why="FLAC.", **small))
    add(Spec("a-pcm-mkv", "mkv", "h264-high", [A("pcm-2")], why="16-bit PCM.", **small))

    for id, container, audio, why in (
        ("ao-mp3", "mp3", "mp3-2", "An MP3 song or episode."),
        ("ao-m4a-aac", "m4a", "aac-2", "An AAC-LC M4A: a podcast."),
        ("ao-aac-adts", "aac", "aac-2", "Raw ADTS AAC."),
        ("ao-ogg-vorbis", "ogg", "vorbis-2", "Ogg Vorbis."),
        ("ao-opus", "opus", "opus-2", "Ogg Opus."),
        ("ao-flac", "flac", "flac-2", "FLAC."),
        ("ao-wav", "wav", "pcm-2", "WAV."),
        ("ao-ac3", "ac3", "ac3-51", "A raw Dolby Digital 5.1 stream."),
        ("ao-eac3", "eac3", "eac3-51", "A raw E-AC-3 5.1 stream."),
        ("ao-dts", "dts", "dts-51", "A raw DTS stream."),
    ):
        add(Spec(id, container, None, [A(audio)], group="audio-only", why=why))

    add(Spec("m-aac-eng-cym", "mkv", "h264-high", [A("aac-2", "eng", True), A("aac-2", "cym", False)], group="multi",
             size=SMALL, tags=CORE, why="Two languages, English first and default: which does each path pick?"))
    add(Spec("m-cym-first", "mkv", "h264-high", [A("aac-2", "cym", True), A("aac-2", "eng", False)], group="multi",
             size=SMALL, why="Two languages with Welsh first and default: a path that takes the first track gets Welsh."))
    add(Spec("m-eac3-ac3-aac", "mkv", "h264-high", [A("eac3-51", "eng", True), A("ac3-51", "cym", False),
                                                    A("aac-2", "fra", False)], group="multi", size=SMALL, tags=CORE,
             why="E-AC-3 5.1 English default, AC-3 5.1 Welsh, AAC stereo French: a typical multi-language release."))
    add(Spec("m-stereo-default-51-second", "mkv", "h264-high", [A("aac-2", "cym", True), A("eac3-51", "eng", False)],
             group="multi", size=SMALL, tags=CORE,
             why="The track flagged default is stereo Welsh, the other is English 5.1: ffmpeg takes the most channels, mpv "
                 "the flagged one, Media3 the device language."))
    add(Spec("m-mp4-two-audio", "mp4", "h264-high", [A("aac-2", "eng", True), A("aac-2", "cym", False)], group="multi",
             size=SMALL, why="Two audio tracks in MP4."))

    sub = dict(size=SMALL, group="subtitles")
    add(Spec("s-srt-mkv", "mkv", "h264-high", [A("aac-2")], [S("srt", "eng", True), S("srt", "cym")], tags=CORE,
             why="SubRip, English and Welsh, embedded in Matroska (report 188 was about these reaching the TV).", **sub))
    add(Spec("s-ass-mkv", "mkv", "h264-high", [A("aac-2")], [S("ass", "eng", True)], tags=CORE,
             why="ASS/SSA, embedded: styled subtitles of anime releases.", **sub))
    add(Spec("s-webvtt-mkv", "mkv", "h264-high", [A("aac-2")], [S("webvtt", "eng", True)],
             why="WebVTT in Matroska.", **sub))
    add(Spec("s-mov_text-mp4", "mp4", "h264-high", [A("aac-2")], [S("mov_text", "eng", True)],
             why="mov_text (3GPP timed text) in MP4.", **sub))
    add(Spec("s-pgs-mkv", "mkv", "h264-high", [A("aac-2")], [S("pgs", "eng", True)], tags=CORE,
             why="PGS bitmap subtitles of a Blu-ray rip (a striped box, no text: made by make_pgs.py).", **sub))
    add(Spec("s-sidecar", "mkv", "h264-high", [A("aac-2")], sidecars=["s-sidecar.en.srt"],
             why="A video with no embedded subtitles and an .srt beside it, as torrents ship them.", **sub))

    rate = dict(size=SMALL, group="frame-rate")
    add(Spec("r-23976", "mkv", "h264-high", [A("aac-2")], fps="24000/1001", tags=CORE,
             why="23.976 fps: films. Frame gaps of 41 and 42 ms in whole-millisecond Matroska (ADR 68, ADR 139).", **rate))
    add(Spec("r-25", "mkv", "h264-high", [A("aac-2")], fps="25", why="25 fps: PAL and UK television.", **rate))
    add(Spec("r-2997", "mkv", "h264-high", [A("aac-2")], fps="30000/1001", why="29.97 fps: NTSC.", **rate))
    add(Spec("r-50", "mkv", "h264-high", [A("aac-2")], fps="50", why="50 fps.", **rate))
    add(Spec("r-60", "mkv", "h264-high", [A("aac-2")], fps="60", why="60 fps: YouTube gaming.", **rate))
    add(Spec("r-vfr", "mkv", "h264-high", [A("aac-2")], fps="60", variable_fps=True,
             vf="select='not(eq(mod(n\\,7)\\,3)+eq(mod(n\\,11)\\,5))'", extra=["-fps_mode", "vfr"],
             why="Variable frame rate: a screen recording or a phone video; no constant rate to declare.", **rate))

    real = dict(group="real-world")
    add(Spec("real-hevc10-eac3-51", "mkv", "hevc-main10", [A("eac3-51", "eng", True)], [S("srt", "eng", True)],
             size=FULL_HD, fps="24000/1001", tags=CORE,
             why="x265 10-bit 1080p23.976 with DDP5.1 and SRT subtitles: a streaming-service WEB-DL, Dewi's usual.", **real))
    add(Spec("real-h264-ac3-51", "mkv", "h264-high", [A("ac3-51", "eng", True)], [S("srt", "eng", True)],
             size=FULL_HD, fps="24000/1001", tags=CORE,
             why="x264 1080p23.976 with DD5.1: a classic Blu-ray encode.", **real))
    add(Spec("real-h264-dts-51", "mkv", "h264-high", [A("dts-51", "eng", True)], [S("srt", "eng", True)],
             size=FULL_HD, fps="24000/1001", why="x264 1080p with DTS 5.1: a classic encode.", **real))
    add(Spec("real-hevc10-truehd-51", "mkv", "hevc-main10", [A("truehd-51", "eng", True)], [S("pgs", "eng", True)],
             size=FULL_HD, fps="24000/1001",
             why="HEVC 10-bit with TrueHD 5.1 and PGS subtitles: a Blu-ray remux re-encode.", **real))
    add(Spec("real-hevc10-everything", "mkv", "hevc-main10",
             [A("eac3-51", "eng", True), A("ac3-51", "cym"), A("aac-2", "fra")],
             [S("srt", "eng", True), S("srt", "cym"), S("pgs", "eng")], size=FULL_HD, fps="24000/1001",
             why="Three audio tracks and three subtitle tracks (two SRT, one PGS) under HEVC 10-bit.", **real))
    add(Spec("real-scope-1920x800", "mkv", "hevc-main", [A("ac3-51", "eng", True)], size=(1920, 800), fps="24000/1001",
             why="2.40:1 'scope' film cropped to 1920x800, as the Matrix was in report 20261031T070822.", **real))

    odd = dict(group="awkward")
    add(Spec("odd-mkv-tracks-after-cluster1", "mkv", "h264-high", [A("aac-2")], [S("srt", "eng", True)], post="tracks-after-cluster1",
             tags=CORE, layout=dict(tracks_after_first_cluster=True, seek_head_names_tracks=True),
             why="Diagnostics 187's layout: the Tracks element comes after the first Cluster and only the SeekHead "
                 "points at it (ADR 168).", **odd))
    add(Spec("odd-mkv-tracks-end", "mkv", "h264-high", [A("aac-2")], [S("srt", "eng", True)], post="tracks-end",
             tags=CORE, layout=dict(tracks_after_last_cluster=True, seek_head_names_tracks=True),
             why="Tracks after every Cluster, before the Cues (ADR 164's wording of the same report).", **odd))
    add(Spec("odd-mkv-no-cues", "mkv", "h264-high", [A("aac-2")], post="no-cues", layout=dict(has_cues=False),
             why="A Matroska file with no Cues: it cannot be seeked by index, and cannot be cut for a TV.", **odd))
    add(Spec("odd-mkv-cues-front", "mkv", "h264-high", [A("aac-2")], extra=["-cues_to_front", "1"],
             layout=dict(has_cues=True), why="Cues before the first Cluster, so a streamed file seeks at once.", **odd))
    add(Spec("odd-mkv-unknown-size", "mkv", "h264-high", [A("aac-2")], extra=["-live", "1"],
             layout=dict(segment_size_unknown=True, has_cues=False),
             why="A Segment of unknown size and no Cues: what a live recording or a piped encode writes.", **odd))
    add(Spec("odd-mp4-moov-end", "mp4-moov-end", "h264-high", [A("aac-2")], tags=CORE, layout=dict(moov="last"),
             why="An MP4 without faststart: the moov box is at the end, so the player must read the end first.", **odd))
    add(Spec("odd-mp4-fragmented", "mp4-fragmented", "h264-high", [A("aac-2")], layout=dict(fragmented=True),
             why="A fragmented MP4 (moof boxes): what DASH and live packagers write.", **odd))
    add(Spec("odd-mp4-rotated-90", "mp4", "h264-high", [A("aac-2")], post="rotate-90", size=SMALL, rotation=90,
             why="A phone video held upright: 640x360 coded, a 90 degree display matrix.", **odd))
    add(Spec("odd-mp4-hevc-hev1", "mp4", "hevc-main", [A("aac-2")], tag_v="hev1", size=SMALL,
             why="HEVC in MP4 tagged hev1 (parameter sets in-band), which some tools write.", **odd))
    return out


def tone(language, channel_pitch):
    base = 440.0 * LANGUAGES[language][1] * channel_pitch
    return BEEP_LEFT.format(f="%.2f" % base, g="%.2f" % (base * 2))


def sound_source(language, seconds):
    left, right = tone(language, 1.0), tone(language, 1.189)
    return "aevalsrc=exprs='%s|%s':c=stereo:s=%d:d=%d" % (left, right, RATE, seconds)


def write_text_files(work: Path):
    for language, cues in SRT.items():
        body = ""
        for number, (start, end, text) in enumerate(cues, start=1):
            body += "%d\n%s --> %s\n%s\n\n" % (number, start, end, text)
        (work / ("subs-%s.srt" % language)).write_text(body)
    make_pgs.main(["make_pgs.py", str(work / "subs.sup"), "1280", "720"])


def command_for(spec: Spec, work: Path, out: Path) -> list:
    command = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y"]
    maps = []
    inputs = 0
    codec_args = []
    if spec.video:
        width, height = spec.size
        source = "testsrc2=size=%dx%d:rate=%s:duration=%d" % (width, height, spec.fps, spec.seconds)
        command += ["-f", "lavfi", "-i", source]
        maps += ["-map", "%d:v" % inputs]
        inputs += 1
        recipe = VIDEOS[spec.video]
        codec_args += recipe["args"]
        if spec.vf:
            codec_args += ["-vf", spec.vf]
        if spec.tag_v:
            codec_args += ["-tag:v", spec.tag_v]
    audio_index = 0
    metadata = []
    for entry in spec.audio:
        language = entry["lang"] or "eng"
        command += ["-f", "lavfi", "-i", sound_source(language, spec.seconds)]
        maps += ["-map", "%d:a" % inputs]
        inputs += 1
        recipe = AUDIOS[entry["key"]]
        codec_args += ["-c:a:%d" % audio_index] + recipe["args"][1:]
        layout = CHANNEL_LAYOUTS.get(recipe["channels"])
        if layout:
            codec_args += ["-filter:a:%d" % audio_index, layout]
        if entry["lang"]:
            title = "%s %s" % (LANGUAGES[entry["lang"]][0], entry["key"])
            metadata += ["-metadata:s:a:%d" % audio_index, "language=%s" % entry["lang"],
                         "-metadata:s:a:%d" % audio_index, "title=%s" % title]
        if entry["default"] is not None and len(spec.audio) > 1:
            metadata += ["-disposition:a:%d" % audio_index, "default" if entry["default"] else "0"]
        audio_index += 1
    sub_index = 0
    for entry in spec.subs:
        kind = entry["kind"]
        if kind == "pgs":
            command += ["-i", str(work / "subs.sup")]
        else:
            command += ["-i", str(work / ("subs-%s.srt" % ("cym" if entry["lang"] == "cym" else "eng")))]
        maps += ["-map", "%d:s" % inputs]
        inputs += 1
        container_kind = "mp4" if CONTAINERS[spec.container]["kind"] == "mp4" else "mkv"
        codec_args += ["-c:s:%d" % sub_index, SUBTITLES[kind]["codec_for"][container_kind]]
        metadata += ["-metadata:s:s:%d" % sub_index, "language=%s" % entry["lang"],
                     "-disposition:s:%d" % sub_index, "default" if entry["default"] else "0"]
        sub_index += 1
    command += maps + codec_args + metadata + ["-t", str(spec.seconds)] + spec.extra
    command += CONTAINERS[spec.container]["args"] + [str(out)]
    return command


def run(command: list) -> None:
    result = subprocess.run(command, capture_output=True, text=True)
    if result.returncode != 0:
        raise RuntimeError("%s\n%s" % (" ".join(command), result.stderr.strip()))


def build(spec: Spec, work: Path, out_dir: Path) -> None:
    target = out_dir / spec.file
    if spec.id == "s-sidecar":
        (out_dir / "s-sidecar.en.srt").write_text((work / "subs-eng.srt").read_text())
    if spec.post in ("no-cues",):
        staged = work / ("staged-" + spec.file)
        run(command_for(spec, work, staged))
        run(["mkvmerge", "-q", "--no-cues", "-o", str(target), str(staged)])
    elif spec.post in mkv_relayout.MODES:
        staged = work / ("staged-" + spec.file)
        run(command_for(spec, work, staged))
        target.write_bytes(mkv_relayout.relayout(staged.read_bytes(), spec.post))
    elif spec.post == "rotate-90":
        staged = work / ("staged-" + spec.file)
        run(command_for(spec, work, staged))
        run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-display_rotation", "90", "-i", str(staged),
             "-c", "copy", "-movflags", "+faststart", str(target)])
    else:
        run(command_for(spec, work, target))


def expectation(spec: Spec) -> dict:
    container = CONTAINERS[spec.container]
    expect = {"format": container["format"], "duration_s": spec.seconds}
    if spec.video:
        recipe = VIDEOS[spec.video]
        video = {"codec": recipe["codec"], "pix_fmt": recipe["pix_fmt"], "width": spec.size[0], "height": spec.size[1],
                 "fps": round(spec.fps_value, 3), "variable_fps": spec.variable_fps}
        if recipe.get("profile"):
            video["profile"] = recipe["profile"]
        if recipe.get("transfer"):
            video["transfer"] = recipe["transfer"]
            video["primaries"] = recipe["primaries"]
        if spec.rotation:
            video["rotation"] = spec.rotation
        expect["video"] = video
    expect["audio"] = []
    for entry in spec.audio:
        recipe = AUDIOS[entry["key"]]
        item = {"codec": recipe["codec"], "channels": recipe["channels"]}
        if recipe.get("profile"):
            item["profile"] = recipe["profile"]
        if entry["lang"]:
            item["language"] = entry["lang"]
        if entry["default"] is not None and len(spec.audio) > 1:
            item["default"] = entry["default"]
        expect["audio"].append(item)
    expect["subtitles"] = []
    for entry in spec.subs:
        container_kind = "mp4" if container["kind"] == "mp4" else "mkv"
        coded = SUBTITLES[entry["kind"]]["codec_for"][container_kind]
        probe = SUBTITLES[entry["kind"]]["probe"] if container_kind == "mkv" else "mov_text"
        expect["subtitles"].append({"codec": probe, "language": entry["lang"], "kind": entry["kind"], "stored_as": coded,
                                    "default": entry["default"]})
    layout = dict(spec.layout)
    if container.get("moov") and "moov" not in layout:
        layout["moov"] = container["moov"]
    if layout:
        expect["layout"] = layout
    return expect


def manifest_entry(spec: Spec) -> dict:
    entry = {"id": spec.id, "file": spec.file, "group": spec.group, "why": spec.why, "tags": list(spec.tags),
             "expect": expectation(spec)}
    if spec.sidecars:
        entry["sidecars"] = spec.sidecars
    return entry


def manifest() -> dict:
    return {
        "about": "Copyright-free synthetic corpus. Written by tools/formats/corpus.py; do not edit by hand.",
        "seconds": SECONDS,
        "sound": "A steady tone, replaced for 200 ms at the start of every second by a tone an octave higher. Left "
                 "440 Hz, right 523 Hz (x1.5 for the Welsh track, x2 for the French one).",
        "files": [manifest_entry(spec) for spec in specs()],
        "photos": photos.manifest(),
    }


def probe(path: Path) -> dict:
    result = subprocess.run(
        ["ffprobe", "-v", "error", "-print_format", "json", "-show_format", "-show_streams", str(path)],
        capture_output=True, text=True)
    if result.returncode != 0:
        raise RuntimeError("ffprobe could not read %s: %s" % (path.name, result.stderr.strip()))
    return json.loads(result.stdout)


def frame_rate(text: str) -> float:
    top, _, bottom = text.partition("/")
    return float(top) / float(bottom or 1) if float(bottom or 1) else 0.0


def video_deltas(path: Path) -> set:
    result = subprocess.run(
        ["ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "packet=pts_time", "-of", "csv=p=0", str(path)],
        capture_output=True, text=True)
    times = sorted(float(t) for t in result.stdout.split() if t not in ("N/A", ""))
    return {round(b - a, 4) for a, b in zip(times, times[1:])}


def mp4_top_level(path: Path) -> list:
    boxes = []
    with open(path, "rb") as handle:
        size = path.stat().st_size
        pos = 0
        while pos + 8 <= size:
            handle.seek(pos)
            header = handle.read(16)
            length = int.from_bytes(header[:4], "big")
            kind = header[4:8].decode("latin1")
            if length == 1:
                length = int.from_bytes(header[8:16], "big")
            elif length == 0:
                length = size - pos
            boxes.append(kind)
            if length < 8:
                break
            pos += length
    return boxes


def verify(spec: Spec, path: Path) -> list:
    problems = []
    if not path.exists() or path.stat().st_size == 0:
        return ["%s was not made" % spec.file]
    facts = probe(path)
    expect = expectation(spec)
    name = facts["format"]["format_name"]
    if expect["format"].split(",")[0] not in name:
        problems.append("format %s, expected %s" % (name, expect["format"]))
    duration = float(facts["format"].get("duration") or 0)
    tolerance = RAW_STREAM_TOLERANCE if CONTAINERS[spec.container]["kind"] == "audio" else 1.2
    if not spec.layout.get("segment_size_unknown") and abs(duration - expect["duration_s"]) > tolerance:
        problems.append("duration %.2fs, expected %ds" % (duration, expect["duration_s"]))
    streams = facts["streams"]
    videos = [s for s in streams if s["codec_type"] == "video" and not s.get("disposition", {}).get("attached_pic")]
    audios = [s for s in streams if s["codec_type"] == "audio"]
    subs = [s for s in streams if s["codec_type"] == "subtitle"]
    want = expect.get("video")
    if want:
        if len(videos) != 1:
            problems.append("%d video streams, expected 1" % len(videos))
        else:
            v = videos[0]
            if v["codec_name"] != want["codec"]:
                problems.append("video codec %s, expected %s" % (v["codec_name"], want["codec"]))
            if want.get("profile") and v.get("profile") != want["profile"]:
                problems.append("video profile %s, expected %s" % (v.get("profile"), want["profile"]))
            if v.get("pix_fmt") != want["pix_fmt"]:
                problems.append("pix_fmt %s, expected %s" % (v.get("pix_fmt"), want["pix_fmt"]))
            if (v["width"], v["height"]) != (want["width"], want["height"]):
                problems.append("size %dx%d, expected %dx%d" % (v["width"], v["height"], want["width"], want["height"]))
            if want.get("transfer") and v.get("color_transfer") != want["transfer"]:
                problems.append("transfer %s, expected %s" % (v.get("color_transfer"), want["transfer"]))
            if want.get("primaries") and v.get("color_primaries") != want["primaries"]:
                problems.append("primaries %s, expected %s" % (v.get("color_primaries"), want["primaries"]))
            if want["variable_fps"]:
                if len(video_deltas(path)) < 3:
                    problems.append("expected variable frame timing, got a constant rate")
            else:
                rate = frame_rate(v.get("r_frame_rate", "0/1"))
                if abs(rate - want["fps"]) > 0.02 * want["fps"]:
                    problems.append("frame rate %.3f, expected %.3f" % (rate, want["fps"]))
    elif videos:
        problems.append("has a video stream and should have none")
    if len(audios) != len(expect["audio"]):
        problems.append("%d audio streams, expected %d" % (len(audios), len(expect["audio"])))
    for i, (got, want_a) in enumerate(zip(audios, expect["audio"])):
        if got["codec_name"] != want_a["codec"]:
            problems.append("audio %d codec %s, expected %s" % (i, got["codec_name"], want_a["codec"]))
        if got.get("channels") != want_a["channels"]:
            problems.append("audio %d has %s channels, expected %d" % (i, got.get("channels"), want_a["channels"]))
        if want_a.get("profile") and got.get("profile") != want_a["profile"]:
            problems.append("audio %d profile %s, expected %s" % (i, got.get("profile"), want_a["profile"]))
        language = (got.get("tags") or {}).get("language")
        if want_a.get("language") and language != want_a["language"]:
            problems.append("audio %d language %s, expected %s" % (i, language, want_a["language"]))
        if "default" in want_a and bool(got.get("disposition", {}).get("default")) != want_a["default"]:
            problems.append("audio %d default flag is %s, expected %s" % (
                i, bool(got.get("disposition", {}).get("default")), want_a["default"]))
    if len(subs) != len(expect["subtitles"]):
        problems.append("%d subtitle streams, expected %d" % (len(subs), len(expect["subtitles"])))
    for i, (got, want_s) in enumerate(zip(subs, expect["subtitles"])):
        if got["codec_name"] != want_s["codec"]:
            problems.append("subtitle %d codec %s, expected %s" % (i, got["codec_name"], want_s["codec"]))
    problems += verify_layout(spec, path, expect.get("layout", {}))
    for sidecar in spec.sidecars:
        if not (path.parent / sidecar).exists():
            problems.append("sidecar %s was not made" % sidecar)
    return problems


def verify_layout(spec: Spec, path: Path, want: dict) -> list:
    problems = []
    kind = CONTAINERS[spec.container]["kind"]
    if kind == "mkv" and want:
        report = mkv_relayout.layout_report(path.read_bytes())
        for key, value in want.items():
            if key in report and report[key] != value:
                problems.append("layout %s is %s, expected %s (order %s)" % (key, report[key], value, report["order"][:10]))
        if "seek_head_points_at_the_right_elements" in report and report.get("has_seek_head") \
                and not report["seek_head_points_at_the_right_elements"]:
            problems.append("the SeekHead points at the wrong elements")
    if kind == "mp4" and want:
        boxes = mp4_top_level(path)
        if "moov" in boxes and "mdat" in boxes and want.get("moov"):
            actual = "first" if boxes.index("moov") < boxes.index("mdat") else "last"
            if actual != want["moov"]:
                problems.append("moov is %s, expected %s (boxes %s)" % (actual, want["moov"], boxes[:6]))
        if want.get("fragmented") and "moof" not in boxes:
            problems.append("expected moof boxes (a fragmented MP4), found %s" % boxes[:8])
        if want.get("fragmented") is None and "moof" in boxes:
            problems.append("unexpected moof boxes in a file that should not be fragmented")
    return problems


def tools_missing() -> list:
    return [tool for tool in ("ffmpeg", "ffprobe", "mkvmerge") if shutil.which(tool) is None]


def make_photos(chosen: list, work: Path, out_dir: Path) -> int:
    if photos.Image is None:
        print("Pillow is not installed: the photos are not made")
        return len(chosen)
    started = time.time()
    problems = photos.build_all(chosen, work, out_dir)
    for problem in problems:
        print("   FAIL %s" % problem)
    print("%d photo(s), %d failed, %.0fs" % (len(chosen), len(problems), time.time() - started))
    return len(problems)


def make_all(chosen: list, out_dir: Path, chosen_photos: list = ()) -> int:
    missing = tools_missing()
    if missing:
        print("missing tools: %s" % ", ".join(missing))
        return 2
    out_dir.mkdir(parents=True, exist_ok=True)
    work = out_dir / "_work"
    work.mkdir(exist_ok=True)
    write_text_files(work)
    failures = 0
    started = time.time()
    for number, spec in enumerate(chosen, start=1):
        print("[%d/%d] %s" % (number, len(chosen), spec.file), flush=True)
        try:
            build(spec, work, out_dir)
            problems = verify(spec, out_dir / spec.file)
        except (RuntimeError, ValueError, KeyError) as error:
            problems = [str(error)]
        for problem in problems:
            print("   FAIL %s: %s" % (spec.id, problem))
        failures += bool(problems)
    print("%d file(s), %d failed, %.0fs" % (len(chosen), failures, time.time() - started))
    if chosen_photos:
        failures += make_photos(list(chosen_photos), work, out_dir)
    write_built_manifest(chosen, out_dir)
    return 1 if failures else 0


def write_built_manifest(chosen: list, out_dir: Path) -> None:
    data = manifest()
    version = subprocess.run(["ffmpeg", "-version"], capture_output=True, text=True).stdout.splitlines()[:1]
    data["built"] = {"ffmpeg": version[0] if version else "?", "made_at": time.strftime("%Y-%m-%dT%H:%M:%S%z")}
    for entry in data["files"] + data["photos"]:
        path = out_dir / entry["file"]
        if path.exists():
            entry["bytes"] = path.stat().st_size
            entry["sha256"] = hashlib.sha256(path.read_bytes()).hexdigest()
    (out_dir / "manifest.json").write_text(json.dumps(data, indent=1) + "\n")


def verify_only(chosen: list, out_dir: Path, chosen_photos: list = ()) -> int:
    failures = 0
    for spec in chosen:
        problems = verify(spec, out_dir / spec.file)
        for problem in problems:
            print("FAIL %s: %s" % (spec.id, problem))
        failures += bool(problems)
    for photo in chosen_photos:
        problems = photos.verify(photo, out_dir / photo.file)
        for problem in problems:
            print("FAIL %s: %s" % (photo.id, problem))
        failures += bool(problems)
    print("%d file(s) and %d photo(s) checked, %d failed" % (len(chosen), len(chosen_photos), failures))
    return 1 if failures else 0


def main(argv: list) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", nargs="?", default=str(DEFAULT_OUT))
    parser.add_argument("--only", help="make only ids containing this text")
    parser.add_argument("--list", action="store_true")
    parser.add_argument("--manifest-only", action="store_true")
    parser.add_argument("--verify-only", action="store_true")
    arguments = parser.parse_args(argv[1:])
    chosen = [s for s in specs() if not arguments.only or arguments.only in s.id]
    chosen_photos = [p for p in photos.photos() if not arguments.only or arguments.only in p.id]
    if arguments.list:
        for spec in chosen:
            print(spec.id)
        for photo in chosen_photos:
            print(photo.id)
        return 0
    if arguments.manifest_only:
        MANIFEST.write_text(json.dumps(manifest(), indent=1) + "\n")
        print("wrote %s (%d files, %d photos)" % (MANIFEST, len(specs()), len(photos.photos())))
        return 0
    out_dir = Path(os.path.expanduser(arguments.out))
    if arguments.verify_only:
        return verify_only(chosen, out_dir, chosen_photos)
    return make_all(chosen, out_dir, chosen_photos)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
