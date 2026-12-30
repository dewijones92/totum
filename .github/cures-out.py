"""Takes the cures out again, so that the new test of each fault must turn red. Then `check` reads who did."""
import glob
import sys
import xml.etree.ElementTree as ET

A = "app/src/main/java/com/dewijones92/totum/"
C = "core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/"
D = "core/data/src/main/kotlin/com/dewijones92/totum/data/targets/"
S = "cli/src/main/kotlin/com/dewijones92/totum/cli/serve/"

RED = {
    "5 the captions of the Pi are offered": "a device that lists no captions offers what lies beside the film, and says",
    "5 and another choice sends the film again": "captions that go with the film send it again at its place, and only",
    "a start leaves what still plays alone": "a start leaves the captions of what still plays alone, and the new item",
    "a start only remembers, on the queue of the Pi": "captions are on in English until told otherwise, and every item that starts",
    "the limit holds in every way": "with a limit no way to the TV has the phone's higher picture, and without one",
    "6 a pick is the most that a TV gets": "the TV starts with the best, and a pick is the most that it gets",
    "9 a song on a player of the Pi": "a speaker says that the silences of a song are kept",
    "10 and 11 the Jellyfin app": "the Jellyfin app plays by itself, so nothing of the sound reaches it",
    "12 what the home server sends": "what the home server sends by itself goes without them",
    "14 captions inside a film": "the ones in a film can be chosen, beside the original and in the pieces",
    "14 while they are taken out": "while they are taken out of the film, that is said",
    "14 the menu of the phone": "a TV that lists no tracks is offered what it can be sent",
    "16 no gap": "it is put in line only on a device that can line it up",
    "18 fast start": "fast start counts only for a YouTube video that this phone plays",
    "19 the second line of captions": "a film whose sound is made anew",
}


def sub(path, *pairs):
    text = open(path).read()
    for old, new in pairs:
        assert text.count(old) == 1, (path, text.count(old), old)
        text = text.replace(old, new)
    open(path, "w").write(text)


def take_out():
    sub(
        S + "cast/ChromecastPlayer.kt",
        ("            captionsBeside.distinct()\n", "            emptyList()\n"),
        ("    override fun captionsForTheNextStart(language: String?) {\n        wantedCaptions = language\n", "    override fun captionsForTheNextStart(language: String?) {\n        showCaptions(language)\n"),
        ("get() = !control.listsCaptions && !liveNow && besideFor(wantedCaptions) != besideFor(sentCaptions)", "get() = false"),
    )
    sub(S + "targets/TargetDeck.kt", ("player.captionsForTheNextStart(", "player.showCaptions("), ("if (plays && player.captionsWaitForANewStart)", "if (plays && queue.current == null)"))
    sub(A + "video/LadderForADevice.kt", ("    if (atMost == null) return all\n", "    if (atMost != 1) return all\n"))
    sub(A + "ui/player/QualityThere.kt", ("    val sending = sending ?: return null\n", "    val sending = sending?.takeIf { it.saidAtMs == 1L } ?: return null\n"))
    sub(
        A + "ui/player/ChoiceThere.kt",
        ("isChosen && LocalUnavailable.current[feature] == null", "isChosen && (feature == PlayerFeature.BOOST || LocalPlayerDestination.current == null)"),
    )
    sub(
        D + "TargetFeatures.kt",
        ("get() = plays == TargetPlays.JELLYFIN_ONLY", "get() = false"),
        ("contentKind?.skipsSilence(true) != false", "contentKind?.skipsSilence(true) != null || true"),
    )
    sub(D + "WhatASendingGives.kt", ("    PlayerFeature.SECOND_CAPTIONS -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)\n", "    PlayerFeature.SECOND_CAPTIONS -> Given\n"))
    sub(C + "CastStreamServer.kt", ("    else -> copy(uri = ladder.maxBy { it.height }.url)\n", "    else -> this\n"))
    sub(A + "video/VideoPlaybackLauncher.kt", ("if (playback.castDevice.value != null) return sendAtMost", "if (playback.castDevice.value == \"\") return sendAtMost"))
    sub(C + "PublicCastRoute.kt", ("\n            .withCaptions(item.subtitlesOn, CaptionsGo.Nowhere(Reason.THIS_WAY_CANNOT_CARRY_IT))", ""))
    sub(C + "SendingFacts.kt", ("given?.languages.orEmpty()", "given?.languages.orEmpty().take(0)"), ("stillBeingSaved && item", "false && stillBeingSaved && item"))
    sub("core/playback/src/main/kotlin/com/dewijones92/totum/playback/SubtitleChoices.kt", ("inPlayer.ifEmpty { offeredThere.map { TextTrackSeen(it, null) } }", "inPlayer.ifEmpty { offeredThere.take(0).map { TextTrackSeen(it, null) } }"))
    sub(A + "playback/GaplessArmer.kt", ("ofThePi = false))?.whyNot != null)", "ofThePi = false))?.whyNot != null && remaining == -1L)"))
    sub(A + "ui/player/PlayerControls.kt", ("get() = state.sending == null && quality.streamsFromYouTube", "get() = true"))
    sub(A + "ui/player/PlaybackPreferences.kt", ("if (counts) R.string.sabr_playback_detail else R.string.sabr_playback_not_here", "if (counts || !counts) R.string.sabr_playback_detail else R.string.sabr_playback_not_here"))


ON_SCREEN = {
    "6 the tile": "onAnotherDeviceItIsWhatPlaysThereAndNotThePickOfThisPhone",
    "18 the tile": "fastStartSaysWhereItDoesNothing",
    "9 the tile": "aPlayerOfThePiSaysThatASoundFileKeepsItsSilences",
    "6 with a TV near by": "itLimitsWhatTheTvIsOfferedAndLeavesTheChoiceOfThisPhoneAlone",
}


def check(wanted, where):
    red, seen = [], []
    for path in glob.glob(where, recursive=True):
        for case in ET.parse(path).getroot().iter("testcase"):
            (red if case.find("failure") is not None else seen).append(case.get("name"))
    wrong = 0
    for fault, name in wanted.items():
        hits = [n for n in red if n.startswith(name)]
        ok = len(hits) > 0
        wrong += not ok
        print("🔴 red without its cure:" if ok else "❌ STILL GREEN OR NOT RUN:", fault, "|", name)
    print(len(red), "red,", len(seen), "green")
    sys.exit(1 if wrong else 0)


if "check" in sys.argv:
    check(RED, "**/build/test-results/**/*.xml")
elif "check-screen" in sys.argv:
    check(ON_SCREEN, "**/build/outputs/androidTest-results/**/TEST-*.xml")
else:
    take_out()
