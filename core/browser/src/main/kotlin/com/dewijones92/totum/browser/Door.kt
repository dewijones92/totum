package com.dewijones92.totum.browser

public enum class KidLockSays { NO_TOTUM, NOT_LOCKED, LOCKED, NO_ANSWER }

public enum class WhyShut { KID_LOCK, TOTUM_DOES_NOT_ANSWER, HOME_NETWORK, NOT_A_PAGE }

public sealed interface DoorAnswer {
    public data class Open(val page: PageAddress?) : DoorAnswer
    public data class Shut(val why: WhyShut) : DoorAnswer
}

public object Door {
    public fun answer(kidLock: KidLockSays, askedFor: String?): DoorAnswer {
        val page = PageAddress.read(askedFor)
        return when {
            kidLock == KidLockSays.LOCKED -> DoorAnswer.Shut(WhyShut.KID_LOCK)
            kidLock == KidLockSays.NO_ANSWER -> DoorAnswer.Shut(WhyShut.TOTUM_DOES_NOT_ANSWER)
            askedFor == null -> DoorAnswer.Open(null)
            page == null -> DoorAnswer.Shut(WhyShut.NOT_A_PAGE)
            page.isHome -> DoorAnswer.Shut(WhyShut.HOME_NETWORK)
            else -> DoorAnswer.Open(page)
        }
    }

    public fun pageIn(shared: String?): String? =
        shared?.split(Regex("\\s+"))?.firstOrNull { PageAddress.read(it) != null }
}
