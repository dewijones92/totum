package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Chapter

internal sealed interface Aside {
    data object Dressing : Aside
    data object Album : Aside

    sealed interface Story : Aside {
        val chapter: Chapter
    }

    data class Opens(override val chapter: Chapter) : Story
    data class Closes(override val chapter: Chapter, val again: Boolean = false) : Story
}
