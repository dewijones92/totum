package com.dewijones92.totum.playback.cast

internal fun soundInPieces(): ByteArray {
    val format = AacFormat(SAMPLE_RATE, 2, byteArrayOf(0x11, 0x90.toByte()))
    val piece = Fmp4Aac.segment(1, 0, List(FRAMES) { ByteArray(FRAME_BYTES) { 1 } })
    val index = Boxes.concat(
        u32(1),
        u32(SAMPLE_RATE.toLong()),
        u32(0),
        u32(0),
        u16(0),
        u16(1),
        u32(piece.size.toLong()),
        u32(FRAMES * SAMPLES_IN_A_FRAME),
        u32(STARTS_WITH_A_KEY),
    )
    return Fmp4Aac.init(format) + Boxes.full("sidx", 0, 0, index) + piece
}

internal fun withItsSoundFirst(film: ByteArray, sound: ByteArray): ByteArray {
    val (start, moov, rest) = around(film, "moov")
    val track = around(around(sound, "moov").second.drop(8).toByteArray(), "trak").second
    val inside = track + moov.copyOfRange(8, moov.size)
    return start + Boxes.box("moov", inside) + rest
}

private fun around(file: ByteArray, type: String): Triple<ByteArray, ByteArray, ByteArray> {
    val box = Mp4Layout.boxes(file, 0, file.size).first { it.type == type }
    val after = file.copyOfRange(box.end, file.size)
    return Triple(file.copyOf(box.start), file.copyOfRange(box.start, box.end), after)
}

private const val SAMPLE_RATE = 48_000
private const val FRAMES = 50
private const val FRAME_BYTES = 100
private const val SAMPLES_IN_A_FRAME = 1_024L
private const val STARTS_WITH_A_KEY = 0x90000000L
