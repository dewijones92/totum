package com.dewijones92.totum.kids

public data class Picture(val word: Word, val drawn: String) {
    public fun friend(language: Language): Friend = Friend(drawn, word.clip(language))
}

public data class Turn(val round: Round, val say: List<Clip>)

public sealed interface Round {
    public val game: Game
    public val language: Language
    public val wagons: Int
    public val friends: List<Friend>
    public val question: Clip? get() = null
    public val page: Int get() = 0
    public val aboard: List<String> get() = friends.map(Friend::drawn)
    public val finished: Boolean get() = friends.size == wagons

    public val words: Set<Word>

    public fun tap(spot: Int): Turn

    public fun inLanguage(other: Language): Round
}
