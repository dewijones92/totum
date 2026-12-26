package com.dewijones92.totum.ui.common

import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.pins.PinHolding

enum class ShownOn(val words: String) {
    ROW("row"),
    CARD("card"),
    CARRY_ON("carry on"),
    UP_NEXT("up next"),
    PICKER("picker"),
    DOWNLOADS("downloads"),
    CLEAN_UP("clean up"),
    ITEM_MENU("item menu"),
    ITEM_PAGE("item page"),
    COLLECTION("collection row"),
    TORRENT("torrent result"),
}

enum class KeptAnswer(val words: String) {
    PHONE("phone"),
    PI("pi"),
    BOTH("both"),
    COMING("on its way"),
    NOT_SAVED("not saved"),
    NEVER_SAVED("online only"),
    ASKING("asking"),
    NOT_KNOWN("not known"),
    SOME_HERE("some here"),
    NONE_HERE("none here"),
    STREAMS("streams"),
    CANNOT_TELL("can't tell"),
    OTHER_DEVICE("only on another device"),
}

internal fun KeptWhere.answer(): KeptAnswer = when (this) {
    is KeptWhere.Here -> when (copies.map { it.place }.toSet()) {
        setOf(CopyPlace.PHONE) -> KeptAnswer.PHONE
        setOf(CopyPlace.PI) -> KeptAnswer.PI
        else -> KeptAnswer.BOTH
    }
    KeptWhere.OnItsWay -> KeptAnswer.COMING
    KeptWhere.NotSaved -> KeptAnswer.NOT_SAVED
    KeptWhere.NeverSaved -> KeptAnswer.NEVER_SAVED
    KeptWhere.Asking -> KeptAnswer.ASKING
    KeptWhere.NotKnown -> KeptAnswer.NOT_KNOWN
}

internal fun PinHolding.answer(): KeptAnswer = when (this) {
    is PinHolding.Whole -> someOrNone(offline.downloaded + onPi)
    is PinHolding.OnlyHere -> someOrNone(phone + pi)
    PinHolding.Streams -> KeptAnswer.STREAMS
    PinHolding.CannotTell -> KeptAnswer.CANNOT_TELL
}

internal fun OfflineCount.answer(): KeptAnswer = someOrNone(downloaded)

private fun someOrNone(count: Int) = if (count > 0) KeptAnswer.SOME_HERE else KeptAnswer.NONE_HERE

/** What each kind of place in the app last said of the things it showed: counts only, never what they were. */
class KeptTally {
    private val said = mutableMapOf<ShownOn, LinkedHashMap<String, KeptAnswer>>()

    fun note(shownOn: ShownOn, thing: String, answer: KeptAnswer) = synchronized(said) {
        val here = said.getOrPut(shownOn) { LinkedHashMap() }
        here.remove(thing)
        here[thing] = answer
        if (here.size > MOST_REMEMBERED) here.remove(here.keys.first())
        Unit
    }

    fun diagnostics(): Map<String, String> = synchronized(said) {
        said.entries.sortedBy { it.key }.associate { (shownOn, things) ->
            val counts = things.values.groupingBy { it }.eachCount().toSortedMap()
            "kept.${shownOn.words}" to counts.entries.joinToString(", ") { (answer, count) -> "${answer.words}=$count" }
        }
    }

    companion object {
        const val MOST_REMEMBERED = 2_000

        val shared = KeptTally()
    }
}
