package com.dewijones92.totum.playback.cast

import java.io.File
import java.io.IOException

/** Where an item comes from said no. */
public class SourceSaidNo(status: Int) : IOException("the source answered $status")

/** A file of this device that is not there any more. The [cause] names its path, so it is for the log only. */
public class SourceGone(cause: Throwable) : IOException("the file is no longer there", cause) {

    public companion object {
        /** [cause] when [url] is an address or its file is still there. */
        public fun orSame(url: String, cause: Throwable): Throwable =
            if (url.startsWith("http") || File(CastStreamServer.pathOf(url)).exists()) cause else SourceGone(cause)
    }
}
