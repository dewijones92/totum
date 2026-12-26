package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.targets.ConnectingLink
import com.dewijones92.totum.cli.serve.targets.TargetDeck
import com.dewijones92.totum.cli.serve.targets.TargetPlayer
import com.dewijones92.totum.cli.serve.targets.youtubeItem
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

internal class TwoInAQueue(private val player: TargetPlayer, host: String, file: File, number: Int) : AutoCloseable {
    private val items = listOf(youtubeItem("first-$number"), youtubeItem("second-$number"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val before = player.onEnded
    private val deck = TargetDeck(
        Target("receiver", "Receiver", TargetKind.TV),
        player,
        ConnectingLink(host),
        { _, _ -> file.path },
        File(Files.createTempDirectory("two-in-a-queue").toFile(), "deck.json"),
        scope = scope,
    )

    val second: String = "Pimmy second-$number"

    fun goesOnByItself(withinMs: Long): String? {
        player.onEnded = { failed -> scope.launch { deck.ended(failed) } }
        runBlocking { deck.enqueue(TargetQueueRequest(items, QueueMode.REPLACE, from = Requester("bench", "Bench"))) }
        val from = System.currentTimeMillis()
        while (deck.state().at != 1) {
            val state = deck.state()
            if (System.currentTimeMillis() - from > withinMs) {
                return "the queue stayed at ${state.at}, playing=${state.playing}, problem=${state.problem}"
            }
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
