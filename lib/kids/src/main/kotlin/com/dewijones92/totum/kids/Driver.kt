package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
public data class Driver(val name: String = "", val face: Face = Face.NOBODY, val animal: String? = null) {
    public val there: Boolean get() = name.isNotEmpty() || face != Face.NOBODY

    public fun named(typed: String): Driver =
        copy(name = typed.filterNot(Char::isISOControl).trimStart().take(MOST_LETTERS))

    public fun drawnAs(drawn: String): Driver = copy(face = Face.ANIMAL, animal = drawn)

    public fun photographed(): Driver = copy(face = Face.PHOTO, animal = null)

    public companion object {
        public const val MOST_LETTERS: Int = 16
        public val ANIMALS: List<String> = listOf(
            "🐶", "🐱", "🐰", "🦊", "🐻", "🦁", "🐯", "🐸", "🐵", "🐷", "🦖",
        )
        public val HELLO: Clip = Clip(WordId("hello"), Language.ENGLISH)
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        public fun encode(driver: Driver): String = json.encodeToString(serializer(), driver)

        public fun decode(text: String): Driver = json.decodeFromString(serializer(), text)
    }
}

public enum class Face { NOBODY, ANIMAL, PHOTO }
