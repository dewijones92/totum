package com.dewijones92.totum.browser

@JvmInline
public value class TabId(public val number: Long)

public enum class TabKind { ORDINARY, PRIVATE }

public data class Tab(
    val id: TabId,
    val kind: TabKind,
    val address: PageAddress? = null,
    val title: String = "",
    val openedFrom: TabId? = null,
) {
    override fun toString(): String = "tab ${id.number} (${kind.name.lowercase()})"
}

public data class Tabs(
    val all: List<Tab> = emptyList(),
    val chosen: TabId? = null,
    private val next: Long = 1,
) {
    public val current: Tab? get() = all.firstOrNull { it.id == chosen }

    public val isFull: Boolean get() = all.size >= MOST

    public fun of(kind: TabKind): List<Tab> = all.filter { it.kind == kind }

    public fun opened(
        kind: TabKind,
        address: PageAddress? = null,
        title: String = "",
        inFront: Boolean = true,
        from: TabId? = null,
    ): Tabs {
        if (isFull) return this
        val tab = Tab(TabId(next), kind, address, title, from)
        val beside = if (inFront) all.size else all.indexOfFirst { it.id == chosen } + 1
        return Tabs(
            all = all.take(beside) + tab + all.drop(beside),
            chosen = if (inFront || chosen == null) tab.id else chosen,
            next = next + 1,
        )
    }

    public fun chosen(id: TabId): Tabs = if (all.any { it.id == id }) copy(chosen = id) else this

    public fun changed(id: TabId, change: (Tab) -> Tab): Tabs =
        copy(all = all.map { if (it.id == id) change(it).copy(id = it.id, kind = it.kind) else it })

    public fun closed(id: TabId): Tabs {
        val place = all.indexOfFirst { it.id == id }
        if (place < 0) return this
        val gone = all[place]
        val left = all - gone
        if (chosen != id) return copy(all = left)
        val opener = left.firstOrNull { it.id == gone.openedFrom }
        val alike = left.withIndex().filter { it.value.kind == gone.kind }
            .minByOrNull { (at, _) -> distance(at, place) }
        return copy(all = left, chosen = (opener ?: alike?.value ?: left.lastOrNull())?.id)
    }

    public fun closedAll(kind: TabKind): Tabs = of(kind).fold(this) { tabs, tab -> tabs.closed(tab.id) }

    override fun toString(): String = "${of(TabKind.ORDINARY).size} tabs and ${of(TabKind.PRIVATE).size} private ones"

    public companion object {
        public const val MOST: Int = 60

        private fun distance(at: Int, place: Int): Int = if (at >= place) (at - place) * 2 else (place - at) * 2 - 1
    }
}
