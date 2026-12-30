package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.PageWish
import com.dewijones92.totum.browser.WishAnswer
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission

internal class PageWishes(private val page: Page) : PermissionDelegate {
    override fun onAndroidPermissionsRequest(
        session: GeckoSession,
        permissions: Array<out String>?,
        callback: PermissionDelegate.Callback,
    ) = callback.reject()

    override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int> {
        val wish = WISHES[perm.permission] ?: PageWish.SOMETHING_NEW
        return when (wish.answer) {
            WishAnswer.ALLOW -> GeckoResult.fromValue(ContentPermission.VALUE_ALLOW)
            WishAnswer.ASK -> ask(wish, perm)
            WishAnswer.REFUSE, WishAnswer.REFUSE_AND_SAY -> {
                refused(wish)
                GeckoResult.fromValue(ContentPermission.VALUE_DENY)
            }
        }
    }

    override fun onMediaPermissionRequest(
        session: GeckoSession,
        uri: String,
        video: Array<out PermissionDelegate.MediaSource>?,
        audio: Array<out PermissionDelegate.MediaSource>?,
        callback: PermissionDelegate.MediaCallback,
    ) {
        refused(if (video.isNullOrEmpty()) PageWish.MICROPHONE else PageWish.CAMERA)
        callback.reject()
    }

    private fun ask(wish: PageWish, perm: ContentPermission): GeckoResult<Int> {
        val result = GeckoResult<Int>()
        val what = if (wish == PageWish.PROTECTED_FILM) R.string.ask_protected else R.string.ask_cookies
        val site = PageAddress.read(perm.thirdPartyOrigin ?: perm.uri)?.site.orEmpty()
        BrowserLog.happened(Happened.WISH_ASKED)
        page.ask(
            Question.MayIt(
                what = what,
                site = site,
                yes = { result.complete(ContentPermission.VALUE_ALLOW) },
                leave = { result.complete(ContentPermission.VALUE_PROMPT) },
            ),
        )
        return result
    }

    private fun refused(wish: PageWish) {
        BrowserLog.happened(Happened.WISH_REFUSED, wish.ordinal.toLong())
        if (wish.answer == WishAnswer.REFUSE_AND_SAY) page.note = noteFor(wish)
    }

    @StringRes
    private fun noteFor(wish: PageWish): Int = when (wish) {
        PageWish.CAMERA -> R.string.note_camera
        PageWish.MICROPHONE -> R.string.note_microphone
        PageWish.NOTIFICATIONS -> R.string.note_notifications
        PageWish.PLACE -> R.string.note_place
        PageWish.HOME_NETWORK -> R.string.note_home
        else -> R.string.note_this_device
    }

    private companion object {
        val WISHES = mapOf(
            PermissionDelegate.PERMISSION_GEOLOCATION to PageWish.PLACE,
            PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION to PageWish.NOTIFICATIONS,
            PermissionDelegate.PERMISSION_PERSISTENT_STORAGE to PageWish.KEEP_FOR_EVER,
            PermissionDelegate.PERMISSION_XR to PageWish.GLASSES,
            PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE to PageWish.SILENT_FILM_BY_ITSELF,
            PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE to PageWish.SOUND_BY_ITSELF,
            PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS to PageWish.PROTECTED_FILM,
            PermissionDelegate.PERMISSION_STORAGE_ACCESS to PageWish.COOKIES_FROM_ANOTHER_SITE,
            PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS to PageWish.THIS_DEVICE,
            PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS to PageWish.HOME_NETWORK,
        )
    }
}
