#!/bin/bash
C=core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast
D=$C/control/DlnaControl.kt
P=core/playback/src/main/kotlin/com/dewijones92/totum/playback/cast
take_out() {
  case $1 in
    told-a-video) sed -i 's/if (asVideo) Didl.VIDEO else Didl.MUSIC/Didl.MUSIC/' $D ;;
    never-audio-hls) sed -i 's/if (asVideo) contentType else hlsMime/hlsMime/' $D ;;
    a-song-stays) sed -i 's/isKodi \&\& picture == true/isKodi/' $D ;;
    only-kodi) sed -i 's/get() = device?.model == KODI/get() = device != null/' $D ;;
    the-format) sed -i 's/if (isKodi) CastFormat.HLS_KODI_DLNA else CastFormat.HLS$/CastFormat.HLS/' $D ;;
    playing-is-believed) sed -i 's/"PLAYING" -> .*/"PLAYING" -> RendererState.PLAYING/' $D ;;
    our-address) sed -i 's/position\["TrackURI"\]?.trim() == loadedUrl \&\& //' $D ;;
    a-length-or-a-place) sed -i 's/ == loadedUrl \&\& (.*)$/ == loadedUrl/' $D ;;
    the-seek-is-held) sed -i 's/seeksOnlyWhilePlaying = { isKodi }/seeksOnlyWhilePlaying = { false }/' $D ;;
    the-held-place-shows) sed -i 's/val place = .*/val place = seen.positionMs/' $C/control/RendererWatch.kt ;;
    others-seek-paused) sed -i 's/latest?.paused == true \&\& seeksOnlyWhilePlaying()/latest?.paused == true/' $C/control/RendererWatch.kt ;;
    the-ending) sed -i 's/        pictureEnding = ".mp4",/        pictureEnding = "",/' $C/CastFormat.kt ;;
    the-ending-is-answered) sed -i 's/CastFormat.withoutPictureEnding(\(parts.*\))$/\1/' $C/CastStreamServer.kt ;;
    an-old-home-server) sed -i 's/if (this == HLS_KODI_DLNA) HLS_FFMPEG.name else name/name/' $C/CastFormat.kt ;;
    what-kodi-shows) sed -i '/lower == "kodi" ->/d' core/domain/src/main/kotlin/com/dewijones92/totum/domain/CastScreen.kt ;;
    the-phone-passes-it-on) sed -i 's/, startAtMs, stream.picture)/, startAtMs)/' $P/CastControlPlayer.kt ;;
    nothing) return 0 ;;
  esac
  ! git diff --quiet
}
[ "$1" = "--only-look" ] && { for cure in "${@:2}"; do take_out "$cure" || echo "NOT TAKEN OUT: $cure"; echo "== $cure"; git diff -U0 | grep '^[-+] '; git checkout -q -- core; done; exit; }
for cure in "$@"; do
  echo "::group::without $cure"
  take_out "$cure" || { echo "::error::$cure was not taken out"; exit 1; }
  ./gradlew --continue :core:cast:test --tests '*DlnaControlTest' --tests '*PauseMirrorTest' --tests '*CastFormatTest' --tests '*CastStreamServerHlsPictureTest' \
    :core:domain:test --tests '*CastScreenCodecCapsTest' :core:playback:testDebugUnitTest --tests '*CastControlPlayerTest'
  code=$?
  for m in cast domain playback; do mkdir -p "out/$cure/$m"; cp -r core/$m/build/test-results "out/$cure/$m/"; rm -rf core/$m/build/test-results; done
  git diff > "out/$cure/taken-out.diff"
  git checkout -q -- core
  echo "::endgroup::"
  echo "without $cure: gradle ended with $code"
  [ "$cure" = nothing ] && [ $code -ne 0 ] && exit $code
done
exit 0
