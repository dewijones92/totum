package com.dewijones92.totum.playback

private const val HTTP_FORBIDDEN = 403
private const val HTTP_GONE = 410

/**
 * Which HTTP statuses mean "this address is dead, the content is not": 403 is a signature that ran out and 410 a
 * retired address, so both earn a new one. 404 means that the content is gone, and 5xx would be the same again.
 */
public fun isExpiredStatus(code: Int): Boolean = code == HTTP_FORBIDDEN || code == HTTP_GONE
