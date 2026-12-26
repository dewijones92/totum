@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

public enum class Paint {
    HONEY,
    FUR,
    ARM,
    TIP,
    CREAM,
    BROW,
    INK,
    WHITE,
    BLUSH,
    MOUTH,
    TONGUE,
    LEAF,
    LEAF_LIGHT,
    LEAF_DARK,
    PEBBLE,
    PEBBLE_LIGHT,
    PEBBLE_DARK,
    CLOTH,
    CLOTH_DARK,
    GOLD,
    STRAW,
    STRAW_DARK,
    RED,
    GLASS,
}

public interface Pen {
    public fun from(x: Float, y: Float)

    public fun to(x: Float, y: Float)

    public fun bend(byX: Float, byY: Float, x: Float, y: Float)

    public fun fill(paint: Paint, alpha: Float = 1f)

    public fun stroke(paint: Paint, wide: Float, alpha: Float = 1f)

    public fun oval(x: Float, y: Float, wide: Float, high: Float, paint: Paint, alpha: Float = 1f)

    public fun around(x: Float, y: Float, turned: Float, wide: Float = 1f, high: Float = 1f, draw: () -> Unit)
}

internal fun Pen.shape(points: FloatArray, paint: Paint, alpha: Float = 1f) {
    from(points[0], points[1])
    var nth = 2
    while (nth < points.size) {
        bend(points[nth], points[nth + 1], points[nth + 2], points[nth + 3])
        nth += BEND
    }
    fill(paint, alpha)
}

internal fun Pen.line(points: FloatArray, paint: Paint, wide: Float) {
    from(points[0], points[1])
    bend(points[2], points[3], points[4], points[5])
    stroke(paint, wide)
}

private const val BEND = 4
