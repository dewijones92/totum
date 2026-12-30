# Third-party notices

Totum is released under the [GNU General Public License, version 3](LICENSE). It bundles the programs below, each
under its own licence. The source of Totum, and the scripts that build the binaries marked "built from source here",
is this repository.

| Component | Where it is in the app | Licence | Source |
|---|---|---|---|
| FFmpeg 7.1.6 and FFprobe | `libffmpeg.so`, `libffprobe.so` in `app/src/main/jniLibs`, run as processes to merge and repackage media | LGPL 2.1 or later: configured without `--enable-gpl` and without `--enable-nonfree`, with every decoder and encoder disabled (`--disable-decoders --disable-encoders`) | <https://ffmpeg.org/releases/>; built from source here by `tools/ffmpeg/build-ffmpeg-android.sh` |
| NextLib Media3 Extensions (`nextlib-media3ext`) | Maven dependency (`io.github.anilbeesetti:nextlib-media3ext`), bundling FFmpeg 9.0.1 shared libraries (`libmedia3ext.so`, `libavcodec.so`, `libavformat.so`, `libavutil.so`, `libswresample.so`, `libswscale.so`, with dav1d and Mbed TLS linked in) and `libass.so` (with FreeType, FriBidi, HarfBuzz, Fontconfig, Expat and libunibreak linked in); Totum uses it for in-process software audio decoding in Media3 | GPL-3.0 | <https://github.com/anilbeesetti/nextlib> |
| Media3's FFmpeg decoder | `lib/media3-ffmpeg`, in Totum TV only: the Java files, `ffmpeg_jni.cc` and `proguard-rules.txt` of Media3's `libraries/decoder_ffmpeg`, unchanged | Apache-2.0, copyright The Android Open Source Project | <https://github.com/androidx/media> |
| FFmpeg 7.1.6 in Totum TV | `libffmpegJNI.so`, linked with the decoder above: FFmpeg's sound decoders | LGPL 2.1 or later: configured without `--enable-gpl` and without `--enable-nonfree` | <https://ffmpeg.org/releases/>, checked against its SHA-256; built from source here by `tools/ffmpeg/build-media3-ffmpeg.sh`, which holds every option. Anybody can change FFmpeg, run it and build the app again |
| GeckoView 162 | the engine of Firefox, in Totum Browser only: Maven dependency (`org.mozilla.geckoview`), unchanged, checked against its SHA-256 (`browser/engine.sha256`) | MPL-2.0 | <https://github.com/mozilla-firefox/firefox>; the file is from <https://maven.mozilla.org/> |
| uBlock Origin 1.78.2 | built into Totum Browser only, checked against its SHA-256 (`browser/ublock.sha256`); its licence and its credits are in its own folder of the app. Totum adds one file, `tools/browser/totum-bridge.js`, the line that loads it, and the permission it needs | GPL-3.0 or later | <https://github.com/gorhill/uBlock> |
| QuickJS-ng (`qjs`) | `libqjs.so` in `app/src/main/jniLibs`, the JavaScript runtime yt-dlp's challenge solver falls back to | MIT | <https://github.com/quickjs-ng/quickjs>; built from source here by `tools/quickjs/build-quickjs-android.sh` |
| Chaquopy 17 | embeds CPython 3.12 so yt-dlp runs inside the app | MIT (the Python runtime it embeds is under the Python Software Foundation licence) | <https://chaquo.com/chaquopy/> |
| yt-dlp | installed by Chaquopy; a newer wheel from PyPI is fetched and checked at launch | The Unlicense | <https://github.com/yt-dlp/yt-dlp> |
| Silero VAD | `silero_vad.bin` in `core/sound/src/main/resources`, the speech detector's weights, exported from the Silero VAD model and run by Totum's own Kotlin code (`SpeechModel`), for smart skip-silence | MIT | <https://github.com/snakers4/silero-vad> |
| Fluent Emoji (3D) | 78 pictures in `app/src/main/assets/kids/pictures`, made smaller and turned into WebP, for the kids' corner | MIT, copyright Microsoft Corporation; its text is in `app/src/main/assets/licenses/MIT-FluentEmoji.txt` | <https://github.com/microsoft/fluentui-emoji>; fetched by `tools/kids-pictures` |
| Material Design icons | 20 pictures for the parts of Totum, `app/src/main/res/drawable/ic_part_*.xml` | Apache-2.0, copyright Google LLC | <https://github.com/google/material-design-icons> |
| flag-icons | the three flags of the kids' corner, `app/src/main/res/drawable/kids_flag_*.xml`, turned from SVG into Android vector drawables | MIT, copyright 2013 Panayiotis Lipiridis; its text is in `app/src/main/assets/licenses/MIT-FlagIcons.txt` | <https://github.com/lipis/flag-icons>; fetched by `tools/kids-flags` |
| The kids' corner's voices | sound files in `app/src/main/assets/kids/voices`, cut and made equally loud; who made each one is in `lib/kids/src/main/resources/kids/credits.tsv` and on the app's own page | each keeps its own licence, named in that file | the links are in that file; collected by `tools/kids-voices` |
| yt-dlp-ejs | the challenge-solver scripts yt-dlp loads | The Unlicense, bundling third-party JavaScript under its own licences listed in that project | <https://github.com/yt-dlp/ejs> |

The Android libraries Totum is built with (Jetpack Compose, Media3, Room, OkHttp, Coil, kotlinx and the rest) are
declared in `gradle/libs.versions.toml` and are released under the Apache License 2.0 or a similarly permissive licence;
check a library's own page for the exact text before relying on this summary.

If a notice above is wrong or missing, please open an issue.
