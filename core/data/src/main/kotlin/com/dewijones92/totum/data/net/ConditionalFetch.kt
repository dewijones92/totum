package com.dewijones92.totum.data.net

public data class FeedValidators(val etag: String? = null, val lastModified: String? = null) {
    val isEmpty: Boolean get() = etag == null && lastModified == null

    override fun toString(): String = "etag=${etag ?: "none"} lastModified=${lastModified ?: "none"}"

    public companion object {
        public val NONE: FeedValidators = FeedValidators()
    }
}

public sealed interface ConditionalFetch {
    public data class Changed(val body: String, val validators: FeedValidators) : ConditionalFetch

    public data object NotModified : ConditionalFetch

    public data class Failed(val failure: FetchResult.Failure) : ConditionalFetch
}
