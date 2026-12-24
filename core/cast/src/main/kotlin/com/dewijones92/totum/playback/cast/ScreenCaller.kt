package com.dewijones92.totum.playback.cast

/**
 * Whether a call to the screen page's own paths came from that page. The Pi's page has no key (ADR 170), so this is
 * what it goes by; the phone's page proves itself with its key.
 *
 * The page marks its calls with [HEADER], which a browser lets a page send only to its own server unless that server
 * says otherwise. A goodbye (a beacon carries no header of ours) and a page left open from before the mark are known by
 * an `Origin` or `Referer` that names the address they were asked at.
 */
public object ScreenCaller {
    public const val HEADER: String = "X-Totum-Screen"

    internal fun isThePage(request: HttpRequest): Boolean {
        if (request.header(HEADER) != null) return true
        val asked = request.header("host") ?: return false
        val from = request.header("origin") ?: request.header("referer") ?: return false
        return from.substringAfter("://", "").substringBefore('/').equals(asked, ignoreCase = true)
    }
}
