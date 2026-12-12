package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity

@Composable
fun HomeProblemsBanner(problems: List<HomeProblem>, padStatusBar: Boolean, modifier: Modifier = Modifier) {
    if (problems.isEmpty()) return
    StatusBanner(
        title = stringResource(R.string.home_problems_title),
        lines = problems.map { it.text },
        tag = HOME_PROBLEMS_BANNER_TAG,
        padStatusBar = padStatusBar,
        broken = problems.any { it.severity == HomeSeverity.BROKEN },
        modifier = modifier,
    )
}

const val HOME_PROBLEMS_BANNER_TAG = "home-problems-banner"
