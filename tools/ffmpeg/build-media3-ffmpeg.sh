#!/usr/bin/env bash
# Builds libffmpegJNI.so, the sound decoder of Totum TV, for the ABIs named (armeabi-v7a, arm64-v8a, x86), into the folder that
# lib/media3-ffmpeg packs. With its options below, this is what LGPL FFmpeg asks for: anybody can build it again, or another one.
# usage: build-media3-ffmpeg.sh <abi>...
#        build-media3-ffmpeg.sh --made-of   (one line that changes with what it is built from, the key of the release's cache)
set -euo pipefail

root=$(cd "$(dirname "$0")/../.." && pwd)
VERSION=$(sed -n 's/^VERSION=\([0-9.]*\)$/\1/p' "$root/tools/ffmpeg/build-ffmpeg-android.sh")
# Of the release on ffmpeg.org. It belongs to VERSION, so a new version needs a new one.
SHA256=d1406dea139dba8b99409d78222272fe25fe30cc5dad7e11c70874f45e4ed17f
# The decoders that Media3's FfmpegLibrary can ask for. No --enable-gpl and no --enable-nonfree.
DECODERS="aac ac3 alac amrnb amrwb dca eac3 flac mlp mp3 opus pcm_alaw pcm_mulaw truehd vorbis"
# The lowest Android of the TV app, tvMinSdk in gradle/libs.versions.toml.
API=$(sed -n 's/^tvMinSdk = "\([0-9]*\)"$/\1/p' "$root/gradle/libs.versions.toml")

if [ "${1:-}" = --made-of ]; then
  { cat "$0" "$root/lib/media3-ffmpeg/src/main/jni/ffmpeg_jni.cc"; echo "$VERSION $SHA256 $API"; } | sha256sum | cut -d ' ' -f 1
  exit 0
fi
[ "$#" -gt 0 ] || { echo "usage: build-media3-ffmpeg.sh <abi>..." >&2; exit 2; }
ndk="${FFMPEG_NDK:-${ANDROID_NDK_HOME:?the Android NDK folder}}"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
module="$root/lib/media3-ffmpeg"
work="$module/build/ffmpeg"
source="$work/ffmpeg-$VERSION"
echo "FFmpeg $VERSION for Android $API with the NDK $(sed -n 's/^Pkg.Revision *= *//p' "$ndk/source.properties"): $*"

mkdir -p "$work"
if [ ! -f "$source/configure" ]; then
  archive="$work/ffmpeg-$VERSION.tar.xz"
  curl -fsS --retry 4 --retry-all-errors --max-time 180 -o "$archive" "https://ffmpeg.org/releases/ffmpeg-$VERSION.tar.xz"
  echo "$SHA256  $archive" | sha256sum --check --strict
  tar -xJf "$archive" -C "$work"
fi

options=(
  --target-os=android --enable-cross-compile --enable-static --disable-shared --enable-pic
  --disable-everything --disable-autodetect --disable-programs --disable-doc --disable-debug --disable-network
  --disable-avdevice --disable-avformat --disable-swscale --disable-postproc --disable-avfilter --enable-swresample
)
for decoder in $DECODERS; do options+=("--enable-decoder=$decoder"); done

build() {
  local abi="$1" triple="$2"
  shift 2
  local folder="$work/$abi" out="$module/build/ffmpeg/jniLibs/$abi"
  rm -rf "$folder"
  mkdir -p "$folder" "$out"
  cd "$folder"
  "$source/configure" --prefix="$folder/made" "${options[@]}" "$@" \
    --cc="$bin/$triple$API-clang" --cxx="$bin/$triple$API-clang++" --ar="$bin/llvm-ar" --nm="$bin/llvm-nm" \
    --ranlib="$bin/llvm-ranlib" --strip="$bin/llvm-strip" || { tail -40 ffbuild/config.log; exit 1; }
  make -j"$(nproc)" > make.log 2>&1 || { tail -40 make.log; exit 1; }
  make install-libs install-headers > /dev/null
  "$bin/$triple$API-clang++" -std=c++11 -O2 -fPIC -fvisibility=hidden -shared -static-libstdc++ \
    -I"$folder/made/include" "$module/src/main/jni/ffmpeg_jni.cc" -o "$out/libffmpegJNI.so" \
    -L"$folder/made/lib" -lswresample -lavcodec -lavutil -lm -llog \
    -Wl,-soname,libffmpegJNI.so -Wl,-Bsymbolic -Wl,--no-undefined -Wl,--gc-sections -Wl,--exclude-libs,ALL \
    -Wl,-z,max-page-size=16384 -Wl,-s
  if "$bin/llvm-readelf" -d "$out/libffmpegJNI.so" | grep TEXTREL; then
    echo "::error::Android does not load $abi/libffmpegJNI.so: it has text relocations"
    exit 1
  fi
  "$bin/llvm-nm" -D --defined-only "$out/libffmpegJNI.so" | grep JNI_OnLoad > /dev/null
  echo "$abi: $(stat -c %s "$out/libffmpegJNI.so") bytes in ${SECONDS} s so far"
}

for abi in "$@"; do
  case "$abi" in
    armeabi-v7a) build "$abi" armv7a-linux-androideabi --arch=arm --cpu=armv7-a --extra-cflags="-mfloat-abi=softfp" ;;
    arm64-v8a) build "$abi" aarch64-linux-android --arch=aarch64 --cpu=armv8-a ;;
    # Its assembler needs text relocations, and only the emulator is x86.
    x86) build "$abi" i686-linux-android --arch=x86 --cpu=i686 --disable-asm ;;
    *) echo "no such ABI: $abi" >&2; exit 2 ;;
  esac
done
