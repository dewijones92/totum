package com.dewijones92.totum.support

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry

object OwnScreen {
    fun tagged(tag: String): List<Rect> {
        val found = mutableListOf<Rect>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            WindowInspector.getGlobalWindowViews().flatMap { it.pages() }
                .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
                .filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(tag) == true }
                .mapTo(found) {
                    val at = it.boundsInWindow
                    Rect(at.left.toInt(), at.top.toInt(), at.right.toInt(), at.bottom.toInt())
                }
        }
        return found
    }

    fun animationsRunAt(): Float? {
        var scale: Float? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            scale = WindowInspector.getGlobalWindowViews().flatMap { it.pages() }.firstNotNullOfOrNull { page ->
                val context = (page as View).findViewTreeCompositionContext()
                context?.effectCoroutineContext?.get(MotionDurationScale)?.scaleFactor
            }
        }
        return scale
    }

    private fun View.pages(): List<RootForTest> = when (this) {
        is RootForTest -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).pages() }
        else -> emptyList()
    }
}
