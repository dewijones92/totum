package com.dewijones92.totum.playback.cast

public sealed interface FoundVideo {
    public data class Remuxed(val video: RemuxedVideo) : FoundVideo
    public data class Fragmented(val layout: StreamLayout, val sound: String? = null) : FoundVideo
    public data class Unsendable(val container: String, val sound: String? = null) : FoundVideo
    public data class NoPicture(val why: String) : FoundVideo
}

public object VideoProbe {

    public fun of(read: RangeReader, label: String): FoundVideo = readingLayout {
        val head = read.read(ByteSpan(0, StreamLayouts.HEAD_BYTES - 1))
        when {
            Ebml.isEbml(head) ->
                MkvVideo.probe(head, read, label)?.let(FoundVideo::Remuxed)
                    ?: FoundVideo.NoPicture("an MKV with no video track")
            Mp4Layout.isMp4(head) -> when (val choice = Mp4Video.choose(head, read, label)) {
                is Mp4Video.Companion.Choice.Fragmented -> FoundVideo.Fragmented(choice.layout, Mp4Video.soundOf(head))
                is Mp4Video.Companion.Choice.Remuxed -> FoundVideo.Remuxed(choice.video)
                Mp4Video.Companion.Choice.NoVideo -> FoundVideo.NoPicture("an MP4 with no video track")
            }
            else -> inAnotherContainer(UnsendableContainer.of(head))
        }
    }

    private fun inAnotherContainer(container: UnsendableContainer?): FoundVideo = when {
        container == null -> FoundVideo.NoPicture("a sound file, or in no video container Totum knows")
        container.hasPicture -> FoundVideo.Unsendable(container.name, container.sound)
        else -> FoundVideo.NoPicture("a sound file in ${container.name}, with no video track")
    }
}
