"""Takes the cures of the first review round out again. Then `check` and `check-screen` read which tests turned red."""
import glob
import sys
import xml.etree.ElementTree as ET


def sub(path, old, new):
    text = open(path).read()
    assert text.count(old) == 1, (path, old)
    open(path, "w").write(text.replace(old, new))


def check(wanted, where):
    red = [
        case.get("name")
        for path in glob.glob(where, recursive=True)
        for case in ET.parse(path).getroot().iter("testcase")
        if case.find("failure") is not None
    ]
    print("red:", red)
    sys.exit(0 if len(red) == len(wanted) and all(any(r.startswith(w) for r in red) for w in wanted) else 1)


if "check" in sys.argv:
    check(
        ["an item that follows without a gap goes on", "of two cousins the nearer one is shown"],
        "core/*/build/test-results/**/*.xml",
    )
elif "check-screen" in sys.argv:
    check(
        ["theNextItemKeepsTheCaptionsAndSegmentsItWasPutInLineWith"],
        "app/build/outputs/androidTest-results/**/TEST-*.xml",
    )
else:
    sub(
        "core/playback/src/main/kotlin/com/dewijones92/totum/playback/ItemContext.kt",
        "if (there == null) return this",
        "if (there == null || there.id.isNotEmpty()) return this",
    )
    sub(
        "core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/CaptionPick.kt",
        "private const val ONE_GOES_FURTHER = 2",
        "private const val ONE_GOES_FURTHER = 1",
    )
