package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity

@Composable
fun homeProblemsBannerContent(problems: List<HomeProblem>): BannerContent? {
    if (problems.isEmpty()) return null
    return BannerContent(
        identity = homeProblemsBannerIdentity(problems),
        title = stringResource(R.string.home_problems_title),
        lines = problems.map { it.text },
        broken = problems.any { it.severity == HomeSeverity.BROKEN },
    )
}

fun homeProblemsBannerIdentity(problems: List<HomeProblem>): BannerIdentity = BannerIdentity(
    "home:" + problems.map { "${it.key}=${it.severity.name.lowercase()}" }.distinct().sorted().joinToString(","),
)

const val HOME_PROBLEMS_BANNER_TAG = "home-problems-banner"
