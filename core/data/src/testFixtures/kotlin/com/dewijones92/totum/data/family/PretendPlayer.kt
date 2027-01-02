package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.appendingAll
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.queue.placingNext
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.flow.MutableStateFlow

/** A device's queue and player without Android. [sounds] is every time it began to make a sound. */
public class PretendPlayer(queue: QueueSnapshot = QueueEditCases.start) : ControlledPlayer {
    public val state: MutableStateFlow<ControlledNow> =
        MutableStateFlow(ControlledNow(queue, playing = true, positionMs = 5_000))
    public val sounds: MutableList<String> = mutableListOf()

    public val ids: List<String> get() = state.value.queue.entries.map { it.item.item.id.value }
    public val current: String? get() = state.value.queue.current?.item?.item?.id?.value

    override fun now(): ControlledNow = state.value

    override fun change(edit: QueueEdit) {
        val edited = now().queue.applying(edit, "the pretend player")
        put(edited)
        edit.starts(edited)?.let(::jumpTo)
        if (edited.current == null) state.value = now().copy(playing = false)
    }

    override fun add(items: List<PlayableItem>, group: QueueGroup?, next: Boolean) {
        val queue = now().queue
        put(
            if (next) {
                queue.placingNext(items.mapTo(HashSet()) { it.item.id }, items.map { QueueEntry(it, group) })
            } else {
                queue.appendingAll(items, group)
            },
        )
    }

    override fun start(items: List<PlayableItem>, group: QueueGroup?, startAt: MediaItemId, atMs: Long?) {
        add(items, group, next = true)
        jumpTo(startAt)
        atMs?.let(::seekTo)
    }

    override fun jumpTo(id: MediaItemId) {
        val at = now().queue.entries.indexOfFirst { it.item.item.id == id }
        put(now().queue.copy(currentIndex = at))
        state.value = now().copy(positionMs = 0)
        goOn()
    }

    override fun goOn() {
        state.value = now().copy(playing = true)
        sounds += current.orEmpty()
    }

    override fun pause() {
        state.value = now().copy(playing = false)
    }

    override fun next(): Unit = step(1)

    override fun previous(): Unit = step(-1)

    override fun seekTo(positionMs: Long) {
        state.value = now().copy(positionMs = positionMs)
    }

    private fun step(by: Int) {
        now().queue.entries.getOrNull(now().queue.currentIndex + by)?.let { jumpTo(it.item.item.id) }
    }

    private fun put(queue: QueueSnapshot) {
        state.value = now().copy(queue = queue)
    }
}
