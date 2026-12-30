package com.dewijones92.totum.extractors

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

object MkvBytes {
    const val EBML = 0x1A45DFA3L
    const val SEGMENT = 0x18538067L
    const val SEEK_HEAD = 0x114D9B74L
    const val INFO = 0x1549A966L
    const val CLUSTER = 0x1F43B675L
    const val TRACKS = 0x1654AE6BL
    const val CUES = 0x1C53BB6BL
    const val TAGS = 0x1254C367L
    const val VOID = 0xECL

    class Layout(
        val bytes: ByteArray,
        val clusterAt: Long,
        val tracksAt: Long,
        val tracksEnd: Long,
        val cuesAt: Long,
        val clusterRegionBytes: Int,
    )

    enum class Order { TRACKS_FIRST, TRACKS_LAST_NAMED, TRACKS_LAST_UNNAMED, TRACKS_LAST_NAMED_WRONGLY }

    fun id(value: Long): ByteArray =
        ByteBuffer.allocate(8).putLong(value).array().dropWhile { it.toInt() == 0 }.toByteArray()

    fun size(length: Int): ByteArray = ByteBuffer.allocate(8).putLong(length.toLong()).array().also { it[0] = 0x01 }

    fun element(id: Long, payload: ByteArray) = id(id) + size(payload.size) + payload

    fun uint(id: Long, value: Long) = element(id, id(value).let { if (it.isEmpty()) byteArrayOf(0) else it })

    fun text(id: Long, value: String) = element(id, value.toByteArray())

    fun float64(id: Long, value: Double) = element(id, ByteBuffer.allocate(8).putDouble(value).array())

    private fun fixed4(id: Long, value: Long) = element(id, ByteBuffer.allocate(4).putInt(value.toInt()).array())

    fun ebmlHeader() = element(
        EBML,
        uint(0x4286, 1) + uint(0x42F7, 1) + uint(0x42F2, 4) + uint(0x42F3, 8) +
            text(0x4282, "matroska") + uint(0x4287, 4) + uint(0x4285, 2),
    )

    fun tracks() = element(
        TRACKS,
        element(
            0xAE,
            uint(0xD7, 1) + uint(0x73C5, 1) + uint(0x83, 1) + text(0x86, "V_VP8") +
                element(0xE0, uint(0xB0, 640) + uint(0xBA, 360)),
        ) + element(
            0xAE,
            uint(0xD7, 2) + uint(0x73C5, 2) + uint(0x83, 2) + text(0x86, "A_PCM/INT/LIT") +
                element(0xE1, float64(0xB5, 48_000.0) + uint(0x9F, 1) + uint(0x6264, 16)),
        ),
    )

    private fun info() = element(INFO, uint(0x2AD7B1, 1_000_000) + float64(0x4489, 60_000.0))

    private fun cluster(timecode: Int) = element(
        CLUSTER,
        uint(0xE7, timecode.toLong()) +
            element(0xA3, byteArrayOf(0x81.toByte(), 0, 0, 0x80.toByte()) + ByteArray(CLUSTER_PAYLOAD)),
    )

    private fun cues(firstClusterPosition: Long) = element(
        CUES,
        element(0xBB, uint(0xB3, 0) + element(0xB7, uint(0xF7, 1) + uint(0xF1, firstClusterPosition))),
    )

    private fun tags() = element(TAGS, element(0x7373, element(0x67C8, text(0x45A3, "TITLE"))))

    private fun seekEntry(target: Long, position: Long) =
        element(0x4DBB, element(0x53AB, id(target)) + fixed4(0x53AC, position))

    private fun seekHead(tracksAt: Long?, cuesAt: Long) = element(
        SEEK_HEAD,
        (if (tracksAt != null) seekEntry(TRACKS, tracksAt) else ByteArray(0)) + seekEntry(CUES, cuesAt),
    )

    fun layout(order: Order, clusters: Int = DEFAULT_CLUSTERS, voidBytes: Int = 0): Layout {
        val clusterBlocks = (0 until clusters).map { cluster(it * CLUSTER_STEP) }
        val clusterRegion = clusterBlocks.sumOf { it.size }
        val info = info()
        val tracks = tracks()
        val padding = if (voidBytes > 0) element(VOID, ByteArray(voidBytes)) else ByteArray(0)
        val seekHeadLength = seekHead(if (order == Order.TRACKS_LAST_UNNAMED) null else 0, 0).size
        val tracksFirst = order == Order.TRACKS_FIRST
        val headLength = seekHeadLength + padding.size + info.size
        val firstCluster = headLength + if (tracksFirst) tracks.size else 0
        val tracksAt = if (tracksFirst) headLength else firstCluster + clusterRegion
        val cuesAt = tracksAt + if (tracksFirst) tracks.size + clusterRegion else tracks.size
        val named = when (order) {
            Order.TRACKS_LAST_NAMED -> tracksAt.toLong()
            Order.TRACKS_LAST_UNNAMED -> null
            Order.TRACKS_LAST_NAMED_WRONGLY -> (firstCluster + clusterRegion / 2).toLong()
            Order.TRACKS_FIRST -> tracksAt.toLong()
        }
        val body = ByteArrayOutputStream()
        body.write(seekHead(named, cuesAt.toLong()))
        body.write(padding)
        body.write(info)
        if (tracksFirst) body.write(tracks)
        clusterBlocks.forEach(body::write)
        if (!tracksFirst) body.write(tracks)
        body.write(cues(firstCluster.toLong()))
        body.write(tags())
        val head = ebmlHeader()
        val segment = element(SEGMENT, body.toByteArray())
        val segmentStart = head.size + id(SEGMENT).size + SIZE_BYTES
        return Layout(
            bytes = head + segment,
            clusterAt = (segmentStart + firstCluster).toLong(),
            tracksAt = (segmentStart + tracksAt).toLong(),
            tracksEnd = (segmentStart + tracksAt + tracks.size).toLong(),
            cuesAt = (segmentStart + cuesAt).toLong(),
            clusterRegionBytes = clusterRegion,
        )
    }

    const val DEFAULT_CLUSTERS = 200
    private const val CLUSTER_PAYLOAD = 1000
    private const val CLUSTER_STEP = 33
    private const val SIZE_BYTES = 8
}
