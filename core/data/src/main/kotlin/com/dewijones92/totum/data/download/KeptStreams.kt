package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import java.io.File
import java.io.IOException

public class KeptStream internal constructor(public val file: File) {

    private val note = File("${file.path}.of")
    private var startsAfreshUncounted = false

    public val bytes: Long get() = file.length()

    public val identity: String? get() = note.linesOrNone().firstOrNull()?.takeIf { it.isNotBlank() }

    public fun goesOnAs(identity: String?): Boolean {
        val lines = note.linesOrNone()
        val was = lines.firstOrNull()?.takeIf { it.isNotBlank() }
        if (identity != null && was == identity) return true
        val counts = was != null && bytes > 0 && !startsAfreshUncounted
        val restarts = (lines.getOrNull(1)?.toIntOrNull() ?: 0) + if (counts) 1 else 0
        startsAfreshUncounted = false
        if (bytes > 0) {
            Diag.log(
                "download",
                "dewidebug ${file.path.takeLast(NAME_CHARS)}: ${bytes}B dropped, they are of another file " +
                    "[was=$was now=$identity restarts=$restarts of $MOST_RESTARTS]",
            )
        }
        file.delete()
        note.writeOrSay("${identity.orEmpty()}\n$restarts")
        return restarts <= MOST_RESTARTS
    }

    internal fun countRestartsAfresh() {
        val was = note.linesOrNone().firstOrNull() ?: return
        note.writeOrSay("$was\n0")
    }

    internal fun mayBecomeAnotherFile() {
        countRestartsAfresh()
        startsAfreshUncounted = true
    }

    private companion object {
        const val MOST_RESTARTS = 1
        const val NAME_CHARS = 24
    }
}

public class KeptStreams(public val target: File, private val clockMs: () -> Long = System::currentTimeMillis) {

    private val folder = target.keptStreamsDir()
    private val note = File(folder, "tries")
    private val soundOnlyNote = File(folder, "sound-only")
    private val askedNote = File(folder, "asked")
    private val refusedNote = File(folder, "refused")

    public val sound: KeptStream = KeptStream(File(folder, "audio"))
    public val picture: KeptStream = KeptStream(File(folder, "video"))
    public val merged: File = File(folder, "merged")

    public val bytes: Long get() = sound.bytes + picture.bytes

    public val onlyTheSoundFromNowOn: Boolean get() = soundOnlyNote.exists()

    public val pictureGivenUp: Boolean get() = tries().inVain >= TRIES_IN_VAIN

    public fun open(asked: Int? = null) {
        folder.dropIfOutlived(clockMs())
        folder.mkdirs()
        merged.delete()
        val before = askedNote.linesOrNone().firstOrNull()
        if (before != null && before != "$asked") askedForAnother(before, "$asked")
        askedNote.writeOrSay("$asked")
    }

    private fun askedForAnother(before: String, now: String) {
        Diag.log(
            "download",
            "dewidebug ${folder.name}: asked for height $now now, for $before before, so its tries and restarts are " +
                "counted afresh [sound=${sound.bytes}B picture=${picture.bytes}B soundOnly=$onlyTheSoundFromNowOn]",
        )
        listOf(note, soundOnlyNote, refusedNote).forEach { it.delete() }
        listOf(sound, picture).forEach { it.mayBecomeAnotherFile() }
    }

    public fun drop() {
        folder.deleteRecursively()
    }

    public fun dropForItsSoundOnly() {
        val asked = askedNote.linesOrNone().firstOrNull()
        drop()
        folder.mkdirs()
        asked?.let(askedNote::writeOrSay)
        soundOnlyNote.writeOrSay("")
    }

    public suspend fun stoppedByTheNetwork() {
        val right = currentFetchRight()()
        val before = tries()
        val gained = bytes - before.furthest
        val now = when {
            right != FetchRight.ALLOWED -> before.copy(furthest = maxOf(before.furthest, bytes))
            gained >= A_STEP_FORWARD_BYTES -> Tries(0, bytes)
            else -> Tries(before.inVain + 1, maxOf(before.furthest, bytes))
        }
        note.writeOrSay("${now.inVain}\n${now.furthest}")
        Diag.log(
            "download",
            "dewidebug ${folder.name}: stopped at ${bytes}B, ${gained}B further than ever before, so " +
                "${now.inVain} of $TRIES_IN_VAIN tries in vain [right=$right]",
        )
    }

    public fun anotherAddressIsWorthIt(): Boolean {
        val lines = refusedNote.linesOrNone()
        val had = lines.firstOrNull()?.toIntOrNull() ?: 0
        val gained = bytes - (lines.getOrNull(1)?.toLongOrNull() ?: 0)
        val worthIt = had == 0 || (had < MOST_FRESH_ADDRESSES && gained >= A_STEP_FORWARD_BYTES)
        Diag.log(
            "download",
            "dewidebug ${folder.name}: refused at ${bytes}B, ${gained}B further than at the refusal before, with " +
                "$had of $MOST_FRESH_ADDRESSES fresh addresses asked for, so ${if (worthIt) "one more" else "no more"}",
        )
        if (worthIt) refusedNote.writeOrSay("${had + 1}\n$bytes")
        return worthIt && refusedNote.exists()
    }

    public fun countAfresh() {
        note.writeOrSay("0\n${tries().furthest}")
        refusedNote.delete()
        listOf(sound, picture).forEach { it.countRestartsAfresh() }
    }

    private fun tries(): Tries = note.linesOrNone().let { lines ->
        Tries(lines.firstOrNull()?.toIntOrNull() ?: 0, lines.getOrNull(1)?.toLongOrNull() ?: 0)
    }

    private data class Tries(val inVain: Int, val furthest: Long)

    private companion object {
        const val TRIES_IN_VAIN = 4
        const val MOST_FRESH_ADDRESSES = 5
    }
}

private fun File.linesOrNone(): List<String> = try {
    if (exists()) readLines() else emptyList()
} catch (e: IOException) {
    Diag.warn("download", "dewidebug $name could not be read, so what it says is not used", e)
    emptyList()
}

private fun File.writeOrSay(text: String) {
    try {
        writeText(text)
    } catch (e: IOException) {
        Diag.warn("download", "dewidebug $name could not be written, so the next try starts afresh", e)
        delete()
    }
}
