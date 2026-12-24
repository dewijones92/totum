package com.dewijones92.totum.data.targets

public enum class NoCaptions {
    PICTURE_ONLY,
    NONE_IN_THE_FILM,
    NOT_ANSWERED,
    NOT_LISTED,
    ;

    public companion object {
        public fun of(name: String?): NoCaptions? = entries.firstOrNull { it.name == name }
    }
}

public val TargetCaptions.noneBecause: NoCaptions?
    get() = if (offered.isEmpty()) NoCaptions.of(whyNone) else null

public val TargetCaptions.wanted: String?
    get() = if (on) language else null
