package com.dewijones92.totum.support

import android.app.Notification
import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry

/** Android's own layout of an opened notification, as wide as the shade of a 320 dp screen, in the phone's letters. */
object WordsOfANotification {
    private const val SHADE_WIDTH_DP = 288

    private fun drawn(context: Context, posted: Notification): View =
        Notification.Builder.recoverBuilder(context, posted).createBigContentView().apply(context, FrameLayout(context))

    fun buttonsCutShort(context: Context, posted: Notification): List<String> {
        var cut = emptyList<String>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val width = (SHADE_WIDTH_DP * context.resources.displayMetrics.density).toInt()
            val view = drawn(context, posted)
            view.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, width, view.measuredHeight)
            val buttons = view.buttons()
            check(buttons.size == posted.actions.size) { "${buttons.size} buttons for ${posted.actions.size} actions" }
            cut = buttons.filter { it.isCut() }.map { it.text.toString() }
        }
        return cut
    }

    private fun View.buttons(): List<Button> = when (this) {
        is Button -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).buttons() }
        else -> emptyList()
    }

    private fun Button.isCut(): Boolean {
        val words = layout ?: return true
        val lines = 0 until words.lineCount
        return lines.any { words.getEllipsisCount(it) > 0 } || words.getLineEnd(lines.last) < text.length
    }
}
