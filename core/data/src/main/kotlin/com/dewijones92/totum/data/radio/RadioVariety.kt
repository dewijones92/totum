package com.dewijones92.totum.data.radio

public data class RadioRest(public val heardDays: Int, public val skippedDays: Int)

public enum class RadioVariety(
    public val diagName: String,
    public val temperature: Double,
    public val perArtist: Int,
    public val perSeedArtist: Int,
    public val rest: RadioRest?,
) {
    FAMILIAR(
        "familiar",
        temperature = 0.0,
        perArtist = MAX_SONGS_PER_ARTIST,
        perSeedArtist = Int.MAX_VALUE,
        rest = null,
    ),
    BALANCED(
        "balanced",
        temperature = 0.5,
        perArtist = 2,
        perSeedArtist = 5,
        rest = RadioRest(heardDays = 7, skippedDays = 14),
    ),
    ADVENTUROUS(
        "adventurous",
        temperature = 1.0,
        perArtist = 1,
        perSeedArtist = 2,
        rest = RadioRest(heardDays = 30, skippedDays = 60),
    ),
    ;

    public companion object {
        public val DEFAULT: RadioVariety = BALANCED

        public fun fromStored(name: String?): RadioVariety = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
