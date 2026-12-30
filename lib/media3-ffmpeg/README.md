# Totum TV's own sound decoder

Media3's FFmpeg sound decoder, for the sounds a TV cannot decode by itself, such as Dolby and DTS ([ADR 324](../../docs/adr/0324-totum-tv-decodes-for-itself-and-says-what-it-can-and-cannot-play.md)).
Google publishes no ready-made one.

- **The Java files, `ffmpeg_jni.cc` and `proguard-rules.txt` are Media3's own, unchanged**, from `libraries/decoder_ffmpeg` at the tag of the
  Media3 version in `gradle/libs.versions.toml`. Do not edit them. `tools/ffmpeg/same-as-media3.sh` is red in the "TV app" workflow when
  they differ, so a new Media3 cannot leave them behind. `tools/ffmpeg/same-as-media3.sh --take` fetches the right ones.
- **`libffmpegJNI.so` is not in the repo.** `tools/ffmpeg/build-media3-ffmpeg.sh <abi>…` builds it from FFmpeg's own release into
  `build/ffmpeg/jniLibs`. GitHub runs it before it builds the TV app. Without it the app still builds and plays, and says that it cannot
  decode those sounds.
