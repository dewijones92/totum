package com.dewijones92.totum.data.queue.fake

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.GroupDestination
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId

public class QueueEditCase(
    public val name: String,
    public val edit: QueueEdit,
    order: String? = null,
    playing: String? = QueueEditCases.PLAYING,
    playingOnADevice: String? = playing,
) {
    private val seeded = if (order == null) QueueEditCases.start.applying(edit, "the table") else null

    public val order: List<String> = seeded?.ids() ?: order.orEmpty().split(' ').filter { it.isNotEmpty() }

    public val playing: String? = seeded?.let { edit.starts(it)?.value } ?: playing

    public val playingOnADevice: String? = seeded?.let { edit.starts(it)?.value } ?: playingOnADevice

    override fun toString(): String = name
}

public object QueueEditCases {
    public const val PLAYING: String = "b1"
    private const val SEED = 7L

    private val b = QueueGroup("group:b", "Group B")
    private val d = QueueGroup("group:d", "Group D")

    public val start: QueueSnapshot = QueueSnapshot(
        entries = listOf(
            entry("a"),
            entry("b1", b),
            entry("b2", b),
            entry("c"),
            entry("d1", d),
            entry("d2", d),
            entry("e"),
        ),
        currentIndex = 1,
    )

    private val moves: List<QueueEditCase> = listOf(
        QueueEditCase("an item dragged up", QueueEdit.Move("e", "a", after = false), "e a b1 b2 c d1 d2"),
        QueueEditCase("an item dragged down", QueueEdit.Move("a", "c", after = true), "b1 b2 c a d1 d2 e"),
        QueueEditCase("a group dragged up", QueueEdit.MoveGroup(d.id, "a", after = true), "a d1 d2 b1 b2 c e"),
        QueueEditCase(
            "the playing group dragged to the end",
            QueueEdit.MoveGroup(b.id, "e", after = true),
            "a c d1 d2 e b1 b2",
        ),
        QueueEditCase("two items to the top", QueueEdit.MoveToEdge(listOf("d1", "c"), top = true), "d1 c a b1 b2 d2 e"),
        QueueEditCase(
            "two items to the bottom",
            QueueEdit.MoveToEdge(listOf("a", "c"), top = false),
            "b1 b2 d1 d2 e a c",
        ),
        QueueEditCase(
            "a group to the top",
            QueueEdit.MoveGroupTo(d.id, GroupDestination.TOP),
            "d1 d2 a b1 b2 c e",
        ),
        QueueEditCase(
            "the playing group to the bottom",
            QueueEdit.MoveGroupTo(b.id, GroupDestination.BOTTOM),
            "a c d1 d2 e b1 b2",
        ),
        QueueEditCase("a group next", QueueEdit.MoveGroupTo(d.id, GroupDestination.NEXT), "a b1 d1 d2 b2 c e"),
        QueueEditCase(
            "an order worked out by a sort",
            QueueEdit.SetOrder(listOf("a", "b1", "b2", "e", "d2", "d1", "c")),
            "a b1 b2 e d2 d1 c",
        ),
        QueueEditCase("two rows numbered", QueueEdit.InOrder(listOf("e", "c")), "a b1 e c b2 d1 d2"),
        QueueEditCase("the playing item after a row", QueueEdit.CurrentAfter("d1"), "a b2 c d1 b1 d2 e"),
        QueueEditCase("a row played instead", QueueEdit.PlayInstead("e"), "a e b1 b2 c d1 d2", playing = "e"),
    )

    private val shuffles: List<QueueEditCase> = listOf(
        QueueEditCase("up next shuffled", QueueEdit.ShuffleUpNext(SEED)),
        QueueEditCase("a group shuffled", QueueEdit.ShuffleGroup(d.id, SEED)),
        QueueEditCase("the groups' order shuffled", QueueEdit.ShuffleGroupOrder(SEED)),
        QueueEditCase("a group shuffled and played", QueueEdit.ShuffleAndPlayGroup(d.id, SEED)),
        QueueEditCase(
            "ticked items shuffled together",
            QueueEdit.ShuffleTogether(listOf("b2", "d1", "e"), "together:1", "Together", SEED),
        ),
    )

    private val comingsAndGoings: List<QueueEditCase> = listOf(
        QueueEditCase("two items removed", QueueEdit.Remove(listOf("c", "e")), "a b1 b2 d1 d2"),
        QueueEditCase(
            "the playing item removed",
            QueueEdit.Remove(listOf("b1")),
            "a b2 c d1 d2 e",
            playing = null,
            playingOnADevice = "b2",
        ),
        QueueEditCase("a group removed", QueueEdit.RemoveGroup(d.id), "a b1 b2 c e"),
        QueueEditCase(
            "the playing group removed",
            QueueEdit.RemoveGroup(b.id),
            "a c d1 d2 e",
            playing = null,
            playingOnADevice = "c",
        ),
        QueueEditCase("everything cleared", QueueEdit.Clear, "", playing = null),
        QueueEditCase(
            "a removed row put back",
            QueueEdit.PutBack(playable("f").toBackup(), at = 1),
            "a f b1 b2 c d1 d2 e",
        ),
        QueueEditCase(
            "a row put back that is already there",
            QueueEdit.PutBack(playable("c").toBackup(), at = 0),
            "a b1 b2 c d1 d2 e",
        ),
    )

    public val all: List<QueueEditCase> = moves + shuffles + comingsAndGoings

    public fun playable(id: String): PlayableItem = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun entry(id: String, group: QueueGroup? = null) = QueueEntry(playable(id), group)
}

public fun QueueSnapshot.ids(): List<String> = entries.map { it.item.item.id.value }
