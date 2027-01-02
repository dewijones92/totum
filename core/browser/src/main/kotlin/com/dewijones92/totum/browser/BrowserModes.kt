package com.dewijones92.totum.browser

public data class BrowserModes(
    val keepScreenAwake: Boolean = false,
    val userFullScreen: Boolean = false,
) {
    public fun isFullScreen(pageFullScreen: Boolean): Boolean = userFullScreen || pageFullScreen

    public fun showsExitFullScreen(pageFullScreen: Boolean): Boolean = userFullScreen && !pageFullScreen

    public fun withKeepScreenAwake(awake: Boolean): BrowserModes = copy(keepScreenAwake = awake)

    public fun withUserFullScreen(fullScreen: Boolean): BrowserModes = copy(userFullScreen = fullScreen)
}
