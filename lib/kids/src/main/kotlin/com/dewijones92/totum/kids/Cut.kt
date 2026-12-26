package com.dewijones92.totum.kids

public data class Cut(
    val wide: Int,
    val high: Int,
    val x: Float = wide / 2f,
    val y: Float = high / 2f,
    val closer: Float = 1f,
) {
    public val side: Float get() = minOf(wide, high) / closer
    public val left: Int get() = (x - side / 2).toInt().coerceIn(0, wide - pixels)
    public val top: Int get() = (y - side / 2).toInt().coerceIn(0, high - pixels)
    public val pixels: Int get() = side.toInt().coerceIn(1, minOf(wide, high))

    public fun moved(right: Float, down: Float): Cut = copy(x = x - right * side, y = y - down * side).inside()

    public fun seenFrom(closer: Float): Cut = copy(closer = closer.coerceIn(1f, CLOSEST)).inside()

    private fun inside() = copy(
        x = x.coerceIn(side / 2, maxOf(side / 2, wide - side / 2)),
        y = y.coerceIn(side / 2, maxOf(side / 2, high - side / 2)),
    )

    public companion object {
        public const val CLOSEST: Float = 5f
    }
}
