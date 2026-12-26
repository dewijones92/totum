package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastStreamServer
import com.dewijones92.totum.playback.cast.Original
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.TakesFile

internal class PiOriginals(private val server: CastStreamServer, private val tvs: PiCastTvs) {

    fun loadOf(
        tv: PiCastTv,
        item: CastItem,
        request: PlayRequest,
        takes: (FileKind) -> TakesFile,
        otherWay: (atMs: Long) -> CastLoad?,
    ): CastLoad? {
        tvs.expect(item.mediaId, tv)
        val given = server.originalFor(item, tv.label, takes) as? Original.Given ?: return null
        return server.loadOf(given, request.title, request.startAtMs, otherWay)
    }
}
