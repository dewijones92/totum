package com.dewijones92.totum.kids

public sealed interface Sounding

public data class Call(val animal: WordId) : Sounding {
    val asset: String get() = "$FOLDER/${animal.value}.ogg"

    public companion object {
        public const val FOLDER: String = "kids/calls"
    }
}

public object Calls {
    private val rows: List<Map<String, String>> by lazy { Tables.rows("calls.tsv") }

    public val all: Set<Call> by lazy { rows.map { Call(WordId(it.getValue("id"))) }.toSet() }

    public val credits: List<Credit> by lazy { rows.map { creditIn(it, key = it.getValue("id")) } }

    public fun of(word: WordId): Call? = Call(word).takeIf { it in all }
}
