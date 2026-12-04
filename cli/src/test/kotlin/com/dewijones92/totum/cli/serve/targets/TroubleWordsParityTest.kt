package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TroubleKind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class TroubleWordsParityTest {

    private fun appLine(name: String, label: String): String {
        val xml = File("../app/src/main/res/values/strings.xml").readText()
        val raw = Regex("""<string name="$name">([^<]*)</string>""").find(xml)!!.groupValues[1]
        return raw.replace("\\'", "'").replace("%1\$s", label)
    }

    private fun piLine(trouble: TroubleKind, kind: TargetKind) =
        TroubleWords.text("Soundbar", TargetTrouble(trouble), title = null, kind = kind)

    @Test
    fun `a speaker that never linked and one that went while playing say the same thing, on the Pi and on the phone`() {
        val sentence = "📶 Couldn't reach Soundbar: it's off or out of range"

        assertEquals(sentence, piLine(TroubleKind.NOT_CONNECTED, TargetKind.SPEAKER))
        assertEquals(sentence, piLine(TroubleKind.SWITCHED_OFF, TargetKind.SPEAKER))
        assertEquals(sentence, appLine("target_trouble_speaker_unreachable", "Soundbar"))
    }

    @Test
    fun `the Pi's words for a TV, a Chromecast and a browser are the phone's words, and have not changed`() {
        assertEquals(
            "📶 Couldn't reach Soundbar: it isn't connected (off or out of range)",
            piLine(TroubleKind.NOT_CONNECTED, TargetKind.TV),
        )
        assertEquals(
            appLine("target_trouble_not_connected", "Soundbar"),
            piLine(TroubleKind.NOT_CONNECTED, TargetKind.TV),
        )
        assertEquals(
            appLine("target_trouble_not_connected", "Soundbar"),
            piLine(TroubleKind.NOT_CONNECTED, TargetKind.CHROMECAST),
        )
        assertEquals(
            appLine("target_trouble_switched_off", "Soundbar"),
            piLine(TroubleKind.SWITCHED_OFF, TargetKind.TV),
        )
        assertEquals(
            appLine("target_trouble_closed", "Soundbar"),
            piLine(TroubleKind.SWITCHED_OFF, TargetKind.BROWSER),
        )
    }
}
