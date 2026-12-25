package com.dewijones92.totum.common

public object SharedGate {

    @Volatile
    public var gate: PoliteGate? = null
        private set

    public fun use(gate: PoliteGate) {
        this.gate = gate
    }
}

public fun isYouTubeApi(host: String): Boolean =
    host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtubei.googleapis.com" ||
        host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
