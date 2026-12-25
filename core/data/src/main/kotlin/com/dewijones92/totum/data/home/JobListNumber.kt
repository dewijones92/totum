package com.dewijones92.totum.data.home

public data class JobListNumber(val list: String, val at: Long) {
    public val text: String get() = "$list.$at"

    public companion object {
        public const val NONE_HELD: String = ""

        public fun of(text: String?): JobListNumber? {
            val parts = text.orEmpty().split('.')
            val at = parts.getOrNull(1)?.toLongOrNull()
            return if (parts.size == 2 && parts[0].isNotEmpty() && at != null) JobListNumber(parts[0], at) else null
        }
    }
}
