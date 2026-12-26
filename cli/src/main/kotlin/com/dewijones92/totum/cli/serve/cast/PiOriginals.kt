package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastStreamServer
import com.dewijones92.totum.playback.cast.Original
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.TakesFiles

internal class PiOriginals(
    private val server: CastStreamServer,
    private val tvs: PiCastTvs,
    private val heard: (CastItem, SoundSettings) -> Unit,
) {

    fun loadOf(
        tv: PiCastTv,
        item: CastItem,
        request: PlayRequest,
        takes: TakesFiles,
        otherWay: (atMs: Long) -> CastLoad?,
    ): CastLoad? {
        tvs.expect(item.mediaId, tv)
        heard(item, request.sound)
        val given = server.originalFor(item, tv.label, takes) as? Original.Given ?: return null
        return server.loadOf(given, request.title, request.startAtMs, otherWay)
    }
}
