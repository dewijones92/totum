package com.dewijones92.totum.cli.serve.filing

import com.dewijones92.totum.common.Diag
import java.io.File

class MoveJournal(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {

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
    }
}
