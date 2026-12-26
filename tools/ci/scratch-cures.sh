#!/bin/bash
C=app/src/main/java/com/dewijones92/totum/cast
Q=app/src/main/java/com/dewijones92/totum/queue/PlaybackQueue.kt
T=app/src/main/java/com/dewijones92/totum/targets/TargetsRepository.kt
take_out() {
  case $1 in
    nothing-plays-before-the-tv)
      sed -i '/private fun notConnected/,/^    }/ s/send.item = null/Unit/' $C/ChromecastSends.kt ;;
    the-send-is-kept)
      sed -i 's/now.device == device)/now.device == device \&\& !now.connected)/; s/old.job?.cancel(/if (!old.connected) old.job?.cancel(/' $C/ChromecastSends.kt
      sed -i 's/if (sending !== send) return null/if (sending !== send) return send.item/' $C/ChromecastSends.kt ;;
    this-phone-counts) sed -i '/^        phonePicked()$/d' app/src/main/java/com/dewijones92/totum/targets/TargetsRepository.kt ;;
    a-tv-that-is-gone) sed -i '/^        dropIfTheTvIsGone(send, tv)$/d' $C/ChromecastSends.kt ;;
    the-same-tv) sed -i 's/(tv != null \&\& now == tv)/now != null/' $C/ChromecastSends.kt ;;
    by-the-session-name) sed -i 's/val tv = ports.starts.device.value/val tv: String? = send.device/' $C/ChromecastSends.kt ;;
    counted-from-the-tap) sed -i '/private suspend fun arrived/,/^    }/ s/if (droppedForNewer(send)) return/noteWhatIsChosen(send)/' $C/ChromecastSends.kt ;;
    the-home-device-stays) sed -i 's/return anotherDevice$/return false/' $C/ChromecastSends.kt ;;
    the-last-tap-counts) sed -i '/private fun tappedAgain/,/^    }/ s/send.homeDeviceBefore = ports.homeDevice()/Unit/' $C/ChromecastSends.kt ;;
    a-newer-choice-wins-at-all) take_out the-send-is-kept; take_out a-newer-play-wins ;;
    a-newer-play-wins) sed -i 's/^        droppedForNewer(send)$/        Unit/' $C/ChromecastSends.kt ;;
    going-on-is-no-choice) sed -i 's/reason?.wentOnByItself == false/reason != null/' $Q ;;
    the-chosen-device-stays) sed -i 's/^\( *\)val wasThere = /\1selectPhoneTarget()\n\1val wasThere = /' $C/ChromecastSends.kt ;;
    the-route-is-let-go) sed -i '/scanner::letGoOfChromecastRoute/d' $C/ChromecastSends.kt ;;
    cancel-says-nothing) sed -i '/ports.starts.letGo(/d' $C/ChromecastSends.kt ;;
    two-taps-are-one) sed -i 's/now.device == device)/now.device == "$device?")/' $C/ChromecastSends.kt ;;
    no-old-item) sed -i 's/unsent?.takeIf { it.problem == problem }?.send/unsent?.send/' $C/ChromecastSends.kt ;;
    said-at-once) sed -i '/trouble(mine, CastTrouble.FAILED, why)/d' $C/CastStarts.kt ;;
    an-old-session-is-not-this-one) sed -i 's/= session === other || .*/= session === other || other !== this/' $C/CastStarts.kt ;;
    the-route-after-the-session) sed -i 's/if (before != null \&\& !before.byRoute/if (before != null \&\& before.byRoute/' $C/CastStarts.kt ;;
    only-when-cast-since-opened) sed -i 's/!castSinceOpened || device == null/device == null/' $C/CastStarts.kt ;;
    kid-tv-says-it-itself) sed -i 's/if (!mine.device.equals(saidByTheOneWhoWaits, ignoreCase = true)) unsaid/unsaid/' $C/CastStarts.kt ;;
    not-when-old) sed -i 's/ageMs <= WORTH_SAYING_MS/ageMs >= 0/' $C/CastStarts.kt ;;
    left-for-another) sed -i '/if (before != null) left(before, device)/d' $C/CastStarts.kt ;;
    the-socket-errors) sed -i 's/if (code in socketErrors)/if (code == -1)/' $C/CastCodes.kt ;;
    nothing) return 0 ;;
  esac
  ! git diff --quiet
}
[ "$1" = "--only-look" ] && { for cure in "${@:2}"; do take_out "$cure" || echo "NOT TAKEN OUT: $cure"; git diff -U0 | grep '^[-+] '; git checkout -q -- $C $Q $T; done; exit; }
for cure in "$@"; do
  echo "::group::without $cure"
  take_out "$cure" || { echo "::error::$cure was not taken out"; exit 1; }
  ./gradlew :app:testDebugUnitTest --tests '*cast.CastStartsTest' --tests '*cast.ChromecastSendsTest' --tests '*cast.CastCodesTest' --tests '*cast.NearbyDeviceControllerTest' --tests '*kidlock*'
  code=$?
  mkdir -p "out/$cure" && cp -r app/build/test-results "out/$cure/" && git diff > "out/$cure/taken-out.diff"
  rm -rf app/build/test-results
  git checkout -q -- $C $Q $T
  echo "::endgroup::"
  echo "without $cure: gradle ended with $code"
  [ "$cure" = nothing ] && [ $code -ne 0 ] && exit $code
done
exit 0
