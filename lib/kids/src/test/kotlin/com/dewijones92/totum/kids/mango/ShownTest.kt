package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.OwnTake
import org.junit.Test
import java.io.File
import java.util.Locale

class ShownTest {
    private val out = File("build/mango").apply { mkdirs() }

    private class Svg : Pen {
        val text = StringBuilder()
        private var path = StringBuilder()
        private fun n(v: Float) = String.format(Locale.ROOT, "%.2f", v)
        override fun from(x: Float, y: Float) { path = StringBuilder("M${n(x)} ${n(y)}") }
        override fun to(x: Float, y: Float) { path.append("L${n(x)} ${n(y)}") }
        override fun bend(byX: Float, byY: Float, x: Float, y: Float) { path.append("Q${n(byX)} ${n(byY)} ${n(x)} ${n(y)}") }
        override fun fill(paint: Paint, alpha: Float) { text.append("<path d=\"${path}Z\" fill=\"${of(paint)}\" opacity=\"$alpha\"/>") }
        override fun stroke(paint: Paint, wide: Float, alpha: Float) { text.append("<path d=\"$path\" fill=\"none\" stroke-linecap=\"round\" stroke-linejoin=\"round\" stroke=\"${of(paint)}\" stroke-width=\"$wide\" opacity=\"$alpha\"/>") }
        override fun oval(x: Float, y: Float, wide: Float, high: Float, paint: Paint, alpha: Float) { text.append("<ellipse cx=\"${n(x)}\" cy=\"${n(y)}\" rx=\"${n(wide)}\" ry=\"${n(high)}\" fill=\"${of(paint)}\" opacity=\"$alpha\"/>") }
        override fun around(x: Float, y: Float, turned: Float, wide: Float, high: Float, draw: () -> Unit) {
            text.append("<g transform=\"translate(${n(x)} ${n(y)}) rotate(${n(turned)}) scale(${n(wide)} ${n(high)})\">"); draw(); text.append("</g>")
        }
        private fun of(p: Paint) = when (p) {
            Paint.HONEY -> "url(#hon)"; Paint.CREAM -> "url(#crm)"; Paint.FUR -> "#b06527"; Paint.ARM -> "#c98038"; Paint.TIP -> "#7d4216"; Paint.BROW -> "#b87324"
            Paint.INK -> "#33243f"; Paint.WHITE -> "#fffdf8"; Paint.BLUSH -> "#ff8f6b"; Paint.MOUTH -> "#7c2440"; Paint.TONGUE -> "#ff8b8b"
            Paint.LEAF -> "#46b566"; Paint.LEAF_LIGHT -> "#6fd07f"; Paint.LEAF_DARK -> "#2f9a52"; Paint.PEBBLE -> "#8fa6c4"
            Paint.PEBBLE_LIGHT -> "#e6eefb"; Paint.PEBBLE_DARK -> "#5f789c"; Paint.CLOTH -> "#3f7fd6"; Paint.CLOTH_DARK -> "#2b5fa8"
            Paint.GOLD -> "#ffd23f"; Paint.STRAW -> "#f6dc8c"; Paint.STRAW_DARK -> "#cf9d4a"; Paint.RED -> "#e8503a"; Paint.GLASS -> "#5cc8f5"
        }
    }
    private val defs = "<defs><radialGradient id=\"hon\" gradientUnits=\"userSpaceOnUse\" cx=\"-26\" cy=\"-40\" r=\"150\"><stop offset=\"0\" stop-color=\"#ffcb66\"/><stop offset=\".55\" stop-color=\"#f3a63a\"/><stop offset=\"1\" stop-color=\"#d47d22\"/></radialGradient><radialGradient id=\"crm\" gradientUnits=\"userSpaceOnUse\" cx=\"-8\" cy=\"-20\" r=\"130\"><stop offset=\"0\" stop-color=\"#fff8e6\"/><stop offset=\"1\" stop-color=\"#fbd9a0\"/></radialGradient></defs>"

    private fun settled(ms: Long, wardrobe: Wardrobe = Wardrobe(), tiny: Boolean = false, what: (Mango) -> Unit): String {
        val mango = Mango(); var now = 0L; mango.moves(0); 
        while (now < 900) { now += 16; mango.moves(now) }
        what(mango); val end = now + ms
        while (now < end) { now += 16; mango.moves(now) }
        return Svg().also { mango.draw(it, now, wardrobe, tiny) }.text.toString()
    }
    private fun card(x: Int, y: Int, w: Int, h: Int, sky: String, s: Double, dx: Int, what: String, floor: Int = 40) =
        "<clipPath id=\"c$x-$y\"><rect x=\"$x\" y=\"$y\" width=\"$w\" height=\"$h\" rx=\"26\"/></clipPath><g clip-path=\"url(#c$x-$y)\"><rect x=\"$x\" y=\"$y\" width=\"$w\" height=\"$h\" fill=\"$sky\"/><ellipse cx=\"${x + w / 2}\" cy=\"${y + h + 20}\" rx=\"$w\" ry=\"${60 + floor / 2}\" fill=\"#000\" opacity=\".08\"/></g><g transform=\"translate(${x + w / 2 + dx} ${y + h - floor}) scale($s)\">$what</g>"

    @Test
    fun sheet() {
        val asleep = settled(1_600) { it.feels(Happening.Touched, -Heart.SLEEPY_MS * 2) }
        val o = StringBuilder()
        val b = Treasure.entries.toSet()
        fun wears(vararg t: Treasure) = Wardrobe(b, t.toSet())
        val rests = settled(2_300) {}
        val cards = listOf(
            Triple("#bfe9ff", -40, rests),
            Triple("#ffe3a8", -40, settled(500) { it.touched(Dot(0f, -70f), 900) }),
            Triple("#c9c4f2", 34, asleep),
            Triple("#a8e6d4", 34, settled(900) { it.feels(Happening.StopDone, 900) }),
            Triple("#ffd0dc", -40, settled(2_300, wears(Treasure.DRIVERS_CAP)) {}),
            Triple("#ffd0dc", -30, settled(420) { it.feels(Happening.Wonder, 900) }),
            Triple("#bfe9ff", -40, settled(700) { it.feels(Happening.Asked, 900) }),
            Triple("#ffe3a8", -40, settled(700) { it.feels(Happening.AskedAndDone, 900) }),
            Triple("#d5f0c0", -40, settled(700) { it.feels(Happening.Shows(Dot(-0.9f, -0.4f)), 900) }),
            Triple("#ffd0dc", -40, settled(700) { it.feels(Happening.SomethingElse, 900) }),
            Triple("#ffe3a8", -40, settled(6_500) {}),
            Triple("#d5f0c0", -40, settled(2_600, wears(Treasure.TINY_GUITAR, Treasure.SUNGLASSES)) { it.feels(Happening.Music(500), 900) }),
            Triple("#fff", -40, settled(2_300, wears(Treasure.BAKERS_HAT, Treasure.WOODEN_SPOON)) {}),
            Triple("#fff", -40, settled(2_300, wears(Treasure.CROWN)) {}),
            Triple("#bfe9ff", -70, settled(900, wears(Treasure.GOGGLES)) { it.feels(Happening.Shows(Dot(0.9f, -0.4f)), 900) }),
        )
        cards.forEachIndexed { i, (sky, dx, m) -> o.append(card(14 + i % 5 * 304, 14 + i / 5 * 314, 290, 300, sky, 0.68, dx, m)) }
        val tiny = settled(2_300, tiny = true) {}
        listOf(64, 48, 96, 140).forEachIndexed { i, side -> o.append(card(1540, 14 + listOf(0, 80, 144, 256)[i], side, side, "#ffd84d", side / 400.0, -side / 10, tiny, side / 12)) }
        File(out, "sheet.svg").writeText("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1700\" height=\"960\" viewBox=\"0 0 1700 960\">$defs<rect width=\"1700\" height=\"960\" fill=\"#f4efe6\"/>$o</svg>")
    }

    @Test
    fun film() {
        val mango = Mango(); var worn = Wardrobe(Treasure.entries.toSet())
        val script = sortedMapOf<Long, () -> Unit>(
            500L to { mango.looksAt(Dot(-260f, -60f)) }, 1_300L to { mango.looksAt(Dot(260f, -300f)) }, 2_000L to { mango.looksAt(null) },
            2_100L to { mango.touched(Dot(0f, -70f), 2_100); Unit }, 3_700L to { mango.feels(Happening.Tickle(Spot.TAIL), 3_700) },
            5_200L to { mango.feels(Happening.Asked, 5_200) }, 6_700L to { mango.feels(Happening.AskedAndDone, 6_700) },
            8_000L to { mango.feels(Happening.Shows(Dot(-0.9f, -0.5f)), 8_000) }, 9_300L to { mango.feels(Happening.Shows(Dot(0.9f, -0.2f)), 9_300) }, 10_600L to { mango.feels(Happening.SomethingElse, 10_600) },
            11_800L to { mango.feels(Happening.Right, 11_800) }, 12_900L to { worn = worn.touched(Treasure.TINY_GUITAR).touched(Treasure.SUNGLASSES); mango.feels(Happening.Music(480), 12_900) },
            16_900L to { worn = Wardrobe(); mango.feels(Happening.MusicEnds, 16_900) }, 17_300L to { mango.feels(Happening.Wonder, 17_300) },
            18_800L to { mango.feels(Happening.StopDone, 18_800) },
        )
        var nth = 0; var now = 0L
        val sound = ShortArray(60 * OwnTake.RATE)
        fun squeaks(before: Mood) { val mood = mango.mood(now); if (mood != before) Squeak.of(mood)?.forEachIndexed { i, v -> val at = nth * OwnTake.RATE * 2 / 25 + i; if (at < sound.size) sound[at] = v } }
        fun shot() {
            val pen = Svg(); mango.draw(pen, now, worn)
            File(out, "f%04d.svg".format(nth++)).writeText("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"640\" height=\"480\" viewBox=\"-330 -420 660 495\">$defs<rect x=\"-330\" y=\"-420\" width=\"660\" height=\"495\" fill=\"#bfe9ff\"/><ellipse cx=\"0\" cy=\"100\" rx=\"480\" ry=\"112\" fill=\"#8fd07a\"/>${pen.text}</svg>")
        }
        while (now < 30_000) {
            now += 20; val was = mango.mood(now); script.remove(script.keys.firstOrNull { it <= now } ?: -1L)?.invoke(); squeaks(was)
            mango.moves(now); if (now % 80 == 0L) shot()
        }
        mango.feels(Happening.Touched, now); now = now + Heart.SLEEPY_MS - 400; mango.moves(now)
        val end = now + 7_000; val wakes = end - 1_600
        while (now < end) { now += 20; val was = mango.mood(now); if (now in wakes until wakes + 20) mango.feels(Happening.Touched, now); squeaks(was); mango.moves(now); if (now % 80 == 0L) shot() }
        File(out, "squeaks.wav").writeBytes(OwnTake.asWav(sound.copyOf(nth * OwnTake.RATE * 2 / 25)))
        val quiet = ShortArray(OwnTake.RATE / 2)
        File(out, "things.wav").writeBytes(OwnTake.asWav(Noise.entries.fold(quiet) { all, noise -> all + noise.sound + quiet }))
    }
}
