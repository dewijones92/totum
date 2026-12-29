package com.dewijones92.totum.playback.cast

import java.io.File
import java.io.IOException

/** Where an item comes from said no. */
public class SourceSaidNo(status: Int) : IOException("the source answered $status")

/** A file of this device that is not there any more. The [cause] names its path, so it is for the log only. */
public class SourceGone(cause: Throwable) : IOException(WORDS, cause) {

    public companion object {
        public const val WORDS: String = "the file is no longer there"

        /**
         * [cause], unless [url] is a file and the disk says that it is not there. A `content:` address has no path to
         * look at, and its owner words "gone" and "not allowed" alike, so it is never said to be gone.
         */
        public fun orSame(url: String, cause: Throwable): Throwable = if (isGone(url)) SourceGone(cause) else cause

        internal fun isGone(url: String): Boolean {
            val isFile = url.startsWith("file:") || url.startsWith("/")
            return isFile && !File(CastStreamServer.pathOf(url)).exists()
        }
    }
}
