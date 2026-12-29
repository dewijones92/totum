package com.dewijones92.totum.browser

public enum class WhyNot { ANOTHER_APP, HOME_NETWORK, NOT_A_PAGE }

public sealed interface Passage {
    public data object Open : Passage
    public data class Refused(val why: WhyNot) : Passage
}

public class Asked(
    public val to: String,
    public val from: PageAddress?,
    public val byThePerson: Boolean,
) {
    override fun toString(): String = "a page to open, byThePerson=$byThePerson"
}

public class Walls(private val ownExtension: String? = null) {
    public fun judge(asked: Asked): Passage {
        val scheme = PageAddress.schemeOf(asked.to)
        val page = PageAddress.read(asked.to)
        return when {
            page != null -> judge(page, asked)
            asked.to in EMPTY_PAGES || scheme in MADE_BY_THE_PAGE -> Passage.Open
            ownExtension != null && asked.to.startsWith(ownExtension) -> Passage.Open
            scheme == null || scheme in NEVER -> Passage.Refused(WhyNot.NOT_A_PAGE)
            else -> Passage.Refused(WhyNot.ANOTHER_APP)
        }
    }

    public fun mustBeLookedUp(asked: Asked, typed: PageAddress?): Boolean {
        val page = PageAddress.read(asked.to) ?: return false
        val mayGoHome = asked.byThePerson || asked.from?.isHome == true || page.host == typed?.host
        return !mayGoHome && !page.isHome
    }

    private fun judge(page: PageAddress, asked: Asked): Passage {
        val mayGoHome = asked.byThePerson || asked.from?.isHome == true
        return if (page.isHome && !mayGoHome) Passage.Refused(WhyNot.HOME_NETWORK) else Passage.Open
    }

    private companion object {
        val EMPTY_PAGES = setOf("about:blank", "about:srcdoc")
        val MADE_BY_THE_PAGE = setOf("blob", "data")
        val NEVER = setOf(
            "about", "chrome", "content", "file", "http", "https", "jar", "javascript", "moz-extension", "resource",
            "view-source",
        )
    }
}
