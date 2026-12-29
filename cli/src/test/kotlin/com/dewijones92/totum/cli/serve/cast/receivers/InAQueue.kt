package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.targets.ConnectingLink
import com.dewijones92.totum.cli.serve.targets.TargetDeck
import com.dewijones92.totum.cli.serve.targets.TargetPlayer
import com.dewijones92.totum.cli.serve.targets.TargetSounds
import com.dewijones92.totum.cli.serve.targets.TargetStream
import com.dewijones92.totum.cli.serve.targets.youtubeItem
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** These after each other in the Pi's own queue, which goes on by itself. */
internal class InAQueue(
    private val player: TargetPlayer,
    host: String,
    private val streams: List<TargetStream>,
    number: Int,
) : AutoCloseable {
    private val items = streams.indices.map { youtubeItem("$number-$it") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val before = player.onEnded
    private val sounds = object : TargetSounds {
        override suspend fun urlFor(item: PlayableItem, picture: Boolean) = streamFor(item, picture).url

        override suspend fun streamFor(item: PlayableItem, picture: Boolean) =
            streams[item.item.id.value.substringAfterLast('-').toInt()]
    }
    private val deck = TargetDeck(
        Target("receiver", "Receiver", TargetKind.TV),
        player,
        ConnectingLink(host),
        sounds,
        File(Files.createTempDirectory("in-a-queue").toFile(), "deck.json"),
        scope = scope,
    )

    val last: String = "Pimmy $number-${streams.lastIndex}"

    /** When each end was heard. */
    val ends = CopyOnWriteArrayList<Long>()

    fun goesOnByItself(withinMs: Long): String? {
        player.onEnded = { failed ->
            ends += System.currentTimeMillis()
            scope.launch { deck.ended(failed) }
        }
        runBlocking { deck.enqueue(TargetQueueRequest(items, QueueMode.REPLACE, from = Requester("bench", "Bench"))) }
        val from = System.currentTimeMillis()
        while (deck.state().at != streams.lastIndex) {
            val state = deck.state()
            if (System.currentTimeMillis() - from > withinMs) {
                return "the queue stayed at ${state.at}, playing=${state.playing}, problem=${state.problem}"
            }
            runBlocking { deck.watch() }
            Thread.sleep(LOOK_MS)
        }
        return null
    }

    override fun close() {
        player.onEnded = before
        scope.cancel()
    }

    private companion object {
        const val LOOK_MS = 250L
    }
}
