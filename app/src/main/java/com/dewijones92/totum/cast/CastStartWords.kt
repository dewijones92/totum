package com.dewijones92.totum.cast

import android.content.res.Resources
import androidx.annotation.StringRes
import com.dewijones92.totum.R

@StringRes
internal fun castStartWords(problem: CastStartEnd.Problem): Int = when {
    problem.trouble == CastTrouble.NOT_PICKED_UP -> R.string.cast_start_lost
    problem.inARow > 1 -> R.string.cast_start_failed_again
    else -> R.string.cast_start_failed
}

fun CastStartEnd.Problem.words(resources: Resources): String =
    said ?: resources.getString(castStartWords(this), device)
