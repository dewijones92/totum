package com.dewijones92.totum.common

import java.io.File

public object SavedPictureFiles {

    @Volatile
    private var find: (String) -> File? = { null }

    public fun use(find: (String) -> File?) {
        this.find = find
    }

    public fun fileFor(url: String): File? = find(url)
}
