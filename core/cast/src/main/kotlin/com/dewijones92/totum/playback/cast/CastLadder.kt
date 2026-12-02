package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.QualityLabel

public data class CastRung(val url: String, val height: Int, val codec: String?, val fps: Int? = null) {
    val quality: QualityLabel get() = QualityLabel.of(height, codec)
    val label: String get() = quality.text
    val rung: PictureRung get() = PictureRung(height, fps)
}

internal object CastLadder {

    fun ranked(offered: List<CastRung>, screen: CastScreen?, ceiling: PictureCeiling? = null): List<CastRung> {
        val decodable = offered.distinctBy { it.url }.filter { screen?.canDecode(it.codec, it.height) ?: true }
        val admitted = ceiling?.admits(decodable) { it.rung } ?: decodable
        return admitted.sortedWith(
            compareByDescending<CastRung> { it.height }
                .thenBy { screen?.preference(it.codec) ?: CastScreen.rank(it.codec) }
                .thenByDescending { it.fps ?: 0 },
        )
    }
}
