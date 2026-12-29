package com.dewijones92.totum.data.words.fake

import com.dewijones92.totum.data.words.WordsChoice
import com.dewijones92.totum.data.words.WordsChoices

public class InMemoryWordsChoices : WordsChoices {
    private val all = mutableMapOf<String, WordsChoice>()

    override fun of(key: String): WordsChoice? = all[key]

    override fun put(key: String, choice: WordsChoice) {
        all[key] = choice
    }
}
