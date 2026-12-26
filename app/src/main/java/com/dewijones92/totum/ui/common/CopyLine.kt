package com.dewijones92.totum.ui.common

import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.KeptCopy
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.pictureHeightName

enum class CopySays(@StringRes val words: Int) {
    HERE(R.string.kept_here),
    ALSO_ON_PI(R.string.kept_also_on_pi),
    ONLY_ON_PI(R.string.kept_only_on_pi),
    ON_PI(R.string.kept_on_pi),
}

/** What is said of one copy: the words for its place, then its [facts]. */
data class CopyLine(val says: CopySays, val facts: String = "", val playsOffline: Boolean = false)

/**
 * The copy in your hand comes first, and the Pi's then says only what is different about it (ADR 292). "Only on the Pi"
 * needs [nothingHere]: a copy on its way here, or a list of downloads that was not read yet, is not a no.
 */
fun KeptWhere.Here.copyLines(nothingHere: Boolean): List<CopyLine> {
    val here = copies.firstOrNull { it.place == CopyPlace.PHONE }
    return copies.sortedBy { it.place }.map { copy ->
        when {
            copy.place == CopyPlace.PHONE ->
                CopyLine(CopySays.HERE, copy.what(), playsOffline = copy.form != CopyForm.PICTURE)
            here != null -> CopyLine(CopySays.ALSO_ON_PI, copy.whatDiffersFrom(here))
            else -> CopyLine(if (nothingHere) CopySays.ONLY_ON_PI else CopySays.ON_PI, copy.what())
        }
    }
}

private val KeptCopy.heightName: String? get() = height?.let(::pictureHeightName)
private val KeptCopy.size: String? get() = bytes?.let(::formatBytes)

private fun KeptCopy.what(): String = facts(form.words(), heightName, size)

private fun KeptCopy.whatDiffersFrom(here: KeptCopy): String = if (form != here.form) {
    what()
} else {
    facts(
        heightName.takeIf { here.heightName != null && here.heightName != it },
        size.takeIf { here.size != null && here.size != it },
    )
}

private fun CopyForm.words(): String = when (this) {
    CopyForm.SOUND -> "Sound"
    CopyForm.VIDEO -> "Video"
    CopyForm.PICTURE -> "Photo"
    CopyForm.FILES -> "Files"
}

private fun facts(vararg each: String?): String = each.filterNotNull().joinToString(FACT_SEPARATOR)

internal const val FACT_SEPARATOR = " · "
