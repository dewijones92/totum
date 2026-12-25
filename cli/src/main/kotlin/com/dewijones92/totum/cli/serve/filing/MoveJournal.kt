package com.dewijones92.totum.cli.serve.filing

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import java.io.File

class MoveJournal(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {

    @Synchronized
    fun append(moves: List<Pair<String, String>>) {
        val usable = moves.filter { (from, to) -> listOf(from, to).none { '\t' in it || '\n' in it } }
        if (usable.size != moves.size) {
            Diag.warn(
                "filing",
                "${moves.size - usable.size} move(s) have a tab or newline in a path and are not journalled",
            )
        }
        if (usable.isEmpty()) return
        file.parentFile?.mkdirs()
        file.appendText(usable.joinToString("") { (from, to) -> "$from\t$to\n" })
        Diag.log("filing", "dewidebug ${usable.size} library move(s) written to the journal at ${file.path}")
    }

    @Synchronized
    fun note(from: String, to: String) {
        if (listOf(from, to).any { '\t' in it || '\n' in it }) {
            Diag.warn("filing", "dewidebug a move has a tab or newline in a path, so it is made without a note first")
            return
        }
        write(pending().filterNot { it.first == from } + (from to to))
    }

    @Synchronized
    fun drop(from: String) {
        val waiting = pending()
        val left = waiting.filterNot { it.first == from }
        if (left.size != waiting.size) write(left)
    }

    private fun write(moves: List<Pair<String, String>>) =
        file.writeTextReplacing(moves.joinToString("") { (from, to) -> "$from\t$to\n" }, durable = true)

    @Synchronized
    fun pending(): List<Pair<String, String>> {
        if (!file.isFile) return emptyList()
        return file.readLines().mapNotNull { line ->
            line.split('\t').takeIf { it.size == FIELDS }?.let { it[0] to it[1] }
        }
    }

    fun settle() {
        if (!file.isFile) return
        val done = File(file.parentFile, "${file.nameWithoutExtension}.applied-${clock()}.${file.extension}")
        val renamed = file.renameTo(done)
        Diag.log(
            "filing",
            "dewidebug the move journal ${file.path} was applied; kept as ${done.name} (renamed=$renamed)",
        )
    }

    companion object {
        private const val FIELDS = 2

        fun inDataDir(dataDir: File): MoveJournal = MoveJournal(File(dataDir, "library-moves.tsv"))

        fun ofFilings(dataDir: File): MoveJournal = MoveJournal(File(dataDir, "filing-moves.tsv"))
    }
}
