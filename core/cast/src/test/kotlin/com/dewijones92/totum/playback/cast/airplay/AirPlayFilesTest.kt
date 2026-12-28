package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.TakesFile
import org.junit.Assert.assertEquals
import org.junit.Test

class AirPlayFilesTest {

    @Test
    fun `the files AirPlay itself carries are taken as what they are`() {
        listOf(
            FileKind("video/mp4", "avc1"),
            FileKind("video/mp4", "hvc1"),
            FileKind("video/quicktime", "hev1"),
            FileKind("video/mp4"),
            FileKind("audio/mpeg"),
            FileKind("audio/mp4"),
            FileKind("audio/flac"),
        ).forEach { assertEquals("$it", TakesFile.As(it.type), AirPlayFiles.takes(it)) }
    }

    @Test
    fun `any other file goes the way it goes today`() {
        listOf(
            FileKind("video/x-matroska", "avc1"),
            FileKind("video/webm", "vp09"),
            FileKind("video/mp4", "av01"),
            FileKind("video/x-msvideo"),
            FileKind("audio/ogg"),
            FileKind("audio/x-ms-wma"),
        ).forEach { assertEquals("$it", TakesFile.No(NoOriginal.THIS_WAY_CANNOT_CARRY_IT), AirPlayFiles.takes(it)) }
    }
}
