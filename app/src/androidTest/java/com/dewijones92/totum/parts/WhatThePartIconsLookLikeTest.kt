package com.dewijones92.totum.parts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.clock.ClockMemory
import com.dewijones92.totum.clock.ClockTimer
import com.dewijones92.totum.clock.EndedHow
import com.dewijones92.totum.clock.Face
import com.dewijones92.totum.clock.Reading
import com.dewijones92.totum.clock.TimerState
import com.dewijones92.totum.clock.atTime
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatThePartIconsLookLikeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = Reading(boot = 1, elapsedMs = 1_000_000, wallMs = 1_800_000_000_000)

    private fun timer(state: TimerState) = ClockTimer("t", Face("Soup", "🍲"), 10 * MINUTE, state)

    private fun wordsFor(vararg timers: ClockTimer) =
        context.clockWords(context.resources, ClockMemory(timers = timers.toList()), now)

    @Test
    fun theClocksIconNamesARunningTimerAndWhenItEnds() {
        val running = timer(TimerState.Running(now, 7 * MINUTE, 10 * MINUTE))
        val words = wordsFor(timer(TimerState.Paused(2 * MINUTE, 10 * MINUTE)), running).orEmpty()
        assertTrue(words, "Soup" in words)
        assertTrue(words, context.atTime(now.wallMs + 7 * MINUTE) in words)
    }

    @Test
    fun theClocksIconSaysPausedAndEndedToo() {
        val paused = wordsFor(timer(TimerState.Paused(2 * MINUTE, 10 * MINUTE))).orEmpty()
        assertTrue(paused, "Soup" in paused && "⏸️" in paused)
        val ended = wordsFor(timer(TimerState.Ended(now, 0, EndedHow.ON_TIME))).orEmpty()
        assertTrue(ended, "Soup" in ended && ended != paused)
        assertNull(wordsFor())
    }

    @Test
    fun everyIconIsDrawnInColourAndThemed() {
        val icons = TotumPart.entries.map { it to context.getDrawable(it.look.homeIcon) as AdaptiveIconDrawable }
        TestShots.keep("parts-home-icons") { sheet(icons) }
        val drawn = icons.map { (_, icon) -> picture(icon).let { p -> IntArray(SIDE * SIDE).also { p.read(it) } } }
        assertEquals("two icons look the same", drawn.size, drawn.map { it.contentHashCode() }.distinct().size)
        icons.forEach { (part, icon) -> assertTrue(part.key, icon.monochrome != null) }
    }

    private fun Bitmap.read(into: IntArray) = getPixels(into, 0, SIDE, 0, 0, SIDE, SIDE)

    private fun picture(icon: AdaptiveIconDrawable): Bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        .also {
            icon.setBounds(0, 0, SIDE, SIDE)
            icon.draw(Canvas(it))
        }

    private fun themed(icon: AdaptiveIconDrawable): Bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        .also {
            val canvas = Canvas(it)
            canvas.drawCircle(SIDE / 2f, SIDE / 2f, SIDE / 2f, Paint().apply { color = THEMED_GROUND })
            icon.monochrome?.mutate()?.run {
                setTint(THEMED_GLYPH)
                setBounds(-SIDE / 4, -SIDE / 4, SIDE * 5 / 4, SIDE * 5 / 4)
                draw(canvas)
            }
        }

    private fun sheet(icons: List<Pair<TotumPart, AdaptiveIconDrawable>>): Bitmap {
        val rows = (icons.size + COLUMNS - 1) / COLUMNS
        val sheet = Bitmap.createBitmap(COLUMNS * CELL * 2, rows * CELL, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.WHITE) }
        val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = LETTERS }
        icons.forEachIndexed { i, (part, icon) ->
            val x = (i % COLUMNS) * CELL * 2f
            val y = (i / COLUMNS) * CELL.toFloat()
            canvas.drawBitmap(picture(icon), x + GAP, y + GAP, null)
            canvas.drawBitmap(themed(icon), x + CELL + GAP, y + GAP, null)
            canvas.drawText(part.key, x + GAP, y + CELL - GAP, letters)
        }
        return sheet
    }

    private companion object {
        const val MINUTE = 60_000L
        const val SIDE = 144
        const val CELL = 210
        const val COLUMNS = 4
        const val GAP = 16f
        const val LETTERS = 26f
        val THEMED_GROUND = Color.rgb(0x2B, 0x3A, 0x4A)
        val THEMED_GLYPH = Color.rgb(0xC9, 0xE1, 0xFF)
    }
}
