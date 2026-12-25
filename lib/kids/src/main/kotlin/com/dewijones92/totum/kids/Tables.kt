package com.dewijones92.totum.kids

internal object Tables {
    fun rows(name: String): List<Map<String, String>> {
        val lines = checkNotNull(javaClass.getResourceAsStream("/kids/$name")) { "no table $name" }
            .bufferedReader().use { it.readLines() }.filter(String::isNotBlank)
        val columns = lines.first().split('\t')
        return lines.drop(1).map { line ->
            val cells = line.split('\t')
            check(cells.size == columns.size) { "$name has ${cells.size} cells, not ${columns.size}, in: $line" }
            columns.zip(cells).toMap()
        }
    }
}

public object Words {
    public val all: List<Word> by lazy { Tables.rows("words.tsv").map(::word) }

    private val byId: Map<WordId, Word> by lazy { all.associateBy(Word::id) }

    public operator fun get(id: WordId): Word = byId.getValue(id)

    public val numbers: List<Word> by lazy { all.filter { it.set == WordSet.NUMBERS } }

    private fun word(row: Map<String, String>) = Word(
        id = WordId(row.getValue("id")),
        set = WordSet.valueOf(row.getValue("set").uppercase()),
        pictures = row.getValue("pictures").split(' '),
        written = Language.entries.associateWith { row.getValue(it.englishName.lowercase()) },
        pinyin = row.getValue("pinyin"),
        looksLike = row.getValue("looks_like"),
    )
}

public data class Credit(
    val key: String,
    val author: String,
    val work: String,
    val link: String,
    val licence: String,
    val licenceLink: String,
    val changes: String,
)

public object Clips {
    public val credits: List<Credit> by lazy {
        Tables.rows("credits.tsv").map { row ->
            Credit(
                key = row.getValue("key"),
                author = row.getValue("author"),
                work = row.getValue("work"),
                link = row.getValue("link"),
                licence = row.getValue("licence"),
                licenceLink = row.getValue("licence_link"),
                changes = row.getValue("changes"),
            )
        }
    }

    public val creditOf: Map<Clip, String> by lazy {
        Tables.rows("clips.tsv").associate { row ->
            val language = Language.entries.first { it.code == row.getValue("language") }
            Clip(WordId(row.getValue("id")), language) to row.getValue("credit")
        }
    }

    public val all: Set<Clip> get() = creditOf.keys

    private val byKey: Map<String, Credit> by lazy { credits.associateBy(Credit::key) }

    public fun creditFor(clip: Clip): Credit = byKey.getValue(creditOf.getValue(clip))
}
