package com.dewijones92.totum.cli.serve.cast.receivers

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

internal data class Part(val left: Double, val right: Double, val top: Double, val bottom: Double)

internal val LEFT_HALF = Part(left = 0.0, right = 0.5, top = 0.0, bottom = 1.0)
internal val RIGHT_HALF = Part(left = 0.5, right = 1.0, top = 0.0, bottom = 1.0)
internal val WHERE_WORDS_ARE = Part(left = 0.1, right = 0.48, top = 0.6, bottom = 1.0)

/** So much of [WHERE_WORDS_ARE] is white once words are there. */
internal const val WORDS_SHARE = 0.005

internal val TOP_OF_AN_UPRIGHT_ONE = Part(left = 0.42, right = 0.58, top = 0.0, bottom = 0.5)
internal val BOTTOM_OF_AN_UPRIGHT_ONE = Part(left = 0.42, right = 0.58, top = 0.5, bottom = 1.0)

/** One look at the screen of a receiver. */
internal class Shot(private val image: BufferedImage) {

    constructor(file: File) : this(checkNotNull(ImageIO.read(file)) { "$file is not a picture" })

    private fun share(part: Part, test: (x: Int, y: Int) -> Boolean): Double {
        val across = (image.width * part.left).toInt() until (image.width * part.right).toInt() step EVERY
        val down = (image.height * part.top).toInt() until (image.height * part.bottom).toInt() step EVERY
        val spots = across.flatMap { x -> down.map { y -> x to y } }
        return spots.count { (x, y) -> test(x, y) }.toDouble() / spots.size
    }

    private fun colours(x: Int, y: Int) = Color(image.getRGB(x, y)).let { listOf(it.red, it.green, it.blue) }

    fun greenIn(part: Part): Double = share(part, ::isGreen)

    /** White or yellow, with the film going on below. So the white bar of a launcher at the edge is no word. */
    fun wordsIn(part: Part): Double = share(part) { x, y ->
        isWhite(x, y) && (y until image.height step EVERY).any { below -> isGreen(x, below) }
    }

    private fun isWhite(x: Int, y: Int): Boolean {
        val (red, green, _) = colours(x, y)
        return red > WHITE && green > WHITE
    }

    private fun isGreen(x: Int, y: Int): Boolean {
        val (red, green, blue) = colours(x, y)
        return green > BRIGHT && red < DARK && blue < DARK
    }

    fun changedIn(part: Part, later: Shot): Double = share(part) { x, y ->
        colours(x, y).zip(later.colours(x, y)).any { (before, after) -> abs(before - after) > DIFFERENT }
    }

    private companion object {
        const val EVERY = 4
        const val BRIGHT = 90
        const val DARK = 80
        const val WHITE = 190
        const val DIFFERENT = 40
    }
}
