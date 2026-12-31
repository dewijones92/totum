package com.dewijones92.totum.browser

public enum class WishAnswer { ALLOW, ASK, REFUSE, REFUSE_AND_SAY }

public enum class PageWish(public val answer: WishAnswer) {
    CAMERA(WishAnswer.REFUSE_AND_SAY),
    MICROPHONE(WishAnswer.REFUSE_AND_SAY),
    NOTIFICATIONS(WishAnswer.REFUSE_AND_SAY),
    PLACE(WishAnswer.REFUSE_AND_SAY),
    HOME_NETWORK(WishAnswer.REFUSE_AND_SAY),
    THIS_DEVICE(WishAnswer.REFUSE_AND_SAY),
    GLASSES(WishAnswer.REFUSE),
    KEEP_FOR_EVER(WishAnswer.REFUSE),
    SOUND_BY_ITSELF(WishAnswer.REFUSE),
    SILENT_FILM_BY_ITSELF(WishAnswer.ALLOW),
    PROTECTED_FILM(WishAnswer.ASK),
    COOKIES_FROM_ANOTHER_SITE(WishAnswer.ASK),
    SOMETHING_NEW(WishAnswer.REFUSE),
}
