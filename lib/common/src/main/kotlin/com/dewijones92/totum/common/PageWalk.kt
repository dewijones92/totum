package com.dewijones92.totum.common

public sealed interface PageAnswer<out T> {
    public data class Got<T>(public val page: Page<T>) : PageAnswer<T>
    public data class Failed(public val why: String) : PageAnswer<Nothing>
}

public data class PageWalk<out T>(
    public val items: List<T>,
    public val pages: Int,
    public val stopped: String,
    public val next: PageToken?,
    public val failed: Boolean = false,
) {
    public val whole: Boolean get() = !failed && next == null
}

public suspend fun <T, K> walkPages(
    key: (T) -> K,
    page: suspend (PageToken?) -> PageAnswer<T>,
    from: Page<T>? = null,
    onProgress: (Int) -> Unit = {},
): PageWalk<T> {
    val seen = LinkedHashMap<K, T>()
    from?.items?.forEach { seen.putIfAbsent(key(it), it) }
    var pages = if (from == null) 0 else 1
    var after = from?.next
    if (from != null && after == null) return PageWalk(seen.values.toList(), pages, LAST_PAGE, next = null)
    while (true) {
        when (val answer = page(after)) {
            is PageAnswer.Failed -> return PageWalk(
                seen.values.toList(),
                pages,
                "page ${pages + 1} failed: ${answer.why}",
                next = after,
                failed = true,
            )
            is PageAnswer.Got -> {
                pages++
                val before = seen.size
                answer.page.items.forEach { seen.putIfAbsent(key(it), it) }
                onProgress(seen.size)
                val next = answer.page.next ?: return PageWalk(seen.values.toList(), pages, LAST_PAGE, next = null)
                if (seen.size == before) {
                    return PageWalk(seen.values.toList(), pages, "page $pages added nothing new", next)
                }
                after = next
            }
        }
    }
}

private const val LAST_PAGE = "the last page"
