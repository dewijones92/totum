package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SoundOffer
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.Rung
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.control.Sounds
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AnythingPlaysAnywhereTest {

    private val oftenSilent = setOf(Sounds.DTS, Sounds.DTS_HD, Sounds.TRUE_HD)

    private fun everyPair(check: (There, Media, Ended) -> Unit) = EVERY_KIND_OF_DEVICE.forEach { there ->
        EVERY_KIND_OF_MEDIA.forEach { media -> check(there, media, sendTo(there, media)) }
    }

    /** What the version before this one sent first: the original, wherever the device took it. */
    private fun wentAsItWas(there: There, media: Media): Boolean {
        val kind = if (media.apart) FileKind("audio/mp4") else media.kind
        val isTheWholeOfIt = !(media.apart && !media.listening) && !(media.listening && kind.picture)
        return there.takes.takesNone == null && isTheWholeOfIt &&
            there.takes.takes(kind) is TakesFile.As
    }

    @Test
    fun `whatever it is and wherever it goes, it ends with something that plays`() = everyPair { there, media, ended ->
        assertNotNull("${media.name} on ${there.name}, after ${ended.tries}", ended.plays)
    }

    @Test
    fun `what went as it was before still does, but for a sound that is not or often not heard there`() =
        everyPair { there, media, ended ->
            if (!wentAsItWas(there, media)) return@everyPair
            val sound = media.kind.sound
            val picture = media.family
            val pictureGoesInPieces = picture != null && media.cutUp && picture in there.shows &&
                (there.format == CastFormat.DASH || there.format.cutsFilesOf(picture))
            val converted = pictureGoesInPieces && when (sound?.let(there.takes::hears)) {
                Takes.NO -> true
                Takes.NOT_SAID -> sound in oftenSilent
                Takes.YES, null -> false
            }
            val isSeldomShown = media.kind.bits != null && mayBeConverted(there, media)
            val goes = !converted && !isSeldomShown
            assertEquals("${media.name} on ${there.name}", goes, ended.tries.first().file != null)
        }

    @Test
    fun `what turned out to be only sound is cut up as that, so its silences can go`() {
        val takesNoFile = TakesFiles { TakesFile.No(NoOriginal.NOT_ON_ITS_LIST) }
        val tv = There("TV", CastFormat.HLS, takesNoFile, { false }, setOf(VideoCodecFamily.AVC))

        assertEquals(Picture.NO, sendTo(tv, Media("talk", FileKind("audio/ogg"))).ways.cutUp?.picture)
        assertEquals(Picture.UNKNOWN, sendTo(tv, Media("film", FileKind("video/mp4", "avc1"))).ways.cutUp?.picture)
    }

    @Test
    fun `a film with a sound that is often not heard keeps its picture, and the card offers the original sound`() {
        val film = Media("film", FileKind("video/mp4", "avc1", Sounds.DTS))
        val tv = EVERY_KIND_OF_DEVICE.first()

        val ended = sendTo(tv, film)

        assertEquals(Sent(null, VideoCodecFamily.AVC), ended.plays)
        assertEquals(Reason.OFTEN_STAYS_SILENT, ended.ways.whyConverted)
        assertEquals(SoundOffer.SEND_THE_ORIGINAL, ended.ways.card.soundOffer)
    }

    @Test
    fun `a device that lists the sound gets the original, and the choice of a person comes before both`() {
        val film = Media("film", FileKind("video/x-matroska", "avc1", Sounds.DTS))
        val tv = EVERY_KIND_OF_DEVICE[1]
        val memory = SendingMemory()
        assertEquals(film.kind, sendTo(tv, film, memory).plays?.file)

        memory.choose(tv.name, SoundSent.CONVERTED)
        val converted = sendTo(tv, film, memory)
        assertEquals(Sent(null, VideoCodecFamily.AVC), converted.plays)
        assertEquals(Reason.CHOSEN_BY_YOU, converted.ways.whyConverted)

        memory.choose(tv.name, SoundSent.ORIGINAL)
        val again = sendTo(tv, film, memory)
        assertEquals(film.kind, again.plays?.file)
        assertEquals(SoundOffer.CONVERT_IT, again.ways.card.soundOffer)
    }

    @Test
    fun `the original sound is not offered where it would not come, for the captions are only in the pieces`() {
        val film = Media("film", FileKind("video/x-matroska", "avc1", Sounds.DTS))
        val tv = EVERY_KIND_OF_DEVICE[1]
        val readsNone = tv.copy(
            takes = object : TakesFiles by tv.takes {
                override val readsSubtitlesBeside = Takes.NO
            },
        )
        val before = sendTo(readsNone, film).ways.card
        assertEquals(SoundOffer.CONVERT_IT, before.soundOffer)

        val words = listOf(CastSubtitleSource("/a/words.vtt", "cy", "Cymraeg"))
        val withThem = sendTo(readsNone, film.copy(captions = words), before = before)

        assertNull("in pieces", withThem.plays?.file)
        assertNull(withThem.ways.card.soundOffer)
    }

    @Test
    fun `Dolby stays the original until somebody says that nothing is heard`() {
        val film = Media("film", FileKind("video/mp4", "avc1", Sounds.E_AC3))
        val tv = EVERY_KIND_OF_DEVICE.first()
        val memory = SendingMemory()

        assertEquals(film.kind, sendTo(tv, film, memory).plays?.file)
        memory.choose(tv.name, SoundSent.CONVERTED)

        assertNull(sendTo(tv, film, memory).plays?.file)
    }

    @Test
    fun `an old film from the web that a TV does not list is tried as it is, for only then is there a picture`() {
        val film = Media("film", FileKind("video/x-msvideo"), cutUp = false, onTheWeb = true)
        val tv = EVERY_KIND_OF_DEVICE.first().copy(playsFile = { true })

        assertEquals(film.kind, sendTo(tv, film).plays?.file)
    }

    @Test
    fun `what a device refused is not tried first the next time, and what it played is`() {
        val film = Media("film", FileKind("video/mp4", "hvc1", Sounds.AAC))
        val tv = EVERY_KIND_OF_DEVICE.first()
        val memory = SendingMemory()

        val first = sendTo(tv, film, memory)
        val second = sendTo(tv, film, memory)

        assertEquals(film.kind, first.tries.first().file)
        assertNull("in pieces at once", second.tries.first().file)
        assertEquals("another kind is asked afresh", 1, sendTo(tv, film.copy(kind = AVC_FILM), memory).tries.size)
        assertEquals(AVC_FILM, sendTo(tv, film.copy(kind = AVC_FILM), memory).plays?.file)
    }

    @Test
    fun `a Totum TV gets a sound that it decodes as it is, and one that it does not decode converted at once`() {
        val film = Media("film", FileKind("video/x-matroska", "avc1", Sounds.DTS))

        val decodes = sendTo(totumTv("TV", AVC, setOf(Sounds.DTS)), film)
        assertEquals(listOf(Sent(film.kind, null)), decodes.tries)
        assertEquals(SoundOffer.CONVERT_IT, decodes.ways.card.soundOffer)

        val doesNot = sendTo(totumTv("TV", AVC, setOf(Sounds.AAC)), film)
        assertEquals(listOf(Sent(null, VideoCodecFamily.AVC)), doesNot.tries)
        assertEquals(Reason.CANNOT_PLAY_THIS_FORMAT, doesNot.ways.whyConverted)
        assertNull("its original sound would only be silent there", doesNot.ways.card.soundOffer)
    }

    @Test
    fun `a Totum TV plays what it can only when every way that gives both was refused`() {
        val film = Media("film", FileKind("video/x-matroska", "avc1", Sounds.TRUE_HD))
        val tv = totumTv("TV", AVC, setOf(Sounds.AAC))

        val ended = sendTo(tv.copy(playsPieces = false), film)

        assertEquals(Sent(film.kind, null, whatPlays = true), ended.plays)
        assertEquals("it is asked for once, and last", listOf(ended.plays), ended.tries.filter { it.whatPlays })
        assertTrue("${ended.tries}", Sent(film.kind, null) in ended.tries && ended.tries.any { it.file == null })
        val leftOut = Part.LeftOut(Why(Reason.CANNOT_PLAY_THIS_FORMAT))
        assertEquals(leftOut, ended.ways.card.sound)
        assertEquals("the picture is there", Part.Unknown, ended.ways.card.picture)
        assertTrue("a way that gives both comes first", sendTo(tv, film).tries.none { it.whatPlays })
    }

    @Test
    fun `no other device is ever asked to play what it can`() = everyPair { there, media, ended ->
        if (!there.takes.playsWhatItCan) {
            assertTrue("${media.name} on ${there.name}", ended.tries.none { it.whatPlays })
        }
    }

    @Test
    fun `what a Totum TV refused counts until its own list is another one`() {
        val film = Media("film", FileKind("video/mp4", "avc1", Sounds.AAC))
        val refuses = totumTv("TV", AVC, setOf(Sounds.AAC)).copy(playsFile = { false })
        val memory = SendingMemory()

        assertEquals(film.kind, sendTo(refuses, film, memory).tries.first().file)
        assertNull("in pieces at once", sendTo(refuses, film, memory).tries.first().file)

        val updated = totumTv("TV", AVC, setOf(Sounds.AAC, Sounds.DTS))
        assertEquals(listOf(Sent(film.kind, null)), sendTo(updated, film, memory).tries)
    }

    private fun mayBeConverted(there: There, media: Media) = there.fromAPhone && media.hasPicture &&
        media.otherVersions.isEmpty() && there.takes.takesNone != NoOriginal.NO_SCREEN

    @Test
    fun `from a phone no film loses its picture where plain H264 is shown`() = everyPair { there, media, ended ->
        if (mayBeConverted(there, media) && VideoCodecFamily.AVC in there.shows) {
            assertTrue("${media.name} on ${there.name}, after ${ended.tries}", ended.plays?.hasAPicture == true)
        }
    }

    @Test
    fun `it is converted only where nothing else has its picture, and never for a sound`() =
        everyPair { there, media, ended ->
            val what = "${media.name} on ${there.name}, after ${ended.tries}"
            if (!mayBeConverted(there, media)) assertTrue(what, ended.tries.none { it.converted != null })
            if (ended.plays?.converted != null && media.kind.bits == null) {
                assertFalse(what, there.playsFile(media.kind))
                val shown = media.family?.takeIf { media.cutUp && it in there.shows }
                assertTrue(what, shown == null || there.format != CastFormat.DASH && !there.format.cutsFilesOf(shown))
            }
        }

    @Test
    fun `H264 in ten bits is converted first, for many a TV shows black and refuses nothing`() =
        everyPair { there, media, ended ->
            if (media.kind.bits != null && mayBeConverted(there, media)) {
                assertEquals("${media.name} on ${there.name}", FULL_HD, ended.tries.first().converted)
                assertEquals(Reason.OFTEN_STAYS_BLACK, ended.ways.whyConverted)
            }
        }

    @Test
    fun `it goes as it is where the TV itself lists ten bits, where the original was chosen, and from a slow phone`() {
        val film = Media("film", FileKind("video/mp4", "avc1", Sounds.AAC, bits = 10))
        val tv = EVERY_KIND_OF_DEVICE.first()
        val asItIs = listOf(Sent(film.kind, null))

        assertEquals(asItIs, sendTo(totumTv("TV", AVC, setOf(Sounds.AAC), listsTenBits = true), film).tries)
        val chosen = SendingMemory().apply { choose(tv.name, SoundSent.ORIGINAL) }
        assertEquals(asItIs, sendTo(tv, film, chosen).tries)
        assertEquals(asItIs, sendTo(tv, film.copy(keepsUp = false)).tries)
        assertEquals(asItIs, sendTo(tv.copy(fromAPhone = false), film).tries)
    }

    @Test
    fun `HEVC in ten bits goes as it is, as before`() {
        assertEquals(null, DeepAvc.bitsOf("hvc1.2.4.L93.B0"))
        assertEquals(null, DeepAvc.bitsOf("avc1.640028"))
        assertEquals(10, DeepAvc.bitsOf("avc1.6E0028"))
    }

    @Test
    fun `a TV that refused the film gets the converted one at once the next time`() {
        val film = Media("film", FileKind("video/x-matroska", "hvc1", Sounds.AAC))
        val tv = dlna("TV", "http-get:*:video/x-matroska:*", AVC) { false }
        val memory = SendingMemory()

        val first = sendTo(tv, film, memory)
        assertEquals(listOf(Sent(film.kind, null), CONVERTED), first.tries)
        assertEquals(Reason.REFUSED, first.ways.whyConverted)

        assertEquals(listOf(CONVERTED), sendTo(tv, film, memory).tries)
    }

    @Test
    fun `a converted picture that is refused is tried once more at 480p, and then the sound goes alone`() {
        val film = Media("film", FileKind("video/x-msvideo", null, Sounds.MP3), cutUp = false)
        val tv = EVERY_KIND_OF_DEVICE.first().copy(shows = emptySet())

        val tries = sendTo(tv, film).tries

        assertEquals(listOf(null, FULL_HD, LOWEST, null), tries.map { it.converted })
        assertEquals(Sent(null, null), tries.last())
    }

    @Test
    fun `on a phone that is too slow the sound goes alone, in the same try`() {
        val film = Media("film", FileKind("video/x-msvideo", null, Sounds.MP3), cutUp = false, keepsUp = false)

        assertEquals(listOf(Sent(film.kind, null), Sent(null, null)), sendTo(EVERY_KIND_OF_DEVICE.first(), film).tries)
    }

    @Test
    fun `where nothing at all plays, it ends once with the reason, and each way was tried once`() {
        val deaf = EVERY_KIND_OF_DEVICE.map { it.deaf() }
        deaf.forEach { there ->
            EVERY_KIND_OF_MEDIA.forEach { media ->
                val ended = sendTo(there, media)
                val what = "${media.name} on ${there.name}"
                assertEquals(what, Reason.EVERY_WAY_WAS_REFUSED, ended.over?.reason)
                val each = ended.tries.groupingBy { it }.eachCount()
                val most = 1 + media.otherVersions.size
                assertTrue("$what: ${ended.tries}", each.values.all { it <= most })
            }
        }
    }

    @Test
    fun `when it is the source, one try ends it with that reason, and nothing is held against a device`() {
        val sources = listOf(Reason.FILE_IS_GONE, Reason.ADDRESS_RAN_OUT, Reason.SOURCE_NOT_REACHED)
        val deaf = EVERY_KIND_OF_DEVICE.map { it.deaf() }
        for (reason in sources) for (there in deaf) for (media in EVERY_KIND_OF_MEDIA) {
            val memory = SendingMemory()
            val ended = sendTo(there, media, memory, WhyItFailed("it is the source", reason = reason))
            val what = "$reason: ${media.name} on ${there.name}"
            assertEquals(what, 1, ended.tries.size)
            assertEquals(what, reason, ended.over?.reason)
            memory.worked(there.name, media.kind, Rung.SOUND_ONLY)
            val remembered = memory.refusedBy(there.name, there.takes.saysItTakes, media.kind)
            assertTrue("$what: $remembered", remembered.isEmpty())
        }
    }

    @Test
    fun `pairs that nobody thought of end with something that plays too`() {
        val seed = System.getenv("TOTUM_SEED")?.toLong() ?: Random.nextLong()
        println("dewidebug any media on any device: TOTUM_SEED=$seed runs these pairs again")
        val dice = Random(seed)
        repeat(PAIRS) { n ->
            val media = aMedia(dice, n)
            val there = aDevice(dice, n)
            val ended = sendTo(there, media, memoryOf(dice, there))
            val what = "TOTUM_SEED=$seed pair $n: $media on ${there.name}, after ${ended.tries}"
            assertTrue(what, ended.tries.size < MOST_TRIES)
            if (there.playsPieces) {
                assertNotNull(what, ended.plays)
            } else {
                assertTrue(what, ended.plays?.file != null || ended.over?.reason == Reason.EVERY_WAY_WAS_REFUSED)
            }
        }
    }

    private fun aMedia(dice: Random, n: Int): Media {
        val any = EVERY_KIND_OF_MEDIA.random(dice)
        val versions = List(dice.nextInt(4)) { VideoCodecFamily.entries.random(dice) }
        return any.copy(
            name = "$n ${any.name}",
            onTheWeb = dice.nextBoolean(),
            otherVersions = if (any.apart) versions else emptyList(),
            listening = any.listening || dice.nextInt(5) == 0,
            keepsUp = dice.nextInt(4) != 0,
        )
    }

    private fun aDevice(dice: Random, n: Int): There {
        val types = EVERY_KIND_OF_MEDIA.map { it.kind.type }.distinct()
        val lists = types.filter { dice.nextBoolean() } + EVERY_SOUND.filterNotNull().filter { dice.nextInt(4) == 0 }
        val really = EVERY_KIND_OF_MEDIA.map { it.kind }.filter { dice.nextInt(3) == 0 }.toSet()
        val shows = VideoCodecFamily.entries.filter { dice.nextBoolean() }.toSet()
        val random = dlna("$n", lists.joinToString(",") { "http-get:*:$it:*" }, shows) { it in really }
        return random.copy(
            format = CastFormat.entries.random(dice),
            takes = if (dice.nextInt(4) == 0) EVERY_KIND_OF_DEVICE.random(dice).takes else random.takes,
            playsPieces = dice.nextInt(6) != 0,
            fromAPhone = dice.nextBoolean(),
        )
    }

    private fun memoryOf(dice: Random, there: There) = SendingMemory().apply {
        SoundSent.entries.randomOrNull(dice)?.takeIf { dice.nextBoolean() }?.let { choose(there.name, it) }
    }

    private fun There.deaf() = copy(playsFile = { false }, playsPieces = false, cannot = { emptyList() })

    private companion object {
        const val PAIRS = 5_000
        val AVC = setOf(VideoCodecFamily.AVC)
        val CONVERTED = Sent(null, VideoCodecFamily.AVC, converted = FULL_HD)
        val AVC_FILM = FileKind("video/mp4", "avc1", Sounds.AAC)
    }
}
